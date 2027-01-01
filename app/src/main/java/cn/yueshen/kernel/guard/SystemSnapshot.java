package cn.yueshen.kernel.guard;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;
import cn.yueshen.kernel.ScanEngine;
import cn.yueshen.kernel.probe.SuShell;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.security.MessageDigest;
import java.util.Locale;

/** 关键系统数据快照：每次进入安全屋做一次只读备份与比对。
 *
 *  安全红线（务必知悉）：本模块**只读**，绝不把任何内容写回 boot / 基带 / 动态分区。
 *  Root 下写回 boot 或 modem 分区一旦出错会直接变砖，因此检测到变更只做
 *  「阻止 + 通知 + 提供备份文件位置与手动还原指引」，由用户在 recovery/fastboot 自行决定。 */
public final class SystemSnapshot {
    private SystemSnapshot() {}
    private static final String KEY_SNAPSHOT = "system_snapshot";
    private static final String KEY_BACKUP_DIR = "system_backup_dir";

    private static final String[] CRITICAL = {
            "/system/build.prop", "/system/bin/sh", "/system/etc/hosts",
            "/vendor/build.prop", "/init.rc", "/sepolicy", "/system/framework/framework.jar"
    };

    /** 只读快照：内核/基带/构建指纹 + 关键只读文件哈希 + boot 分区镜像复制（仅当可定位且已 Root）。
     *  旧版每项都单独 su（最多 13 次、每次 2 秒），Root 下几乎必然读不到东西；
     *  现在合并成 3 次调用并分级超时，每步的真实结果都写进 snapshot 便于排查。 */
    public static JSONObject capture(Context c) {
        JSONObject s = new JSONObject();
        try {
            boolean rooted = ScanEngine.rootStatus(c).optBoolean("rooted", false);
            s.put("at", android.text.format.DateFormat.format("yyyy-MM-dd HH:mm:ss",
                    System.currentTimeMillis()).toString());
            s.put("rooted", rooted);

            // 一次 su 拿全部属性，带标签输出，避免空值导致行错位
            SuShell.Result pr = SuShell.run(
                    "echo YS_FINGERPRINT:$(getprop ro.build.fingerprint);"
                    + "echo YS_BASEBAND:$(getprop gsm.version.baseband);"
                    + "echo YS_BASEBAND2:$(getprop ro.boot.baseband);"
                    + "echo YS_BOOTLOADER:$(getprop ro.bootloader);"
                    + "echo YS_KERNEL:$(uname -r);"
                    + "echo YS_SELINUX:$(getenforce 2>/dev/null)", SuShell.NORMAL);
            java.util.Map<String, String> kv = parseTagged(pr.out);
            s.put("fingerprint", kv.get("YS_FINGERPRINT"));
            String bb = kv.get("YS_BASEBAND");
            if (bb == null || bb.isEmpty()) bb = kv.get("YS_BASEBAND2");
            s.put("baseband", bb == null ? "" : bb);
            s.put("bootloader", kv.get("YS_BOOTLOADER"));
            s.put("kernel", kv.get("YS_KERNEL"));
            s.put("selinux", kv.get("YS_SELINUX"));
            s.put("probeProps", pr.toJson());

            // 一次 su 算全部关键文件哈希
            StringBuilder cmd = new StringBuilder("sha256sum");
            for (String p : CRITICAL) cmd.append(' ').append(p);
            cmd.append(" 2>/dev/null");
            SuShell.Result hr = rooted ? SuShell.run(cmd.toString(), SuShell.NORMAL) : null;
            java.util.Map<String, String> hashes = parseHashes(hr == null ? "" : hr.out);
            JSONArray files = new JSONArray();
            for (String p : CRITICAL) {
                String h = hashes.get(p);
                JSONObject f = new JSONObject();
                f.put("path", p);
                f.put("sha256", h == null ? "" : h);
                f.put("exists", h != null);
                files.put(f);
            }
            s.put("criticalFiles", files);
            if (hr != null) s.put("probeHashes", hr.toJson());

            // boot 分区镜像：只 dd 读出来存到本应用私有目录，绝不 dd 写回
            JSONObject boot = new JSONObject();
            boot.put("attempted", rooted);
            if (rooted) {
                SuShell.Result lr = SuShell.run(
                        "for p in /dev/block/by-name/boot /dev/block/bootdevice/by-name/boot; do "
                                + "[ -e \"$p\" ] && readlink -f \"$p\" && break; done", SuShell.FAST);
                String dev = firstDev(lr.out);
                boot.put("device", dev);
                boot.put("probeLocate", lr.toJson());
                if (!dev.isEmpty()) {
                    File dir = new File(c.getFilesDir(), "system_backup");
                    if (!dir.exists()) dir.mkdirs();
                    File backup = new File(dir, "boot.img.bak");
                    File cur = new File(dir, "boot.current.img");
                    // HEAVY 超时：复制几十 MB 的 boot 镜像，旧版 2 秒必定截断
                    SuShell.Result dr = SuShell.run(
                            "dd if=" + dev + " of=" + cur.getAbsolutePath() + " bs=4096 2>/dev/null",
                            SuShell.HEAVY);
                    boot.put("probeDd", dr.toJson());
                    String curHash = cur.exists() ? fileSha256(cur) : "";
                    if (!backup.exists() && !curHash.isEmpty()) copyFile(cur, backup);
                    if (backup.exists()) {
                        boot.put("backedUp", true);
                        boot.put("backupPath", backup.getAbsolutePath());
                        boot.put("size", backup.length());
                        boot.put("backupSha256", fileSha256(backup));
                        boot.put("sha256", curHash);
                        Store.putS(c, KEY_BACKUP_DIR, dir.getAbsolutePath());
                    } else boot.put("backedUp", false);
                } else boot.put("backedUp", false);
            } else boot.put("backedUp", false);
            s.put("boot", boot);
            s.put("note", "快照只读；检测到变更会阻止并提示，但不会自动写回分区（避免变砖）。");
        } catch (Exception e) {
            try { s.put("error", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
        }
        return s;
    }

    private static java.util.Map<String, String> parseTagged(String out) {
        java.util.LinkedHashMap<String, String> m = new java.util.LinkedHashMap<>();
        if (out == null) return m;
        for (String line : out.split("\n")) {
            int c = line.indexOf(':');
            if (c < 0) continue;
            String k = line.substring(0, c).trim();
            if (k.startsWith("YS_")) m.put(k, line.substring(c + 1).trim());
        }
        return m;
    }

    private static java.util.Map<String, String> parseHashes(String out) {
        java.util.LinkedHashMap<String, String> m = new java.util.LinkedHashMap<>();
        if (out == null) return m;
        for (String line : out.split("\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2 && parts[0].length() == 64) m.put(parts[parts.length - 1], parts[0]);
        }
        return m;
    }

    private static String firstDev(String out) {
        if (out == null || out.isEmpty()) return "";
        String p = out.trim().split("\n")[0].trim();
        return p.startsWith("/dev/") ? p : "";
    }

    /** 进入安全屋时调用：与上次快照比对，返回变更列表。 */
    public static JSONObject entering(Context c) {
        JSONObject out = new JSONObject();
        JSONObject now = capture(c);
        JSONArray changes = new JSONArray();
        try {
            String prev = Store.s(c, KEY_SNAPSHOT, "");
            JSONObject old = prev.isEmpty() ? null : new JSONObject(prev);
            if (old != null) {
                String[] keys = {"kernel", "baseband", "bootloader", "fingerprint", "selinux"};
                for (String k : keys) {
                    String a = old.optString(k, ""), b = now.optString(k, "");
                    if (!a.isEmpty() && !b.isEmpty() && !a.equals(b)) {
                        JSONObject ch = new JSONObject();
                        ch.put("item", k); ch.put("from", a); ch.put("to", b);
                        changes.put(ch);
                    }
                }
                JSONArray of = old.optJSONArray("criticalFiles"), nf = now.optJSONArray("criticalFiles");
                if (of != null && nf != null) for (int i = 0; i < nf.length(); i++) {
                    JSONObject n = nf.optJSONObject(i); if (n == null || !n.optBoolean("exists")) continue;
                    String p = n.optString("path"), h = n.optString("sha256");
                    for (int j = 0; j < of.length(); j++) {
                        JSONObject o = of.optJSONObject(j);
                        if (o != null && p.equals(o.optString("path")) && o.optBoolean("exists")
                                && !h.equals(o.optString("sha256", ""))) {
                            JSONObject ch = new JSONObject();
                            ch.put("item", p); ch.put("from", o.optString("sha256", "")); ch.put("to", h);
                            changes.put(ch);
                        }
                    }
                }
                JSONObject ob = old.optJSONObject("boot"), nb = now.optJSONObject("boot");
                if (ob != null && nb != null && ob.optBoolean("backedUp") && nb.optBoolean("backedUp")) {
                    String base = nb.optString("backupSha256", ""), cur = nb.optString("sha256", "");
                    if (!base.isEmpty() && !cur.isEmpty() && !base.equals(cur)) {
                        JSONObject ch = new JSONObject();
                        ch.put("item", "boot 分区镜像"); ch.put("from", base); ch.put("to", cur);
                        changes.put(ch);
                    }
                }
            }
            Store.putS(c, KEY_SNAPSHOT, now.toString());
            out.put("ok", true);
            out.put("first", old == null);
            out.put("changed", changes.length() > 0);
            out.put("changes", changes);
            out.put("snapshot", now);
            out.put("backupDir", Store.s(c, KEY_BACKUP_DIR, new File(c.getFilesDir(), "system_backup").getAbsolutePath()));
            if (changes.length() > 0) {
                Store.log(c, "拦截", "进入安全屋检测到 " + changes.length() + " 处关键系统数据变更，已阻止并提示");
                Notify.send(c, 3007, "悦神内核 · 关键系统数据变更",
                        "检测到 " + changes.length() + " 处变化，已阻止自动还原；请在安全屋查看备份位置");
            }
        } catch (Exception e) {
            try { out.put("ok", false); out.put("message", String.valueOf(e.getMessage())); } catch (Exception ignored) {}
        }
        return out;
    }

    public static JSONObject info(Context c) {
        JSONObject o = new JSONObject();
        try {
            String s = Store.s(c, KEY_SNAPSHOT, "");
            o.put("ok", true);
            o.put("snapshot", s.isEmpty() ? new JSONObject() : new JSONObject(s));
            o.put("backupDir", Store.s(c, KEY_BACKUP_DIR, new File(c.getFilesDir(), "system_backup").getAbsolutePath()));
            o.put("restoreNote", "还原必须由你在 fastboot / recovery 下手动完成："
                    + "本应用不会写回 boot、基带或任何系统分区，避免误操作变砖。");
        } catch (Exception ignored) {}
        return o;
    }

    private static void copyFile(File from, File to) {
        try (java.io.InputStream in = new java.io.FileInputStream(from);
             java.io.OutputStream out = new java.io.FileOutputStream(to)) {
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        } catch (Exception ignored) {}
    }

    private static String fileSha256(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            java.io.InputStream in = new java.io.FileInputStream(f);
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) > 0) md.update(b, 0, n);
            in.close();
            StringBuilder sb = new StringBuilder();
            for (byte x : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", x & 0xff));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
}
