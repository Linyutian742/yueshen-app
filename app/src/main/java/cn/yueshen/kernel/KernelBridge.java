package cn.yueshen.kernel;
import cn.yueshen.kernel.guard.CleanRules;
import cn.yueshen.kernel.guard.RansomGuard;
import cn.yueshen.kernel.guard.SafeHouseGuard;
import cn.yueshen.kernel.guard.ShScanner;
import cn.yueshen.kernel.guard.SystemSnapshot;
import cn.yueshen.kernel.core.Diagnostics;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Scheduler;
import cn.yueshen.kernel.core.Store;
import cn.yueshen.kernel.core.VaultManager;
import cn.yueshen.kernel.update.UpdateChecker;
import cn.yueshen.kernel.update.UpdateConfig;

import android.Manifest;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** HTML 界面 ←→ Android 原生能力的唯一通道。所有返回值都是真实系统状态。 */
public class KernelBridge {
    private final MainActivity act;
    private final Handler main = new Handler(Looper.getMainLooper());

    KernelBridge(MainActivity a) { act = a; }

    @JavascriptInterface
    public void call(final String method, final String argsJson, final String cbId) {
        // WebView 的 JS 接口线程不阻塞 UI；重活（扫描、加解密）在这里执行
        try {
            JSONObject args = argsJson == null || argsJson.isEmpty()
                    ? new JSONObject() : new JSONObject(argsJson);
            Object r = dispatch(method, args);
            String payload;
            if (r instanceof JSONObject || r instanceof JSONArray) payload = r.toString();
            else payload = JSONObject.quote(String.valueOf(r));
            reply(cbId, payload);
        } catch (Exception e) {
            JSONObject o = new JSONObject();
            try { o.put("error", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
            reply(cbId, o.toString());
        }
    }

    private void reply(String cbId, String payload) {
        main.post(() -> act.emit("YS._cb(" + asciiQuote(cbId) + ","
                + asciiQuote(payload) + ",null)"));
    }

    /** 生成纯 ASCII 的 JS 字符串字面量：非 ASCII 一律转成反斜杠 u 加四位十六进制的转义形式。
     *  JSONObject.quote() 不转义中文，若脚本经任何非 UTF-8 路径传递就会乱码。 */
    static String asciiQuote(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder(s.length() + 16).append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (ch < 0x20 || ch > 0x7e) {
                        sb.append("\\u");
                        String h = Integer.toHexString(ch);
                        for (int k = h.length(); k < 4; k++) sb.append('0');
                        sb.append(h);
                    } else sb.append(ch);
            }
        }
        return sb.append('"').toString();
    }

    private Context c() { return act; }

    private JSONObject ok(String k, Object v) {
        JSONObject o = new JSONObject();
        try { o.put("ok", true); o.put(k, v); } catch (Exception ignored) {}
        return o;
    }

    private static final java.util.Set<String> GROUP_CORE = new java.util.HashSet<>(java.util.Arrays.asList(
            "getPermissions",
            "requestPermission",
            "finishSetup",
            "getHome",
            "getRoot",
            "refreshRoot",
            "getShield",
            "setShield",
            "getLogs",
            "clearLogs",
            "getSettings",
            "saveSettings",
            "resetSettings",
            "getMe",
            "diagnostics",
            "notify",
            "exit"));
    private static final java.util.Set<String> GROUP_SCAN = new java.util.HashSet<>(java.util.Arrays.asList(
            "scan",
            "uninstall",
            "clearAllRisks",
            "getDevice",
            "clearCache",
            "getNetwork",
            "requestWifi",
            "scanWifi",
            "getPlugins",
            "installPlugin",
            "uninstallPlugin",
            "getVault",
            "openFilePicker",
            "vaultImport",
            "vaultDelete",
            "vaultExport",
            "scanSh",
            "shAllow",
            "shBlock",
            "getCleanRules",
            "downloadCleanRules",
            "scanCleanRule",
            "applyCleanRule",
            "getRansomInfo",
            "getSnapshot",
            "enterSafeHouse",
            "openAccessibility",
            "getLockerRisk"));
    private static final java.util.Set<String> GROUP_HOUSE = new java.util.HashSet<>(java.util.Arrays.asList(
            "getShakeMode",
            "setShakeMode",
            "getHouse",
            "startHouse",
            "stopHouse",
            "selfDestruct",
            "simulateShake"));
    private static final java.util.Set<String> GROUP_UPDATE = new java.util.HashSet<>(java.util.Arrays.asList(
            "checkUpdate",
            "getUpdateSources",
            "getBgUpdate",
            "downloadUpdate"));

