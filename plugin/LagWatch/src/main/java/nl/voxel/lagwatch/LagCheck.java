package nl.voxel.lagwatch;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/** Builds the colored lag check: a server part (can be public) and a player's own side (always private). */
public final class LagCheck {
    private static final TextColor LABEL = NamedTextColor.GRAY;
    private static final TextColor SECTION = NamedTextColor.AQUA;
    private static final TextColor TAG = NamedTextColor.GOLD;
    private static final TextColor DIM = NamedTextColor.DARK_GRAY;

    private final LagWatch plugin;

    public LagCheck(LagWatch plugin) {
        this.plugin = plugin;
    }

    public record ServerPart(Component lines, Grade worst) {}

    public static Component header(String askedBy) {
        TextComponent.Builder b = Component.text()
                .append(Component.text("[LagWatch] ", TAG))
                .append(Component.text("Lag check", NamedTextColor.WHITE));
        if (askedBy != null) b.append(Component.text(" (asked by " + askedBy + ")", DIM));
        return b.build();
    }

    public static Component seeAbove() {
        return Component.text()
                .append(Component.text("[LagWatch] ", TAG))
                .append(Component.text("See the lag check above.", DIM))
                .build();
    }

    private static Component line(String label, String value, TextColor color) {
        return Component.text()
                .append(Component.text(" • " + label + ": ", LABEL))
                .append(Component.text(value, color))
                .build();
    }

    private static Component verdict(String who, String text, TextColor color) {
        return Component.text()
                .append(Component.text(who + ": ", NamedTextColor.WHITE))
                .append(Component.text(text, color))
                .build();
    }

    public ServerPart server() {
        Settings s = plugin.settings();
        TickMonitor ticks = plugin.ticks();

        double tps = Math.min(20.0, Bukkit.getTPS()[0]);
        double tick = ticks.recentAverage();
        List<TickMonitor.Freeze> freezes = ticks.freezesLastTenMinutes();
        Runtime rt = Runtime.getRuntime();
        double memory = 100.0 * (rt.totalMemory() - rt.freeMemory()) / rt.maxMemory();
        int newChunks = plugin.newChunksLastMinute();
        int vd = plugin.currentStepDistance();
        boolean lowered = plugin.isLowered();

        Grade gTps = Grade.of(tps, s.tTps, true);
        Grade gTick = Grade.of(tick, s.tTick, false);
        Grade gFreeze = Grade.of(freezes.size(), s.tFreezes, false);
        Grade gMem = Grade.of(memory, s.tMemory, false);
        Grade gChunks = Grade.of(newChunks, s.tChunks, false);

        TextComponent.Builder b = Component.text();
        b.append(Component.text("Server", SECTION));
        b.append(Component.newline()).append(line("TPS", String.format(Locale.ROOT, "%.1f", tps), gTps.color));
        b.append(Component.newline()).append(line("Tick time", Math.round(tick) + " ms", gTick.color));
        String freezeText;
        if (freezes.isEmpty()) {
            freezeText = "none";
        } else {
            TickMonitor.Freeze last = freezes.get(freezes.size() - 1);
            freezeText = freezes.size() + ", last " + Math.round(last.ms()) + " ms";
        }
        b.append(Component.newline()).append(line("Freezes (10 min)", freezeText, gFreeze.color));
        if (!freezes.isEmpty()) {
            long memoryOnes = freezes.stream().filter(TickMonitor.Freeze::memoryCleanup).count();
            String cause = memoryOnes * 2 >= freezes.size() ? "memory cleanup" : "server work";
            b.append(Component.newline()).append(Component.text()
                    .append(Component.text("   cause: ", LABEL))
                    .append(Component.text(cause, gFreeze.color)).build());
        }
        b.append(Component.newline()).append(line("Memory", Math.round(memory) + "% used", gMem.color));
        b.append(Component.newline()).append(line("New chunks (1 min)", Integer.toString(newChunks), gChunks.color));
        b.append(Component.newline()).append(line("View distance",
                vd + (lowered ? " (lowered to ease the load)" : ""), Grade.INFO));

        // The verdict names the worst cause; on a tie the order below decides.
        Grade worst = Grade.GREAT;
        String text = s.verdict("server-fine", "running smoothly.");
        Grade[] grades = {gFreeze, gTick, gTps, gMem, gChunks};
        String[] texts = {
                s.verdict("server-freezes", "it froze <count> times in the last 10 minutes.").replace("<count>", Integer.toString(freezes.size())),
                s.verdict("server-busy", "it's busy (<mspt> ms per tick).").replace("<mspt>", Long.toString(Math.round(tick))),
                s.verdict("server-tps", "it can't keep up (<tps> TPS).").replace("<tps>", String.format(Locale.ROOT, "%.1f", tps)),
                s.verdict("server-memory", "its memory is nearly full."),
                s.verdict("server-chunks", "it's generating a lot of new terrain."),
        };
        int worstIndex = -1;
        for (int i = 0; i < grades.length; i++) {
            if (grades[i].worseThan(worst)) {
                worst = grades[i];
                worstIndex = i;
            }
        }
        if (worstIndex >= 0 && worst.worseThan(Grade.GOOD)) text = texts[worstIndex];
        b.append(Component.newline()).append(verdict("Server", text, worst.color));
        return new ServerPart(b.build(), worst);
    }

