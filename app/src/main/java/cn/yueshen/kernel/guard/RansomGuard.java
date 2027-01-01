package cn.yueshen.kernel.guard;
import cn.yueshen.kernel.MainActivity;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** 反勒索：观察短时间内大量文件被改写/改名/新增的特征，超过阈值立刻触发事件。
 *  基于可访问目录的轻量快照比对（lastModified + size），不依赖任何私有 API。 */
public final class RansomGuard {
    private RansomGuard() {}
    private static final int THRESHOLD = 25;      // 一个观察周期内变更文件数阈值
    private static final int MAX_FILES = 1200;    // 限量：避免把巨型 JSON 反复写进 SharedPreferences
    private static final long WINDOW_MS = 60_000;
    private static final long MIN_INTERVAL = 30_000;
    private static final String KEY_LAST = "ransom_last_snapshot";
    private static final String KEY_STATE = "ransom_state";

    private static volatile long lastAlertAt = 0;
    private static volatile long lastObserveAt = 0;
    private static volatile JSONObject lastResult;

    /** 返回本周期观察结果；触发时同时 fire 前端事件与系统通知。 */
    public static synchronized JSONObject observe(Context c) {
        // 守卫线程每次 tick 都会调，但全盘遍历与写盘最多 30 秒一次
        if (System.currentTimeMillis() - lastObserveAt < MIN_INTERVAL && lastResult != null) {
            return lastResult;
        }
        lastObserveAt = System.currentTimeMillis();
        JSONObject out = new JSONObject();
        try {
            Map<String, String> now = snapshot(c);
            String prev = Store.s(c, KEY_LAST, "");
            Map<String, String> old = prev.isEmpty() ? new LinkedHashMap<>() : parse(prev);
            int changed = 0, added = 0, deleted = 0;
            JSONArray sample = new JSONArray();
            if (!old.isEmpty()) {
                for (Map.Entry<String, String> e : now.entrySet()) {
                    String p = old.get(e.getKey());
                    if (p == null) { added++; changed++; }
                    else if (!p.equals(e.getValue())) { changed++; }
                    if (changed <= 8 && (p == null || !p.equals(String.valueOf(e.getValue())))) sample.put(e.getKey());
                }
                for (String k : old.keySet()) if (!now.containsKey(k)) { deleted++; changed++; }
            }
            Store.putS(c, KEY_LAST, serialize(now));
            boolean fired = false;
            if (changed >= THRESHOLD && System.currentTimeMillis() - lastAlertAt > WINDOW_MS) {
                lastAlertAt = System.currentTimeMillis();
                fired = true;
                JSONObject d = new JSONObject();
                d.put("count", changed); d.put("added", added); d.put("deleted", deleted);
                d.put("sample", sample);
                Store.putS(c, KEY_STATE, d.toString());
                Store.log(c, "拦截", "反勒索触发：一个观察周期内 " + changed + " 个文件被改写/新增");
                MainActivity.fire("ransom", d);
                Notify.send(c, 3008, "悦神内核 · 疑似勒索行为",
                        "检测到 " + changed + " 个文件短时间内被改写，已中止本轮清理并提示");
            }
            out.put("ok", true); out.put("observed", now.size());
            out.put("changed", changed); out.put("added", added); out.put("deleted", deleted);
            out.put("threshold", THRESHOLD); out.put("fired", fired);
        } catch (Exception e) {
            try { out.put("ok", false); out.put("message", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
        }
        lastResult = out;
        return out;
    }

    public static JSONObject info(Context c) {
        JSONObject o = new JSONObject();
        try {
            String s = Store.s(c, KEY_STATE, "");
            o.put("ok", true); o.put("threshold", THRESHOLD);
            o.put("last", s.isEmpty() ? new JSONObject() : new JSONObject(s));
            o.put("note", "基于可访问目录的文件变更统计；不读取文件内容，也无法阻断内核级加密行为。");
        } catch (Exception ignored) {}
        return o;
    }

    private static Map<String, String> snapshot(Context c) {
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        File ext = c.getExternalFilesDir(null);
        String[] roots = {
                "/sdcard", "/storage/emulated/0",
                ext != null ? ext.getAbsolutePath() : ""
        };
        for (String r : roots) if (!r.isEmpty()) walk(new File(r), m, 0);
        return m;
    }

    private static void walk(File dir, Map<String, String> m, int depth) {
        if (m.size() >= MAX_FILES || depth > 5 || !dir.isDirectory() || !dir.canRead()) return;
        File[] fs = dir.listFiles(); if (fs == null) return;
        for (File f : fs) {
            if (m.size() >= MAX_FILES) return;
            if (f.isDirectory()) walk(f, m, depth + 1);
            else m.put(f.getAbsolutePath(), f.lastModified() + ":" + f.length());
        }
    }

    private static String serialize(Map<String, String> m) {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, String> e : m.entrySet()) {
            try { o.put(e.getKey(), e.getValue()); } catch (Exception ignored) {}
        }
        return o.toString();
    }

    private static Map<String, String> parse(String s) {
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        try {
            JSONObject o = new JSONObject(s);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) { String k = it.next(); m.put(k, o.optString(k, "")); }
        } catch (Exception ignored) {}
        return m;
    }
}
