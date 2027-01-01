package cn.yueshen.kernel.guard;
import cn.yueshen.kernel.ScanEngine;
import cn.yueshen.kernel.core.Store;
import cn.yueshen.kernel.probe.SuShell;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;

/** 扫描本机 sh 脚本，识别 rm/dd/格式化/重挂载/覆写系统分区等危险指令。
 *  非 Root 只能看外部存储与本应用目录；Root 下通过只读 su 命令枚举系统侧脚本。 */
public final class ShScanner {
    private ShScanner() {}

    /** 危险指令规则：命中即视为高危（只做静态文本匹配，不执行脚本）。 */
    private static final String[][] DANGER = {
            {"rm -rf", "递归强制删除", "critical"},
            {"rm -fr", "递归强制删除", "critical"},
            {"rm -r ", "递归删除", "high"},
            {"rm -f ", "强制删除", "high"},
            {"dd if=", "块设备直写", "critical"},
            {"mkfs", "格式化文件系统", "critical"},
            {"wipe ", "擦除分区", "critical"},
            {"format ", "格式化", "critical"},
            {"mount -o remount,rw /system", "重挂载系统分区为可写", "critical"},
            {"mount -o rw,remount /system", "重挂载系统分区为可写", "critical"},
            {"mount -o remount,rw /", "重挂载根分区为可写", "critical"},
            {"chmod 777 /system", "开放系统分区权限", "critical"},
            {"chmod -R 777 /", "递归开放根目录权限", "critical"},
            {"setenforce 0", "关闭 SELinux", "critical"},
            {"insmod ", "加载内核模块", "high"},
            {"rmmod ", "卸载内核模块", "high"},
            {"> /dev/block/", "直写块设备", "critical"},
            {"flash_image", "刷写镜像", "critical"},
            {"erase_image", "擦除镜像", "critical"},
            {"reboot recovery", "强制进恢复模式", "high"},
            {"pm uninstall", "静默卸载应用", "high"},
            {"settings put secure", "改写系统安全设置", "high"},
            {"am force-stop", "强制停止应用", "medium"},
            {"input keyevent", "模拟按键（锁机常见）", "medium"},
            {"uiautomator", "自动化点击（锁机常见）", "medium"},
            {"device_admin", "激活设备管理器（锁机常见）", "high"},
            {"lockNow", "立即锁屏（锁机常见）", "high"},
    };

    /** 判定某脚本是否"修改系统文件"：命中系统路径写入类指令。 */
    private static final String[] SYSTEM_WRITE = {
            "/dev/block/", "flash_image", "erase_image", "dd if=", "mount -o remount",
            "setenforce", "rm -rf /system", "rm -rf /vendor", "rm -rf /data", "rm -rf /boot",
            "insmod ", "mkfs", "> /system", ">> /system", "> /vendor", ">> /vendor",
            "> /product", ">> /product"
    };
    /** 通用写入命令，必须同时出现系统路径才算命中，避免 echo / cp 等正常用法误报。 */
    private static final String[] GENERIC_WRITE = {
            "cp ", "mv ", "tee ", "sed -i", "echo ", "cat >", ">", ">>", "chmod ", "chown "
    };
    private static final String[] SYSTEM_PATH = {
            "/system", "/vendor", "/product", "/boot", "/dev/block", "/init.rc", "/sepolicy"
    };

    public static JSONObject scan(Context c) {
        JSONObject out = new JSONObject();
        JSONArray files = new JSONArray();
        int scanned = 0, dangerous = 0, systemTouch = 0;
        boolean rooted = ScanEngine.rootStatus(c).optBoolean("rooted", false);
        Set<String> paths = collect(c, rooted);
        for (String path : paths) {
            String text = readLimited(path);
            if (text == null) continue;
            scanned++;
            JSONArray hits = new JSONArray();
            String level = "";
            for (String[] rule : DANGER) {
                if (text.toLowerCase(java.util.Locale.ROOT).contains(rule[0].toLowerCase(java.util.Locale.ROOT))) {
                    JSONObject h = new JSONObject();
                    try {
                        h.put("cmd", rule[0]); h.put("desc", rule[1]); h.put("level", rule[2]);
                    } catch (Exception ignored) {}
                    hits.put(h);
                    if (rule[2].equals("critical")) level = "critical";
                    else if (rule[2].equals("high") && !level.equals("critical")) level = "high";
                    else if (level.isEmpty()) level = rule[2];
                }
            }
            boolean sys = touchesSystem(text);
            if (sys) systemTouch++;
            if (hits.length() > 0 || sys) {
                if (hits.length() > 0) dangerous++;
                JSONObject f = new JSONObject();
                try {
                    f.put("path", path);
                    f.put("size", new File(path).length());
                    f.put("level", hits.length() > 0 ? level : "medium");
                    f.put("hits", hits);
                    f.put("systemTouch", sys);
                    f.put("preview", firstLine(text));
                } catch (Exception ignored) {}
                files.put(f);
            }
        }
        try {
            out.put("ok", true);
            out.put("rooted", rooted);
            out.put("scannedCount", scanned);
            out.put("dangerCount", dangerous);
            out.put("systemTouchCount", systemTouch);
            out.put("files", files);
            out.put("scope", rooted ? "已 Root：外部存储 + 应用私有目录 + 系统侧脚本" : "未 Root：仅外部存储与应用私有目录");
            Store.putS(c, "sh_last_scan", files.toString());
        } catch (Exception ignored) {}
        return out;
    }

