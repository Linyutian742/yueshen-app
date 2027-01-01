package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Scheduler;
import cn.yueshen.kernel.core.Store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONObject;

/** 到点真实执行本地规则扫描，并按设置发出扫描完成提醒。 */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        JSONObject r = ScanEngine.scanRisks(c);
        Store.log(c, "清理", "定时扫描完成 · " + r.optInt("scannedCount") + " 个应用");
        JSONObject s = Store.settings(c);
        if (s.optBoolean("notifyScan", true) && ScanEngine.notifications(c)) {
            int n = r.optInt("highCount") + r.optInt("mediumCount");
            Notify.send(c, 3002, "悦神内核 · 扫描完成",
                    n == 0 ? "未发现风险，设备状态良好" : "发现 " + n + " 项风险，点击查看");
        }
        Scheduler.apply(c); // 注册下一次
    }
}
