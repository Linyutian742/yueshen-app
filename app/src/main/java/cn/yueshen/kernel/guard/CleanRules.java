package cn.yueshen.kernel.guard;
import cn.yueshen.kernel.core.Store;
import cn.yueshen.kernel.update.UpdateChecker;
import cn.yueshen.kernel.update.UpdateConfig;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.Locale;

/** 清理规则引擎：按「分类规则 + 路径白名单 + 用户二次确认」工作，规则可从本仓库下载更新。
 *
 *  重要边界：规则是本工程自带的开源 JSON 格式（update/clean-rules.json），
 *  仅扫描缓存/临时/残留目录，不复制任何第三方 App 的私有规则库，也不删除用户媒体与系统文件。 */
public final class CleanRules {
    private CleanRules() {}
    private static final String KEY_RULES = "clean_rules";
    private static final String RULE_URL =
            "https://raw.githubusercontent.com/" + UpdateConfig.OWNER + "/" + UpdateConfig.REPO + "/"
                    + UpdateConfig.BRANCH + "/update/clean-rules.json";

    /** 绝不允许规则指向的路径（防止下载到恶意/错误规则时误删）。 */
    private static final String[] FORBIDDEN = {
            "/system", "/vendor", "/product", "/boot", "/data/data", "/data/app",
            "/sdcard/DCIM", "/sdcard/Pictures", "/sdcard/Movies", "/sdcard/Music",
            "/sdcard/Download", "/storage/emulated/0/DCIM", "/storage/emulated/0/Pictures",
            "/storage/emulated/0/Movies", "/storage/emulated/0/Music"
    };

