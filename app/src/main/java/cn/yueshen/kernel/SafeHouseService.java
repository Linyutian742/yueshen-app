package cn.yueshen.kernel;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.IBinder;

/** 安全屋：前台服务持续守护 + 加速度计摇一摇紧急制动。 */
public class SafeHouseService extends Service implements SensorEventListener {
    public static final String ACTION_START = "cn.yueshen.kernel.HOUSE_START";
    public static final String ACTION_STOP = "cn.yueshen.kernel.HOUSE_STOP";
    public static final String ACTION_SELF_DESTRUCT = "cn.yueshen.kernel.HOUSE_BOOM";
    public static final String ACTION_SHAKE = "cn.yueshen.kernel.SHAKE";

    private SensorManager sm;
    private long lastShake = 0;
    private static volatile boolean running = false;

    public static boolean isRunning() { return running; }

    @Override
    public void onCreate() {
        super.onCreate();
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(a) || ACTION_SELF_DESTRUCT.equals(a)) {
            if (ACTION_SELF_DESTRUCT.equals(a)) {
                Store.putS(this, Store.KEY_HOUSE_HANDLED, "[]");
                Store.putI(this, "blocked", 0);
            }
            stopHouse();
            return START_NOT_STICKY;
        }
        if (!running) {
            Store.putL(this, Store.KEY_HOUSE_START, System.currentTimeMillis());
            startForeground(9001, Notify.foreground(this, Store.i(this, "blocked", 0)));
            if (sm != null) {
                Sensor acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if (acc != null) sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME);
            }
            running = true;
            // 快照含多次 su 与 dd 读取 boot 分区，绝不能在 onStartCommand 的主线程做（会 ANR 被系统杀）
            final Context app = getApplicationContext();
            new Thread(() -> {
                try { SystemSnapshot.entering(app); } catch (Exception ignored) {}
            }, "ys-house-snapshot").start();
            SafeHouseGuard.start(this);
            Store.log(this, "权限", "安全屋已启动，开始持续守护（脚本守卫 + 反勒索 + 快照）");
        }
        return START_STICKY;
    }

    private void stopHouse() {
        running = false;
        SafeHouseGuard.stop();
        if (sm != null) try { sm.unregisterListener(this); } catch (Exception ignored) {}
        Store.putL(this, Store.KEY_HOUSE_START, 0);
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) {}
        stopSelf();
        Store.log(this, "权限", "安全屋已停止");
    }

    @Override
    public void onDestroy() {
        running = false;
        if (sm != null) try { sm.unregisterListener(this); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;
        float x = e.values[0], y = e.values[1], z = e.values[2];
        double g = Math.sqrt(x * x + y * y + z * z) - SensorManager.GRAVITY_EARTH;
        if (g > 11 && System.currentTimeMillis() - lastShake > 1500) {
            lastShake = System.currentTimeMillis();
            Store.log(this, "拦截", "检测到剧烈晃动，已进入紧急制动模式");
            sendBroadcast(new Intent(ACTION_SHAKE).setPackage(getPackageName()));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {}
}
