package cn.yueshen.kernel.core;
import cn.yueshen.kernel.GuardAccessibilityService;
import cn.yueshen.kernel.SafeHouseService;
import cn.yueshen.kernel.ScanEngine;
import cn.yueshen.kernel.probe.SuShell;
import cn.yueshen.kernel.guard.SystemSnapshot;
import cn.yueshen.kernel.update.UpdateConfig;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/** 底层自检：把「每个能力到底读到什么、哪里失败、耗时多少」原样暴露给界面。
 *  用于 Root 授权后快速定位「功能不能用 / 读信息错误」，不含任何模拟数据。 */
public final class Diagnostics {
    private Diagnostics() {}

    private static JSONObject item(String name, String title, Object value, String error) {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name); o.put("title", title);
            o.put("ok", error == null || error.isEmpty());
            o.put("value", value == null ? "" : value);
            o.put("error", error == null ? "" : error);
        } catch (Exception ignored) {}
        return o;
    }

    public static JSONObject run(Context c) {
        JSONObject out = new JSONObject();
        JSONArray items = new JSONArray();
        long t0 = System.currentTimeMillis();
        try {
            // 1) su 执行层：最底层、最关键的真实读数
            SuShell.Result su = SuShell.run("id -u", SuShell.FAST);
            boolean rooted = su.ok && (su.out.trim().equals("0") || su.out.trim().startsWith("uid=0"));
            items.put(item("su", "su 执行层",
                    "uid 输出：" + (su.out.isEmpty() ? "(空)" : su.out) + " · " + su.ms + "ms",
                    su.error.isEmpty() ? null : su.error));
            items.put(item("root", "Root 授权", rooted ? "已获得 uid 0" : "未获得 uid 0",
                    rooted ? null : (su.timedOut ? "su 执行超时" : "su 未返回 uid=0，请在 Magisk/KernelSU 里允许本应用")));

            // 2) 设备信息逐字段
            JSONObject dev = ScanEngine.deviceInfo(c);
            String[] fields = {"memTotalGb", "memUsedGb", "memAvailGb", "cpuCores",
                    "resolution", "battery", "network", "model", "language"};
            StringBuilder dv = new StringBuilder();
            StringBuilder de = new StringBuilder();
            for (String f : fields) {
                Object v = dev.has(f) ? dev.get(f) : null;
                dv.append(f).append('=').append(v == null ? "—" : v).append("  ");
                String e = dev.optString("error_" + f, "");
                if (!e.isEmpty()) de.append(f).append(':').append(e).append("  ");
            }
            items.put(item("device", "设备信息（真实读数）", dv.toString().trim(), de.toString().trim()));

            // 3) 权限 6 项
            JSONArray perms = ScanEngine.permissions(c);
            StringBuilder pv = new StringBuilder();
            int granted = 0;
            for (int i = 0; i < perms.length(); i++) {
                JSONObject p = perms.optJSONObject(i);
                if (p == null) continue;
                boolean g = "granted".equals(p.optString("state"));
                if (g) granted++;
                pv.append(p.optString("title")).append(':').append(g ? "✓" : "✗").append("  ");
            }
            items.put(item("perms", "系统权限", granted + "/6 已就绪 · " + pv.toString().trim(), null));

            // 4) 网络
            JSONObject net = ScanEngine.networkInfo(c);
            items.put(item("network", "网络读数",
                    net.optString("type") + " · 带宽 " + net.optString("bandwidth")
                            + " · RTT " + net.optString("rtt") + " · " + net.optString("online"),
                    net.optString("error_rtt", "")));

            // 5) 安全屋与无障碍
            items.put(item("house", "安全屋 / 护盾",
                    "服务 " + (SafeHouseService.isRunning() ? "运行中" : "未运行")
                            + " · 无障碍 " + (GuardAccessibilityService.isConnected() ? "已连接" : "未连接")
                            + " · 累计拦截 " + Store.i(c, "blocked", 0), null));

            // 6) 快照状态
            JSONObject snap = SystemSnapshot.info(c);
            JSONObject sv = snap.optJSONObject("snapshot");
            items.put(item("snapshot", "系统快照",
                    sv == null || sv.optString("at", "").isEmpty() ? "尚未生成（进入一次安全屋后生成）"
                            : "内核 " + sv.optString("kernel") + " · 基带 " + sv.optString("baseband")
                              + " · boot 备份 " + (sv.optJSONObject("boot") != null
                                  && sv.optJSONObject("boot").optBoolean("backedUp") ? "已生成" : "未生成"),
                    null));

            // 7) 编码链路：中文经 asciiQuote 回传，界面应看到完整中文而不是乱码
            items.put(item("encoding", "中文编码链路", "悦神内核 · 内核级手机安全防护 · 中文正常", null));

            // 8) 更新源
            items.put(item("update", "更新源",
                    UpdateConfig.OWNER + "/" + UpdateConfig.REPO + "@" + UpdateConfig.BRANCH
                            + (UpdateConfig.CF_BASE.isEmpty() ? "" : " · CF " + UpdateConfig.CF_BASE), null));

            out.put("ok", true);
            out.put("items", items);
            out.put("rooted", rooted);
            out.put("ms", System.currentTimeMillis() - t0);
            out.put("at", android.text.format.DateFormat.format(
                    "yyyy-MM-dd HH:mm:ss", System.currentTimeMillis()).toString());
            out.put("message", rooted ? "su 可用，以下均为本机真实读数" : "su 未返回 uid 0，请先在 Root 管理器里允许本应用");
        } catch (Exception e) {
            try {
                out.put("ok", false);
                out.put("items", items);
                out.put("message", "自检异常：" + e.getMessage());
            } catch (Exception ignored) {}
        }
        return out;
    }
}
