/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.time;

import java.time.Duration;
import java.time.Instant;
import mia.parking.core.port.Clock;

/** Shared adjustable clock for accelerated demonstrations.
 * 中文：提供支持倍率调节和单步推进的全系统模拟时钟。
 */
public final class SimulationClock implements Clock {
    private Instant baseTime;
    private long baseNanos = System.nanoTime();
    private double rate = 1.0;
    private final ThreadLocal<Instant> eventTime = new ThreadLocal<>();

    /** Starts a clock at normal real-time speed. 中文：创建正常速率的模拟时钟。 */
    public SimulationClock() {
        this(Instant.now());
        rate = 1;
    }

    /** Creates a paused clock at a reproducible instant. 中文：在固定时刻创建暂停时钟，便于复现实验。 */
    public SimulationClock(Instant initial) {
        baseTime = java.util.Objects.requireNonNull(initial);
        rate = 0;
    }

    /** Returns the current simulated instant. 中文：返回当前模拟时间。 */
    @Override
    public synchronized Instant now() {
        if (eventTime.get() != null) return eventTime.get();
        long elapsedNanos = System.nanoTime() - baseNanos;
        return baseTime.plusNanos((long) (elapsedNanos * rate));
    }

    /** Sets the simulated-time multiplier; zero pauses time. 中文：设置模拟时间倍率，零表示暂停。 */
    public synchronized void setRate(double newRate) {
        long elapsedNanos = System.nanoTime() - baseNanos;
        baseTime = baseTime.plusNanos((long) (elapsedNanos * rate));
        baseNanos = System.nanoTime();
        rate = Math.max(0, Math.min(newRate, 120));
    }

    /** Advances simulated time while paused. 中文：在暂停时手动推进模拟时间。 */
    public synchronized void advance(Duration duration) {
        if (rate == 0 && !duration.isNegative()) {
            baseTime = baseTime.plus(duration);
        }
    }

    /** Runs a due event at its scheduled instant without locking other modules.
     * 中文：仅在当前调度线程按事件计划时刻执行，避免单步跨越事件时累计时间漂移。
     */
    public void atTime(Instant instant, Runnable action) {
        Instant previous = eventTime.get();
        eventTime.set(instant);
        try {
            action.run();
        } finally {
            if (previous == null) eventTime.remove(); else eventTime.set(previous);
        }
    }

    /** Returns the current multiplier. 中文：读取当前模拟时间倍率。 */
    public synchronized double rate() {
        return rate;
    }

    /** Restores checkpoint time and pauses until the operator resumes the demonstration.
     * 中文：恢复检查点时间并暂停，等待操作员继续演示。
     */
    public synchronized void restore(Instant savedTime) {
        baseTime = java.util.Objects.requireNonNull(savedTime);
        baseNanos = System.nanoTime();
        rate = 0;
    }
}
