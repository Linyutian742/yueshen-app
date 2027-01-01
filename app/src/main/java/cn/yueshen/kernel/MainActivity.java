package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Scheduler;
import cn.yueshen.kernel.core.Store;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private KernelBridge bridge;
    private BroadcastReceiver shakeReceiver;
    /** 供后台闹钟判断 App 是否在前台（前台由「每次打开检测」负责）。 */
    static volatile boolean isForeground = false;
    /** 当前前台实例，供安全屋守卫把实时事件推给 WebView（退出时置空）。 */
    static volatile MainActivity current;
    /** 首次 resume 由前端 boot 负责检测，之后每次回到前台再触发一次。 */
    private boolean firstResume = true;
    /** 进程级缓存内联 HTML：冷启动只读一次 assets，二次打开 Activity 零 IO、零字符串拼接。 */
    private static volatile String cachedHtml = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#F4F7F9"));
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setSupportZoom(false);
        s.setTextZoom(100);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setDefaultTextEncodingName("UTF-8");
        web.setWebViewClient(new WebViewClient());
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);

        bridge = new KernelBridge(this);
        web.addJavascriptInterface(bridge, "AndroidBridge");
        // 显式以 UTF-8 读取 assets 并内联成一个 HTML，再用 UTF-8 交给 WebView。
        // 直接 loadUrl(file:///android_asset/index.html) 时，外部 .js/.css 会被 WebView
        // 按 Latin-1 解码，中文全部变乱码，且外部脚本里的中文常量与桥接字符串不一致。
        try {
            String html = cachedHtml;
            if (html == null) {
                // 预构建的单文件外壳：1 次 IO、0 次字符串拼接。
                // shell.html 缺失时才回落到逐资源内联（buildHtml），保证永远不会白屏。
                try { html = readAsset("shell.html"); }
                catch (Exception ignored) { html = buildHtml(); }
                cachedHtml = html;
            }
            web.loadDataWithBaseURL("file:///android_asset/", html,
                    "text/html", "UTF-8", null);
        } catch (Exception e) {
            // 不退回 loadUrl(file:///android_asset/index.html)：那条路径仍会让外部脚本乱码
            web.loadDataWithBaseURL(null,
                    "<meta charset=\"utf-8\"><div style=\"padding:24px;font-family:sans-serif\">"
                            + "界面资源读取失败，请重启应用。</div>",
                    "text/html", "UTF-8", null);
        }

        current = this;
        // 通知渠道 / 定时扫描 / 后台每小时更新检测都是 AlarmManager 与系统服务调用，
        // 放在 onCreate 主线程会拖慢首帧。全部挪到单条后台线程，界面先出。
        new Thread(() -> {
            try { Notify.ensureChannel(MainActivity.this); } catch (Exception ignored) {}
            try { Scheduler.apply(MainActivity.this); } catch (Exception ignored) {}
            try { Scheduler.applyHourlyUpdateCheck(MainActivity.this); } catch (Exception ignored) {}
        }, "ys-boot-init").start();

        shakeReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { emit("YS._event('shake')"); }
        };
        IntentFilter f = new IntentFilter(SafeHouseService.ACTION_SHAKE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(shakeReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(shakeReceiver, f);

        handleIntent(getIntent());
    }

    /** 以 UTF-8 精确读取 assets，绝不依赖平台默认编码。 */
    private String readAsset(String name) throws java.io.IOException {
        java.io.InputStream in = getAssets().open(name);
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** 把 CSS/JS 内联进单文件 HTML，避免 file:// 外部资源的编码歧义。 */
    private String buildHtml() throws java.io.IOException {
        String html = readAsset("index.html");
        html = html.replace("<link rel=\"stylesheet\" href=\"style.css\">",
                "<style>\n" + readAsset("style.css") + "\n</style>");
        String[] names = {"icons.js", "app.js", "logic.js"};
        for (String name : names) {
            html = html.replace("<script src=\"" + name + "\"></script>",
                    "<script>\n" + readAsset(name) + "\n</script>");
        }
        return html;
    }

    void emit(String js) {
        runOnUiThread(() -> {
            try { web.evaluateJavascript(js, null); } catch (Exception ignored) {}
        });
    }

    boolean openIntent(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) { return false; }
    }

    void pickFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, 1001);
        } catch (Exception ignored) {}
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 1001 && res == RESULT_OK && data != null && data.getData() != null) {
            JSONObject o = new JSONObject();
            try { o.put("uri", data.getData().toString()); } catch (Exception ignored) {}
            emit("YS._event('file',JSON.parse(" + KernelBridge.asciiQuote(o.toString()) + "))");
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        Store.log(this, "权限", "系统权限申请结果已返回");
        emit("YS._event('resume')");
    }

    @Override
    protected void onResume() {
        super.onResume();
        isForeground = true;
        emit("YS._event('resume')");
        // 冷启动那一次由前端 boot 触发（页面一定已就绪）；从后台回到前台时在这里补一次
        if (firstResume) firstResume = false;
        else web.postDelayed(() -> emit("YS._event('autoupdate')"), 700);
    }

    @Override
    protected void onPause() {
        super.onPause();
        isForeground = false;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i == null || !"house".equals(i.getStringExtra("open"))) return;
        web.postDelayed(() -> emit("YS._event('open',{\"page\":\"house\"})"), 900);
    }

    @Override
    public void onBackPressed() {
        try {
            web.evaluateJavascript("YS.onBack()", value -> {
                if (!"true".equals(value)) finish();
            });
        } catch (Exception e) { finish(); }
    }

    @Override
    protected void onDestroy() {
        if (shakeReceiver != null) try { unregisterReceiver(shakeReceiver); } catch (Exception ignored) {}
        if (current == this) current = null;
        super.onDestroy();
    }

    /** 原生侧把实时安全事件推给前端；payload 走 asciiQuote，中文不会乱码。 */
    public static void fire(String event, JSONObject data) {
        MainActivity a = current;
        if (a == null) return;
        try {
            a.emit("YS._event(" + KernelBridge.asciiQuote(event) + ",JSON.parse("
                    + KernelBridge.asciiQuote(data == null ? "{}" : data.toString()) + "))");
        } catch (Exception ignored) {}
    }
}
