package cn.yueshen.kernel.update;
import cn.yueshen.kernel.BuildConfig;

/** 更新源集中配置。
 *  OWNER / REPO / VERSION / CF_BASE 由 app/build.gradle 的 buildConfigField 注入；
 *  MIRRORS 为内置兜底列表，连不上 GitHub 时逐个探测，也可用 update.json 里的 mirrors 覆盖。 */
public final class UpdateConfig {
    private UpdateConfig() {}

    public static final String OWNER = BuildConfig.UPDATE_OWNER;
    public static final String REPO = BuildConfig.UPDATE_REPO;
    public static final String VERSION = BuildConfig.UPDATE_VERSION;
    public static final int VERSION_CODE = BuildConfig.UPDATE_VERSION_CODE;
    public static final String BRANCH = BuildConfig.UPDATE_BRANCH;

    /** Cloudflare R2/Pages 公开域名；为空表示未启用 Cloudflare 直连源。 */
    public static final String CF_BASE = trimSlash(BuildConfig.UPDATE_CF_BASE);
    /** 探测顺序里代表「Cloudflare 直连源」的特殊标记。 */
    public static final String CF_TOKEN = "@cloudflare";

    /** GitHub 官方主源：版本清单在仓库的 update/update.json，APK 放在 GitHub Releases。 */
    public static final String RAW_JSON =
            "https://raw.githubusercontent.com/" + OWNER + "/" + REPO + "/" + BRANCH + "/update/update.json";
    public static final String RELEASES_API =
            "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest";
    public static final String RELEASES_PAGE =
            "https://github.com/" + OWNER + "/" + REPO + "/releases";

    /** Cloudflare 直连源：由 CI 上传的同一份清单，但 apk 字段已指向 R2 公开域。 */
    public static final String CF_RAW_JSON = CF_BASE.isEmpty() ? "" : CF_BASE + "/update.json";
    public static final String CF_CLEAN_RULES = CF_BASE.isEmpty() ? "" : CF_BASE + "/clean-rules.json";

    /** 国内可直连的 GitHub 前缀代理；把原始 https 链接完整拼在后面即可。
     *  顺序即探测优先级。2026-12 实测可用为主，随时可在 update.json 里下发新列表。 */
    public static final String[] MIRRORS = {
            "https://gh-proxy.com/",
            "https://ghproxy.net/",
            "https://hub.gitmirror.com/",
            "https://gh.llkk.cc/",
            "https://moeyy.cn/gh-proxy/",
            "https://ghproxy.homeboyc.cn/"
    };

    /** 该源的版本清单地址。Cloudflare 直连源用 R2 上的清单，其余用镜像前缀拼 GitHub 清单。 */
    public static String sourceUrl(String source) {
        if (CF_TOKEN.equals(source)) return CF_RAW_JSON;
        return withMirror(source, RAW_JSON);
    }

    /** 把 GitHub 原始链接包上镜像前缀；空前缀表示直连。Cloudflare 源不套前缀。 */
    public static String withMirror(String mirror, String rawUrl) {
        if (mirror == null || mirror.isEmpty() || CF_TOKEN.equals(mirror)) return rawUrl;
        String m = mirror.endsWith("/") ? mirror : mirror + "/";
        return m + rawUrl;
    }

    public static String sourceName(String mirror) {
        if (CF_TOKEN.equals(mirror)) {
            if (CF_BASE.isEmpty()) return "Cloudflare 直连源";
            try { return "Cloudflare 直连源 · " + new java.net.URL(CF_BASE).getHost(); }
            catch (Exception e) { return "Cloudflare 直连源"; }
        }
        if (mirror == null || mirror.isEmpty()) return "GitHub 官方源";
        try {
            java.net.URL u = new java.net.URL(mirror);
            return "国内镜像 · " + u.getHost();
        } catch (Exception e) { return "国内镜像"; }
    }

    private static String trimSlash(String s) {
        if (s == null) return "";
        String t = s.trim();
        while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }
}