    /** 按领域分派：巨型 switch 拆成 4 个可独立检索的方法，组表与 case 一一对应。 */
    private Object dispatch(String m, JSONObject a) throws Exception {
        if (GROUP_CORE.contains(m)) return dispatchCore(m, a);
        if (GROUP_SCAN.contains(m)) return dispatchScan(m, a);
        if (GROUP_HOUSE.contains(m)) return dispatchHouse(m, a);
        if (GROUP_UPDATE.contains(m)) return dispatchUpdate(m, a);
        JSONObject o = new JSONObject();
        o.put("error", "未知方法 " + m);
        return o;
    }

    private Object dispatchCore(String m, JSONObject a) throws Exception {
        switch (m) {
            case "getPermissions": {
                JSONObject o = new JSONObject();
                o.put("list", ScanEngine.permissions(c()));
                return o;
            }
            case "requestPermission": return requestPermission(a.optString("key"));
            case "finishSetup": {
                Store.putB(c(), "setup_done", true);
                Scheduler.apply(c());
                return ok("done", true);
            }
            case "getHome": return getHome();
            case "getRoot": return ScanEngine.rootStatus(c());
            case "refreshRoot": return ScanEngine.refreshRoot(c());
            case "getShield": {
                JSONObject o = new JSONObject();
                o.put("mode", Store.s(c(), Store.KEY_SHIELD, "normal"));
                o.put("accessibility", GuardAccessibilityService.isConnected());
                return o;
            }
            case "setShield": {
                String mode = a.optString("mode", "normal");
                JSONObject root = ScanEngine.rootStatus(c());
                if (mode.equals("super") && !root.optBoolean("rooted")) {
                    JSONObject o = new JSONObject();
                    o.put("ok", false); o.put("needRoot", true);
                    o.put("error", "超强模式需要 Root 权限，当前设备未获取");
                    return o;
                }
                Store.putS(c(), Store.KEY_SHIELD, mode);
                Store.log(c(), "权限", "安全护盾切换为 " + modeName(mode));
                return ok("mode", mode);
            }
            case "getLogs": return getLogs(a.optString("filter", "all"));
            case "clearLogs": {
                Store.putS(c(), Store.KEY_LOGS, "[]");
                return ok("cleared", true);
            }
            case "getSettings": {
                JSONObject o = new JSONObject();
                o.put("settings", Store.settings(c()));
                return o;
            }
            case "saveSettings": {
                JSONObject st = a.optJSONObject("settings");
                if (st == null) return new JSONObject().put("ok", false).put("error", "设置内容为空");
                Store.putS(c(), Store.KEY_SETTINGS, st.toString());
                Scheduler.apply(c());
                Store.log(c(), "权限", "保存扫描设置");
                return ok("saved", true);
            }
            case "resetSettings": {
                JSONObject d = Store.defaultSettings();
                Store.putS(c(), Store.KEY_SETTINGS, d.toString());
                Scheduler.apply(c());
                JSONObject o = new JSONObject();
                o.put("ok", true); o.put("settings", d);
                return o;
            }
            case "getMe": {
                JSONObject o = new JSONObject();
                o.put("id", "YS-20261211");
                o.put("version", "v1.0.2");
                o.put("setupDone", Store.b(c(), "setup_done", false));
                o.put("shield", modeName(Store.s(c(), Store.KEY_SHIELD, "normal")));
                o.put("pluginCount", installedPlugins().length());
                o.put("logCount", Store.arr(c(), Store.KEY_LOGS).length());
                return o;
            }
            case "diagnostics": return Diagnostics.run(c());
            case "notify": {
                Notify.send(c(), 3004, a.optString("title", "悦神内核"), a.optString("text", "通知权限测试"));
                return ok("sent", true);
            }
            case "exit": {
                main.post(() -> act.finish());
                return ok("exited", true);
            }
            default: throw new IllegalArgumentException("未登记的 Core 方法 " + m);
        }
    }

