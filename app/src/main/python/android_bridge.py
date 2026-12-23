"""Android Chaquopy bridge for koaaN/Flasher_Builder backend.

Patches desktop-specific assumptions (x86_64 check, native binary lookup,
in-process avbtool execution, and live stdout streaming) without modifying
upstream flasher_builder/*.py files.
"""
from __future__ import annotations

import contextlib
import io
import json
import os
import platform
import runpy
import shutil
import sys
from pathlib import Path
from types import SimpleNamespace

_INITIALIZED = False
_REPO_ROOT: Path | None = None
_NATIVE_LIB_DIR: Path | None = None

_BINARY_MAP = {
    "otaripper": "libotaripper.so",
    "lpmake": "liblpmake.so",
    "lpunpack": "liblpunpack.so",
    "lpdump": "liblpdump.so",
    "simg2img": "libsimg2img.so",
    "img2simg": "libimg2simg.so",
    "fastzip": "libfastzip.so",
    "aria2c": "libaria2c.so",
    "mke2fs": "libmke2fs.so",
    "e2fsck": "libe2fsck.so",
    "selinuxlabel": "libselinuxlabel.so",
    "otaworker": "libotaworker.so",
    "curl": "libcurl.so",
    "gh": "libgh.so",
}


class _LineStream(io.TextIOBase):
    """Forwards print(..., flush=True) lines directly to Kotlin callback."""

    def __init__(self, callback):
        super().__init__()
        self._callback = callback
        self._buf = ""

    def write(self, s: str) -> int:
        if not s:
            return 0
        self._buf += s.replace("\r\n", "\n").replace("\r", "\n")
        while "\n" in self._buf:
            line, self._buf = self._buf.split("\n", 1)
            if self._callback is not None and line.strip():
                self._callback.onLog(line)
        return len(s)

    def flush(self) -> None:
        if self._buf and self._callback is not None:
            self._callback.onLog(self._buf)
            self._buf = ""


def _resolve_native_binary(name: str, root=None) -> Path | None:
    if _NATIVE_LIB_DIR is not None:
        mapped = _BINARY_MAP.get(name)
        if mapped:
            candidate = _NATIVE_LIB_DIR / mapped
            if candidate.is_file():
                return candidate
        direct = _NATIVE_LIB_DIR / name
        if direct.is_file():
            return direct
    found = shutil.which(name)
    return Path(found) if found else None


