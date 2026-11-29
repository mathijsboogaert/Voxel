package nl.voxel.lagwatch;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * Measures every tick. Tick time is the work Paper reports for the tick; a freeze is the wall-clock gap
 * between two tick ends, so pauses between ticks (garbage collection, for one) count as well.
 */
public final class TickMonitor implements Listener {
    public record Freeze(long atMillis, double ms, boolean memoryCleanup) {}

    private final LagWatch plugin;
    private final List<GarbageCollectorMXBean> pauseCollectors = new ArrayList<>();

    /** Tick durations since the last sample. */
    private final List<Double> interval = new ArrayList<>();
    private int intervalFreezes;
    /** Last 200 tick durations (10 seconds). */
    private final double[] recent = new double[200];
    private int recentCount;
    private int recentPos;

    private final Deque<Freeze> freezes = new ArrayDeque<>();
    private long lastEndNanos;
    private long lastGcMillis;
    private long ticksSeen;
    private double lastTickMs;

    public TickMonitor(LagWatch plugin) {
        this.plugin = plugin;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            // Concurrent collectors run beside the server and don't pause it.
            if (!bean.getName().contains("Concurrent")) pauseCollectors.add(bean);
        }
        lastGcMillis = gcMillis();
    }

    private long gcMillis() {
        long total = 0;
        for (GarbageCollectorMXBean bean : pauseCollectors) {
            long t = bean.getCollectionTime();
            if (t > 0) total += t;
        }
        return total;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTickEnd(ServerTickEndEvent event) {
        long nowNanos = System.nanoTime();
        double work = event.getTickDuration();
        lastTickMs = work;
        ticksSeen++;

        interval.add(work);
        recent[recentPos] = work;
        recentPos = (recentPos + 1) % recent.length;
        if (recentCount < recent.length) recentCount++;

        long gcNow = gcMillis();
        long gcDelta = gcNow - lastGcMillis;
        lastGcMillis = gcNow;

        if (lastEndNanos != 0 && ticksSeen > 100) {
            double gap = (nowNanos - lastEndNanos) / 1_000_000.0;
            // A normal gap is 50 ms. A stall shows up either in the tick's own work or as extra gap.
            double length = Math.max(gap - 50.0, work);
            if (length >= plugin.settings().freezeTickMs) {
                boolean memory = gcDelta >= length * 0.4;
                Freeze f = new Freeze(System.currentTimeMillis(), length, memory);
                freezes.addLast(f);
                intervalFreezes++;
                plugin.onFreeze(f);
            }
        }
        lastEndNanos = nowNanos;

        long cutoff = System.currentTimeMillis() - 10 * 60_000L;
        while (!freezes.isEmpty() && freezes.peekFirst().atMillis() < cutoff) freezes.removeFirst();
    }

    public double lastTickMs() {
        return lastTickMs;
    }

    /** Average tick time over the last 10 seconds. */
    public double recentAverage() {
        if (recentCount == 0) return 0;
        double sum = 0;
        for (int i = 0; i < recentCount; i++) sum += recent[i];
        return sum / recentCount;
    }

    /** Freezes in the last 10 minutes, oldest first. */
    public List<Freeze> freezesLastTenMinutes() {
        return new ArrayList<>(freezes);
    }

    /** Stats since the last call, then starts a new interval: avg, p95, max, slow ticks, freezes, ticks. */
    public double[] drainInterval() {
        int n = interval.size();
        double[] out = new double[6];
        if (n > 0) {
            double[] sorted = new double[n];
            double sum = 0;
            int slow = 0;
            for (int i = 0; i < n; i++) {
                double v = interval.get(i);
                sorted[i] = v;
                sum += v;
                if (v > 50.0) slow++;
            }
            Arrays.sort(sorted);
            out[0] = sum / n;
            out[1] = sorted[Math.min(n - 1, (int) Math.ceil(n * 0.95) - 1)];
            out[2] = sorted[n - 1];
            out[3] = slow;
        }
        out[4] = intervalFreezes;
        out[5] = n;
        interval.clear();
        intervalFreezes = 0;
        return out;
    }
}
