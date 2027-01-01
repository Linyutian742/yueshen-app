package cn.yueshen.kernel.core;
import cn.yueshen.kernel.AlarmReceiver;
import cn.yueshen.kernel.MainActivity;
import cn.yueshen.kernel.UpdateCheckReceiver;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONObject;

import java.util.Calendar;

/** 按扫描设置中的时间注册真实的定时任务。 */
public final class Scheduler {
    private Scheduler() {}

    public static void apply(Context c) {
        JSONObject s = Store.settings(c);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        Intent i = new Intent(c, AlarmReceiver.class).setAction("cn.yueshen.kernel.SCAN");
        PendingIntent pi = PendingIntent.getBroadcast(c, 7001, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (am == null) return;
        if (!s.optBoolean("scheduled", true)) { am.cancel(pi); return; }
        String[] hm = s.optString("scheduleTime", "09:00").split(":");
        int h = 9, m = 0;
        try { h = Integer.parseInt(hm[0]); m = Integer.parseInt(hm[1]); } catch (Exception ignored) {}
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, h);
        cal.set(Calendar.MINUTE, m);
        cal.set(Calendar.SECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
        }
    }

    /** App 在后台时每 1 小时全量检测一次更新；前台由 MainActivity 的打开检测负责。 */
    public static void applyHourlyUpdateCheck(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(c, UpdateCheckReceiver.class).setAction(UpdateCheckReceiver.ACTION);
        PendingIntent pi = PendingIntent.getBroadcast(c, 7002, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 3600000L, 3600000L, pi);
        } catch (Exception ignored) {}
    }
}