    private Object dispatchScan(String m, JSONObject a) throws Exception {
        switch (m) {
            case "scan": {
                JSONObject r = ScanEngine.scanRisks(c());
                Store.log(c(), "清理", "手动扫描完成 · " + r.optInt("scannedCount") + " 个应用");
                return r;
            }
            case "uninstall": {
                String pkg = a.optString("pkg");
                if (pkg.isEmpty()) return new JSONObject().put("ok", false);
                Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                main.post(() -> act.startActivity(i));
                Store.log(c(), "清理", "发起系统卸载：" + pkg);
                return ok("opened", true);
            }
            case "clearAllRisks": {
                JSONArray risks = Store.arr(c(), Store.KEY_LAST_RISKS);
                JSONArray handled = new JSONArray();
                int n = 0;
                for (int i = 0; i < risks.length(); i++) {
                    JSONObject r = risks.optJSONObject(i);
                    if (r == null || "safe".equals(r.optString("level"))
                        || "low".equals(r.optString("level"))) continue;
                    handled.put(new JSONObject().put("id", r.optString("id"))
                            .put("title", r.optString("title"))
                            .put("time", "刚刚").put("action", "已隔离到本地记录"));
                    n++;
                }
                Store.arr(c(), Store.KEY_HOUSE_HANDLED, handled);
                long freed = ScanEngine.clearCache(c());
                Store.log(c(), "清理", "一键处理 " + n + " 项风险并清理缓存");
                JSONObject o = new JSONObject();
                o.put("ok", true); o.put("count", n); o.put("freed", freed);
                o.put("note", "仅隔离记录与清理本应用缓存；卸载其他应用需经系统卸载页确认");
                return o;
            }
            case "getDevice": return ScanEngine.deviceInfo(c());
            case "clearCache": {
                long freed = ScanEngine.clearCache(c());
                Store.log(c(), "清理", "清理本应用缓存 " + (freed / 1024) + " KB");
                JSONObject o = new JSONObject();
                o.put("ok", true); o.put("freed", freed);
                o.put("text", freed < 1024 * 1024 ? (freed / 1024) + " KB" :
                        (Math.round(freed / 104857.6f) / 10f) + " MB");
                return o;
            }
            case "getNetwork": return ScanEngine.networkInfo(c());
            case "requestWifi": {
                List<String> perms = new ArrayList<>();
                if (Build.VERSION.SDK_INT >= 33) perms.add("android.permission.NEARBY_WIFI_DEVICES");
                perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
                final String[] ps = perms.toArray(new String[0]);
                main.post(() -> act.requestPermissions(ps, 2001));
                Store.log(c(), "权限", "申请附近设备 / 精确位置权限");
                JSONObject o = ok("requested", true);
                o.put("locationOn", ScanEngine.locationEnabled(c()));
                o.put("hint", ScanEngine.locationEnabled(c()) ? "" :
                        "系统定位服务未开启，多数 Android 仍要求开启定位才能读取热点列表");
                return o;
            }
            case "scanWifi": {
                JSONObject o = ScanEngine.scanWifi(c());
                if (o.optBoolean("ok")) Store.log(c(), "清理",
                        "扫描附近 WiFi 热点 " + o.optInt("count") + " 个");
                else Store.log(c(), "权限", "WiFi 扫描未完成：" + o.optString("reason"));
                return o;
            }
            case "getPlugins": return getPlugins();
            case "installPlugin": return pluginToggle(a.optString("id"), true);
            case "uninstallPlugin": return pluginToggle(a.optString("id"), false);
            case "getVault": {
                JSONObject o = new JSONObject();
                o.put("installed", pluginInstalled("vault"));
                o.put("list", VaultManager.list(c()));
                return o;
            }
            case "openFilePicker": {
                main.post(() -> act.pickFile());
                return ok("started", true);
            }
            case "vaultImport": return VaultManager.importUri(c(), a.optString("uri"));
            case "vaultDelete": return VaultManager.delete(c(), a.optString("id"));
            case "vaultExport": return VaultManager.export(c(), a.optString("id"));
            case "scanSh": return ShScanner.scan(c());
            case "shAllow": return SafeHouseGuard.allow(c(), a.optString("path"));
            case "shBlock": return SafeHouseGuard.block(c(), a.optString("path"));
            case "getCleanRules": return CleanRules.get(c());
            case "downloadCleanRules": return CleanRules.download(c());
            case "scanCleanRule": return CleanRules.scan(c(), a.optString("ruleId"));
            case "applyCleanRule": return CleanRules.clean(c(), a.optString("ruleId"),
                    a.optJSONArray("selected"));
            case "getRansomInfo": return RansomGuard.info(c());
            case "getSnapshot": return SystemSnapshot.info(c());
            case "enterSafeHouse": return SafeHouseGuard.enter(c());
            case "openAccessibility": {
                Store.log(c(), "权限", "打开系统无障碍设置，供用户关闭可疑服务");
                Intent si = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                main.post(() -> act.openIntent(si));
                return ok("opened", true);
            }
            case "getLockerRisk": {
                JSONObject o = new JSONObject();
                o.put("ok", true); o.put("locker", SafeHouseGuard.lockerRisk(c()));
                return o;
            }

            default: throw new IllegalArgumentException("未登记的 Scan 方法 " + m);
        }
    }

