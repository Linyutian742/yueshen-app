package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/** 系统下载管理器完成 APK 下载后，打开系统安装确认页（绝不静默安装）。 */
public class UpdateDownloadReceiver extends BroadcastReceiver {
    public static final String PREF_DOWNLOAD_ID = "update_download_id";

    @Override
    public void onReceive(Context c, Intent intent) {
        if (!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
        long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
        long mine = Store.l(c, PREF_DOWNLOAD_ID, -1);
        if (id < 0 || id != mine) return;
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) return;
        Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id));
        if (cur == null || !cur.moveToFirst()) { if (cur != null) cur.close(); return; }
        int status = cur.getInt(cur.getColumnIndex(DownloadManager.COLUMN_STATUS));
        String reason = cur.getString(cur.getColumnIndex(DownloadManager.COLUMN_REASON));
        cur.close();
        if (status != DownloadManager.STATUS_SUCCESSFUL) {
            Store.log(c, "权限", "更新包下载失败：" + reason);
            Notify.send(c, 3005, "悦神内核 · 更新下载失败", "请检查网络或换一个镜像源重试");
            return;
        }
        // 第三方镜像属于不可信链路，配置了 sha256 就必须校验通过才允许安装
        String expected = Store.s(c, "update_expected_sha", "");
        if (!expected.isEmpty()) {
            String actual = sha256(dm, id);
            if (!expected.equalsIgnoreCase(actual)) {
                Store.log(c, "拦截", "更新包 SHA-256 不匹配，已阻止安装");
                Notify.send(c, 3005, "悦神内核 · 更新包校验失败", "下载内容与清单签名不一致，已阻止安装，请换源重试");
                return;
            }
            Store.log(c, "权限", "更新包 SHA-256 校验通过");
        }
        Store.log(c, "权限", "更新包下载完成，等待用户在系统安装页确认");
        // Android 8+ 需「安装未知应用」权限，否则跳设置
        boolean canInstall;
        try { canInstall = c.getPackageManager().canRequestPackageInstalls(); }
        catch (Exception e) { canInstall = true; }
        if (Build.VERSION.SDK_INT >= 26 && !canInstall) {
            Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + c.getPackageName()));
            s.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { c.startActivity(s); } catch (Exception ignored) {}
            Notify.send(c, 3005, "悦神内核 · 更新包已下载", "请先允许「安装未知应用」，再重新点下载更新");
            return;
        }
        try {
            Uri uri = dm.getUriForDownloadedFile(id);   // content:// 由系统下载管理器提供
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            c.startActivity(i);
            Notify.send(c, 3005, "悦神内核 · 更新包已下载", "请在系统安装页确认安装");
        } catch (Exception e) {
            Store.log(c, "权限", "打开安装页失败：" + e.getMessage());
        }
    }

    private static String sha256(DownloadManager dm, long id) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            android.os.ParcelFileDescriptor pfd = dm.openDownloadedFile(id);
            if (pfd == null) return "";
            java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            in.close();
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
}
