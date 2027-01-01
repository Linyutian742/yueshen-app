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

/** 周边热点真实扫描：异步等系统广播、节流兜底、失败原因回传。 */
public final class WifiProbe {
    private WifiProbe() {}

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

        if (!wifiPerm(c)) { ProbeUtil.put(out, "reason", "未获得「附近设备 / 精确位置」权限，请先申请"); return out; }
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) { ProbeUtil.put(out, "reason", "设备不提供 WiFi 服务"); return out; }
        boolean wifiOn;
        try { wifiOn = wm.isWifiEnabled(); } catch (Exception e) { wifiOn = false; }
        ProbeUtil.put(out, "wifiOn", wifiOn);
        if (!wifiOn) { ProbeUtil.put(out, "reason", "WiFi 开关未打开，请先在系统中开启 WiFi"); return out; }

        boolean locOn = locationEnabled(c);
        // Android 13+ 且声明 neverForLocation 时理论上不需要定位，但大量 ROM 仍要求开关打开。
        // 不直接拦截，只在结果为空时把它作为明确原因返回。

        List<ScanResult> cached = safeResults(wm);
        boolean started = false;
        try { started = wm.startScan(); } catch (Exception ignored) {}
        ProbeUtil.put(out, "scanStarted", started);
        if (!started) ProbeUtil.put(out, "throttled", true);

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
        if (rs == cached && rs != null) ProbeUtil.put(out, "cached", true);
        if (rs == null || rs.isEmpty()) {
            if (!locOn) ProbeUtil.put(out, "reason", "系统定位服务未开启：多数 Android 要求开启定位才能读取热点列表");
            else if (!started) ProbeUtil.put(out, "reason", "扫描被系统节流（Android 限制短时间内重复扫描），请稍后再试");
            else ProbeUtil.put(out, "reason", "本次未扫描到热点，可稍后重试或靠近路由器");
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
        ProbeUtil.put(out, "count", list.length());
        ProbeUtil.put(out, "reason", "扫描完成，共 " + list.length() + " 个热点" +
                (!started ? "（系统节流，展示上次结果）" : ""));
        ProbeUtil.put(out, "ok", true);
        return out;
    }

    private static List<ScanResult> safeResults(WifiManager wm) {
        try { return wm.getScanResults(); } catch (SecurityException e) { return null; }
        catch (Exception e) { return null; }
    }
}
