package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Scheduler;
import cn.yueshen.kernel.update.UpdateChecker;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 后台每小时一次的更新检测（由 Scheduler.applyHourlyUpdateCheck 注册的闹钟触发）。 */
public class UpdateCheckReceiver extends BroadcastReceiver {
    public static final String ACTION = "cn.yueshen.kernel.UPDATE_CHECK";

    @Override
    public void onReceive(Context c, Intent intent) {
        if (MainActivity.isForeground) return;   // 前台由「每次打开检测」负责，避免重复
        // 全量探测含多次网络请求，必须离开主线程；goAsync 保证进程在请求期间存活
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try { UpdateChecker.checkAndNotify(c.getApplicationContext()); }
            catch (Exception ignored) {}
            finally { pr.finish(); }
        }, "ys-update-check").start();
    }
}
