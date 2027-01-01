package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 安全护盾：识别恶意弹窗、自动跳过广告。
 * 只在本机读取界面文字并点击「跳过/关闭广告」，不点击授权、安装、支付类按钮，不上传任何数据。
 */
public class GuardAccessibilityService extends AccessibilityService {
    private static volatile GuardAccessibilityService instance;
    private long lastAction = 0;

    private static final String[] SKIP_WORDS = {
            "跳过广告", "跳过", "关闭广告", "关闭该广告", "跳过广告 ", "Skip Ad", "Skip Ads", "Skip"
    };
    private static final String[] RISK_WORDS = {
            "恭喜中奖", "中奖通知", "领取红包", "手机已中毒", "病毒警告", "立即领取", "勒索", "支付解冻"
    };

    public static boolean isConnected() { return instance != null; }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Store.log(this, "权限", "无障碍服务已连接，安全护盾开始工作");
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (instance == null || event == null) return;
        String mode = Store.s(this, Store.KEY_SHIELD, "normal");
        if (mode.equals("off")) return;
        if (System.currentTimeMillis() - lastAction < 500) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        try {
            List<AccessibilityNodeInfo> nodes = new ArrayList<>();
            collect(root, nodes, 0);
            String pkg = event.getPackageName() == null ? "" : event.getPackageName().toString();
            for (AccessibilityNodeInfo n : nodes) {
                CharSequence t = n.getText();
                CharSequence d = n.getContentDescription();
                String text = (t == null ? "" : t.toString()) + " " + (d == null ? "" : d.toString());
                if (text.trim().isEmpty()) continue;
                // 恶意弹窗：只记录并提醒，绝不代为点击
                for (String w : RISK_WORDS) {
                    if (text.contains(w)) {
                        lastAction = System.currentTimeMillis();
                        Store.putI(this, "blocked", Store.i(this, "blocked", 0) + 1);
                        Store.log(this, "拦截", "识别可疑弹窗「" + w + "」 · " + pkg);
                        if (Store.settings(this).optBoolean("notifyBlock", true) && ScanEngine.notifications(this)) {
                            Notify.send(this, 3001, "悦神内核 · 风险拦截提醒",
                                    "已识别可疑弹窗：" + w);
                        }
                        root.recycle();
                        return;
                    }
                }
                // 广告跳过：仅在普通/超强模式，且限定明确文案
                if (mode.equals("normal") || mode.equals("super")) {
                    for (String w : SKIP_WORDS) {
                        if (text.equals(w.trim()) || text.trim().equals(w.trim())
                                || text.trim().matches(".*" + w + "\\s*\\d*s?.*")) {
                            AccessibilityNodeInfo target = n.isClickable() ? n : clickableParent(n);
                            if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                                lastAction = System.currentTimeMillis();
                                Store.putI(this, "blocked", Store.i(this, "blocked", 0) + 1);
                                Store.log(this, "拦截", "自动跳过广告 · " + pkg);
                                root.recycle();
                                return;
                            }
                        }
                    }
                }
            }
            root.recycle();
        } catch (Exception ignored) {}
    }

    private void collect(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out, int depth) {
        if (node == null || depth > 24 || out.size() > 160) return;
        out.add(node);
        for (int i = 0; i < node.getChildCount(); i++) collect(node.getChild(i), out, depth + 1);
    }

    private AccessibilityNodeInfo clickableParent(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo p = n.getParent();
        int hop = 0;
        while (p != null && hop++ < 3) {
            if (p.isClickable()) return p;
            p = p.getParent();
        }
        return null;
    }

    @Override
    public void onInterrupt() {}

    public static void logManual(Context c, String text) { Store.log(c, "权限", text); }
}
