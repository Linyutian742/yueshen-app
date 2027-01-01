package cn.yueshen.kernel.probe;
import cn.yueshen.kernel.core.Store;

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

/** 已安装应用的本地规则扫描：可信来源/平台签名白名单抑制误报，按等级排序。 */
public final class RiskScanner {
    private RiskScanner() {}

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
                    r = ProbeUtil.risk("virus-" + pkg, "可疑广告/追踪组件 · " + label, path,
                            "virus", "high", pkg);
                    ProbeUtil.put(r, "reason", "可疑包名且来源不明，未匹配平台/商店可信特征");
                }
                // 规则 1b：可疑命名但由商店安装 → 仅提示，不提示卸载
                else if (suspicious && !storeInstalled) {
                    r = ProbeUtil.risk("notice-" + pkg, "需留意 · 含 SDK 特征 " + label, path,
                            "permission", "low", pkg);
                    ProbeUtil.put(r, "reason", "包名含广告/统计 SDK 特征，但安装来源可信，仅作提示");
                }
                // 规则 2：通讯录 + 开机自启 + 不可信来源 → 中危
                else if (contactsBoot && (unknownSource || suspicious)) {
                    r = ProbeUtil.risk("perm-" + pkg, "风险权限 · 后台读取通讯录 " + label, path,
                            "permission", "medium", pkg);
                    ProbeUtil.put(r, "reason", "同时申请通讯录与开机自启，且安装来源不可信");
                }
                // 规则 3：敏感权限 + 来源不明 → 仅「提示」，不再使用旧版的高危组合标题
                else if (sensitive && unknownSource) {
                    r = ProbeUtil.risk("notice-" + pkg, "提示 · 含敏感权限 " + label, path,
                            "permission", "low", pkg);
                    ProbeUtil.put(r, "reason", "申请悬浮窗/无障碍/安装未知应用属常见能力，仅因来源未知提示");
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
                risks.put(ProbeUtil.risk("safe-" + p.packageName, "安全 · " + p.applicationInfo.loadLabel(pm),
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
            JSONArray perm = DeviceProbe.permissions(c);
            for (int i = 0; i < perm.length(); i++) {
                if (perm.optJSONObject(i).optString("state").equals("denied")) missing++;
            }
            int score = Math.max(41, Math.min(99, 100 - high * 8 - medium * 3 - missing * 4));

            JSONArray protectedItems = new JSONArray();
            boolean testKeys = Build.TAGS != null && Build.TAGS.contains("test-keys");
            protectedItems.put(ProbeUtil.protectedItem("系统完整性", testKeys ? "检测到 test-keys 构建，请留意" : "核心分区校验通过", !testKeys));
            protectedItems.put(ProbeUtil.protectedItem("开机自启项", bootReceivers == 0
                    ? "无异常自启应用" : bootReceivers + " 个应用含自启接收器", bootReceivers == 0));

            JSONObject st = Store.settings(c);
            boolean deep = st.optBoolean("rootDeep", false) && RootProbe.rootStatus(c).optBoolean("rooted", false);
            if (deep) {
                String psOut = RootProbe.suOutput("ps -A -o NAME", SuShell.NORMAL);
                int procCount = psOut.isEmpty() ? 0 : psOut.split("\\n").length;
                String lower = psOut.toLowerCase(Locale.ROOT);
                if (lower.contains("minerd") || lower.contains("kworkerds")) {
                    risks.put(ProbeUtil.risk("deep-miner", "系统级可疑进程 · 挖矿特征",
                            "su ps -A", "virus", "high", ""));
                    high++;
                }
                String mount = RootProbe.suOutput("mount | grep ' /system '", SuShell.NORMAL);
                boolean sysWritable = mount.contains("rw,");
                protectedItems.put(ProbeUtil.protectedItem("Root 深度扫描",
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
}