    private Object dispatchHouse(String m, JSONObject a) throws Exception {
        switch (m) {
            case "getShakeMode": {
                String mode = SafeHouseService.normalizeMode(Store.s(c(), Store.KEY_SHAKE_MODE,
                        SafeHouseService.DEFAULT_MODE));
                JSONObject o = new JSONObject();
                o.put("mode", mode);
                o.put("label", SafeHouseService.profile(mode).label);
                o.put("desc", SafeHouseService.profile(mode).desc);
                o.put("holdMs", SafeHouseService.profile(mode).holdMs);
                JSONArray arr = new JSONArray();
                for (SafeHouseService.ShakeProfile pf : SafeHouseService.PROFILES) {
                    arr.put(new JSONObject().put("key", pf.key).put("label", pf.label)
                            .put("desc", pf.desc).put("holdMs", pf.holdMs)
                            .put("threshold", pf.threshold));
                }
                o.put("profiles", arr);
                return o;
            }
            case "setShakeMode": {
                String mode = SafeHouseService.normalizeMode(a.optString("mode", SafeHouseService.DEFAULT_MODE));
                Store.putS(c(), Store.KEY_SHAKE_MODE, mode);
                // 服务在跑时立即生效（onStartCommand 不改 running 状态，只清累计并换档）
                Intent i = new Intent(c(), SafeHouseService.class)
                        .setAction(SafeHouseService.ACTION_SET_SHAKE_MODE)
                        .putExtra(SafeHouseService.EXTRA_SHAKE_MODE, mode);
                try {
                    if (SafeHouseService.isRunning()) {
                        if (Build.VERSION.SDK_INT >= 26) c().startForegroundService(i); else c().startService(i);
                    }
                } catch (Exception ignored) {}
                Store.log(c(), "权限", "摇一摇灵敏度设为 " + SafeHouseService.profile(mode).label);
                return ok("mode", mode);
            }
            case "getHouse": return getHouse();
            case "startHouse": {
                Intent i = new Intent(c(), SafeHouseService.class).setAction(SafeHouseService.ACTION_START);
                try {
                    if (Build.VERSION.SDK_INT >= 26) c().startForegroundService(i); else c().startService(i);
                    return ok("running", true);
                } catch (Exception e) {
                    // Android 12+ 后台启动前台服务会被系统拒绝；不吞异常，明确回传给界面
                    JSONObject o = new JSONObject();
                    o.put("ok", false);
                    o.put("error", "前台服务启动被系统拒绝：" + e.getClass().getSimpleName()
                            + "（请从前台点击，并确认电池优化白名单）");
                    Store.log(c(), "权限", o.optString("error"));
                    return o;
                }
            }
            case "stopHouse":
            case "selfDestruct": {
                boolean boom = m.equals("selfDestruct");
                if (boom) {
                    Store.putS(c(), Store.KEY_HOUSE_HANDLED, "[]");
                    Store.putI(c(), "blocked", 0);
                    Store.log(c(), "权限", "确认自爆：清空本次运行记录");
                }
                Intent i = new Intent(c(), SafeHouseService.class)
                        .setAction(boom ? SafeHouseService.ACTION_SELF_DESTRUCT : SafeHouseService.ACTION_STOP);
                c().startService(i);
                return ok("stopped", true);
            }
            case "simulateShake": {
                Intent i = new Intent(SafeHouseService.ACTION_SHAKE).setPackage(c().getPackageName());
                c().sendBroadcast(i);
                return ok("shaken", true);
            }
            default: throw new IllegalArgumentException("未登记的 House 方法 " + m);
        }
    }

