package nl.voxel.lagwatch;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Everything from config.yml, read once per (re)load. */
public final class Settings {
    final boolean live;
    final int sampleSeconds;
    final int emptySampleMinutes;

    final List<Integer> steps = new ArrayList<>();
    final Map<String, Integer> worldMax = new HashMap<>();
    final int minPlayers;
    final double downMspt;
    final int downSeconds;
    final double upMspt;
    final double calmMinutes;
    final double relapseMinutes;
    final double maxCalmMinutes;
    final int warningSeconds;

    final String noticeWarning, noticeLowered, noticeRestored, noticeJoin, noticeFooter;

    final boolean chatEnabled;
    final List<Pattern> words = new ArrayList<>();

    final boolean checkEnabled;
    final int playerCooldown;
    final int publicCooldown;
    final List<Double> tTps, tTick, tFreezes, tMemory, tChunks, tPing, tSpread, tEntities;
    final double elytraFast;
    final Map<String, String> verdicts = new HashMap<>();

    final double freezeTickMs;
    final int lookbackSeconds;
    final int minTeleportChunks;

    Settings(FileConfiguration c) {
        live = c.getBoolean("live", true);
        sampleSeconds = Math.max(1, c.getInt("sample-seconds", 10));
        emptySampleMinutes = c.getInt("empty-sample-minutes", 5);

        for (Object o : c.getList("view-distance.steps", List.of(32, 24, 16))) {
            if (o instanceof Number n) steps.add(Math.max(2, Math.min(32, n.intValue())));
        }
        if (steps.isEmpty()) steps.add(10);
        ConfigurationSection wm = c.getConfigurationSection("view-distance.world-max");
        if (wm != null) {
            for (String key : wm.getKeys(false)) worldMax.put(key, Math.max(2, Math.min(32, wm.getInt(key))));
        }
        minPlayers = c.getInt("view-distance.min-players", 3);
        downMspt = c.getDouble("view-distance.step-down.mspt", 45);
        downSeconds = c.getInt("view-distance.step-down.sustained-seconds", 60);
        upMspt = c.getDouble("view-distance.step-up.mspt", 30);
        calmMinutes = c.getDouble("view-distance.step-up.calm-minutes", 10);
        relapseMinutes = c.getDouble("view-distance.backoff.relapse-minutes", 5);
        maxCalmMinutes = c.getDouble("view-distance.backoff.max-calm-minutes", 60);
        warningSeconds = Math.max(0, c.getInt("view-distance.warning-seconds", 10));

        noticeWarning = c.getString("notices.warning", "");
        noticeLowered = c.getString("notices.lowered", "");
        noticeRestored = c.getString("notices.restored", "");
        noticeJoin = c.getString("notices.join", "");
        noticeFooter = c.getString("notices.footer", "");

        chatEnabled = c.getBoolean("chat.enabled", true);
        for (String w : c.getStringList("chat.words")) {
            try {
                words.add(Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + w + ")(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE));
            } catch (Exception ignored) {
                // a broken pattern is skipped
            }
        }

        checkEnabled = c.getBoolean("lag-check.enabled", true);
        playerCooldown = c.getInt("lag-check.player-cooldown-seconds", 60);
        publicCooldown = c.getInt("lag-check.public-cooldown-seconds", 60);
        tTps = limits(c, "tps", 19.8, 19.5, 18.0, 15.0);
        tTick = limits(c, "tick-ms", 25, 35, 45, 50);
        tFreezes = limits(c, "freezes", 0, 1, 2, 4);
        tMemory = limits(c, "memory-percent", 70, 80, 88, 94);
        tChunks = limits(c, "new-chunks", 20, 80, 200, 400);
        tPing = limits(c, "ping", 50, 100, 150, 250);
        tSpread = limits(c, "ping-spread", 10, 25, 50, 100);
        tEntities = limits(c, "entities", 150, 300, 450, 700);
        elytraFast = c.getDouble("lag-check.elytra-fast-speed", 25);
        ConfigurationSection v = c.getConfigurationSection("lag-check.verdicts");
        if (v != null) for (String key : v.getKeys(false)) verdicts.put(key, v.getString(key, ""));

        freezeTickMs = c.getDouble("freezes.tick-ms", 250);
        lookbackSeconds = c.getInt("freezes.lookback-seconds", 20);
        minTeleportChunks = c.getInt("freezes.min-teleport-chunks", 8);
    }

    private static List<Double> limits(FileConfiguration c, String key, double... fallback) {
        List<Double> out = new ArrayList<>();
        for (Object o : c.getList("lag-check.thresholds." + key, List.of())) {
            if (o instanceof Number n) out.add(n.doubleValue());
        }
        if (out.size() < 4) {
            out.clear();
            for (double d : fallback) out.add(d);
        }
        return out;
    }

    String verdict(String key, String fallback) {
        String s = verdicts.get(key);
        return s == null || s.isEmpty() ? fallback : s;
    }
}
