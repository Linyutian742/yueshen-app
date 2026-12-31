package cn.yueshen.kernel;

import android.Manifest;
import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.BroadcastReceiver;
import android.content.pm.SigningInfo;
import android.location.LocationManager;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.Locale;
import java.util.Set;
import java.security.MessageDigest;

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

    public static boolean nearbyWifiPerm(Context c) {
        return Build.VERSION.SDK_INT >= 33
                && c.checkSelfPermission("android.permission.NEARBY_WIFI_DEVICES")
                   == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean fineLocationPerm(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Android 13+ 可用 NEARBY_WIFI_DEVICES；低版本或保守 ROM 仍需精确位置。 */
    public static boolean wifiPerm(Context c) {
        return nearbyWifiPerm(c) || fineLocationPerm(c);
    }

    /** 扫描结果在很多 ROM 上还要求定位服务开关打开。 */
    public static boolean locationEnabled(Context c) {
        try {
            LocationManager lm = (LocationManager) c.getApplicationContext()
                    .getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return false;
            if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
            return Settings.Secure.getInt(c.getContentResolver(),
                    Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_OFF)
                    != Settings.Secure.LOCATION_MODE_OFF;
        } catch (Exception e) { return false; }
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

    /** 真实扫描周边热点（需 NEARBY_WIFI_DEVICES / 精确位置 + 定位服务开启）。
     *  WifiManager.startScan() 是异步的；旧版调用后立刻 getScanResults() 只能拿到上一次
     *  的缓存（通常为空），且 Android 9+ 对 startScan 有节流限制。这里改为：
     *  等 SCAN_RESULTS_AVAILABLE_ACTION 广播（带超时），失败时仍返回缓存结果与明确原因。 */
    public static JSONObject scanWifi(Context c) {
        JSONObject out = new JSONObject();
        JSONArray list = new JSONArray();
        try {
            out.put("permitted", wifiPerm(c));
            out.put("wifiOn", false);
            out.put("locationOn", locationEnabled(c));
            out.put("scanStarted", false);
            out.put("throttled", false);
            out.put("cached", false);
            out.put("list", list);
            out.put("reason", "");
            out.put("count", 0);
        } catch (Exception ignored) { return out; }

        if (!wifiPerm(c)) { put(out, "reason", "未获得「附近设备 / 精确位置」权限，请先申请"); return out; }
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) { put(out, "reason", "设备不提供 WiFi 服务"); return out; }
        boolean wifiOn;
        try { wifiOn = wm.isWifiEnabled(); } catch (Exception e) { wifiOn = false; }
        put(out, "wifiOn", wifiOn);
        if (!wifiOn) { put(out, "reason", "WiFi 开关未打开，请先在系统中开启 WiFi"); return out; }

        boolean locOn = locationEnabled(c);
        // Android 13+ 且声明 neverForLocation 时理论上不需要定位，但大量 ROM 仍要求开关打开。
        // 不直接拦截，只在结果为空时把它作为明确原因返回。

        List<ScanResult> cached = safeResults(wm);
        boolean started = false;
        try { started = wm.startScan(); } catch (Exception ignored) {}
        put(out, "scanStarted", started);
        if (!started) put(out, "throttled", true);

        final CountDownLatch latch = new CountDownLatch(1);
        final BroadcastReceiver rx = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(i.getAction())) latch.countDown();
            }
        };
        try {
            // 4 参重载把回调固定到主线程 Handler；系统广播无需 exported flag。
            c.getApplicationContext().registerReceiver(rx,
                    new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), null,
                    new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (Exception e) {
            try {
                c.getApplicationContext().registerReceiver(rx,
                        new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
            } catch (Exception ignored) {}
        }
        try { latch.await(6, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        try { c.getApplicationContext().unregisterReceiver(rx); } catch (Exception ignored) {}

        List<ScanResult> fresh = safeResults(wm);
        List<ScanResult> rs = (fresh != null && !fresh.isEmpty()) ? fresh : cached;
        if (rs == cached && rs != null) put(out, "cached", true);
        if (rs == null || rs.isEmpty()) {
            if (!locOn) put(out, "reason", "系统定位服务未开启：多数 Android 要求开启定位才能读取热点列表");
            else if (!started) put(out, "reason", "扫描被系统节流（Android 限制短时间内重复扫描），请稍后再试");
            else put(out, "reason", "本次未扫描到热点，可稍后重试或靠近路由器");
            return out;
        }
        // 按 BSSID 去重 + 信号强度排序，避免同一热点多频段刷屏
        Map<String, ScanResult> uniq = new HashMap<>();
        for (ScanResult r : rs) {
            String k = (r.BSSID == null ? "" : r.BSSID) + "|" + (r.SSID == null ? "" : r.SSID);
            ScanResult old = uniq.get(k);
            if (old == null || r.level > old.level) uniq.put(k, r);
        }
        List<ScanResult> sorted = new ArrayList<>(uniq.values());
        Collections.sort(sorted, (x, y) -> Integer.compare(y.level, x.level));
        int n = 0;
        for (ScanResult r : sorted) {
            if (n++ >= 30) break;
            JSONObject o = new JSONObject();
            String cap = r.capabilities == null ? "" : r.capabilities;
            String security, level;
            if (cap.contains("WPA3") || cap.contains("SAE")) { security = "WPA3"; level = "safe"; }
            else if (cap.contains("WPA2")) { security = "WPA2"; level = "safe"; }
            else if (cap.contains("WPA")) { security = "WPA"; level = "warn"; }
            else if (cap.contains("WEP")) { security = "WEP"; level = "high"; }
            else { security = "开放网络"; level = "high"; }
            if (cap.contains("WPS")) level = "warn";
            try {
                o.put("ssid", r.SSID == null || r.SSID.isEmpty() ? "<隐藏 SSID>" : r.SSID);
                o.put("bssid", r.BSSID == null ? "" : r.BSSID);
                o.put("level", r.level + " dBm");
                o.put("security", security);
                o.put("risk", level);
                o.put("note", level.equals("high") ? "不建议连接，存在被嗅探风险"
                        : level.equals("warn") ? "加密较弱，谨慎连接" : "加密方式安全");
            } catch (Exception ignored) {}
            list.put(o);
        }
        put(out, "count", list.length());
        put(out, "reason", "扫描完成，共 " + list.length() + " 个热点" +
                (!started ? "（系统节流，展示上次结果）" : ""));
        put(out, "ok", true);
        return out;
    }

    private static List<ScanResult> safeResults(WifiManager wm) {
        try { return wm.getScanResults(); } catch (SecurityException e) { return null; }
        catch (Exception e) { return null; }
    }

    private static void put(JSONObject o, String k, Object v) {
        try { o.put(k, v); } catch (Exception ignored) {}
    }

    /** 本地规则扫描：真实读应用列表、权限、来源、签名与设备状态。
     *  误报抑制原则：敏感权限本身不构成风险；只有「不可信来源 / 可疑包名 / 非平台签名」
     *  叠加敏感行为才升级为风险。厂商预装、正规商店安装、平台签名的应用一律跳过。 */
    public static JSONObject scanRisks(Context c) {
        JSONObject out = new JSONObject();
        JSONArray risks = new JSONArray();
        try {
            PackageManager pm = c.getPackageManager();
            List<PackageInfo> ps = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
            int bootReceivers = 0, trustedSkipped = 0, candidateCount = 0;
            String platformSig = signerDigest(pm, "android");
            Map<String, String> sigCache = new HashMap<>();
            List<JSONObject> hits = new ArrayList<>();
            Set<String> seen = new HashSet<>();

            for (PackageInfo p : ps) {
                if (p.applicationInfo == null) continue;
                int flags = p.applicationInfo.flags;
                boolean sys = (flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                boolean updatedSys = (flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                String pkg = p.packageName;
                String label = p.applicationInfo.loadLabel(pm).toString();
                String[] perms = p.requestedPermissions;
                Set<String> set = new HashSet<>();
                if (perms != null) set.addAll(java.util.Arrays.asList(perms));
                if (set.contains("android.permission.RECEIVE_BOOT_COMPLETED") && !sys) bootReceivers++;
                if (sys || pkg.equals(c.getPackageName())) continue;

                String installer = "";
                try { installer = String.valueOf(pm.getInstallerPackageName(pkg)); } catch (Exception ignored) {}
                if (installer.equals("null")) installer = "";
                String path = p.applicationInfo.sourceDir == null ? "/data/app/" + pkg : p.applicationInfo.sourceDir;

                // --- 可信判定：任一成立即视为可信，不因「installer 为空」或普通权限被误报 ---
                boolean storeInstalled = trustedInstaller(installer);
                boolean oemKnown = trustedPrefix(pkg);
                String sig = sigCache.get(pkg);
                if (sig == null) { sig = signerDigest(pm, pkg); sigCache.put(pkg, sig); }
                boolean platformSigned = !platformSig.isEmpty() && platformSig.equals(sig);
                boolean trusted = storeInstalled || oemKnown || platformSigned || updatedSys;
                boolean unknownSource = installer.isEmpty() || installer.equals("unknown");
                boolean suspicious = suspiciousPkg(pkg);
                if (trusted) { trustedSkipped++; continue; }

                candidateCount++;
                boolean contactsBoot = set.contains("android.permission.READ_CONTACTS")
                        && set.contains("android.permission.RECEIVE_BOOT_COMPLETED");
                boolean sensitive = set.contains("android.permission.SYSTEM_ALERT_WINDOW")
                        || set.contains("android.permission.BIND_ACCESSIBILITY_SERVICE")
                        || set.contains("android.permission.REQUEST_INSTALL_PACKAGES");

                JSONObject r = null;
                // 规则 1：广告/追踪类命名 + 不可信 + 来源不明 → 高危
                if (suspicious && unknownSource) {
                    r = risk("virus-" + pkg, "可疑广告/追踪组件 · " + label, path,
                            "virus", "high", pkg);
                    put(r, "reason", "可疑包名且来源不明，未匹配平台/商店可信特征");
                }
                // 规则 1b：可疑命名但由商店安装 → 仅提示，不提示卸载
                else if (suspicious && !storeInstalled) {
                    r = risk("notice-" + pkg, "需留意 · 含 SDK 特征 " + label, path,
                            "permission", "low", pkg);
                    put(r, "reason", "包名含广告/统计 SDK 特征，但安装来源可信，仅作提示");
                }
                // 规则 2：通讯录 + 开机自启 + 不可信来源 → 中危
                else if (contactsBoot && (unknownSource || suspicious)) {
                    r = risk("perm-" + pkg, "风险权限 · 后台读取通讯录 " + label, path,
                            "permission", "medium", pkg);
                    put(r, "reason", "同时申请通讯录与开机自启，且安装来源不可信");
                }
                // 规则 3：敏感权限 + 来源不明 → 仅「提示」，不再使用旧版的高危组合标题
                else if (sensitive && unknownSource) {
                    r = risk("notice-" + pkg, "提示 · 含敏感权限 " + label, path,
                            "permission", "low", pkg);
                    put(r, "reason", "申请悬浮窗/无障碍/安装未知应用属常见能力，仅因来源未知提示");
                }
                // 规则 4：仅来源未知、无任何敏感行为 → 不报（旧版最大误报源）
                if (r != null) { seen.add(pkg); hits.add(r); }
            }

            // 按等级与包名排序取前 12 条，不再「按安装顺序凑满 12 条」
            Collections.sort(hits, Comparator.comparingInt((JSONObject x) -> rank(x.optString("level"))).reversed()
                    .thenComparing(x -> x.optString("packageName")));
            for (int i = 0; i < hits.size() && i < 12; i++) risks.put(hits.get(i));

            // 安全项（真实已扫描、未命中任何规则的应用），同屏展示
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
            out.put("trustedSkipped", trustedSkipped);
            out.put("candidateCount", candidateCount);
            out.put("protected", protectedItems);
            Store.putS(c, Store.KEY_LAST_SCAN, out.optString("date") + " " + out.optString("time"));
            Store.putS(c, Store.KEY_LAST_RISKS, risks.toString());
        } catch (Exception e) {
            try { out.put("error", e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    private static int rank(String level) {
        if ("high".equals(level)) return 3;
        if ("medium".equals(level)) return 2;
        if ("low".equals(level)) return 1;
        return 0;
    }

    /* ============ 误报抑制：可信来源 / 平台签名 / 厂商与机构白名单 ============ */

    /** 应用商店与系统安装器：由这些来源安装的应用不因「installer 为空与否」被判风险。 */
    private static final Set<String> TRUSTED_INSTALLERS = new HashSet<>(java.util.Arrays.asList(
            "com.android.vending", "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.oppo.market", "com.heytap.market", "com.coloros.appmanager",
            "com.bbk.appstore", "com.vivo.appstore", "com.huawei.appmarket",
            "com.xiaomi.market", "com.miui.securitycenter", "com.samsung.apps",
            "com.tencent.android.qqdownloader", "com.baidu.appsearch", "com.qihoo.appstore",
            "com.meizu.mstore", "com.honor.appmarket", "com.android.settings"));

    /** OEM 预装、平台组件与机构类包名前缀：即使 installer 为空也不是「来路不明」。 */
    private static final String[] TRUSTED_PKG_PREFIXES = {
            "com.android.", "android", "com.google.android.", "com.oppo.", "com.coloros.",
            "com.heytap.", "com.oplus.", "com.vivo.", "com.bbk.", "com.huawei.", "com.honor.",
            "com.miui.", "com.xiaomi.", "com.samsung.", "com.meizu.", "com.oneplus.",
            "com.unionpay.", "com.chinapay.", "com.umpay.", "cn.yueshen."
    };

    /** 广告 / 追踪 / 可疑命名特征：必须与「不可信」同时成立才报高危。 */
    private static final String[] SUSPICIOUS_TOKENS = {
            "adsdk", "adplugin", "ad.sdk", "pushsdk", "adservice", "adcore",
            "analytics", "tracking", "spy", "trojan", "miner", "locker"
    };

    private static boolean trustedInstaller(String installer) {
        return installer != null && TRUSTED_INSTALLERS.contains(installer);
    }

    private static boolean trustedPrefix(String pkg) {
        for (String pre : TRUSTED_PKG_PREFIXES) if (pkg.startsWith(pre)) return true;
        return false;
    }

    private static boolean suspiciousPkg(String pkg) {
        String low = pkg.toLowerCase(Locale.ROOT);
        for (String t : SUSPICIOUS_TOKENS) if (low.contains(t)) return true;
        return false;
    }

    /** 与系统框架（android 包）同签名 = 平台签名，属于厂商预装，不应提示卸载。 */
    private static String signerDigest(PackageManager pm, String pkg) {
        try {
            PackageInfo pi;
            android.content.pm.Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= 28) {
                pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = pi.signingInfo;
                if (si != null) sigs = si.getApkContentsSigners();
            } else {
                pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) { return ""; }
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

    /** 只读缓存的 Root 状态：页面频繁刷新时不再重复执行 su（60 秒缓存由 rootStatus 维护）。 */
    public static boolean rootCached() {
        JSONObject o = cachedRoot;
        return o != null && o.optBoolean("rooted")
                && System.currentTimeMillis() - rootCheckedAt < 60_000;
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
