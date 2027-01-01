package cn.yueshen.kernel.probe;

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

/** JSON 构造与容错小工具：供各探测类共用，避免重复实现。 */
public final class ProbeUtil {
    private ProbeUtil() {}

    public static JSONObject permItem(String key, String badge, String title, String desc,
                                       String status, String state, String action, String kind) {
        JSONObject o = new JSONObject();
        try {
            o.put("key", key); o.put("badge", badge); o.put("title", title);
            o.put("desc", desc); o.put("status", status); o.put("state", state);
            o.put("action", action); o.put("kind", kind);
        } catch (Exception ignored) {}
        return o;
    }

    /** 单项失败只记 error_<tag>，不拖垮整页。 */
    public static void safePut(JSONObject o, String tag, java.util.concurrent.Callable<Void> task) {
        try { task.call(); }
        catch (Exception e) {
            try { o.put("error_" + tag, String.valueOf(e.getMessage())); } catch (Exception ignored) {}
        }
    }

    public static float round1(float v) { return Math.round(v * 10) / 10f; }

    public static void put(JSONObject o, String k, Object v) {
        try { o.put(k, v); } catch (Exception ignored) {}
    }

    public static JSONObject risk(String id, String title, String path, String type,
                                   String level, String pkg) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("title", title); o.put("path", path);
            o.put("type", type); o.put("level", level); o.put("packageName", pkg);
        } catch (Exception ignored) {}
        return o;
    }

    public static JSONObject protectedItem(String title, String desc, boolean ok) {
        JSONObject o = new JSONObject();
        try { o.put("title", title); o.put("desc", desc); o.put("ok", ok); } catch (Exception ignored) {}
        return o;
    }
}
