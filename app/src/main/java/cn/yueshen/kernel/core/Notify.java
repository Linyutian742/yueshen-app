package cn.yueshen.kernel.core;
import cn.yueshen.kernel.MainActivity;
import cn.yueshen.kernel.R;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public final class Notify {
    public static final String CHANNEL = "ys_guard";
    private Notify() {}

    public static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL,
                c.getString(R.string.guard_channel), NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription(c.getString(R.string.guard_channel_desc));
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
    }

    public static void send(Context c, int id, String title, String text) {
        try {
            ensureChannel(c);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Intent i = new Intent(c, MainActivity.class);
            i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, id, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new android.app.Notification.Builder(c, CHANNEL)
                    : new android.app.Notification.Builder(c);
            b.setSmallIcon(R.drawable.ic_stat_shield)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setWhen(System.currentTimeMillis());
            nm.notify(id, b.build());
        } catch (Exception ignored) {}
    }

    /** 安全屋常驻通知，供前台服务使用。 */
    public static android.app.Notification foreground(Context c, long blocked) {
        ensureChannel(c);
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra("open", "house");
        PendingIntent pi = PendingIntent.getActivity(c, 9001, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new android.app.Notification.Builder(c, CHANNEL)
                : new android.app.Notification.Builder(c);
        return b.setSmallIcon(R.drawable.ic_stat_shield)
                .setContentTitle(c.getString(R.string.guard_running))
                .setContentText("已持续守护 · 累计拦截 " + blocked + " 次")
                .setContentIntent(pi)
                .setOngoing(true)
                .setWhen(System.currentTimeMillis())
                .build();
    }
}
