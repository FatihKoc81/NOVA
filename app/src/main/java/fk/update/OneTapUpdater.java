package fk.update;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.ProgressBar;
import androidx.core.content.FileProvider;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class OneTapUpdater {
    private static final long LIMIT = 1024L * 1024 * 1024;
    private final Activity activity;
    private final String root, asset;
    private final boolean internetBuild;
    private final File folder, apk;
    private boolean busy, awaitingPermission;
    private AlertDialog dialog;
    private ProgressBar bar;

    public OneTapUpdater(Activity activity, String repo, String tag, String asset, boolean internetBuild) {
        this.activity = activity;
        this.root = "https://github.com/FatihKoc81/" + repo + "/releases/download/" + tag + "/";
        this.asset = asset;
        this.internetBuild = internetBuild;
        folder = new File(activity.getCacheDir(), "fk-updater");
        apk = new File(folder, asset);
    }

    public void check() {
        if (busy || activity.isFinishing() || activity.isDestroyed()) return;
        if (!internetBuild || isPlayManaged()) {
            message("Güncellemeler Google Play üzerinden yönetiliyor.");
            return;
        }
        if (!folder.exists() && !folder.mkdirs()) { message("Güncelleme klasörü açılamadı. Tekrar deneyin."); return; }
        busy = true;
        awaitingPermission = false;
        bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100); bar.setIndeterminate(true);
        dialog = new AlertDialog.Builder(activity).setTitle("Güncelleme").setMessage("Sürüm kontrol ediliyor…")
                .setView(bar).setCancelable(false).create();
        dialog.show();
        new Thread(() -> {
            File temporary = new File(folder, asset + ".part");
            try {
                JSONObject meta = new JSONObject(readMetadata());
                long remote = meta.getLong("versionCode");
                if (!activity.getPackageName().equals(meta.getString("packageName"))
                        || !asset.equals(meta.getString("asset")) || remote <= 0)
                    throw new IOException("Sürüm bilgisi bu uygulamaya ait değil.");
                long installed = version(installedInfo());
                if (remote <= installed) {
                    apk.delete();
                    finish("Uygulama güncel.");
                    return;
                }
                String sha = meta.getString("sha256");
                long bytes = meta.getLong("bytes");
                if (!sha.matches("[a-fA-F0-9]{64}") || bytes <= 0 || bytes > LIMIT)
                    throw new IOException("Geçersiz APK bilgisi.");
                if (!apk.exists() || apk.length() != bytes || !sha.equalsIgnoreCase(hash(apk))) {
                    apk.delete(); temporary.delete();
                    download(temporary, bytes);
                    if (!sha.equalsIgnoreCase(hash(temporary))) throw new IOException("APK bütünlüğü doğrulanamadı.");
                    if (!temporary.renameTo(apk)) throw new IOException("APK kaydedilemedi.");
                }
                verifyApk(remote);
                activity.runOnUiThread(() -> {
                    closeProgress();
                    if (!activity.isDestroyed() && !activity.isFinishing()) installOrAsk();
                });
            } catch (Exception e) {
                apk.delete();
                finish("Güncelleme tamamlanamadı. Bağlantıyı kontrol edip tekrar deneyin.\n" +
                        (e.getMessage() == null ? "" : e.getMessage()));
            } finally { temporary.delete(); }
        }, "fk-update").start();
    }

    private boolean isPlayManaged() {
        try {
            PackageManager pm = activity.getPackageManager();
            String source = Build.VERSION.SDK_INT >= 30
                    ? pm.getInstallSourceInfo(activity.getPackageName()).getInstallingPackageName()
                    : pm.getInstallerPackageName(activity.getPackageName());
            return "com.android.vending".equals(source);
        } catch (Exception e) { return true; }
    }

    private HttpURLConnection open(String address) throws Exception {
        URL url = new URL(address);
        for (int i = 0; i < 6; i++) {
            String host = url.getHost();
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                    || (url.getPort() != -1 && url.getPort() != 443)
                    || !("github.com".equals(host) || "release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host)))
                throw new IOException("Güvenilmeyen indirme adresi.");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000); connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", "FK-OneTapUpdater");
            connection.setRequestProperty("Accept-Encoding", "identity");
            int status = connection.getResponseCode();
            if (status >= 300 && status < 400) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) throw new IOException("Geçersiz yönlendirme.");
                url = new URL(url, location);
                continue;
            }
            if (status != 200) { connection.disconnect(); throw new IOException("Sunucu: HTTP " + status); }
            return connection;
        }
        throw new IOException("Çok fazla yönlendirme.");
    }

    private String readMetadata() throws Exception {
        HttpURLConnection c = open(root + "update.json");
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[4096]; int n;
            while ((n = in.read(b)) != -1) {
                if (out.size() + n > 65536) throw new IOException("Sürüm bilgisi çok büyük.");
                out.write(b, 0, n);
            }
            return out.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    private void download(File to, long expected) throws Exception {
        HttpURLConnection c = open(root + asset);
        long total = 0;
        int previous = -1;
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) != -1) {
                total += n;
                if (total > expected) throw new IOException("APK boyutu uyuşmuyor.");
                out.write(b, 0, n);
                int percent = (int)(total * 100 / expected);
                if (percent != previous) {
                    previous = percent;
                    activity.runOnUiThread(() -> {
                        if (dialog != null && dialog.isShowing()) {
                            dialog.setMessage("Güncelleme indiriliyor: %" + percent);
                            bar.setIndeterminate(false); bar.setProgress(percent);
                        }
                    });
                }
            }
            if (total != expected) throw new IOException("Eksik APK indirildi.");
        } finally { c.disconnect(); }
    }

    private static String hash(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) != -1) md.update(b, 0, n);
        }
        StringBuilder out = new StringBuilder();
        for (byte b : md.digest()) out.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }
    private int flags() { return Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES; }
    private PackageInfo installedInfo() throws PackageManager.NameNotFoundException {
        return activity.getPackageManager().getPackageInfo(activity.getPackageName(), flags());
    }
    private static long version(PackageInfo info) { return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode; }
    private static Set<Signature> signers(PackageInfo info) {
        Signature[] signatures = Build.VERSION.SDK_INT >= 28
                ? (info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners()) : info.signatures;
        return signatures == null ? new HashSet<>() : new HashSet<>(Arrays.asList(signatures));
    }
    private void verifyApk(long expected) throws Exception {
        PackageInfo target = activity.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), flags());
        PackageInfo installed = installedInfo();
        if (target == null || !installed.packageName.equals(target.packageName) || version(target) <= version(installed)
                || (expected > 0 && version(target) != expected)
                || signers(installed).isEmpty() || !signers(installed).equals(signers(target)))
            throw new IOException("APK paket, sürüm veya imza doğrulaması başarısız.");
    }
    private void installOrAsk() {
        if (!internetBuild || isPlayManaged()) return;
        try {
            verifyApk(0);
            if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                awaitingPermission = true;
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())));
                return;
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName()+".fkupdater", apk);
            activity.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception e) {
            awaitingPermission = false;
            message("Kurulum açılamadı. Güncellemeyi tekrar deneyin.");
        }
    }
    public void resume() {
        if (!awaitingPermission) return;
        awaitingPermission = false;
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            message("Kurulum izni verilmedi. İstersen güncellemeyi tekrar denetleyebilirsin.");
        } else installOrAsk();
    }
    private void closeProgress() {
        busy = false;
        if (dialog != null) { dialog.dismiss(); dialog = null; }
    }
    private void finish(String text) {
        activity.runOnUiThread(() -> { closeProgress(); message(text); });
    }
    private void message(String text) {
        if (!activity.isFinishing() && !activity.isDestroyed())
            new AlertDialog.Builder(activity).setMessage(text).setPositiveButton("Tamam", null).show();
    }
}
