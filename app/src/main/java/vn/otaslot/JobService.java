package vn.otaslot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.AtomicFile;

import com.flasherbuilder.android.R;
import com.flasherbuilder.android.util.LocaleHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;

public final class JobService extends Service {
    private static final String CHANNEL = "ota-work";
    private static final int NOTIFICATION = 19;
    private Session session;
    private boolean running;
    private long lastPublished;
    private JSONObject openedXml;

    private Context lctx() {
        return LocaleHelper.wrap(this);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        session = Session.get(this);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
            CHANNEL,
            lctx().getString(R.string.ota_notif_channel),
            NotificationManager.IMPORTANCE_LOW
        ));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        running = true;
        session.busy = true;
        session.error = "";
        session.progressPercent = -1;
        Notification notif = notification(lctx().getString(R.string.ota_preparing));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION, notif);
        }
        Uri uri = intent.getData();
        String action = intent.getAction();
        String displayName = intent.getStringExtra("name");
        String selection = intent.getStringExtra("selection");
        new Thread(() -> runJob(action, uri, displayName, selection), "ota-worker").start();
        return START_NOT_STICKY;
    }

    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, OtaSlotActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
            .setContentTitle(lctx().getString(R.string.ota_title)).setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100, Math.max(0, session.progressPercent), session.progressPercent < 0).build();
    }

    private void status(String text) {
        status(text, 0, 0);
    }

    private void status(String text, long done, long total) {
        session.progressPercent = total > 0 ? (int) Math.min(100, 100.0 * done / total) : -1;
        if (total > 0) {
            text += String.format(Locale.ROOT, " · %d%% · %s / %s", session.progressPercent, formatSize(done), formatSize(total));
        }
        session.message = text;
        long now = SystemClock.elapsedRealtime();
        if (now - lastPublished < 250) return;
        lastPublished = now;
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(text));
        session.signal();
    }

    private static String formatSize(long bytes) {
        if (bytes >= (1L << 30)) return String.format(Locale.ROOT, "%.2f GiB", bytes / (double) (1L << 30));
        return String.format(Locale.ROOT, "%.1f MiB", bytes / (double) (1L << 20));
    }

    private void runJob(String action, Uri uri, String displayName, String selection) {
        Context ctx = lctx();
        PowerManager.WakeLock wake = getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OTASlot:working");
        try {
            wake.acquire();
            if (!session.work.isDirectory() && !session.work.mkdirs()) {
                throw new IOException(ctx.getString(R.string.ota_err_create_workdir));
            }
            switch (action == null ? "" : action) {
                case "import":
                    session.filename = displayName == null ? "OTA.zip" : displayName;
                    status(ctx.getString(R.string.ota_status_check_root));
                    ensureRoot();
                    unpackZip(uri);
                    session.stage = "raw";
                    session.save();
                    worker("inspect");
                    session.stage = "review";
                    break;
                case "inspect":
                    worker("inspect");
                    session.stage = "review";
                    break;
                case "add-apk":
                    addApk(uri, displayName, new JSONObject(selection));
                    return;
                case "remove-added-apk":
                    removeAddedApk(selection);
                    return;
                case "inspect-xml":
                    worker("inspect-xml");
                    session.stage = "xml";
                    break;
                case "open-xml":
                    openXml(new JSONObject(selection));
                    break;
                case "save-xml":
                    saveXml();
                    break;
                case "build":
                    Session.write(new AtomicFile(new File(session.work, "selection.json")), selection);
                    Session.write(new AtomicFile(new File(session.work, "apk-additions.json")), session.addedApks.toString());
                    worker("build");
                    session.stage = "ready";
                    break;
                case "flash":
                    worker("flash");
                    session.stage = "done";
                    break;
                case "clean":
                    worker("clean");
                    session.stage = "empty";
                    session.filename = "";
                    session.apks = new JSONArray();
                    session.apkTargets = null;
                    session.addedApks = new JSONArray();
                    session.partitions = new JSONArray();
                    session.xmlFiles = null;
                    session.editor = null;
                    session.plan = new JSONObject();
                    session.imageCount = 0;
                    break;
                default:
                    throw new IOException(ctx.getString(R.string.ota_err_invalid_action));
            }
            if (!"open-xml".equals(action) && !"save-xml".equals(action)) session.save();
        } catch (Exception failure) {
            String detail = failure.getMessage();
            session.error = detail == null ? failure.getClass().getSimpleName() : detail;
        } finally {
            if (wake.isHeld()) wake.release();
            session.main.post(() -> {
                if ("empty".equals(session.stage) && "clean".equals(action)) {
                    session.selected.clear();
                    session.rememberSelection();
                }
                session.busy = false;
                running = false;
                session.message = "";
                session.progressPercent = -1;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
                session.signal();
            });
        }
    }

    private void ensureRoot() throws Exception {
        Process process = new ProcessBuilder("su", "-c", "/system/bin/id -u").redirectErrorStream(true).start();
        String line;
        boolean root = false;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            while ((line = reader.readLine()) != null) root |= "0".equals(line.trim());
        }
        if (process.waitFor() != 0 || !root) {
            throw new IOException(lctx().getString(R.string.ota_err_need_root));
        }
    }

    private void addApk(Uri uri, String name, JSONObject target) throws Exception {
        Context ctx = lctx();
        if (uri == null || !listedApkTarget(target)) {
            throw new IOException(ctx.getString(R.string.ota_err_invalid_apk_target));
        }
        File dir = new File(session.work, "added-apks");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException(ctx.getString(R.string.ota_err_create_apkdir));
        }
        String id = UUID.randomUUID().toString().replace("-", "");
        File temp = new File(dir, id + ".part.apk");
        File staged = new File(dir, id + ".apk");
        boolean committed = false;
        try {
            String copyMsg = ctx.getString(R.string.ota_status_copy_apk);
            status(copyMsg);
            copyDocument(uri, temp, -1, copyMsg);
            status(ctx.getString(R.string.ota_status_verify_apk));
            PackageInfo info = getPackageManager().getPackageArchiveInfo(temp.getAbsolutePath(),
                Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
            Signature[] signers = null;
            if (info != null) {
                if (Build.VERSION.SDK_INT < 28) signers = info.signatures;
                else if (info.signingInfo != null) signers = info.signingInfo.getApkContentsSigners();
            }
            if (signers == null || signers.length == 0 || info.packageName == null
                || !info.packageName.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
                || info.packageName.length() > 255 || (info.splitNames != null && info.splitNames.length > 0)) {
                throw new IOException(ctx.getString(R.string.ota_err_invalid_apk_sig));
            }
            JSONArray updated = new JSONArray(session.addedApks.toString());
            for (int i = 0; i < updated.length(); i++) {
                if (info.packageName.equals(updated.getJSONObject(i).getString("package"))) {
                    throw new IOException(ctx.getString(R.string.ota_err_duplicate_apk, info.packageName));
                }
            }
            Files.move(temp.toPath(), staged.toPath(), StandardCopyOption.ATOMIC_MOVE);
            worker("check-apk", id, info.packageName);
            JSONObject item = new JSONObject()
                .put("id", id).put("package", info.packageName)
                .put("partition", target.getString("partition")).put("path", target.getString("path"))
                .put("name", name == null ? info.packageName + ".apk" : name);
            updated.put(item);
            saveAPKList(updated);
            committed = true;
        } finally {
            Files.deleteIfExists(temp.toPath());
            if (!committed) Files.deleteIfExists(staged.toPath());
        }
    }

    private boolean listedApkTarget(JSONObject candidate) {
        JSONArray targets = session.apkTargets;
        if (targets == null) return false;
        for (int i = 0; i < targets.length(); i++) {
            JSONObject target = targets.optJSONObject(i);
            if (target != null && Session.key(target).equals(Session.key(candidate))) return true;
        }
        return false;
    }

    private void removeAddedApk(String id) throws Exception {
        if (id == null || !id.matches("[0-9a-f]{32}")) {
            throw new IOException(lctx().getString(R.string.ota_err_invalid_added_apk));
        }
        JSONArray updated = new JSONArray();
        JSONArray old = session.addedApks;
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.getJSONObject(i);
            if (!id.equals(item.getString("id"))) updated.put(item);
        }
        saveAPKList(updated);
        Files.deleteIfExists(new File(session.work, "added-apks/" + id + ".apk").toPath());
    }

    private void saveAPKList(JSONArray updated) throws Exception {
        JSONArray previous = session.addedApks;
        session.addedApks = updated;
        try {
            session.save();
        } catch (Exception failure) {
            session.addedApks = previous;
            throw failure;
        }
    }

    private void openXml(JSONObject item) throws Exception {
        Context ctx = lctx();
        status(ctx.getString(R.string.ota_status_open_xml));
        openedXml = null;
        worker("open-xml", item.getString("partition"), item.getString("path"));
        if (openedXml == null) throw new IOException(ctx.getString(R.string.ota_err_read_xml));
        File edit = session.xmlEditFile(item);
        String text = openedXml.getString("text");
        if (edit.isFile()) {
            if (edit.length() > Session.XML_LIMIT) throw new IOException(ctx.getString(R.string.ota_err_xml_limit));
            text = new String(Files.readAllBytes(edit.toPath()), StandardCharsets.UTF_8);
        }
        session.editor = new Session.XmlDraft(item, openedXml.getString("encoding"), text);
        openedXml = null;
    }

    private void saveXml() throws Exception {
        Context ctx = lctx();
        Session.XmlDraft editor = session.editor;
        if (editor == null) throw new IOException(ctx.getString(R.string.ota_err_no_open_xml));
        status(ctx.getString(R.string.ota_status_save_xml));
        byte[] bytes = editor.text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > Session.XML_LIMIT) throw new IOException(ctx.getString(R.string.ota_err_xml_limit));
        File destination = session.xmlEditFile(editor.file);
        File parent = destination.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException(ctx.getString(R.string.ota_err_create_xmldir));
        }
        File draft = new File(session.work, "xml-draft");
        try {
            try (FileOutputStream out = new FileOutputStream(draft)) {
                out.write(bytes);
                out.getFD().sync();
            }
            worker("validate-xml", editor.encoding);
            Files.move(draft.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            session.editor = null;
        } finally {
            Files.deleteIfExists(draft.toPath());
        }
    }

    private void unpackZip(Uri uri) throws Exception {
        Context ctx = lctx();
        if (uri == null) throw new IOException(ctx.getString(R.string.ota_err_no_zip));
        status(ctx.getString(R.string.ota_status_open_zip));
        ParcelFileDescriptor descriptor;
        try {
            descriptor = getContentResolver().openFileDescriptor(uri, "r");
        } catch (IOException streamOnly) {
            descriptor = null;
        }
        long length = 0;
        if (descriptor != null) {
            try (ParcelFileDescriptor fd = descriptor) {
                length = fd.getStatSize();
                if (length > 0 && worker("unpack-fd", android.os.Process.myPid() + ":" + fd.getFd())) return;
            }
        }
        importZip(uri, length);
        worker("unpack");
    }

    private void importZip(Uri uri, long length) throws IOException {
        String copyMsg = lctx().getString(R.string.ota_status_copy_zip);
        status(copyMsg, 0, length);
        File temp = new File(session.work, "ota.zip.part");
        File zip = new File(session.work, "ota.zip");
        try {
            copyDocument(uri, temp, length, copyMsg);
            Files.move(temp.toPath(), zip.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    private void copyDocument(Uri uri, File temp, long length, String message) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(temp)) {
            if (in == null) throw new IOException(lctx().getString(R.string.ota_err_open_picker_file));
            byte[] buffer = new byte[1024 * 1024];
            long total = 0;
            long reported = SystemClock.elapsedRealtime();
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                total += read;
                long now = SystemClock.elapsedRealtime();
                if (now - reported >= 1000) {
                    if (length > 0) status(message, total, length);
                    else status(message + " · " + formatSize(total));
                    reported = now;
                }
            }
            out.getFD().sync();
        }
    }

    private boolean worker(String action, String... arguments) throws Exception {
        Context ctx = lctx();
        String binary = new File(getApplicationInfo().nativeLibraryDir, "libotaworker.so").getAbsolutePath();
        if (!new File(binary).canExecute()) {
            throw new IOException(ctx.getString(R.string.ota_err_arm64_required));
        }
        String path = session.work.getAbsolutePath();
        String lang = LocaleHelper.getLanguage(this);
        String command = "OTASLOT_LANG=" + quoted(lang) + " exec " + quoted(binary) + " " + quoted(action) + " " + quoted(path);
        for (String argument : arguments) command += " " + quoted(argument);
        Process process = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        String detail = "";
        boolean fallback = false;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                JSONObject event;
                try {
                    event = new JSONObject(line);
                } catch (org.json.JSONException invalid) {
                    if (!line.trim().isEmpty()) detail = line;
                    continue;
                }
                switch (event.optString("event")) {
                    case "progress": status(event.optString("message"), event.optLong("done"), event.optLong("total")); break;
                    case "zip_fallback": fallback = true; break;
                    case "error": detail = event.optString("message"); break;
                    case "review":
                        session.apks = event.getJSONArray("apks");
                        session.apkTargets = event.getJSONArray("apk_targets");
                        session.partitions = event.getJSONArray("partitions");
                        session.imageCount = event.getInt("image_count");
                        break;
                    case "xml_review": session.xmlFiles = event.getJSONArray("files"); break;
                    case "xml_text": openedXml = event; break;
                    case "ready": session.plan = event.getJSONObject("plan"); break;
                }
            }
        }
        int exit = process.waitFor();
        if (exit != 0) {
            if (detail.isEmpty()) detail = ctx.getString(R.string.ota_err_check_root);
            throw new IOException(detail);
        }
        return !fallback;
    }

    private static String quoted(String text) { return "'" + text.replace("'", "'\"'\"'") + "'"; }
}
