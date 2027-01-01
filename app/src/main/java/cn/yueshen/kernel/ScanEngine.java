package cn.yueshen.kernel;
import cn.yueshen.kernel.probe.DeviceProbe;
import cn.yueshen.kernel.probe.ProbeUtil;
import cn.yueshen.kernel.probe.RiskScanner;
import cn.yueshen.kernel.probe.RootProbe;
import cn.yueshen.kernel.probe.SuShell;
import cn.yueshen.kernel.probe.WifiProbe;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/** 扫描能力门面：保持历史调用签名，实际实现按职责拆分到
 *  DeviceProbe / WifiProbe / RiskScanner / RootProbe / ProbeUtil。 */
public final class ScanEngine {
    private ScanEngine() {}

    public static boolean notifications(Context c) { return DeviceProbe.notifications(c); }
    public static boolean accessibilityEnabled(Context c) { return DeviceProbe.accessibilityEnabled(c); }
    public static boolean nearbyWifiPerm(Context c) { return WifiProbe.nearbyWifiPerm(c); }
    public static boolean fineLocationPerm(Context c) { return WifiProbe.fineLocationPerm(c); }
    public static boolean wifiPerm(Context c) { return WifiProbe.wifiPerm(c); }
    public static boolean locationEnabled(Context c) { return WifiProbe.locationEnabled(c); }
    public static JSONArray permissions(Context c) { return DeviceProbe.permissions(c); }
    public static JSONObject deviceInfo(Context c) { return DeviceProbe.deviceInfo(c); }
    public static String transportName(Context c) { return DeviceProbe.transportName(c); }
    public static JSONObject networkInfo(Context c) { return DeviceProbe.networkInfo(c); }
    public static JSONObject scanWifi(Context c) { return WifiProbe.scanWifi(c); }
    public static JSONObject scanRisks(Context c) { return RiskScanner.scanRisks(c); }
    public static JSONObject rootStatus(Context c) { return RootProbe.rootStatus(c); }
    public static boolean rootCached() { return RootProbe.rootCached(); }
    public static JSONObject refreshRoot(Context c) { return RootProbe.refreshRoot(c); }
    public static String suOutput(String cmd) { return suOutput(cmd, SuShell.NORMAL); }
    public static String suOutput(String cmd, int timeoutMs) { return RootProbe.suOutput(cmd, timeoutMs); }
    public static long clearCache(Context c) { return DeviceProbe.clearCache(c); }
}