def init_env(repo_root: str, native_lib_dir: str) -> str:
    """Initialize sys.path and monkey-patch upstream Flasher_Builder for Android ARM64."""
    global _INITIALIZED, _REPO_ROOT, _NATIVE_LIB_DIR

    _REPO_ROOT = Path(repo_root).resolve()
    _NATIVE_LIB_DIR = Path(native_lib_dir).resolve()

    os.environ["ANDROID_NATIVE_LIB_DIR"] = str(_NATIVE_LIB_DIR)
    os.environ["FLASHER_REPO_ROOT"] = str(_REPO_ROOT)

    # Ensure upstream repo modules (flasher_builder/, scripts/) are importable.
    repo_str = str(_REPO_ROOT)
    if repo_str not in sys.path:
        sys.path.insert(0, repo_str)

    if _INITIALIZED:
        return json.dumps({"ok": True, "repo": repo_str})

    import flasher_builder.host as fb_host
    import flasher_builder.backend as fb_backend
    import flasher_builder.native_pipeline as fb_pipeline
    import scripts.http_download as http_dl

    # 1. Point ROOT to extracted Android app assets directory.
    fb_backend.ROOT = _REPO_ROOT
    http_dl.ROOT = _REPO_ROOT

    # 2. Patch tool() to resolve bundled jniLibs/arm64-v8a/lib<name>.so.
    def _android_tool(root, name):
        resolved = _resolve_native_binary(name, root)
        if resolved is not None:
            return resolved
        return Path(root) / name / name

    fb_host.tool = _android_tool
    fb_backend.tool = _android_tool
    fb_pipeline.tool = _android_tool

    # 3. Patch helper_command() so avbtool runs in-process instead of spawning sys.executable.
    def _android_helper_command(root, helper, *args):
        return ["__android_helper__", str(helper)] + [str(a) for a in args]

    fb_host.helper_command = _android_helper_command
    fb_backend.helper_command = _android_helper_command
    fb_pipeline.helper_command = _android_helper_command

    # 4. Patch executable() in http_download.py & backend.py for aria2c/curl.
    def _android_executable(name, root=_REPO_ROOT):
        resolved = _resolve_native_binary(name, root)
        return str(resolved) if resolved is not None else None

    http_dl.executable = _android_executable
    fb_backend.executable = _android_executable

    # 5. Patch Worker.run() to intercept __android_helper__ (avbtool.py) in-process.
    _orig_worker_run = fb_backend.Worker.run

    def _android_worker_run(self, cmd, *args, **kwargs):
        if cmd and str(cmd[0]) == "__android_helper__":
            helper_name = str(cmd[1])
            helper_args = [str(x) for x in cmd[2:]]
            old_argv = sys.argv[:]
            try:
                if helper_name == "materialize":
                    from scripts import materialize_bloat
                    sys.argv = ["materialize_bloat"] + helper_args
                    rc = materialize_bloat.main()
                    if rc not in (0, None):
                        raise fb_backend.BuildError(f"materialize_bloat exited with code {rc}")
                elif helper_name == "avbtool":
                    from build_tools_assets import avbtool
                    avbtool.AvbTool().run(["avbtool"] + helper_args)
                else:
                    raise fb_backend.BuildError(f"Unsupported Android helper: {helper_name}")
            except SystemExit as exc:
                code = exc.code if isinstance(exc.code, int) else (0 if exc.code is None else 1)
                if code != 0:
                    raise fb_backend.BuildError(f"{helper_name} exited with code {code}")
            finally:
                sys.argv = old_argv
            return
        return _orig_worker_run(self, cmd, *args, **kwargs)

    fb_backend.Worker.run = _android_worker_run

    # 6. Patch check_environment() to allow Android aarch64/arm64.
    def _android_check_environment(root=_REPO_ROOT):
        arch = platform.machine().lower()
        if arch not in ("aarch64", "arm64", "x86_64", "amd64"):
            raise fb_backend.BuildError(f"Unsupported Android architecture: {arch}")
        if not _android_executable("aria2c", root) and not _android_executable("curl", root):
            raise fb_backend.BuildError(
                "Missing download binary (libaria2c.so or libcurl.so) in jniLibs/arm64-v8a."
            )
        missing = []
        for name in ("otaripper", "lpmake"):
            p = _android_tool(root, name)
            if not Path(p).is_file():
                missing.append(f"{name} ({p})")
        avb = Path(root) / "build_tools_assets" / "avbtool.py"
        if not avb.is_file():
            missing.append(f"avbtool.py ({avb})")
        if missing:
            raise fb_backend.BuildError("Missing required tools: " + ", ".join(missing))

        fastzip_path = _android_tool(root, "fastzip")
        zip_engine = "fastzip (native Rust)" if Path(fastzip_path).is_file() else "Python zipfile (fallback)"
        free_gib = shutil.disk_usage(root).free / (1024 ** 3)
        print(f"Backend: Android {arch} • Python {platform.python_version()}", flush=True)
        print(f"Native dir: {_NATIVE_LIB_DIR}", flush=True)
        print(f"ZIP engine: {zip_engine}", flush=True)
        print(f"Free internal space: {free_gib:.1f} GiB", flush=True)

    fb_backend.check_environment = _android_check_environment

    # 7. Patch normalize_assets() to skip desktop-only / missing dirs on Android.
    def _android_normalize_assets(repo, target, dev, template):
        repo = Path(repo)
        target = Path(target)
        for directory in ('build_scripts', 'scripts', 'build_tools_assets', 'Platform-Tools'):
            src_dir = repo / directory
            if src_dir.is_dir():
                shutil.copytree(src_dir, target / directory, dirs_exist_ok=True)
        for directory in ('otaripper', 'lpmake'):
            (target / directory).mkdir(parents=True, exist_ok=True)
        for directory in ('bloat', 'flasher_scripts'):
            if directory == 'bloat' and (repo / 'bloat/assets-manifest.json').is_file():
                continue
            src = repo / directory / dev
            if src.exists():
                shutil.copytree(src, target / directory / dev, dirs_exist_ok=True)
        manifest = repo / 'bloat/assets-manifest.json'
        if manifest.is_file():
            (target / 'bloat').mkdir(exist_ok=True)
            shutil.copy2(manifest, target / 'bloat/assets-manifest.json')
        for p in target.rglob('*'):
            if p.is_file() and (
                p.suffix == '.sh'
                or p.name in (
                    'otaripper', 'lpmake', 'update-binary',
                    'pack_super', 'unpack_super', 'pack_super_regional', 'volprompt',
                )
            ):
                if p.suffix == '.sh':
                    p.write_bytes(p.read_bytes().replace(b'\r\n', b'\n'))
                p.chmod(p.stat().st_mode | 0o111)

    fb_backend.normalize_assets = _android_normalize_assets

    _INITIALIZED = True
    return json.dumps({"ok": True, "repo": repo_str})


def get_catalog() -> str:
    """Return full device -> flasher type -> region matrix from upstream build_tools.yml."""
    import flasher_builder.backend as fb_backend
    import flasher_builder.ota_catalog as ota_cat

    cat = fb_backend.Catalog(_REPO_ROOT)
    devices = []
    for device_name in cat.devices:
        kinds = []
        for kind in cat.types(device_name):
            regions = cat.regions(device_name, kind)
            region_meta = {}
            for reg in regions:
                targets = ota_cat.targets(device_name, kind, reg)
                region_meta[reg] = {
                    "superSize": cat.super_size(device_name, reg),
                    "needsBaseOta": len(targets) > 1 or ("base" in targets),
                    "needsMatchedOdm": ota_cat.needs_matched_odm(device_name, kind, reg),
                }
            kinds.append({
                "name": kind,
                "regions": regions,
                "regionMeta": region_meta,
            })
        devices.append({
            "name": device_name,
            "code": cat.devices[device_name],
            "needsAblChoice": device_name == "OPPO Find X9 Ultra",
            "kinds": kinds,
        })
    return json.dumps({
        "totalCombinations": len(cat.builders),
        "devices": devices,
    })