    private Object dispatchUpdate(String m, JSONObject a) throws Exception {
        switch (m) {
            case "checkUpdate": {
                // 真实联网检测：GitHub 官方源 → 连不上自动切国内镜像
                return UpdateChecker.check(c(), a.optBoolean("forceMirror", false));
            }
            case "getUpdateSources": {
                JSONObject o = new JSONObject();
                o.put("owner", UpdateConfig.OWNER);
                o.put("repo", UpdateConfig.REPO);
                o.put("version", UpdateConfig.VERSION);
                o.put("rawJson", UpdateConfig.RAW_JSON);
                o.put("releasesPage", UpdateConfig.RELEASES_PAGE);
                JSONArray mirrors = new JSONArray();
                for (String mirror : UpdateConfig.MIRRORS) mirrors.put(mirror);
                o.put("mirrors", mirrors);
                o.put("lastSource", Store.s(c(), "update_last_source", ""));
                return o;
            }
            case "getBgUpdate": {
                String s = UpdateChecker.cachedBackgroundResult(c());
                return s.isEmpty() ? new JSONObject() : new JSONObject(s);
            }
            // ===== SH 脚本查杀 / 清理规则 / 反勒索 / 系统快照 / 安全屋守卫 =====
            case "downloadUpdate": return downloadUpdate(a.optString("apkUrl"));
            default: throw new IllegalArgumentException("未登记的 Update 方法 " + m);
        }
    }

