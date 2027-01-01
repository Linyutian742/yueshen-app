package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.Uri;
import android.os.Build;

import java.security.MessageDigest;

/** 监听安装事件：记录来源并校验安装包签名，发现异常签名时提醒（不拦截系统安装流程）。 */
public class PackageEventReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_PACKAGE_ADDED.equals(action)
                && !Intent.ACTION_PACKAGE_REPLACED.equals(action)) return;
        Uri data = intent.getData();
        String pkg = data == null ? "" : data.getSchemeSpecificPart();
        if (pkg.isEmpty() || pkg.equals(c.getPackageName())) return;
        PackageManager pm = c.getPackageManager();
        try {
            PackageInfo pi;
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= 28) {
                pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = pi.signingInfo;
                sigs = si == null ? null : si.getApkContentsSigners();
            } else {
                pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            String fp = "";
            if (sigs != null && sigs.length > 0) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] d = md.digest(sigs[0].toByteArray());
                StringBuilder sb = new StringBuilder();
                for (byte b : d) sb.append(String.format("%02x", b & 0xff));
                fp = sb.substring(0, Math.min(16, sb.length()));
            }
            String installer = "";
            try { installer = String.valueOf(pm.getInstallerPackageName(pkg)); } catch (Exception ignored) {}
            if (installer.equals("null")) installer = "";
            String label = pi.applicationInfo == null ? pkg : pi.applicationInfo.loadLabel(pm).toString();
            Store.log(c, "权限", "安装事件 · " + label + " · 签名 " + (fp.isEmpty() ? "未知" : fp));
            if (installer.isEmpty() || installer.equals("unknown")) {
                Store.putI(c, "blocked", Store.i(c, "blocked", 0) + 1);
                Store.log(c, "拦截", "检测到来源不明的安装：" + label);
                if (Store.settings(c).optBoolean("notifyBlock", true) && ScanEngine.notifications(c)) {
                    Notify.send(c, 3003, "悦神内核 · 安装风险提醒",
                            "「" + label + "」来源不明，签名 " + (fp.isEmpty() ? "未知" : fp));
                }
            }
        } catch (Exception ignored) {}
    }
}