def check_bloat_status(device: str, kind: str, region: str, bloat_dir: str) -> str:
    """Inspect required bloat files and verify sizes/SHA-256 locally."""
    import flasher_builder.backend as fb_backend
    from scripts.materialize_bloat import inspect_downloads, load_manifest, selected_paths

    cat = fb_backend.Catalog(_REPO_ROOT)
    dev, _, _ = cat.selection(device, kind, region)
    manifest = load_manifest(_REPO_ROOT / "bloat" / "assets-manifest.json")
    info = inspect_downloads(manifest, Path(bloat_dir), dev, kind, region) or {}
    total = int(info.get("total", 0))
    present = int(info.get("downloaded", 0))
    missing = max(0, total - present)
    all_paths = selected_paths(manifest, dev, kind, region)
    return json.dumps({
        "ready": bool(info.get("ready", False)),
        "total": total,
        "present": present,
        "missing": missing,
        "missingFiles": all_paths if missing > 0 else [],
    })


def fetch_ota_catalog(
    device: str,
    kind: str,
    region: str,
    cache_dir: str,
    force: bool = False,
    role: str = "ota",
) -> str:
    """Fetch available Full OTA versions from Daniel Springer's catalog API (roms.danielspringer.at)."""
    import flasher_builder.ota_catalog as ota_cat

    target_map = ota_cat.targets(device, kind, region)
    target_dev, target_reg = target_map.get(role, target_map["ota"])
    na = ota_cat.uses_na_api(target_dev, target_reg)
    data = ota_cat.load_catalog(Path(cache_dir), force=force, na=na)
    releases = ota_cat.releases_for(data, target_dev, target_reg)
    items = []
    for r in releases:
        items.append({
            "id": str(r.get("id", "")),
            "version": str(r.get("version") or r.get("name") or r.get("id", "")),
            "model": str(r.get("model", "")),
            "size": str(r.get("size", "")),
            "patch": str(r.get("security_patch") or r.get("patch") or ""),
            "isLatest": bool(r.get("is_latest", False)),
            "packageType": str(r.get("package_type", "")),
            "targetDevice": target_dev,
            "targetRegion": target_reg,
        })
    return json.dumps({
        "targetDevice": target_dev,
        "targetRegion": target_reg,
        "stale": bool(data.get("_stale", False)),
        "releases": items,
    })


def run_task(action: str, params_json: str, cancel_file: str, log_callback=None) -> str:
    """Execute backend action ('check', 'bloat', 'ota', 'build', 'test') with live log streaming."""
    import flasher_builder.backend as fb_backend
    import flasher_builder.ota_catalog as ota_cat

    params = json.loads(params_json) if params_json else {}
    args = SimpleNamespace(
        repo=str(_REPO_ROOT),
        check=(action == "check"),
        self_test=(action == "test"),
        download_bloat=(action == "bloat"),
        download_ota=(action == "ota"),
        download_role=params.get("downloadRole", "ota"),
        download_path=params.get("downloadPath", ""),
        ota_catalog_id=params.get("otaCatalogId", ""),
        base_catalog_id=params.get("baseCatalogId", ""),
        bloat_dir=params.get("bloatDir", ""),
        device=params.get("device", ""),
        kind=params.get("kind", ""),
        region=params.get("region", ""),
        ota=params.get("ota", ""),
        base=params.get("base", ""),
        output=params.get("output", ""),
        no_zip=not params.get("zipOutput", True),
        vulnerable_abl=params.get("vulnerableAbl", None),
        cancel=cancel_file or None,
    )

    stream = _LineStream(log_callback)
    try:
        with contextlib.redirect_stdout(stream), contextlib.redirect_stderr(stream):
            if action == "check":
                fb_backend.check_environment(_REPO_ROOT)
                cat = fb_backend.Catalog(_REPO_ROOT)
                print(f"{len(cat.builders)} supported workflow combinations.", flush=True)
            elif action == "bloat":
                fb_backend.download_bloat(args)
            elif action == "ota":
                fb_backend.download_ota(args)
            elif action == "test":
                from flasher_builder.selftest import run_self_test
                run_self_test(args)
            elif action == "build":
                fb_backend.build(args)
            else:
                raise fb_backend.BuildError(f"Unknown action: {action}")
        stream.flush()
        return json.dumps({"status": "success", "code": 0})
    except fb_backend.Cancelled as exc:
        stream.flush()
        if log_callback is not None:
            log_callback.onLog(f"[CANCELLED] {exc}")
        return json.dumps({"status": "cancelled", "code": 130, "message": str(exc)})
    except (fb_backend.BuildError, ota_cat.CatalogError, OSError, ValueError, Exception) as exc:
        stream.flush()
        if log_callback is not None:
            log_callback.onLog(f"[ERROR] {exc}")
        return json.dumps({"status": "error", "code": 1, "message": str(exc)})
