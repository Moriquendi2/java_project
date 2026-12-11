/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.recovery;

import java.time.Duration;
import java.util.concurrent.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import mia.parking.core.ParkingControlService;

/** Periodic timeout checks and cache checkpoints, independent of any Swing page.
 * 中文：定期检查超时并备份运行缓存，不依赖正在显示的 Swing 页面。
 */
public final class CacheBackupTask implements AutoCloseable {
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "mia-cache-backup"); thread.setDaemon(true); return thread;
    });

    /** Starts periodic checkpoints at the requested real-time interval.
     * 中文：按给定的真实时间间隔启动检查点任务。
     */
    public CacheBackupTask(ParkingControlService service, Duration interval) {
        if (interval.isNegative() || interval.isZero()) throw new IllegalArgumentException("Backup interval must be positive.");
        worker.scheduleWithFixedDelay(() -> {
            try { service.processEmployeeMonthlyBills(); }
            catch (RuntimeException failure) { Logger.getLogger(CacheBackupTask.class.getName()).log(Level.SEVERE,"Monthly collection failed",failure); }
            try { service.checkTimeouts(); service.saveSnapshot(); }
            catch (RuntimeException failure) { Logger.getLogger(CacheBackupTask.class.getName())
                    .log(Level.SEVERE, "Parking checkpoint failed", failure); }
        }, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Stops and joins the old writer before a layout/context is replaced.
     * 中文：替换布局或上下文前，停止并等待旧快照写入线程结束。
     */
    @Override public void close() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(5, TimeUnit.SECONDS)) {
                worker.shutdownNow();
                throw new IllegalStateException("The previous backup is still finishing; try again shortly.");
            }
        } catch (InterruptedException failure) {
            worker.shutdownNow(); Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping the cache writer.", failure);
        }
    }
}
