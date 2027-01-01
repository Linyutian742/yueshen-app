package cn.yueshen.kernel.update;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 更新检测：全量探测 GitHub 官方源与每一个国内镜像，从可用的源里选响应最快的完成检查与下载。 */
public final class UpdateChecker {
    private static final int TIMEOUT = 6000;         // 官方源 / 上次成功源 超时
    private static final int MIRROR_TIMEOUT = 4000;  // 镜像逐个探测时的单源超时，控制全量总耗时
    private static final int MAX_BYTES = 256 * 1024;
    private static final String KEY_LAST_SOURCE = "update_last_source";
    private static final String KEY_EXTRA_MIRRORS = "update_extra_mirrors";
    private static final String KEY_BG_RESULT = "update_bg_result";

    private UpdateChecker() {}

    /** @param forceMirror true = 跳过官方源，但仍把每一个镜像站都检测一遍 */
    public static JSONObject check(Context c, boolean forceMirror) {
        JSONObject out = new JSONObject();
        try {
            String[] mirrors = allMirrors(c);
            java.util.List<String> order = new java.util.ArrayList<>();
            // 配了 Cloudflare 域名就作为首选直连源（国内可直连，无需代理）
            if (!UpdateConfig.CF_BASE.isEmpty()) order.add(UpdateConfig.CF_TOKEN);
            String last = Store.s(c, KEY_LAST_SOURCE, "");
            if (!forceMirror && !last.isEmpty() && !order.contains(last)) order.add(last);
            if (!forceMirror) order.add("");   // 空串 = GitHub 官方直连
            for (String m : mirrors) if (!order.contains(m)) order.add(m);
            return checkOrder(c, order);
        } catch (Exception e) {
            try { out.put("ok", false); out.put("message", "检测异常：" + e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    /** 后台每小时调用：全量检测，发现新版本发通知，并把结果缓存供前台角标读取。 */
    public static void checkAndNotify(Context c) {
        JSONObject r = check(c, false);
        try {
            Store.putS(c, KEY_BG_RESULT, r.toString());
            if (r.optBoolean("hasUpdate", false)) {
                Notify.send(c, 3006, "悦神内核 · 发现新版本 v" + r.optString("latest", ""),
                        "已检测 " + r.optInt("totalCount", 0) + " 个更新源，点此打开检查更新");
            }
        } catch (Exception ignored) {}
    }

    public static String cachedBackgroundResult(Context c) {
        return Store.s(c, KEY_BG_RESULT, "");
    }

    /** 按给定顺序把每一个源都真实探测一遍（不再首个成功即停），选响应最快且返回合法清单的源。 */
    static JSONObject checkOrder(Context c, java.util.List<String> order) {
        JSONObject out = new JSONObject();
        JSONArray tried = new JSONArray();
        try {
            out.put("checked", true);
            out.put("current", UpdateConfig.VERSION);
            out.put("currentCode", UpdateConfig.VERSION_CODE);
            out.put("checkedAt", android.text.format.DateFormat.format(
                    "yyyy-MM-dd HH:mm", System.currentTimeMillis()).toString());

            long wallStart = System.currentTimeMillis();
            java.util.List<Probe> good = new java.util.ArrayList<>();
            java.util.List<String> goodMirrors = new java.util.ArrayList<>();
            java.util.List<Long> goodLatency = new java.util.ArrayList<>();
            java.util.List<Integer> goodTriedIdx = new java.util.ArrayList<>();

            // 串行探测 8 个源最坏 6+6×4=30 秒，界面像卡死。改为并发执行「每一个源仍都检测」，
            // 总耗时收敛到最慢那个源的超时（约 6~9 秒），记录顺序仍按 order 排列。
            int n = order.size();
            java.util.concurrent.ExecutorService pool =
                    java.util.concurrent.Executors.newFixedThreadPool(Math.min(Math.max(n, 1), 8));
            java.util.List<java.util.concurrent.Future<Probe>> futures = new java.util.ArrayList<>();
            try {
                for (String m : order) {
                    final String mm = m;
                    futures.add(pool.submit(() -> fetch(UpdateConfig.sourceUrl(mm),
                            (mm.isEmpty() || UpdateConfig.CF_TOKEN.equals(mm)) ? TIMEOUT : MIRROR_TIMEOUT)));
                }
                long deadline = wallStart + TIMEOUT + 3000L;
                for (int i = 0; i < n; i++) {
                    String m = order.get(i);
                    Probe p;
                    long ms;
                    try {
                        long remain = Math.max(200L, deadline - System.currentTimeMillis());
                        p = futures.get(i).get(remain, java.util.concurrent.TimeUnit.MILLISECONDS);
                        ms = p.latencyMs;
                    } catch (java.util.concurrent.TimeoutException te) {
                        futures.get(i).cancel(true);
                        p = new Probe(); p.ok = false; p.error = "探测超时";
                        ms = System.currentTimeMillis() - wallStart;
                    } catch (Exception e) {
                        p = new Probe(); p.ok = false;
                        p.error = e.getClass().getSimpleName() + ":" + String.valueOf(e.getMessage());
                        ms = System.currentTimeMillis() - wallStart;
                    }
                    JSONObject t = new JSONObject();
                    t.put("source", UpdateConfig.sourceName(m));
                    t.put("mirror", m);
                    t.put("ok", p.ok);
                    t.put("latencyMs", ms);
                    if (!p.ok) t.put("error", p.error);
                    tried.put(t);
                    if (p.ok) { good.add(p); goodMirrors.add(m); goodLatency.add(ms); goodTriedIdx.add(tried.length() - 1); }
                }
            } finally {
                pool.shutdownNow();
            }

            int total = order.size();
            int available = good.size();
            out.put("tried", tried);
            out.put("totalCount", total);
            out.put("availableCount", available);
            out.put("totalMs", System.currentTimeMillis() - wallStart);
            out.put("allProbed", true);

            // 全量探测后选响应最快的可用源（并列时保持原顺序）
            int best = -1;
            long bestMs = Long.MAX_VALUE;
            for (int i = 0; i < available; i++) {
                if (goodLatency.get(i) < bestMs) { bestMs = goodLatency.get(i); best = i; }
            }
            String winner = best < 0 ? null : goodMirrors.get(best);
            JSONObject remote = best < 0 ? null : good.get(best).json;
            long latency = best < 0 ? 0 : bestMs;
            if (best >= 0) {
                Object ft = tried.opt(goodTriedIdx.get(best));
                if (ft instanceof JSONObject) ((JSONObject) ft).put("fastest", true);
            }

            if (winner == null) {
                out.put("ok", false);
                out.put("message", "已逐个检测全部 " + total + " 个更新源（含 GitHub 官方与所有国内镜像），均无法连接。"
                        + "请检查网络后点「切换镜像重试」。");
                Store.log(c, "权限", "更新检测失败：全量探测 " + total + " 个源均不可达");
                return out;
            }

            Store.putS(c, KEY_LAST_SOURCE, winner);
            Store.putS(c, "update_expected_sha", remote.optString("sha256", ""));
            JSONArray rm = remote.optJSONArray("mirrors");
            if (rm != null && rm.length() > 0) Store.putS(c, KEY_EXTRA_MIRRORS, rm.toString());

            String latest = remote.optString("version", UpdateConfig.VERSION).replaceFirst("^v", "");
            int latestCode = remote.optInt("versionCode", 0);
            boolean hasUpdate = compare(latest, UpdateConfig.VERSION) > 0
                    || (latestCode > 0 && latestCode > UpdateConfig.VERSION_CODE);

            out.put("ok", true);
            out.put("source", UpdateConfig.sourceName(winner));
            out.put("sourceUrl", UpdateConfig.sourceUrl(winner));
            out.put("mirror", winner);
            out.put("mirrorUsed", !winner.isEmpty());
            out.put("fastest", true);
            out.put("latencyMs", latency);
            out.put("latest", latest);
            out.put("hasUpdate", hasUpdate);
            out.put("publishedAt", remote.optString("publishedAt", ""));
            out.put("changelog", remote.optJSONArray("changelog"));
            out.put("releasesPage", UpdateConfig.RELEASES_PAGE);
            String apk = remote.optString("apk", "");
            if (!apk.isEmpty()) out.put("apkUrl", UpdateConfig.CF_TOKEN.equals(winner)
                    ? apk : UpdateConfig.withMirror(winner, apk));
            out.put("message", (hasUpdate
                    ? "发现新版本 v" + latest
                    : "当前已是最新版本（v" + UpdateConfig.VERSION + "）")
                    + " · 已检测 " + total + " 个源，可用 " + available + " 个，选用最快的 "
                    + UpdateConfig.sourceName(winner));
            Store.log(c, "权限", "更新检测成功 · 全量 " + total + " 源 / 可用 " + available
                    + " · 最快 " + UpdateConfig.sourceName(winner) + " " + latency + "ms · "
                    + (hasUpdate ? "有新版本" : "已是最新"));
        } catch (Exception e) {
            try { out.put("ok", false); out.put("message", "检测异常：" + e.getMessage()); } catch (Exception ignored) {}
        }
        return out;
    }

    private static String[] allMirrors(Context c) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        java.util.Collections.addAll(set, UpdateConfig.MIRRORS);
        try {
            JSONArray extra = new JSONArray(Store.s(c, KEY_EXTRA_MIRRORS, "[]"));
            for (int i = 0; i < extra.length(); i++) {
                String s = extra.optString(i, "");
                if (s.startsWith("https://")) set.add(s);
            }
        } catch (Exception ignored) {}
        return set.toArray(new String[0]);
    }

    private static class Probe {
        boolean ok; String error = ""; JSONObject json; long latencyMs;
    }

    private static Probe fetch(String urlStr) { return fetch(urlStr, TIMEOUT); }

    /** 供清理规则下载复用：GET 一个文本资源，失败返回空串。 */
    public static String fetchText(String urlStr, int timeout) {
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(timeout); conn.setReadTimeout(timeout);
            conn.setInstanceFollowRedirects(true); conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "YueShenKernel/" + UpdateConfig.VERSION + " (Android)");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) { conn.disconnect(); return ""; }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) { bos.write(buf, 0, n); if (bos.size() > MAX_BYTES) break; }
            in.close(); conn.disconnect();
            return new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8).trim();
        } catch (Exception e) { return ""; }
    }

    /** 真实 HTTP GET + JSON 校验，防止代理返回错误页却被当成成功。 */
    private static Probe fetch(String urlStr, int timeout) {
        Probe p = new Probe();
        long t0 = System.currentTimeMillis();
        HttpURLConnection conn = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(timeout);
            conn.setReadTimeout(timeout);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/json, text/plain, */*");
            conn.setRequestProperty("User-Agent", "YueShenKernel/" + UpdateConfig.VERSION + " (Android)");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                p.error = "HTTP " + code;
                return p;
            }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > MAX_BYTES) { p.error = "响应过大"; return p; }
            }
            in.close();
            String body = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8).trim();
            if (!body.startsWith("{")) { p.error = "返回内容非 JSON"; return p; }
            JSONObject j = new JSONObject(body);
            if (!j.has("version")) { p.error = "缺少 version 字段"; return p; }
            p.json = j; p.ok = true;
        } catch (java.net.SocketTimeoutException e) {
            p.error = "连接超时";
        } catch (Exception e) {
            p.error = e.getClass().getSimpleName() + ":" + String.valueOf(e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
            p.latencyMs = System.currentTimeMillis() - t0;
        }
        return p;
    }

    /** 语义化版本比较，返回 1/0/-1；非数字段按 0 处理。 */
    static int compare(String a, String b) {
        int[] x = nums(a), y = nums(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int l = i < x.length ? x[i] : 0, r = i < y.length ? y[i] : 0;
            if (l > r) return 1;
            if (l < r) return -1;
        }
        return 0;
    }

    private static int[] nums(String v) {
        String[] parts = String.valueOf(v).replaceFirst("^v", "").split("[.\\-]");
        int[] r = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { r[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", "")); }
            catch (Exception e) { r[i] = 0; }
        }
        return r;
    }
}
