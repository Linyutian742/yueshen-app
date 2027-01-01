package cn.yueshen.kernel.core;
import cn.yueshen.kernel.SafeHouseService;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** 全部状态保存在本机 SharedPreferences，不上传任何数据。 */
public final class Store {
    public static final String PREF = "ys_kernel";
    public static final String KEY_LOGS = "logs";
    public static final String KEY_SHIELD = "shield_mode";
    public static final String KEY_PLUGINS = "plugins";
    public static final String KEY_SETTINGS = "settings";
    public static final String KEY_VAULT = "vault";
    public static final String KEY_HOUSE_START = "house_start";
    public static final String KEY_HOUSE_HANDLED = "house_handled";
    public static final String KEY_LAST_SCAN = "last_scan";
    public static final String KEY_LAST_RISKS = "last_risks";
    public static final String KEY_WIFI_DEMO_GRANT = "wifi_demo_grant";
    /** 摇一摇灵敏度：super / normal(默认) / strict，见 SafeHouseService.ShakeProfile。 */
    public static final String KEY_SHAKE_MODE = "shake_mode";

    private Store() {}

    static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String s(Context c, String k, String d) { return p(c).getString(k, d); }
    public static void putS(Context c, String k, String v) { p(c).edit().putString(k, v).apply(); }
    public static boolean b(Context c, String k, boolean d) { return p(c).getBoolean(k, d); }
    public static void putB(Context c, String k, boolean v) { p(c).edit().putBoolean(k, v).apply(); }
    public static long l(Context c, String k, long d) { return p(c).getLong(k, d); }
    public static void putL(Context c, String k, long v) { p(c).edit().putLong(k, v).apply(); }
    public static int i(Context c, String k, int d) { return p(c).getInt(k, d); }
    public static void putI(Context c, String k, int v) { p(c).edit().putInt(k, v).apply(); }

    public static JSONArray arr(Context c, String key) {
        try { return new JSONArray(s(c, key, "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    public static void arr(Context c, String key, JSONArray a) { putS(c, key, a.toString()); }

    /** type: 拦截 / 清理 / 权限 */
    public static synchronized void log(Context c, String type, String text) {
        try {
            JSONArray a = arr(c, KEY_LOGS);
            JSONObject o = new JSONObject();
            o.put("time", android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis()).toString());
            o.put("type", type);
            o.put("text", text);
            a.put(o);
            if (a.length() > 300) a.remove(0);
            arr(c, KEY_LOGS, a);
        } catch (JSONException ignored) {}
    }

    public static JSONObject defaultSettings() {
        JSONObject o = new JSONObject();
        try {
            o.put("systemPartition", true);
            o.put("installedApps", true);
            o.put("downloadDir", true);
            o.put("bootItems", true);
            o.put("scheduled", true);
            o.put("scheduleTime", "09:00");
            o.put("wifiOnly", true);
            o.put("rootDeep", false);
            o.put("notifyScan", true);
            o.put("notifyBlock", true);
        } catch (JSONException ignored) {}
        return o;
    }

    public static JSONObject settings(Context c) {
        try {
            JSONObject o = new JSONObject(s(c, KEY_SETTINGS, ""));
            // 补齐后续版本新增的字段
            JSONObject d = defaultSettings();
            java.util.Iterator<String> it = d.keys();
            while (it.hasNext()) { String k = it.next(); if (!o.has(k)) o.put(k, d.get(k)); }
            return o;
        } catch (Exception e) { return defaultSettings(); }
    }
}
