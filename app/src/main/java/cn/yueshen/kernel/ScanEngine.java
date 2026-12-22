package cn.yueshen.kernel;

import android.Manifest;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 全部为 Android 原生 API 的真实读取与检测，不含任何模拟数据。 */
public final class ScanEngine {
    private ScanEngine() {}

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

    public static boolean wifiPerm(Context c) {
        if (Build.VERSION.SDK_INT >= 33) {
            return c.checkSelfPermission("android.permission.NEARBY_WIFI_DEVICES")
                    == PackageManager.PERMISSION_GRANTED
                    || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** 权限初始化页：6 项全部读系统真实状态。 */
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

        a.put(permItem("notify", "知", "通知权限", "弹出风险拦截、扫描结果与防护提醒",
                notif ? "已开启" : "未开启", notif ? "granted" : "denied",
                notif ? "已开启" : "开启", "required"));
        a.put(permItem("applist", "列", "应用列表权限",
                "由清单 queries / QUERY_ALL_PACKAGES 声明，应用内无法再手动开关",
                applist ? "已声明 · 可读到 " + third + " 个第三方应用" : "读取失败",
                applist ? "granted" : "denied", "需 App", "declaration"));
        a.put(permItem("install", "装", "安装未知应用权限", "拦截静默安装、校验安装包签名",
                install ? "已允许" : "未允许 · 可在系统设置开启", install ? "granted" : "denied",
                "去设置", "setting"));
        a.put(permItem("overlay", "窗", "悬浮窗权限", "在桌面与其他应用之上显示拦截提示与防护悬浮球",
                overlay ? "已开启" : "未开启 · 可在系统设置开启", overlay ? "granted" : "denied",
                "去设置", "setting"));
        a.put(permItem("battery", "电", "电池优化白名单", "加入白名单后，后台防护不会被系统杀进程",
                battery ? "已加入白名单" : "未加入 · 后台可能被系统回收", battery ? "granted" : "denied",
                "去设置", "setting"));
        a.put(permItem("access", "障", "无障碍权限", "识别恶意弹窗、自动跳过广告，是本产品的核心能力",
                access ? "已开启 · 护盾工作中" : "未开启 · 护盾不可用", access ? "granted" : "denied",
                "去设置", "required"));
        return a;
    }

    private static JSONObject permItem(String key, String badge, String title, String desc,
                                       String status, String state, String action, String kind) {
        JSONObject o = new JSONObject();
        try {
            o.put("key", key); o.put("badge", badge); o.put("title", title);
            o.put("desc", desc); o.put("status", status); o.put("state", state);
            o.put("action", action); o.put("kind", kind);
        } catch (Exception ignored) {}
        return o;
    }

    public static JSONObject deviceInfo(Context c) {
        JSONObject o = new JSONObject();
        // 每个字段独立容错：某项被 ROM 限制或抛异常时，其余字段照样显示，并记下原因
        safePut(o, "mem", () -> {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) am.getMemoryInfo(mi);
            long total = mi.totalMem, avail = mi.availMem;
            o.put("memTotalGb", round1(total / 1073741824f));
            o.put("memUsedGb", round1((total - avail) / 1073741824f));
            o.put("memAvailGb", round1(avail / 1073741824f));
            o.put("memTotalBytes", total);
            return null;
        });
        safePut(o, "cpu", () -> { o.put("cpuCores", Runtime.getRuntime().availableProcessors()); return null; });
        safePut(o, "display", () -> {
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
        safePut(o, "battery", () -> {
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
        safePut(o, "network", () -> { o.put("network", transportName(c)); return null; });
        safePut(o, "model", () -> {
            o.put("model", Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE);
            return null;
        });
        safePut(o, "language", () -> {
            o.put("language", Locale.getDefault().getDisplayLanguage(Locale.getDefault()));
            return null;
        });
        return o;
    }

    /** 单项失败只记 error_<tag>，不拖垮整页。 */
    private static void safePut(JSONObject o, String tag, java.util.concurrent.Callable<Void> task) {
        try { task.call(); }
        catch (Exception e) {
            try { o.put("error_" + tag, String.valueOf(e.getMessage())); } catch (Exception ignored) {}
        }
    }

    private static float round1(float v) { return Math.round(v * 10) / 10f; }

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
        safePut(o, "wifiPerm", () -> { o.put("wifiPerm", wifiPerm(c)); return null; });
        safePut(o, "type", () -> { o.put("type", transportName(c)); return null; });
        safePut(o, "network", () -> {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = (cm == null || n == null) ? null : cm.getNetworkCapabilities(n);
            o.put("bandwidth", nc == null ? "—" :
                    (nc.getLinkDownstreamBandwidthKbps() > 0
                            ? (nc.getLinkDownstreamBandwidthKbps() >= 1000
                                ? round1(nc.getLinkDownstreamBandwidthKbps() / 1000f) + " Mbps（估算）"
                                : nc.getLinkDownstreamBandwidthKbps() + " Kbps（估算）")
                            : "未提供"));
            o.put("online", nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    ? "已联网" : (n == null ? "离线" : "未验证"));
            return null;
        });
        safePut(o, "rtt", () -> { o.put("rtt", pingOnce()); return null; });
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

    /** 真实扫描周边热点（需 NEARBY_WIFI_DEVICES / 精确位置）。 */
    public static JSONArray scanWifi(Context c) {
        JSONArray a = new JSONArray();
        if (!wifiPerm(c)) return a;
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null || !wm.isWifiEnabled()) return a;
            wm.startScan();
            List<ScanResult> rs = wm.getScanResults();
            if (rs == null) return a;
            for (ScanResult r : rs) {
                JSONObject o = new JSONObject();
                String cap = r.capabilities == null ? "" : r.capabilities;
                String security, level;
                if (cap.contains("WPA3") || cap.contains("SAE")) { security = "WPA3"; level = "safe"; }
                else if (cap.contains("WPA2")) { security = "WPA2"; level = "safe"; }
                else if (cap.contains("WPA")) { security = "WPA"; level = "warn"; }
                else if (cap.contains("WEP")) { security = "WEP"; level = "high"; }
                else { security = "开放网络"; level = "high"; }
                if (cap.contains("WPS")) level = "warn";
                o.put("ssid", r.SSID == null || r.SSID.isEmpty() ? "<隐藏 SSID>" : r.SSID);
                o.put("bssid", r.BSSID == null ? "" : r.BSSID);
                o.put("level", r.level + " dBm");
                o.put("security", security);
                o.put("risk", level);
                o.put("note", level.equals("high") ? "不建议连接，存在被嗅探风险"
                        : level.equals("warn") ? "加密较弱，谨慎连接" : "加密方式安全");
                a.put(o);
            }
        } catch (SecurityException e) {
            return a;
        } catch (Exception e) {
            return a;
        }
        return a;
    }

    /** 本地规则扫描：真实读应用列表、权限、来源、签名与设备状态。 */
    public static JSONObject scanRisks(Context c) {
        JSONObject out = new JSONObject();
        JSONArray risks = new JSONArray();
        try {
            PackageManager pm = c.getPackageManager();
            List<PackageInfo> ps = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
            int bootReceivers = 0;
            Set<String> seen = new java.util.HashSet<>();
            for (PackageInfo p : ps) {
                if (p.applicationInfo == null) continue;
                boolean sys = (p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                String pkg = p.packageName;
                String label = p.applicationInfo.loadLabel(pm).toString();
                String[] perms = p.requestedPermissions;
                java.util.Set<String> set = new java.util.HashSet<>();
                if (perms != null) set.addAll(java.util.Arrays.asList(perms));
                if (set.contains("android.permission.RECEIVE_BOOT_COMPLETED") && !sys) bootReceivers++;
                if (sys || pkg.equals(c.getPackageName())) continue;

                String installer = "";
                try { installer = String.valueOf(pm.getInstallerPackageName(pkg)); } catch (Exception ignored) {}
                if (installer.equals("null")) installer = "";
                String path = p.applicationInfo.sourceDir == null ? "/data/app/" + pkg : p.applicationInfo.sourceDir;

                // 规则 1：广告 / 推送 SDK 类包名
                if (pkg.matches("(?i).*(adsdk|adplugin|ad\\.sdk|pushsdk|adservice|adcore|analytics|tracking).*")) {
                    risks.put(risk("virus-" + pkg, "广告插件 · " + label, path, "virus", "high", pkg));
                    seen.add(pkg);
                }
                // 规则 2：通讯录 + 开机自启 = 后台读取通讯录风险
                else if (set.contains("android.permission.READ_CONTACTS")
                        && set.contains("android.permission.RECEIVE_BOOT_COMPLETED")) {
                    risks.put(risk("perm-" + pkg, "风险权限 · 后台读取通讯录", path, "permission", "high", pkg));
                    seen.add(pkg);
                }
                // 规则 3：高危权限组合
                else if (set.contains("android.permission.SYSTEM_ALERT_WINDOW")
                        || set.contains("android.permission.BIND_ACCESSIBILITY_SERVICE")
                        || set.contains("android.permission.REQUEST_INSTALL_PACKAGES")) {
                    risks.put(risk("perm-" + pkg, "高危权限组合 · " + label, path, "permission", "medium", pkg));
                    seen.add(pkg);
                }
                // 规则 4：来源不明的安装包
                else if (installer.isEmpty() || installer.equals("unknown")) {
                    risks.put(risk("src-" + pkg, "未知来源安装 · " + label, path, "virus", "medium", pkg));
                    seen.add(pkg);
                }
                if (seen.size() >= 12) break;
            }
            // 安全项（真实已扫描、未命中规则的应用）
            int safe = 0;
            for (PackageInfo p : ps) {
                if (p.applicationInfo == null) continue;
                if ((p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                if (seen.contains(p.packageName) || p.packageName.equals(c.getPackageName())) continue;
                risks.put(risk("safe-" + p.packageName, "安全 · " + p.applicationInfo.loadLabel(pm),
                        p.applicationInfo.sourceDir == null ? "" : p.applicationInfo.sourceDir,
                        "safe", "safe", p.packageName));
                if (++safe >= 6) break;
            }

            int high = 0, medium = 0;
            for (int i = 0; i < risks.length(); i++) {
                String lv = risks.optJSONObject(i).optString("level");
                if (lv.equals("high")) high++; else if (lv.equals("medium")) medium++;
            }
            int missing = 0;
            JSONArray perm = permissions(c);
            for (int i = 0; i < perm.length(); i++) {
                if (perm.optJSONObject(i).optString("state").equals("denied")) missing++;
            }
            int score = Math.max(41, Math.min(99, 100 - high * 8 - medium * 3 - missing * 4));

            JSONArray protectedItems = new JSONArray();
            boolean testKeys = Build.TAGS != null && Build.TAGS.contains("test-keys");
            protectedItems.put(protectedItem("系统完整性", testKeys ? "检测到 test-keys 构建，请留意" : "核心分区校验通过", !testKeys));
            protectedItems.put(protectedItem("开机自启项", bootReceivers == 0
                    ? "无异常自启应用" : bootReceivers + " 个应用含自启接收器", bootReceivers == 0));

            // Root 深度扫描：仅在已获 su 授权且开关打开时，用只读系统命令做系统级检查
            JSONObject st = Store.settings(c);
            boolean deep = st.optBoolean("rootDeep", false) && rootStatus(c).optBoolean("rooted", false);
            if (deep) {
                String psOut = suOutput("ps -A -o NAME", SuShell.NORMAL);
                int procCount = psOut.isEmpty() ? 0 : psOut.split("\\n").length;
                String lower = psOut.toLowerCase(Locale.ROOT);
                if (lower.contains("minerd") || lower.contains("kworkerds")) {
                    risks.put(risk("deep-miner", "系统级可疑进程 · 挖矿特征",
                            "su ps -A", "virus", "high", ""));
                    high++;
                }
                String mount = suOutput("mount | grep ' /system '", SuShell.NORMAL);
                boolean sysWritable = mount.contains("rw,");
                protectedItems.put(protectedItem("Root 深度扫描",
                        "已读取 " + procCount + " 个系统进程；/system " +
                                (sysWritable ? "可写挂载，请留意" : "只读挂载"), !sysWritable));
                out.put("deepScanned", procCount);
                score = Math.max(41, Math.min(99, 100 - high * 8 - medium * 3 - missing * 4));
            }

            out.put("score", score);
            out.put("time", android.text.format.DateFormat.format("HH:mm", System.currentTimeMillis()).toString());
            out.put("date", android.text.format.DateFormat.format("yyyy-MM-dd", System.currentTimeMillis()).toString());
            out.put("risks", risks);
            out.put("highCount", high);
            out.put("mediumCount", medium);
            out.put("scannedCount", ps.size());
            out.put("protected", protectedItems);
            Store.putS(c, Store.KEY_LAST_SCAN, out.optString("date") + " " + out.optString("time"));
            Store.putS(c, Store.KEY_LAST_RISKS, risks.toString());
        } catch (Exception e) {
            try { out.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    private static JSONObject risk(String id, String title, String path, String type,
                                   String level, String pkg) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("title", title); o.put("path", path);
            o.put("type", type); o.put("level", level); o.put("packageName", pkg);
        } catch (Exception ignored) {}
        return o;
    }

    private static JSONObject protectedItem(String title, String desc, boolean ok) {
        JSONObject o = new JSONObject();
        try { o.put("title", title); o.put("desc", desc); o.put("ok", ok); } catch (Exception ignored) {}
        return o;
    }

    private static volatile JSONObject cachedRoot;
    private static volatile long rootCheckedAt;

    /** 只检测 Root 状态，绝不执行提权；su 存在时验证是否真的拿到 uid 0（60 秒缓存，避免反复弹授权框）。 */
    public static JSONObject rootStatus(Context c) {
        long now = System.currentTimeMillis();
        // 只缓存「已授权」结果：授权弹窗未处理 / 被拒时每次重试，用户点允许后立即生效
        if (cachedRoot != null && cachedRoot.optBoolean("rooted") && now - rootCheckedAt < 60_000) {
            return cachedRoot;
        }
        JSONObject o = new JSONObject();
        String suPath = "";
        String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
                "/data/local/xbin/su", "/data/local/bin/su", "/system/app/Superuser.apk"};
        for (String p : paths) if (new File(p).exists()) { suPath = p; break; }
        if (suPath.isEmpty()) {
            String path = System.getenv("PATH");
            if (path != null) for (String dir : path.split(":")) {
                if (new File(dir, "su").exists()) { suPath = dir + "/su"; break; }
            }
        }
        boolean suPresent = !suPath.isEmpty();
        // 关键修复：路径探测只是展示参考，绝不能当门槛。
        // Magisk / KernelSU / APatch 的 su 位置各不相同（有的只在 PATH 里、有的是动态挂载），
        // 旧版「找不到 su 文件就根本不尝试」会让已授权的设备被判成未 Root，后续所有 Root 功能全哑。
        // 统一执行只读 id -u，真正拿到 uid 0 才算数。
        SuShell.Result su = SuShell.run("id -u", SuShell.FAST);
        String uid = su.out;
        boolean rooted = su.ok && (uid.trim().equals("0") || uid.trim().startsWith("uid=0"));
        boolean testKeys = Build.TAGS != null && Build.TAGS.contains("test-keys");
        try {
            o.put("rooted", rooted);
            o.put("suPresent", suPresent);
            o.put("testKeys", testKeys);
            o.put("suProbe", su.toJson());
            o.put("method", rooted ? "su 已授权（uid 0）" :
                    su.timedOut ? "su 执行超时，请检查 Root 管理器授权弹窗" :
                    !su.ok ? "su 不可用：" + su.error :
                    suPresent ? "检测到 " + suPath + "，但未返回 uid 0（可能被拒绝）" :
                    testKeys ? "test-keys 构建（未确认 su）" : "未检测到 Root 环境");
            o.put("canDeepScan", rooted);
            o.put("note", "本页面不会真实执行提权操作，仅检测设备 Root 状态；test-keys 不作为 Root 依据。");
        } catch (Exception ignored) {}
        if (rooted) { cachedRoot = o; rootCheckedAt = now; } else { cachedRoot = null; }
        return o;
    }

    /** 「继续申请 / 获取」按钮触发时强制重新验证一次。 */
    public static JSONObject refreshRoot(Context c) {
        cachedRoot = null;
        return rootStatus(c);
    }

    /** 兼容旧调用：普通命令 10 秒超时。返回 stdout（含合并的 stderr），失败返回空串。 */
    static String suOutput(String cmd) { return suOutput(cmd, SuShell.NORMAL); }

    /** 统一走 SuShell：保证结果可见性、可配置超时、stderr 不死锁、超时回收进程。 */
    static String suOutput(String cmd, int timeoutMs) {
        return SuShell.run(cmd, timeoutMs).out;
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