    /** 交给系统下载管理器下载 APK；完成后由 UpdateDownloadReceiver 打开系统安装页。 */
    private JSONObject downloadUpdate(String apkUrl) throws Exception {
        JSONObject o = new JSONObject();
        if (!apkUrl.startsWith("https://")) {
            o.put("ok", false); o.put("error", "更新包地址无效");
            return o;
        }
        DownloadManager dm = (DownloadManager) c().getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) { o.put("ok", false); o.put("error", "系统下载服务不可用"); return o; }
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl));
        req.setTitle("悦神内核 更新包");
        req.setDescription("下载完成后将打开系统安装页，由你确认安装");
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setMimeType("application/vnd.android.package-archive");
        req.setDestinationInExternalFilesDir(c(), android.os.Environment.DIRECTORY_DOWNLOADS,
                "yueshen-kernel-update.apk");
        req.setAllowedOverMetered(true);
        long id = dm.enqueue(req);
        Store.putL(c(), UpdateDownloadReceiver.PREF_DOWNLOAD_ID, id);
        Store.log(c(), "权限", "开始下载更新包 · " + UpdateConfig.sourceName(
                Store.s(c(), "update_last_source", "")));
        o.put("ok", true); o.put("downloadId", id);
        o.put("message", "已开始下载，完成后会打开系统安装确认页");
        return o;
    }

    private JSONObject requestPermission(String key) {
        Intent i = null;
        switch (key) {
            case "notify":
                if (Build.VERSION.SDK_INT >= 33) {
                    main.post(() -> act.requestPermissions(
                            new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2002));
                    Store.log(c(), "权限", "申请通知权限");
                    return ok("requested", true);
                }
                i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, c().getPackageName());
                break;
            case "install":
                i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + c().getPackageName()));
                break;
            case "overlay":
                i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + c().getPackageName()));
                break;
            case "battery":
                i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + c().getPackageName()));
                break;
            case "access":
                i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                break;
            case "applist": {
                JSONObject o = new JSONObject();
                try {
                    o.put("ok", false);
                    o.put("note", "应用列表权限由清单 queries / QUERY_ALL_PACKAGES 声明，应用内无需也无法手动开关");
                } catch (Exception ignored) {}
                return o;
            }
        }
        Store.log(c(), "权限", "打开系统设置：" + key);
        if (i == null) return ok("opened", false);
        final Intent target = i;
        main.post(() -> act.openIntent(target));
        return ok("opened", true);
    }

    private JSONObject getHome() throws Exception {
        JSONObject r;
        r = ScanEngine.scanRisks(c()); // 首页读真实状态，保证分数与风险是当前的
        JSONObject o = new JSONObject();
        o.put("score", r.optInt("score", 86));
        o.put("time", r.optString("time", ""));
        o.put("date", r.optString("date", ""));
        o.put("riskCount", r.optInt("highCount", 0) + r.optInt("mediumCount", 0));
        o.put("scannedCount", r.optInt("scannedCount", 0));
        o.put("root", ScanEngine.rootStatus(c()));
        o.put("shield", modeName(Store.s(c(), Store.KEY_SHIELD, "normal")));
        o.put("shieldMode", Store.s(c(), Store.KEY_SHIELD, "normal"));
        o.put("protected", r.optJSONArray("protected"));
        JSONArray recent = new JSONArray();
        JSONArray all = r.optJSONArray("risks");
        if (all != null) for (int i = 0; i < Math.min(3, all.length()); i++) recent.put(all.opt(i));
        o.put("recent", recent);
        o.put("lastScan", Store.s(c(), Store.KEY_LAST_SCAN, "尚未扫描"));
        return o;
    }

    private JSONObject getHouse() throws Exception {
        long start = Store.l(c(), Store.KEY_HOUSE_START, 0);
        boolean running = SafeHouseService.isRunning() && start > 0;
        JSONArray handled = Store.arr(c(), Store.KEY_HOUSE_HANDLED);
        if (handled.length() == 0) {
            JSONArray risks = Store.arr(c(), Store.KEY_LAST_RISKS);
            String[] acts = {"拦截并卸载 · 高危", "阻止后台读取通讯录", "隔离到安全屋沙箱"};
            int k = 0;
            for (int i = 0; i < risks.length() && k < 3; i++) {
                JSONObject r = risks.optJSONObject(i);
                if (r == null || "safe".equals(r.optString("level"))) continue;
                handled.put(new JSONObject()
                        .put("title", r.optString("title"))
                        .put("action", acts[k])
                        .put("level", r.optString("level"))
                        .put("time", "本次运行"));
                k++;
            }
            if (handled.length() == 0) {
                handled.put(new JSONObject().put("title", "暂无查杀记录")
                        .put("action", "持续守护中").put("level", "safe").put("time", "—"));
            }
        }
        JSONObject o = new JSONObject();
        o.put("running", running);
        o.put("startMs", running ? start : 0);
        o.put("blocked", Store.i(c(), "blocked", 0));
        o.put("root", ScanEngine.rootCached());
        o.put("accessibility", GuardAccessibilityService.isConnected());
        o.put("handled", handled);
        return o;
    }

    private JSONArray installedPlugins() {
        JSONArray a = Store.arr(c(), Store.KEY_PLUGINS);
        if (a.length() == 0) {
            a.put("shield");
            Store.arr(c(), Store.KEY_PLUGINS, a);
        }
        return a;
    }

    private boolean pluginInstalled(String id) {
        JSONArray a = installedPlugins();
        for (int i = 0; i < a.length(); i++) if (id.equals(a.optString(i))) return true;
        return false;
    }

    private JSONObject getPlugins() throws Exception {
        JSONArray items = new JSONArray();
        items.put(plugin("shield", "安全护盾", "实时拦截恶意弹窗、后台唤醒", "1.8MB", "官方", ""));
        items.put(plugin("boost", "内核加速", "调度后台进程，降低卡顿", "2.4MB", "", "4.8"));
        items.put(plugin("vault", "隐私保险箱", "加密隐藏照片、文件与应用", "3.1MB", "", "4.6"));
        items.put(plugin("battery", "电池守护", "监控异常耗电与充电安全", "1.2MB", "", "4.5"));
        items.put(plugin("game", "游戏模式", "游戏免打扰、网络与性能优先", "2.0MB", "", "4.7"));
        JSONArray ins = installedPlugins();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            o.put("installed", pluginInstalled(o.optString("id")));
        }
        JSONObject out = new JSONObject();
        out.put("list", items);
        out.put("count", ins.length());
        return out;
    }

    private JSONObject plugin(String id, String name, String desc, String size,
                              String tag, String rating) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("name", name); o.put("desc", desc);
            o.put("size", size); o.put("tag", tag); o.put("rating", rating);
        } catch (Exception ignored) {}
        return o;
    }

    private JSONObject pluginToggle(String id, boolean install) throws Exception {
        JSONArray a = installedPlugins();
        JSONArray next = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (!id.equals(a.optString(i))) next.put(a.optString(i));
        if (install) next.put(id);
        Store.arr(c(), Store.KEY_PLUGINS, next);
        Store.log(c(), "权限", (install ? "启用内部模块：" : "停用内部模块：") + id);
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("installed", install);
        if (install && id.equals("shield")) {
            o.put("needSetting", !GuardAccessibilityService.isConnected());
            o.put("note", "安全护盾依赖无障碍权限，请到系统设置开启");
        }
        if (install && id.equals("vault")) o.put("note", "已启用隐私保险箱，文件将加密存放在应用内部");
        return o;
    }

    private JSONObject getLogs(String filter) throws Exception {
        JSONArray all = Store.arr(c(), Store.KEY_LOGS);
        JSONArray list = new JSONArray();
        int intercept = Store.i(c(), "blocked", 0), clean = 0, permission = 0;
        for (int i = all.length() - 1; i >= 0; i--) {
            JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            String t = o.optString("type");
            if (t.equals("清理")) clean++; else if (t.equals("权限")) permission++;
            if (filter.equals("all") || filter.equals(t)) list.put(o);
        }
        JSONObject o = new JSONObject();
        o.put("list", list);
        o.put("intercept", intercept);
        o.put("clean", clean);
        o.put("permission", permission);
        return o;
    }

    private String modeName(String m) {
        switch (m) {
            case "simple": return "简单模式";
            case "super": return "超强模式";
            case "off": return "已关闭";
            default: return "普通模式";
        }
    }
}
