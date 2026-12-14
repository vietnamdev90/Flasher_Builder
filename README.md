# FlasherBuilder Android (Kotlin Compose + Chaquopy)

Bản port Android (Hướng 1) của [koaaN/Flasher_Builder](https://github.com/koaaN/Flasher_Builder), giữ nguyên lõi xử lý Python stdlib (`flasher_builder/backend.py`) và thay giao diện desktop PySide6 bằng Jetpack Compose Material 3.

## Kiến trúc
- **UI**: Kotlin + Jetpack Compose Material 3 (`FlasherBuilderScreen.kt`, `MainViewModel.kt`).
- **Background Worker**: `BuildForegroundService` (`dataSync` + `PARTIAL_WAKE_LOCK`) chạy tác vụ nặng mà không bị Android kill, hỗ trợ hủy tiến trình qua file cờ `cancel.flag`.
- **Python Bridge (`app/src/main/python/android_bridge.py`)**:
  - Tự động map các binary CLI (`otaripper`, `lpmake`, `fastzip`, `aria2c`) sang `applicationInfo.nativeLibraryDir/lib<name>.so` (vượt giới hạn W^X Android 10+ mà **không cần root**).
  - Chạy `avbtool.py` in-process qua `runpy` (do Chaquopy không có binary `sys.executable` riêng).
  - Bỏ giới hạn kiểm tra kiến trúc `x86_64` để hỗ trợ `aarch64` trên Android.
  - Stream log trực tiếp từng dòng về giao diện Compose.

## Cách build APK
1. Chạy `./scripts/sync_upstream.sh` để kéo mã nguồn backend, `build_tools.yml`, `bloat/assets-manifest.json`, và template mới nhất từ `koaaN/Flasher_Builder` vào `app/src/main/assets/repo_assets.zip`.
2. Chuẩn bị `lpmake` `arm64-v8a` tự động:
   - Tải bản static musl `aarch64` (nhanh): `./scripts/build_lpmake_arm64.sh --prebuilt`
   - Hoặc tự cross-compile từ mã nguồn bằng Android NDK + Meson: `ANDROID_NDK_HOME=/path/to/ndk ./scripts/build_lpmake_arm64.sh --from-source`
3. Đẩy repo lên GitHub để chạy workflow `.github/workflows/build-android.yml` — workflow sẽ tự động kéo upstream, chuẩn bị đầy đủ `libotaripper.so`, `libaria2c.so`, `liblpmake.so`, cross-compile `libfastzip.so` và xuất file APK.
4. Trong ứng dụng, bạn có thể chọn trực tiếp tệp Full OTA / Base OTA `.zip` và thư mục đầu ra bằng **Storage Access Framework (SAF)**; tệp trong bộ nhớ máy được ánh xạ thẳng sang đường dẫn POSIX (không tốn thời gian/dung lượng copy lại).
