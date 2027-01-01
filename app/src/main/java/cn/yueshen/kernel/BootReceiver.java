package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Scheduler;
import cn.yueshen.kernel.core.Store;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 开机后恢复定时扫描计划。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Scheduler.apply(c);
        if (Store.l(c, Store.KEY_HOUSE_START, 0) > 0) {
            Intent i = new Intent(c, SafeHouseService.class).setAction(SafeHouseService.ACTION_START);
            try {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
            } catch (Exception e) {
                Store.log(c, "权限", "开机恢复安全屋被系统限制，下次打开 App 时恢复");
            }
        }
    }
}
