package cn.yueshen.kernel.guard;
import cn.yueshen.kernel.MainActivity;
import cn.yueshen.kernel.ScanEngine;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;
import cn.yueshen.kernel.probe.SuShell;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

/** 安全屋守卫：SH 脚本改系统文件弹窗（放行/尽力阻止）、反勒索、锁机病毒特征提示、系统快照。 */
public final class SafeHouseGuard {
    private SafeHouseGuard() {}
    // 旧版 10 秒一次全盘遍历 + 全量脚本扫描，Root 下持续抢 CPU 与 SharedPreferences，
    // 会让界面明显卡顿甚至被系统杀后台。降到 30 秒，反勒索另有 60 秒节流。
    private static final long INTERVAL = 30_000;
    private static volatile long lastShScanAt = 0;
    private static volatile Thread worker;
    private static volatile boolean guarding = false;

    public static synchronized void start(Context c) {
        if (guarding && worker != null && worker.isAlive()) return;
        guarding = true;
        final Context app = c.getApplicationContext();
        worker = new Thread(() -> {
            while (guarding && !Thread.currentThread().isInterrupted()) {
                try { tick(app); Thread.sleep(INTERVAL); }
                catch (InterruptedException e) { break; }
                catch (Exception ignored) {}
            }
        }, "ys-house-guard");
        worker.setDaemon(true);
        worker.start();
    }

    public static synchronized void stop() {
        guarding = false;
        if (worker != null) worker.interrupt();
        worker = null;
    }

    public static boolean isGuarding() { return guarding; }

    private static void tick(Context c) {
        // 1) 反勒索：大量文件改写
        RansomGuard.observe(c);
        // 2) SH 脚本修改系统文件 → 弹窗（放行 / 阻止）；60 秒才全量扫一次
        if (System.currentTimeMillis() - lastShScanAt < 60_000) return;
        lastShScanAt = System.currentTimeMillis();
        JSONObject s = ShScanner.scan(c);
        JSONArray files = s.optJSONArray("files");
        if (files != null) for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            if (f == null || !f.optBoolean("systemTouch")) continue;
            String path = f.optString("path", "");
            if (path.isEmpty() || ShScanner.isAllowed(c, path)) continue;
            if (isPending(c, path)) continue;
            markPending(c, path);
            Store.log(c, "拦截", "安全屋：SH 脚本试图修改系统文件 · " + path);
            MainActivity.fire("sh-guard", f);
            Notify.send(c, 3009, "悦神内核 · 脚本修改系统文件",
                    "安全屋检测到 SH 脚本涉及系统文件写入，请在 App 内选择放行或阻止");
            break; // 一次只弹一个，避免霸屏
        }
    }

    /** 进入安全屋：只读系统快照 + 变更比对 + 锁机病毒特征检查。 */
    public static JSONObject enter(Context c) {
        JSONObject out = new JSONObject();
        try {
            JSONObject snap = SystemSnapshot.entering(c);
            out.put("snapshot", snap);
            out.put("locker", lockerRisk(c));
            out.put("guarding", guarding);
            start(c);
            out.put("ok", true);
            out.put("message", snap.optBoolean("changed")
                    ? "检测到关键系统数据变更，已阻止自动还原并保留备份位置"
                    : "已进入安全屋：系统快照只读备份完成，守卫已启动");
        } catch (Exception e) {
            try { out.put("ok", false); out.put("message", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
        }
        return out;
    }

    /** 锁机病毒常见前置条件：第三方无障碍服务 / 设备管理器 / 通知监听器被启用。 */
    public static JSONObject lockerRisk(Context c) {
        JSONObject o = new JSONObject();
        try {
            String acc = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String nls = Settings.Secure.getString(c.getContentResolver(),
                    "enabled_notification_listeners");
            JSONArray suspicious = new JSONArray();
            collect(acc, suspicious, c);
            collect(nls, suspicious, c);
            o.put("count", suspicious.length());
            o.put("services", suspicious);
            o.put("advice", "锁机病毒通常在拿到无障碍/设备管理器权限后强制霸屏。"
                    + "安全屋保留摇一摇紧急制动：用力摇动可立即进入紧急制动页，"
                    + "并可跳转系统设置关闭可疑无障碍服务。");
        } catch (Exception ignored) {}
        return o;
    }

    private static void collect(String raw, JSONArray out, Context c) {
        if (raw == null || raw.isEmpty()) return;
        for (String s : raw.split(":")) {
            if (s.isEmpty() || s.startsWith(c.getPackageName())) continue;
            out.put(s);
        }
    }

    /** 用户选择「阻止执行」：尽力阻断（终止相关进程 + 引导关闭无障碍），不承诺内核级拦截。 */
    public static JSONObject block(Context c, String path) {
        JSONObject o = new JSONObject();
        try {
            boolean rooted = ScanEngine.rootStatus(c).optBoolean("rooted", false);
            String killed = "";
            if (rooted) {
                // 只杀与本脚本命令行匹配的进程，不波及系统进程
                killed = SuShell.run("pkill -f '" + path.replace("'", "'\\''") + "' 2>/dev/null; echo done",
                        SuShell.NORMAL).out;
            }
            ShScanner.unallow(c, path);
            clearPending(c, path);
            Store.log(c, "拦截", "已阻止 SH 脚本执行：" + path);
            o.put("ok", true);
            o.put("rooted", rooted);
            o.put("killed", !killed.isEmpty());
            o.put("message", rooted
                    ? "已尝试终止相关进程并记入黑名单。注意：普通 App 无法做内核级拦截，"
                      + "若脚本由系统服务/其它应用拉起，请在系统设置中关闭其无障碍与自启权限。"
                    : "已记入黑名单并提示。未 Root 时无法终止其他进程，请到系统设置关闭可疑应用的无障碍权限。");
            // 引导到无障碍设置页，用户可关闭锁机病毒依赖的权限
            try {
                Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    try { c.startActivity(i); } catch (Exception ignored) {}
                });
            } catch (Exception ignored) {}
        } catch (Exception e) {
            try { o.put("ok", false); o.put("message", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
        }
        return o;
    }

    public static JSONObject allow(Context c, String path) {
        ShScanner.allow(c, path);
        clearPending(c, path);
        JSONObject o = new JSONObject();
        try {
            o.put("ok", true);
            o.put("message", "已放行该脚本，后续不再弹窗（可在安全日志撤销）");
        } catch (Exception ignored) {}
        return o;
    }

    private static boolean isPending(Context c, String path) {
        return Store.l(c, "sh_pending_" + path.hashCode(), 0) > System.currentTimeMillis() - 120_000;
    }
    private static void markPending(Context c, String path) {
        Store.putL(c, "sh_pending_" + path.hashCode(), System.currentTimeMillis());
    }
    private static void clearPending(Context c, String path) {
        Store.putL(c, "sh_pending_" + path.hashCode(), 0);
    }
}
