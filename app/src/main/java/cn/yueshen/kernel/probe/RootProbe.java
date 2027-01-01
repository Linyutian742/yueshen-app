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

/** Root 状态探测与只读 su 命令执行；只缓存已授权结果，绝不执行提权。 */
public final class RootProbe {
    private RootProbe() {}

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
    public static String suOutput(String cmd) { return suOutput(cmd, SuShell.NORMAL); }

    /** 统一走 SuShell：保证结果可见性、可配置超时、stderr 不死锁、超时回收进程。 */
    public static String suOutput(String cmd, int timeoutMs) {
        return SuShell.run(cmd, timeoutMs).out;
    }
}