    private static JSONArray builtin() {
        JSONArray a = new JSONArray();
        a.put(rule("app_cache", "应用缓存", "本应用与 WebView 产生的缓存",
                new String[]{"@cache", "@files/cache"}, new String[]{".tmp", ".log", ".cache"}, "safe"));
        a.put(rule("apk_residue", "安装包残留", "下载目录里的临时安装包",
                new String[]{"@files/Download"}, new String[]{".apk.tmp", ".download", ".part"}, "careful"));
        a.put(rule("sh_temp", "脚本临时文件", "脚本执行留下的临时输出",
                new String[]{"@files/tmp", "/data/local/tmp"}, new String[]{".tmp", ".out", ".bak"}, "careful"));
        a.put(rule("log_files", "日志文件", "本应用运行日志与崩溃记录",
                new String[]{"@files"}, new String[]{".log"}, "safe"));
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject r = a.optJSONObject(i);
            try { r.put("origin", "内置"); } catch (Exception ignored) {}
            out.put(r);
        }
        return out;
    }

    private static JSONObject rule(String id, String title, String desc, String[] dirs,
                                   String[] suffix, String level) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("title", title); o.put("desc", desc); o.put("level", level);
            JSONArray d = new JSONArray(); for (String x : dirs) d.put(x); o.put("dirs", d);
            JSONArray sf = new JSONArray(); for (String x : suffix) sf.put(x); o.put("suffix", sf);
        } catch (Exception ignored) {}
        return o;
    }

    public static JSONObject get(Context c) {
        JSONArray rules;
        try { rules = new JSONArray(Store.s(c, KEY_RULES, "")); }
        catch (Exception e) { rules = builtin(); }
        JSONObject out = new JSONObject();
        try {
            out.put("ok", true); out.put("rules", rules);
            out.put("url", RULE_URL);
            out.put("updatedAt", Store.s(c, "clean_rules_time", "未下载（使用内置规则）"));
            out.put("note", "规则为本工程自带的 JSON 配置，可从 GitHub 下载更新；只作用于缓存/临时目录，删除前需逐项确认。");
        } catch (Exception ignored) {}
        return out;
    }

    /** 复用已记录的可用源，按「Cloudflare → 上次成功 → 官方 → 镜像」直接下载，任一源成功即停。
     *  旧版会先跑一次全量更新探测（最坏 30 秒），点「下载规则」后界面长期停在「下载中…」。 */
    public static JSONObject download(Context c) {
        JSONObject out = new JSONObject();
        try {
            String body = "";
            String used = "";
            java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>();
            if (!UpdateConfig.CF_BASE.isEmpty()) candidates.add(UpdateConfig.CF_TOKEN);
            String last = Store.s(c, "update_last_source", "");
            if (!last.isEmpty()) candidates.add(last);
            candidates.add("");
            java.util.Collections.addAll(candidates, UpdateConfig.MIRRORS);
            int budget = 6;   // 最多 6 次 × 2.5s = 15s 上限，避免「下载规则」长时间无响应
            for (String m : candidates) {
                String url = UpdateConfig.CF_TOKEN.equals(m)
                        ? (UpdateConfig.CF_CLEAN_RULES.isEmpty() ? RULE_URL : UpdateConfig.CF_CLEAN_RULES)
                        : UpdateConfig.withMirror(m, RULE_URL);
                body = UpdateChecker.fetchText(url, 2500);
                if (body.startsWith("{")) { used = UpdateConfig.sourceName(m); break; }
                if (--budget <= 0) break;
            }
            if (!body.startsWith("{")) {
                out.put("ok", false); out.put("message", "规则下载失败，所有更新源均未返回有效规则文件；当前仍使用内置规则。");
                return out;
            }
            JSONObject j = new JSONObject(body);
            JSONArray rules = j.optJSONArray("rules");
            if (rules == null || rules.length() == 0) {
                out.put("ok", false); out.put("message", "规则文件缺少 rules 字段，已忽略"); return out;
            }
            JSONArray safe = new JSONArray();
            int skipped = 0;
            for (int i = 0; i < rules.length(); i++) {
                JSONObject r = rules.optJSONObject(i);
                if (r == null || !valid(r)) { skipped++; continue; }
                r.put("origin", "已下载"); safe.put(r);
            }
            if (safe.length() == 0) { out.put("ok", false); out.put("message", "下载的规则全部被安全校验拒绝"); return out; }
            Store.putS(c, KEY_RULES, safe.toString());
            Store.putS(c, "clean_rules_time", android.text.format.DateFormat.format(
                    "yyyy-MM-dd HH:mm", System.currentTimeMillis()).toString());
            Store.log(c, "清理", "清理规则已下载 · " + used + " · " + safe.length() + " 条");
            out.put("ok", true); out.put("count", safe.length()); out.put("skipped", skipped);
            out.put("source", used); out.put("rules", safe);
            out.put("message", "已下载 " + safe.length() + " 条清理规则（来源：" + used + "），" +
                    (skipped > 0 ? "已拦截 " + skipped + " 条不安全规则" : "全部通过安全校验"));
        } catch (Exception e) {
            try { out.put("ok", false); out.put("message", "规则解析失败：" + e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    /** 规则安全校验：只接受缓存/临时目录，路径不在禁用列表里，且必须有后缀白名单。 */
    private static boolean valid(JSONObject r) {
        JSONArray dirs = r.optJSONArray("dirs"), sf = r.optJSONArray("suffix");
        if (dirs == null || dirs.length() == 0 || sf == null || sf.length() == 0) return false;
        for (int i = 0; i < dirs.length(); i++) {
            String d = dirs.optString(i, "");
            if (d.isEmpty()) return false;
            String low = d.toLowerCase(Locale.ROOT);
            for (String f : FORBIDDEN) if (low.startsWith(f.toLowerCase(Locale.ROOT))) return false;
            if (!(d.startsWith("@") || low.startsWith("/data/local/tmp"))) return false;
        }
        return true;
    }

    /** 只扫描并列出候选文件，不删除任何东西。 */
    public static JSONObject scan(Context c, String ruleId) {
        JSONObject out = new JSONObject();
        JSONArray items = new JSONArray();
        long total = 0;
        JSONObject r = find(c, ruleId);
        if (r == null) { try { out.put("ok", false); out.put("message", "未找到规则"); } catch (Exception ignored) {} return out; }
        JSONArray dirs = r.optJSONArray("dirs"), sf = r.optJSONArray("suffix");
        for (int i = 0; i < dirs.length(); i++) {
            File f = resolve(c, dirs.optString(i, ""));
            if (f == null || !f.isDirectory()) continue;
            File[] fs = f.listFiles(); if (fs == null) continue;
            for (File ch : fs) {
                if (!ch.isFile() || !ch.canRead()) continue;
                String n = ch.getName().toLowerCase(Locale.ROOT);
                boolean hit = false;
                for (int k = 0; k < sf.length(); k++) if (n.endsWith(sf.optString(k, "").toLowerCase(Locale.ROOT))) hit = true;
                if (!hit) continue;
                JSONObject it = new JSONObject();
                try {
                    it.put("path", ch.getAbsolutePath()); it.put("size", ch.length());
                    it.put("name", ch.getName());
                } catch (Exception ignored) {}
                items.put(it); total += ch.length();
            }
        }
        try {
            out.put("ok", true); out.put("ruleId", ruleId); out.put("title", r.optString("title"));
            out.put("level", r.optString("level", "careful"));
            out.put("items", items); out.put("count", items.length()); out.put("size", total);
            out.put("message", "共 " + items.length() + " 个候选，需逐项确认后才会删除");
        } catch (Exception ignored) {}
        return out;
    }

    /** 必须显式传入用户选中的路径，才会执行删除；且再次做路径安全校验。 */
    public static JSONObject clean(Context c, String ruleId, JSONArray selected) {
        long freed = 0; int n = 0;
        JSONObject r = find(c, ruleId);
        if (r == null || selected == null) return result(false, 0, 0, "规则或选中项无效");
        for (int i = 0; i < Math.min(selected.length(), 200); i++) {
            String p = selected.optString(i, "");
            if (p.isEmpty()) continue;
            File f = new File(p);
            // 二次防线：删除目标必须落在允许的解析目录内
            boolean inside = false;
            JSONArray dirs = r.optJSONArray("dirs");
            for (int k = 0; k < dirs.length(); k++) {
                File base = resolve(c, dirs.optString(k, ""));
                if (base != null && f.getAbsolutePath().startsWith(base.getAbsolutePath() + File.separator)) inside = true;
            }
            if (!inside || !f.isFile()) continue;
            long sz = f.length();
            if (f.delete()) { freed += sz; n++; }
        }
        Store.log(c, "清理", "规则清理完成 · " + r.optString("title") + " · " + n + " 个文件");
        return result(true, freed, n, "已清理 " + n + " 个文件");
    }

    private static JSONObject result(boolean ok, long freed, int n, String msg) {
        JSONObject o = new JSONObject();
        try { o.put("ok", ok); o.put("freed", freed); o.put("count", n); o.put("message", msg); } catch (Exception ignored) {}
        return o;
    }

    private static JSONObject find(Context c, String id) {
        JSONArray a = get(c).optJSONArray("rules");
        if (a == null) return null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject r = a.optJSONObject(i);
            if (r != null && id.equals(r.optString("id", "")) && valid(r)) return r;
        }
        return null;
    }

    /** @cache / @files/xxx 只能解析到本应用私有目录，杜绝跨应用清理。 */
    private static File resolve(Context c, String token) {
        if (token.startsWith("@cache")) return c.getCacheDir();
        if (token.startsWith("@files")) {
            String sub = token.substring("@files".length()).replaceFirst("^/", "");
            return sub.isEmpty() ? c.getFilesDir() : new File(c.getFilesDir(), sub);
        }
        if (token.startsWith("/data/local/tmp")) return new File("/data/local/tmp");
        return null;
    }
}
