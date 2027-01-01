package cn.yueshen.kernel.probe;

import org.json.JSONObject;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/** 统一的 su 执行层（底层重构核心）。
 *
 *  旧实现的三个致命问题：
 *  1) 用普通 String[] 数组在守护线程与调用线程之间传结果，没有 happens-before，
 *     join 超时后读取不保证可见，JIT 下可能永远拿到空串；
 *  2) 所有命令一律 2 秒超时，find / sha256sum / dd 这类稍重的只读命令必然被截断；
 *  3) 只读 stdout 不读 stderr，stderr 缓冲写满时 waitFor() 死锁，线程只增不减。
 *
 *  现在：Future.get 提供 happens-before；超时可配置且按命令分级；
 *  redirectErrorStream 合并两路输出杜绝死锁；超时后 destroyForcibly 回收进程。
 *  全程只执行调用方传入的只读命令，不内置任何写分区操作。 */
public final class SuShell {
    private SuShell() {}

    public static final int FAST = 5000;     // id / getprop 一类
    public static final int NORMAL = 10000;  // find / ps / sha256sum
    public static final int HEAVY = 30000;   // dd 读取 boot 分区镜像

    private static final int MAX_OUTPUT = 512 * 1024;
    private static final ExecutorService POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "ys-su");
        t.setDaemon(true);
        return t;
    });

    public static final class Result {
        public final boolean ok;
        public final boolean timedOut;
        public final String out;
        public final String error;
        public final long ms;
        Result(boolean ok, boolean timedOut, String out, String error, long ms) {
            this.ok = ok; this.timedOut = timedOut; this.out = out; this.error = error; this.ms = ms;
        }
        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("ok", ok); o.put("timedOut", timedOut);
                o.put("out", out == null ? "" : out);
                o.put("error", error == null ? "" : error);
                o.put("ms", ms);
            } catch (Exception ignored) {}
            return o;
        }
    }

    /** 执行只读 shell 命令，带真实超时与进程回收。 */
    public static Result run(String cmd, int timeoutMs) {
        long t0 = System.currentTimeMillis();
        final AtomicReference<Process> ref = new AtomicReference<>();
        Future<Result> f = POOL.submit(() -> {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
            pb.redirectErrorStream(true);       // 合并 stderr，避免缓冲满导致 waitFor 死锁
            Process p = pb.start();
            ref.set(p);
            StringBuilder sb = new StringBuilder();
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (sb.length() > MAX_OUTPUT) break;
                    sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                }
            }
            int exit;
            try { exit = p.waitFor(); } catch (InterruptedException e) { p.destroyForcibly(); throw e; }
            finally { if (p.isAlive()) p.destroyForcibly(); }
            return new Result(exit == 0, false, sb.toString().trim(),
                    exit == 0 ? "" : "exit=" + exit, System.currentTimeMillis() - t0);
        });
        try {
            return f.get(Math.max(1000, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            f.cancel(true);
            Process p = ref.get();
            if (p != null) p.destroyForcibly();
            return new Result(false, true, "", "执行超时（" + timeoutMs + "ms）",
                    System.currentTimeMillis() - t0);
        } catch (InterruptedException e) {
            f.cancel(true);
            Thread.currentThread().interrupt();
            return new Result(false, false, "", "执行被中断", System.currentTimeMillis() - t0);
        } catch (Exception e) {
            f.cancel(true);
            Process p = ref.get();
            if (p != null) p.destroyForcibly();
            return new Result(false, false, "", e.getClass().getSimpleName() + ":"
                    + String.valueOf(e.getMessage()), System.currentTimeMillis() - t0);
        }
    }

    /** 真正验证是否拿到 uid 0，不靠 su 文件存在或 test-keys 猜测。 */
    public static boolean hasRoot() {
        Result r = run("id -u", FAST);
        String s = r.out.trim();
        return r.ok && (s.equals("0") || s.startsWith("uid=0"));
    }
}