    public Component playerSide(Player p, Grade serverWorst) {
        Settings s = plugin.settings();

        int ping = p.getPing();
        Grade gPing = Grade.of(ping, s.tPing, false);

        int[] range = plugin.players().pingRange(p);
        Grade gSpread = Grade.GREAT;
        String spreadText;
        TextColor spreadColor;
        if (range == null) {
            spreadText = "measuring";
            spreadColor = Grade.INFO;
        } else {
            long swing = Math.round((range[1] - range[0]) / 2.0);
            gSpread = Grade.of(swing, s.tSpread, false);
            spreadText = "±" + swing + " ms";
            spreadColor = gSpread.color;
        }

        int entities = entitiesNear(p);
        Grade gEnt = Grade.of(entities, s.tEntities, false);

        PlayerTracker.Travel t = plugin.players().travel(p);
        Grade gTravel;
        String travelText;
        if (t.elytraTop >= s.elytraFast) {
            gTravel = Grade.NOT_GREAT;
            travelText = "elytra, fast";
        } else if (t.elytraTop >= 0) {
            gTravel = Grade.OKAY;
            travelText = "elytra";
        } else if (t.flying) {
            gTravel = Grade.OKAY;
            travelText = "flying";
        } else if (t.vehicle) {
            gTravel = Grade.GOOD;
            travelText = "riding";
        } else {
            gTravel = Grade.GREAT;
            travelText = "walking";
        }

        int render = p.getClientViewDistance();

        TextComponent.Builder b = Component.text();
        b.append(Component.text(p.getName() + "'s side", SECTION));
        b.append(Component.newline()).append(line("Ping", ping + " ms", gPing.color));
        b.append(Component.newline()).append(line("Ping stability", spreadText, spreadColor));
        b.append(Component.newline()).append(line("Entities near you", Integer.toString(entities), gEnt.color));
        b.append(Component.newline()).append(line("Travel (last minute)", travelText, gTravel.color));
        b.append(Component.newline()).append(line("Render distance", Integer.toString(render), Grade.INFO));

        Grade mine = Grade.GREAT;
        String cause = null;
        Grade[] grades = {gSpread, gPing, gTravel, gEnt};
        String[] texts = {
                s.verdict("you-unstable", "your connection is unstable."),
                s.verdict("you-ping", "your ping is high."),
                s.verdict("you-travel", "fast flying loads new chunks faster than they can arrive."),
                s.verdict("you-entities", "connection is fine. Lots of mobs near you add to the load."),
        };
        for (int i = 0; i < grades.length; i++) {
            if (grades[i].worseThan(mine)) {
                mine = grades[i];
                cause = texts[i];
            }
        }

        String text;
        Grade color;
        boolean serverBad = serverWorst.worseThan(Grade.GOOD);
        if (!mine.worseThan(Grade.GOOD)) {
            if (serverBad) {
                text = s.verdict("you-server", "connection is fine. It's the server, not your side.");
                color = serverWorst;
            } else {
                text = s.verdict("you-all-fine", "server and connection look fine. It's probably your PC: try a lower render distance or close other programs.");
                color = Grade.GOOD;
            }
        } else {
            text = cause;
            color = mine;
            if (serverBad) {
                String plus = s.verdict("you-plus-server", ", plus the server is struggling.");
                text = (text.endsWith(".") ? text.substring(0, text.length() - 1) : text) + plus;
                color = Grade.worst(mine, serverWorst);
            }
        }
        b.append(Component.newline()).append(verdict("You", text, color.color));
        return b.build();
    }

    private static int entitiesNear(Player p) {
        World w = p.getWorld();
        double r = Math.max(2, w.getSimulationDistance()) * 16.0;
        double h = (w.getMaxHeight() - w.getMinHeight()) / 2.0 + 16;
        int n = 0;
        for (Entity e : w.getNearbyEntities(p.getLocation(), r, h, r)) {
            if (!(e instanceof Player)) n++;
        }
        return n;
    }
}