    /** 收集待扫描的 .sh 路径（不递归进系统分区全量，控制耗时）。 */
    private static Set<String> collect(Context c, boolean rooted) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        String[] roots = {
                c.getExternalFilesDir(null) != null ? c.getExternalFilesDir(null).getAbsolutePath() : "",
                "/sdcard", "/storage/emulated/0", "/sdcard/Download", "/sdcard/Documents",
                "/sdcard/DCIM", "/data/local/tmp"
        };
        for (String root : roots) {
            if (root == null || root.isEmpty()) continue;
            walk(new File(root), set, 0, 4000);
        }
        if (rooted) {
            // 只读枚举，绝不执行任何脚本
            // 不加 head，避免 find 收到 SIGPIPE 后与 waitFor 互相等待；由 SuShell 的输出上限和超时兜底
            String listing = ScanEngine.suOutput(
                    "find /data/local/tmp /data/adb /sdcard /system/bin /vendor/bin -maxdepth 3 -type f -name '*.sh' 2>/dev/null",
                    SuShell.NORMAL);
            for (String line : listing.split("\n")) {
                String p = line.trim();
                if (p.endsWith(".sh")) set.add(p);
            }
        }
        return set;
    }

    private static void walk(File dir, Set<String> out, int depth, int cap) {
        if (out.size() >= cap || depth > 6 || dir == null || !dir.isDirectory() || !dir.canRead()) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (out.size() >= cap) return;
            if (f.isDirectory()) walk(f, out, depth + 1, cap);
            else if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".sh")) out.add(f.getAbsolutePath());
        }
    }

    private static String readLimited(String path) {
        try {
            File f = new File(path);
            if (!f.isFile() || !f.canRead() || f.length() > 512 * 1024) return null;
            byte[] b = Files.readAllBytes(f.toPath());
            return new String(b, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Root 枚举出来的系统侧路径普通进程读不到，用只读 su 再试一次
            String t = ScanEngine.suOutput("head -c 65536 '" + path.replace("'", "'\\''") + "'",
                    SuShell.NORMAL);
            return t.isEmpty() ? null : t;
        }
    }

    static boolean touchesSystem(String text) {
        String low = text.toLowerCase(java.util.Locale.ROOT);
        for (String k : SYSTEM_WRITE) if (low.contains(k.toLowerCase(java.util.Locale.ROOT))) return true;
        boolean sys = false;
        for (String p : SYSTEM_PATH) if (low.contains(p)) { sys = true; break; }
        if (sys) for (String w : GENERIC_WRITE) if (low.contains(w)) return true;
        return false;
    }

    private static String firstLine(String s) {
        for (String l : s.split("\n")) {
            String t = l.trim();
            if (!t.isEmpty() && !t.startsWith("#")) return t.length() > 120 ? t.substring(0, 120) : t;
        }
        return "";
    }

    /** 白名单：用户放行过的脚本不再重复弹窗。 */
    public static boolean isAllowed(Context c, String path) {
        return Store.arr(c, "sh_allow").toString().contains(JSONObject.quote(path));
    }

    public static void allow(Context c, String path) {
        JSONArray a = Store.arr(c, "sh_allow");
        for (int i = 0; i < a.length(); i++) if (path.equals(a.optString(i, ""))) return;
        a.put(path); Store.arr(c, "sh_allow", a);
        Store.log(c, "拦截", "SH 脚本已放行：" + path);
    }

    public static void unallow(Context c, String path) {
        JSONArray a = Store.arr(c, "sh_allow"), b = new JSONArray();
        for (int i = 0; i < a.length(); i++) if (!path.equals(a.optString(i, ""))) b.put(a.opt(i));
        Store.arr(c, "sh_allow", b);
    }
}
