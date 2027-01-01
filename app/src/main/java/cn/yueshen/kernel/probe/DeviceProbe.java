package cn.yueshen.kernel.probe;
import cn.yueshen.kernel.GuardAccessibilityService;

import android.Manifest;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 设备信息、权限初始化页、当前网络状态与缓存清理的真实读取。 */
public final class DeviceProbe {
    private DeviceProbe() {}

    public static boolean notifications(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.areNotificationsEnabled();
    }

    public static boolean accessibilityEnabled(Context c) {
        String expected = c.getPackageName() + "/" + GuardAccessibilityService.class.getName();
        String enabled = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

        return enabled != null && (enabled.contains(expected) || enabled.contains(c.getPackageName()));
    }

    public static JSONArray permissions(Context c) {
        JSONArray a = new JSONArray();
        PackageManager pm = c.getPackageManager();
        boolean notif = notifications(c);
        boolean applist = true;
        int third = 0;
        try {
            List<PackageInfo> ps = pm.getInstalledPackages(0);
            for (PackageInfo p : ps) {
                if ((p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) third++;
            }
            applist = third > 0;
        } catch (Exception e) { applist = false; }
        boolean install;
        try { install = pm.canRequestPackageInstalls(); } catch (Exception e) { install = false; }
        boolean overlay = Settings.canDrawOverlays(c);
        PowerManager power = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        boolean battery = power != null && power.isIgnoringBatteryOptimizations(c.getPackageName());
        boolean access = accessibilityEnabled(c);

        a.put(ProbeUtil.permItem("notify", "知", "通知权限", "弹出风险拦截、扫描结果与防护提醒",
                notif ? "已开启" : "未开启", notif ? "granted" : "denied",
                notif ? "已开启" : "开启", "required"));
        a.put(ProbeUtil.permItem("applist", "列", "应用列表权限",
                "由清单 queries / QUERY_ALL_PACKAGES 声明，应用内无法再手动开关",
                applist ? "已声明 · 可读到 " + third + " 个第三方应用" : "读取失败",
                applist ? "granted" : "denied", "需 App", "declaration"));
        a.put(ProbeUtil.permItem("install", "装", "安装未知应用权限", "拦截静默安装、校验安装包签名",
                install ? "已允许" : "未允许 · 可在系统设置开启", install ? "granted" : "denied",
                "去设置", "setting"));
        a.put(ProbeUtil.permItem("overlay", "窗", "悬浮窗权限", "在桌面与其他应用之上显示拦截提示与防护悬浮球",
                overlay ? "已开启" : "未开启 · 可在系统设置开启", overlay ? "granted" : "denied",
                "去设置", "setting"));
        a.put(ProbeUtil.permItem("battery", "电", "电池优化白名单", "加入白名单后，后台防护不会被系统杀进程",
                battery ? "已加入白名单" : "未加入 · 后台可能被系统回收", battery ? "granted" : "denied",
                "去设置", "setting"));
        a.put(ProbeUtil.permItem("access", "障", "无障碍权限", "识别恶意弹窗、自动跳过广告，是本产品的核心能力",
                access ? "已开启 · 护盾工作中" : "未开启 · 护盾不可用", access ? "granted" : "denied",
                "去设置", "required"));
        return a;
    }

    public static JSONObject deviceInfo(Context c) {
        JSONObject o = new JSONObject();
        // 每个字段独立容错：某项被 ROM 限制或抛异常时，其余字段照样显示，并记下原因
        ProbeUtil.safePut(o, "mem", () -> {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) am.getMemoryInfo(mi);
            long total = mi.totalMem, avail = mi.availMem;
            o.put("memTotalGb", ProbeUtil.round1(total / 1073741824f));
            o.put("memUsedGb", ProbeUtil.round1((total - avail) / 1073741824f));
            o.put("memAvailGb", ProbeUtil.round1(avail / 1073741824f));
            o.put("memTotalBytes", total);
            return null;
        });
        ProbeUtil.safePut(o, "cpu", () -> { o.put("cpuCores", Runtime.getRuntime().availableProcessors()); return null; });
        ProbeUtil.safePut(o, "display", () -> {
            // getResources().getDisplayMetrics() 不依赖 WindowManager/主线程，任意线程安全
            DisplayMetrics dm = null;
            try { dm = c.getResources().getDisplayMetrics(); } catch (Exception ignored) {}
            if (dm == null || dm.widthPixels <= 0) {
                dm = new DisplayMetrics();
                try {
                    WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
                    if (wm != null) wm.getDefaultDisplay().getRealMetrics(dm);
                } catch (Exception ignored) {}
            }
            if (dm.widthPixels > 0) o.put("resolution", dm.widthPixels + " x " + dm.heightPixels + " px");
            return null;
        });
        ProbeUtil.safePut(o, "battery", () -> {
            Intent bi = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = -1, scale = 100;
            if (bi != null) {
                level = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                scale = Math.max(1, bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            }
            int pct = level < 0 ? -1 : Math.round(level * 100f / scale);
            o.put("battery", pct < 0 ? "未知" : pct + "%");
            return null;
        });
        ProbeUtil.safePut(o, "network", () -> { o.put("network", transportName(c)); return null; });
        ProbeUtil.safePut(o, "model", () -> {
            o.put("model", Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE);
            return null;
        });
        ProbeUtil.safePut(o, "language", () -> {
            o.put("language", Locale.getDefault().getDisplayLanguage(Locale.getDefault()));
            return null;
        });
        return o;
    }

    public static String transportName(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "未知";
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) return "无连接";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "WiFi";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "蜂窝数据";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "以太网";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "VPN";
            return "已连接";
        } catch (Exception e) { return "未知"; }
    }

    public static JSONObject networkInfo(Context c) {
        JSONObject o = new JSONObject();
        ProbeUtil.safePut(o, "wifiPerm", () -> { o.put("wifiPerm", WifiProbe.wifiPerm(c)); return null; });
        ProbeUtil.safePut(o, "type", () -> { o.put("type", transportName(c)); return null; });
        ProbeUtil.safePut(o, "network", () -> {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = (cm == null || n == null) ? null : cm.getNetworkCapabilities(n);
            o.put("bandwidth", nc == null ? "—" :
                    (nc.getLinkDownstreamBandwidthKbps() > 0
                            ? (nc.getLinkDownstreamBandwidthKbps() >= 1000
                                ? ProbeUtil.round1(nc.getLinkDownstreamBandwidthKbps() / 1000f) + " Mbps（估算）"
                                : nc.getLinkDownstreamBandwidthKbps() + " Kbps（估算）")
                            : "未提供"));
            o.put("online", nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    ? "已联网" : (n == null ? "离线" : "未验证"));
            return null;
        });
        ProbeUtil.safePut(o, "rtt", () -> { o.put("rtt", pingOnce()); return null; });
        return o;
    }

    /** 真实 ICMP 往返时延；设备不提供 ping 时返回 —。 */
    private static String pingOnce() {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"ping", "-c", "1", "-W", "2", "223.5.5.5"});
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line;
                while ((line = r.readLine()) != null) {
                    int idx = line.indexOf("time=");
                    if (idx >= 0) {
                        int end = line.indexOf(" ms", idx);
                        if (end > idx) return line.substring(idx + 5, end).trim() + " ms";
                    }
                }
            } finally {
                p.destroy();
            }
        } catch (Exception ignored) {}
        return "—";
    }

    /** 只清理本应用自身产生的缓存与本地数据，不删除照片或其他应用数据。 */
    public static long clearCache(Context c) {
        long freed = 0;
        freed += deleteTree(c.getCacheDir());
        freed += deleteTree(new File(c.getFilesDir(), "cache"));
        freed += deleteTree(new File(c.getCacheDir(), "org.chromium.android_webview"));
        try { freed += deleteTree(new File(c.getFilesDir(), "webview")); } catch (Exception ignored) {}
        return freed;
    }

    private static long deleteTree(File f) {
        if (f == null || !f.exists()) return 0;
        long n = 0;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File ch : children) n += deleteTree(ch);
            f.delete();
        } else {
            n = f.length();
            f.delete();
        }
        return n;
    }
}
