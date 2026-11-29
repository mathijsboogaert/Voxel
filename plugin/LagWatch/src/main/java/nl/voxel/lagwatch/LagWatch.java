package nl.voxel.lagwatch;

import com.destroystokyo.paper.event.player.PlayerClientOptionsChangeEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.regex.Pattern;

public final class LagWatch extends JavaPlugin implements Listener {
    private Settings settings;
    private TickMonitor ticks;
    private PlayerTracker players;
    private LagCheck lagCheck;
    private CsvLog log;

    private final List<BukkitTask> tasks = new ArrayList<>();
    private final Deque<Long> newChunks = new ArrayDeque<>();
    private final Deque<long[]> travelTimes = new ArrayDeque<>();
    private final Deque<String> travelTexts = new ArrayDeque<>();
    private final Map<UUID, Long> lastCheck = new HashMap<>();
    private long lastPublicCheck;
    private int lagMentions;
    private long lastEmptySample;

    // View distance steps
    private int step;
    private long aboveSince;
    private long belowSince;
    private double calmMinutes;
    private long lastStepUp;
    private BukkitTask pendingChange;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        settings = new Settings(getConfig());
        calmMinutes = settings.calmMinutes;
        log = new CsvLog(getDataFolder().toPath().resolve("logs"), getLogger());
        ticks = new TickMonitor(this);
        players = new PlayerTracker();
        lagCheck = new LagCheck(this);

        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(ticks, this);
        startTasks();
        applyViewDistances();
        log.event("start", null, Double.NaN, Double.NaN, Bukkit.getOnlinePlayers().size(), startDetail());
        getLogger().info((settings.live ? "Live: lowers the view distance when the server stays busy." : "Log only: changes nothing.")
                + " Logs are in plugins/LagWatch/logs");
    }

    @Override
    public void onDisable() {
        tasks.forEach(BukkitTask::cancel);
        if (log != null) {
            log.event("stop", null, ticks == null ? Double.NaN : ticks.lastTickMs(), Bukkit.getAverageTickTime(),
                    Bukkit.getOnlinePlayers().size(), "");
            log.close();
        }
    }

    Settings settings() { return settings; }
    TickMonitor ticks() { return ticks; }
    PlayerTracker players() { return players; }

    private void startTasks() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        tasks.add(Bukkit.getScheduler().runTaskTimer(this, players::tick, 20L, 20L));
        long period = settings.sampleSeconds * 20L;
        tasks.add(Bukkit.getScheduler().runTaskTimer(this, this::sample, period, period));
    }

    private String startDetail() {
        StringJoiner steps = new StringJoiner("/");
        settings.steps.forEach(s -> steps.add(Integer.toString(s)));
        StringJoiner worlds = new StringJoiner(", ", "{", "}");
        int sim = 0;
        for (World w : Bukkit.getWorlds()) {
            worlds.add(w.getName() + "=" + w.getViewDistance());
            sim = Math.max(sim, w.getSimulationDistance());
        }
        return String.format(Locale.ROOT, "%s v%s; steps %s; down above %.1f ms for %d s with %d+ players; "
                        + "up below %.1f ms for %.1f min; warning %d s; world view distances %s; simulation-distance %d",
                settings.live ? "live" : "log only", getPluginMeta().getVersion(), steps, settings.downMspt,
                settings.downSeconds, settings.minPlayers, settings.upMspt, settings.calmMinutes,
                settings.warningSeconds, worlds, sim);
    }

    // ---- view distance -------------------------------------------------------------------------

    int currentStepDistance() {
        return settings.steps.get(Math.min(step, settings.steps.size() - 1));
    }

    boolean isLowered() {
        return step > 0;
    }

    private int distanceFor(World w, int stepIndex) {
        int base = settings.live ? settings.steps.get(Math.min(stepIndex, settings.steps.size() - 1)) : settings.steps.get(0);
        Integer max = settings.worldMax.get(w.getName());
        return max == null ? base : Math.min(base, max);
    }

    private void applyViewDistances() {
        for (World w : Bukkit.getWorlds()) {
            int vd = distanceFor(w, step);
            if (w.getViewDistance() != vd) {
                try {
                    w.setViewDistance(vd);
                } catch (Exception e) {
                    getLogger().warning("Could not set view distance of " + w.getName() + ": " + e.getMessage());
                }
            }
        }
    }

    private void changeStep(int target, String type) {
        if (pendingChange != null) return;
        int vd = settings.steps.get(target);
        if (!settings.live) {
            log.event(type, null, ticks.lastTickMs(), Bukkit.getAverageTickTime(), Bukkit.getOnlinePlayers().size(),
                    "would go to " + vd + " (log only)");
            step = target;
            return;
        }
        if (settings.warningSeconds > 0) {
            broadcast(settings.noticeWarning, vd);
            log.event("warning", null, ticks.lastTickMs(), Bukkit.getAverageTickTime(), Bukkit.getOnlinePlayers().size(),
                    "to " + vd + " in " + settings.warningSeconds + " s");
            pendingChange = Bukkit.getScheduler().runTaskLater(this, () -> {
                pendingChange = null;
                applyStep(target, type);
            }, settings.warningSeconds * 20L);
        } else {
            applyStep(target, type);
        }
    }

    private void applyStep(int target, String type) {
        boolean wasLowered = step > 0;
        step = target;
        applyViewDistances();
        int vd = currentStepDistance();
        log.event(type, null, ticks.lastTickMs(), Bukkit.getAverageTickTime(), Bukkit.getOnlinePlayers().size(),
                "view distance " + vd);
        if (step > 0 && !wasLowered) broadcast(settings.noticeLowered, vd);
        if (step == 0 && wasLowered) broadcast(settings.noticeRestored, vd);
        updateFooters();
    }

    private void evaluateSteps(double msptAvg, int online) {
        if (pendingChange != null) return;
        long now = System.currentTimeMillis();
        int last = settings.steps.size() - 1;

        if (msptAvg > settings.downMspt && online >= settings.minPlayers && step < last) {
            if (aboveSince == 0) aboveSince = now;
            if (now - aboveSince >= settings.downSeconds * 1000L) {
                boolean relapse = lastStepUp > 0 && now - lastStepUp <= settings.relapseMinutes * 60_000;
                calmMinutes = relapse ? Math.min(calmMinutes * 2, settings.maxCalmMinutes) : settings.calmMinutes;
                aboveSince = 0;
                belowSince = 0;
                changeStep(step + 1, "step_down");
            }
        } else {
            aboveSince = 0;
        }

        if (msptAvg < settings.upMspt && step > 0) {
            if (belowSince == 0) belowSince = now;
            if (now - belowSince >= calmMinutes * 60_000) {
                belowSince = 0;
                lastStepUp = now;
                changeStep(step - 1, "step_up");
            }
        } else {
            belowSince = 0;
        }
    }

    // ---- messages ------------------------------------------------------------------------------

    private Component mini(String text, int vd) {
        return MiniMessage.miniMessage().deserialize(text,
                Placeholder.unparsed("vd", Integer.toString(vd)),
                Placeholder.unparsed("normal", Integer.toString(settings.steps.get(0))),
                Placeholder.unparsed("seconds", Integer.toString(settings.warningSeconds)));
    }

    private void broadcast(String text, int vd) {
        if (text == null || text.isEmpty()) return;
        Component c = mini(text, vd);
        for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(c);
    }

    private void updateFooters() {
        if (settings.noticeFooter == null || settings.noticeFooter.isEmpty()) return;
        Component footer = step > 0 ? mini(settings.noticeFooter, currentStepDistance()) : Component.empty();
        for (Player p : Bukkit.getOnlinePlayers()) p.sendPlayerListFooter(footer);
    }

    // ---- sampling ------------------------------------------------------------------------------

    private void sample() {
        double[] stats = ticks.drainInterval();
        int online = Bukkit.getOnlinePlayers().size();
        evaluateSteps(stats[0], online);

        long now = System.currentTimeMillis();
        if (online == 0) {
            if (settings.emptySampleMinutes <= 0 || now - lastEmptySample < settings.emptySampleMinutes * 60_000L) {
                lagMentions = 0;
                return;
            }
            lastEmptySample = now;
        }

        int chunks = 0;
        int entities = 0;
        StringJoiner byWorld = new StringJoiner(";");
        for (World w : Bukkit.getWorlds()) {
            int c = w.getLoadedChunks().length;
            chunks += c;
            entities += w.getEntityCount();
            byWorld.add(shortName(w) + "=" + c);
        }

        int serverVd = Bukkit.getWorlds().isEmpty() ? 0 : Bukkit.getWorlds().get(0).getViewDistance();
        int vdMin = Integer.MAX_VALUE;
        double vdSum = 0;
        StringJoiner detail = new StringJoiner(";");
        for (Player p : Bukkit.getOnlinePlayers()) {
            int eff = Math.min(p.getClientViewDistance(), p.getWorld().getViewDistance());
            vdMin = Math.min(vdMin, eff);
            vdSum += eff;
            detail.add(p.getName() + "=" + eff + "/" + p.getPing() + "ms/" + shortName(p.getWorld()) + "/" + players.takeChunkMoves(p));
        }
        if (online == 0) vdMin = 0;
        int area = (2 * serverVd + 1) * (2 * serverVd + 1);

        String line = String.join(",",
                CsvLog.now(), Integer.toString(online),
                CsvLog.fmt(stats[0]), CsvLog.fmt(stats[1]), CsvLog.fmt(stats[2]),
                Integer.toString((int) stats[3]), Integer.toString((int) stats[4]), Integer.toString((int) stats[5]),
                CsvLog.fmt(Bukkit.getAverageTickTime()), CsvLog.fmt(Math.min(20.0, Bukkit.getTPS()[0])),
                Integer.toString(chunks), byWorld.toString(), Integer.toString(entities),
                Integer.toString(serverVd), Integer.toString(vdMin), CsvLog.fmt(online == 0 ? 0 : vdSum / online),
                Integer.toString(area), Integer.toString(currentStepDistance()), Integer.toString(lagMentions),
                CsvLog.quote(detail.toString()));
        log.sample(line);
        lagMentions = 0;
    }

    private static String shortName(World w) {
        String n = w.getName();
        if (n.startsWith("world_")) return n.substring(6);
        return n;
    }

    int newChunksLastMinute() {
        long cutoff = System.currentTimeMillis() - 60_000;
        while (!newChunks.isEmpty() && newChunks.peekFirst() < cutoff) newChunks.removeFirst();
        return newChunks.size();
    }

    // ---- freezes -------------------------------------------------------------------------------

    void onFreeze(TickMonitor.Freeze f) {
        long cutoff = f.atMillis() - settings.lookbackSeconds * 1000L;
        while (!travelTimes.isEmpty() && travelTimes.peekFirst()[0] < cutoff) {
            travelTimes.removeFirst();
            travelTexts.removeFirst();
        }
        StringJoiner chunks = new StringJoiner(" ");
        for (World w : Bukkit.getWorlds()) chunks.add(shortName(w) + "=" + w.getLoadedChunks().length);
        String travel = travelTexts.isEmpty()
                ? "none in last " + settings.lookbackSeconds + " s"
                : String.join(" | ", travelTexts);
        String detail = String.format(Locale.ROOT, "%.1f ms; cause: %s; chunks %s; travel: %s",
                f.ms(), f.memoryCleanup() ? "memory cleanup" : "server work", chunks, travel);
        log.event("freeze", null, f.ms(), Bukkit.getAverageTickTime(), Bukkit.getOnlinePlayers().size(), detail);
    }

    private void noteTravel(String text) {
        travelTimes.addLast(new long[] {System.currentTimeMillis()});
        travelTexts.addLast(text);
        while (travelTimes.size() > 50) {
            travelTimes.removeFirst();
            travelTexts.removeFirst();
        }
    }

    // ---- events --------------------------------------------------------------------------------

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        if (event.isNewChunk()) newChunks.addLast(System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        log.event("join", p.getName(), ticks.lastTickMs(), Bukkit.getAverageTickTime(), Bukkit.getOnlinePlayers().size(), "");
        if (step > 0 && settings.live) {
            int vd = currentStepDistance();
            if (settings.noticeJoin != null && !settings.noticeJoin.isEmpty()) p.sendMessage(mini(settings.noticeJoin, vd));
            if (settings.noticeFooter != null && !settings.noticeFooter.isEmpty()) p.sendPlayerListFooter(mini(settings.noticeFooter, vd));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        log.event("quit", event.getPlayer().getName(), ticks.lastTickMs(), Bukkit.getAverageTickTime(),
                Bukkit.getOnlinePlayers().size() - 1, "");
        lastCheck.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player p = event.getPlayer();
        Location l = p.getLocation();
        String text = shortName(event.getFrom()) + " -> " + shortName(p.getWorld()) + " at " + l.getBlockX() + " " + l.getBlockZ();
        noteTravel(p.getName() + " " + text);
        log.event("world_change", p.getName(), ticks.lastTickMs(), Bukkit.getAverageTickTime(), Bukkit.getOnlinePlayers().size(), text);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || from.getWorld() != to.getWorld()) return; // world changes are logged above
        int chunks = (int) Math.round(from.distance(to) / 16.0);
        if (chunks < settings.minTeleportChunks) return;
        String text = chunks + " chunks to " + to.getBlockX() + " " + to.getBlockZ() + " (" + event.getCause().name().toLowerCase(Locale.ROOT) + ")";
        noteTravel(event.getPlayer().getName() + " teleport " + text);
        log.event("teleport", event.getPlayer().getName(), ticks.lastTickMs(), Bukkit.getAverageTickTime(),
                Bukkit.getOnlinePlayers().size(), text);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClientOptions(PlayerClientOptionsChangeEvent event) {
        if (!event.hasViewDistanceChanged()) return;
        log.event("vd_change", event.getPlayer().getName(), ticks.lastTickMs(), Bukkit.getAverageTickTime(),
                Bukkit.getOnlinePlayers().size(), "client view distance " + event.getViewDistance());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!settings.chatEnabled) return;
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        boolean match = false;
        for (Pattern w : settings.words) {
            if (w.matcher(text).find()) {
                match = true;
                break;
            }
        }
        if (!match) return;
        Player p = event.getPlayer();
        // Back to the main thread, one tick later so the check shows up below their chat line.
        Bukkit.getScheduler().runTaskLater(this, () -> {
            lagMentions++;
            log.event("lag_chat", p.getName(), ticks.lastTickMs(), Bukkit.getAverageTickTime(),
                    Bukkit.getOnlinePlayers().size(), text);
            if (p.isOnline()) runCheck(p, true);
        }, 1L);
    }

    // ---- lag check -----------------------------------------------------------------------------

    private void runCheck(Player p, boolean fromChat) {
        if (!settings.checkEnabled) return;
        long now = System.currentTimeMillis();
        Long last = lastCheck.get(p.getUniqueId());
        int cooldown = fromChat ? settings.playerCooldown : 5;
        if (last != null && now - last < cooldown * 1000L) return;
        lastCheck.put(p.getUniqueId(), now);

        LagCheck.ServerPart server = lagCheck.server();
        Component mine = lagCheck.playerSide(p, server.worst());

        if (fromChat && now - lastPublicCheck >= settings.publicCooldown * 1000L) {
            lastPublicCheck = now;
            Component pub = LagCheck.header(p.getName()).append(Component.newline()).append(server.lines());
            for (Player other : Bukkit.getOnlinePlayers()) other.sendMessage(pub);
            Bukkit.getConsoleSender().sendMessage(pub);
            p.sendMessage(mine);
        } else if (fromChat) {
            p.sendMessage(LagCheck.seeAbove().append(Component.newline()).append(mine));
        } else {
            p.sendMessage(LagCheck.header(null).append(Component.newline()).append(server.lines())
                    .append(Component.newline()).append(mine));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("lag")) {
            if (sender instanceof Player p) {
                runCheck(p, false);
            } else {
                sender.sendMessage(LagCheck.header(null).append(Component.newline()).append(lagCheck.server().lines()));
            }
            return true;
        }
        if (name.equals("lagwatch")) {
            if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                settings = new Settings(getConfig());
                calmMinutes = settings.calmMinutes;
                if (step >= settings.steps.size()) step = settings.steps.size() - 1;
                startTasks();
                applyViewDistances();
                updateFooters();
                log.event("reload", sender.getName(), ticks.lastTickMs(), Bukkit.getAverageTickTime(),
                        Bukkit.getOnlinePlayers().size(), startDetail());
                sender.sendMessage(Component.text("LagWatch reloaded."));
                return true;
            }
            Map<String, String> info = new LinkedHashMap<>();
            info.put("mode", settings.live ? "live" : "log only");
            info.put("step", currentStepDistance() + (pendingChange != null ? " (change pending)" : ""));
            StringJoiner worlds = new StringJoiner(", ");
            for (World w : Bukkit.getWorlds()) worlds.add(w.getName() + "=" + w.getViewDistance());
            info.put("worlds", worlds.toString());
            info.forEach((k, v) -> sender.sendMessage(Component.text("LagWatch " + k + ": " + v)));
            return true;
        }
        return false;
    }
}
