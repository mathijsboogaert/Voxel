package nl.voxel.lagwatch;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** Writes samples-YYYY-MM-DD.csv and events.csv on a background thread, so the main thread never waits on disk. */
public final class CsvLog {
    static final String SAMPLE_HEADER = "time,players,mspt_avg,mspt_p95,mspt_max,slow_ticks,freezes,ticks,mspt_1m,tps_1m,"
            + "chunks,chunks_by_world,entities,server_vd,vd_min,vd_avg,view_area,cap,lag_mentions,player_detail";
    static final String EVENT_HEADER = "time,type,player,mspt_last,mspt_1m,players,detail";

    private final Path dir;
    private final Logger logger;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LagWatch-log");
        t.setDaemon(true);
        return t;
    });

    public CsvLog(Path dir, Logger logger) {
        this.dir = dir;
        this.logger = logger;
    }

    public static String now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }

    public void sample(String line) {
        String day = Instant.now().atZone(ZoneOffset.UTC).toLocalDate().toString();
        append(dir.resolve("samples-" + day + ".csv"), SAMPLE_HEADER, line);
    }

    public void event(String type, String player, double msptLast, double mspt1m, int players, String detail) {
        String line = String.join(",", now(), type, player == null ? "" : player,
                fmt(msptLast), fmt(mspt1m), Integer.toString(players), quote(detail));
        append(dir.resolve("events.csv"), EVENT_HEADER, line);
    }

    static String fmt(double v) {
        if (Double.isNaN(v)) return "";
        return String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    static String quote(String s) {
        if (s == null || s.isEmpty()) return "";
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"").replace("\n", " ") + "\"";
        }
        return s;
    }

    private void append(Path file, String header, String line) {
        io.execute(() -> {
            try {
                Files.createDirectories(dir);
                boolean fresh = !Files.exists(file);
                String text = (fresh ? header + "\n" : "") + line + "\n";
                Files.writeString(file, text, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                logger.warning("Could not write " + file.getFileName() + ": " + e.getMessage());
            }
        });
    }

    public void close() {
        io.shutdown();
        try {
            io.awaitTermination(3, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
