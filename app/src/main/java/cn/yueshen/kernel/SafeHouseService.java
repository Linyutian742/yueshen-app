package cn.yueshen.kernel;
import cn.yueshen.kernel.core.Notify;
import cn.yueshen.kernel.core.Store;
import cn.yueshen.kernel.guard.SafeHouseGuard;
import cn.yueshen.kernel.guard.SystemSnapshot;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.IBinder;

/** 安全屋：前台服务持续守护 + 加速度计摇一摇紧急制动。
 *  三档灵敏度见 ShakeProfile，默认中等：必须「猛摇累计 5 秒以上」才触发，
 *  轻微晃动、放口袋、走路都不会误触发紧急制动。 */
public class SafeHouseService extends Service implements SensorEventListener {
    public static final String ACTION_START = "cn.yueshen.kernel.HOUSE_START";
    public static final String ACTION_STOP = "cn.yueshen.kernel.HOUSE_STOP";
    public static final String ACTION_SELF_DESTRUCT = "cn.yueshen.kernel.HOUSE_BOOM";
    public static final String ACTION_SHAKE = "cn.yueshen.kernel.SHAKE";
    public static final String ACTION_SET_SHAKE_MODE = "cn.yueshen.kernel.SHAKE_MODE";
    public static final String EXTRA_SHAKE_MODE = "mode";

    /** 灵敏度档位：阈值 / 需持续摇动时长 / 中断多久开始回退 / 回退倍率 / 触发后冷却。 */
    public static final class ShakeProfile {
        public final String key, label, desc;
        public final float threshold;
        public final long holdMs, gapMs, cooldownMs;
        public final float decay;
        ShakeProfile(String k, String l, String d, float t, long hold, long gap, float dc, long cd) {
            key = k; label = l; desc = d; threshold = t;
            holdMs = hold; gapMs = gap; decay = dc; cooldownMs = cd;
        }
    }
    /** 超级灵敏：摇一下就触发；中等（默认）：猛摇 5 秒以上；最不灵敏：疯狂猛摇 30 秒以上。 */
    public static final ShakeProfile[] PROFILES = {
        new ShakeProfile("super", "超级灵敏", "摇一下就触发", 11f, 0L, 0L, 0f, 1500L),
        new ShakeProfile("normal", "中等灵敏（默认）", "猛摇 5 秒以上触发", 13f, 5000L, 1200L, 2f, 8000L),
        new ShakeProfile("strict", "最不灵敏", "疯狂猛烈摇动 30 秒以上触发", 16f, 30000L, 900L, 4f, 20000L)
    };
    public static final String DEFAULT_MODE = "normal";

    public static ShakeProfile profile(String key) {
        for (ShakeProfile p : PROFILES) if (p.key.equals(key)) return p;
        return PROFILES[1];
    }
    public static String normalizeMode(String s) { return profile(s).key; }

    private SensorManager sm;
    private volatile ShakeProfile active = profile(DEFAULT_MODE);
    private long lastSampleMs = 0, lastActiveMs = 0, lastTriggerMs = 0;
    private long activeMs = 0;             // 连续（含短暂中断）有效摇动的累计毫秒
    private static volatile boolean running = false;

    public static boolean isRunning() { return running; }

    @Override
    public void onCreate() {
        super.onCreate();
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        applyMode(Store.s(this, Store.KEY_SHAKE_MODE, DEFAULT_MODE));
    }

    /** 切换档位时清零累计，避免用旧档位的进度触发新档位。 */
    private void applyMode(String key) {
        active = profile(key);
        activeMs = 0; lastActiveMs = 0; lastSampleMs = 0;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_SET_SHAKE_MODE.equals(a)) {
            String m = normalizeMode(intent == null ? DEFAULT_MODE : intent.getStringExtra(EXTRA_SHAKE_MODE));
            Store.putS(this, Store.KEY_SHAKE_MODE, m);
            applyMode(m);
            return START_STICKY;
        }
        if (ACTION_STOP.equals(a) || ACTION_SELF_DESTRUCT.equals(a)) {
            if (ACTION_SELF_DESTRUCT.equals(a)) {
                Store.putS(this, Store.KEY_HOUSE_HANDLED, "[]");
                Store.putI(this, "blocked", 0);
            }
            stopHouse();
            return START_NOT_STICKY;
        }
        if (!running) {
            applyMode(Store.s(this, Store.KEY_SHAKE_MODE, DEFAULT_MODE));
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
            Store.log(this, "权限", "安全屋已启动，摇一摇灵敏度：" + active.label);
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
        if (e.sensor == null || e.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;
        float x = e.values[0], y = e.values[1], z = e.values[2];
        double g = Math.sqrt(x * x + y * y + z * z) - SensorManager.GRAVITY_EARTH;
        long now = System.currentTimeMillis();
        long dt = lastSampleMs == 0 ? 0 : Math.min(120L, Math.max(0L, now - lastSampleMs));
        lastSampleMs = now;
        ShakeProfile p = active;

        if (g > p.threshold) {
            activeMs += dt;
            lastActiveMs = now;
        } else if (p.gapMs > 0 && now - lastActiveMs > p.gapMs) {
            // 停摇后按倍率回退：零星晃几下没法攒够 5 秒 / 30 秒
            activeMs = Math.max(0L, activeMs - Math.round(dt * p.decay));
        }
        if (activeMs >= p.holdMs && now - lastTriggerMs > p.cooldownMs) {
            lastTriggerMs = now;
            activeMs = 0;
            Store.log(this, "拦截", "检测到" + (p.key.equals("super") ? "晃动" : "持续剧烈晃动")
                    + "（" + p.label + "），已进入紧急制动模式");
            sendBroadcast(new Intent(ACTION_SHAKE).setPackage(getPackageName()));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {}
}
