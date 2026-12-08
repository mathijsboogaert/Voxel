package nl.voxel.sint;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;

public final class SintLetter extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final String PREFIX = "<gold>[Sint]</gold> ";

    /** uuid -> record. Status: "seen" (got title + letter) or "collected" (teleported). */
    private final Map<UUID, String[]> players = new LinkedHashMap<>();
    private File dataFile;
    /** uuid -> where the player was right before /sint, so /sint home can bring them back. */
    private final Map<UUID, Location> back = new HashMap<>();
    private File backFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "players.txt");
        loadData();
        backFile = new File(getDataFolder(), "back.txt");
        loadBack();
        Bukkit.getPluginManager().registerEvents(this, this);
        PluginCommand cmd = getCommand("sint");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
        getLogger().info("SintLetter enabled. Active: " + isActive() + ", location set: " + (getGiftLocation() != null));
    }

    // ---------- join ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (!isActive() || getGiftLocation() == null) return;
        String[] rec = players.get(p.getUniqueId());
        if (rec != null && "collected".equals(rec[1])) return;

        long delay = Math.max(0, (long) (getConfig().getDouble("join-delay-seconds") * 20));
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!p.isOnline() || !isActive() || getGiftLocation() == null) return;
            if (rec == null) {
                showTitle(p);
                sendLetter(p);
                setStatus(p, "seen");
            } else {
                sendReminder(p);
            }
        }, delay);
    }

    // ---------- messages ----------

    private void showTitle(Player p) {
        FileConfiguration c = getConfig();
        Title.Times times = Title.Times.times(Duration.ofMillis(800), Duration.ofSeconds(5), Duration.ofMillis(1200));
        p.showTitle(Title.title(mm(c.getString("title", "")), mm(c.getString("subtitle", "")), times));
        p.playSound(Sound.sound(Key.key("block.bell.use"), Sound.Source.MASTER, 1f, 1.2f));
        p.playSound(Sound.sound(Key.key("entity.player.levelup"), Sound.Source.MASTER, 0.6f, 1.6f));
    }

    private void sendLetter(Player p) {
        for (String line : getConfig().getStringList("letter")) {
            p.sendMessage(mm(line.replace("<button>", button())));
        }
    }

    private void sendReminder(Player p) {
        p.sendMessage(mm(getConfig().getString("reminder", "").replace("<button>", button())));
    }

    private String button() {
        return "<click:run_command:'/sint'><hover:show_text:'" + getConfig().getString("button-hover", "")
                + "'>" + getConfig().getString("button", "[Teleport]") + "</hover></click>";
    }

    private static Component mm(String s) {
        return MM.deserialize(s == null ? "" : s);
    }

    private void msg(CommandSender s, String text) {
        s.sendMessage(mm(PREFIX + text));
    }

    // ---------- commands ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        boolean admin = sender.hasPermission("sint.admin");

        switch (sub) {
            case "" -> teleport(sender);
            case "home", "back" -> home(sender);
            case "letter" -> {
                if (sender instanceof Player p) sendLetter(p);
            }
            case "setlocation" -> {
                if (!admin) return noPerm(sender);
                if (!(sender instanceof Player p)) { msg(sender, "<red>Run this in game."); return true; }
                Location l = p.getLocation();
                FileConfiguration c = getConfig();
                c.set("location.world", l.getWorld().getName());
                c.set("location.x", l.getX());
                c.set("location.y", l.getY());
                c.set("location.z", l.getZ());
                c.set("location.yaw", (double) l.getYaw());
                c.set("location.pitch", (double) l.getPitch());
                saveConfig();
                msg(sender, "<green>Gift location set to where you stand.");
            }
            case "on", "off" -> {
                if (!admin) return noPerm(sender);
                getConfig().set("active", sub.equals("on"));
                saveConfig();
                msg(sender, sub.equals("on") ? "<green>Letters are ON." : "<yellow>Letters are OFF. /sint no longer teleports.");
            }
            case "preview" -> {
                if (!admin) return noPerm(sender);
                if (sender instanceof Player p) { showTitle(p); sendLetter(p); }
            }
            case "reset" -> {
                if (!admin) return noPerm(sender);
                if (args.length < 2) { msg(sender, "<gray>Usage: /sint reset <player|all>"); return true; }
                if (args[1].equalsIgnoreCase("all")) {
                    players.clear();
                    saveData();
                    msg(sender, "<green>Reset everyone. They get the letter again on next login.");
                } else {
                    boolean removed = players.entrySet().removeIf(e -> e.getValue()[0].equalsIgnoreCase(args[1]));
                    saveData();
                    msg(sender, removed ? "<green>Reset " + args[1] + "." : "<red>" + args[1] + " has no record.");
                }
            }
            case "status" -> {
                if (!admin) return noPerm(sender);
                List<String> seen = new ArrayList<>(), collected = new ArrayList<>();
                for (String[] r : players.values()) ("collected".equals(r[1]) ? collected : seen).add(r[0]);
                msg(sender, "Active: " + (isActive() ? "<green>yes" : "<red>no") + "<reset>, location: "
                        + (getGiftLocation() != null ? "<green>set" : "<red>not set"));
                msg(sender, "<green>Collected (" + collected.size() + "):</green> <gray>" + String.join(", ", collected));
                msg(sender, "<yellow>Read but not collected (" + seen.size() + "):</yellow> <gray>" + String.join(", ", seen));
            }
            case "reload" -> {
                if (!admin) return noPerm(sender);
                reloadConfig();
                msg(sender, "<green>Config reloaded.");
            }
            default -> msg(sender, "<gray>/sint, /sint home, /sint letter" + (admin
                    ? ", /sint setlocation | on | off | preview | status | reset <player|all> | reload" : ""));
        }
        return true;
    }

    private void teleport(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        if (!isActive()) { msg(p, "<gray>The Sint has already left. See you next year!"); return; }
        Location loc = getGiftLocation();
        if (loc == null) { msg(p, "<red>The Sint hasn't picked a spot yet. Try again later."); return; }
        Location from = p.getLocation();
        boolean atGifts = from.getWorld().equals(loc.getWorld()) && from.distanceSquared(loc) < 50 * 50;
        if (!atGifts) {
            back.put(p.getUniqueId(), from);
            saveBack();
        }
        p.teleport(loc);
        p.playSound(Sound.sound(Key.key("entity.enderman.teleport"), Sound.Source.PLAYER, 0.8f, 1.0f));
        String arrival = getConfig().getString("arrival", "");
        if (!arrival.contains("<home>")) arrival += " <home>"; // configs from before 1.1.0
        msg(p, arrival.replace("<home>", homeButton()));
        setStatus(p, "collected");
    }

    private void home(CommandSender sender) {
        if (!(sender instanceof Player p)) return;
        Location to = back.get(p.getUniqueId());
        String where = "back where you were";
        if (to == null || to.getWorld() == null) {
            to = p.getRespawnLocation();
            where = "to your bed";
        }
        if (to == null) {
            to = Bukkit.getWorlds().get(0).getSpawnLocation();
            where = "to spawn";
        }
        p.teleport(to);
        p.playSound(Sound.sound(Key.key("entity.enderman.teleport"), Sound.Source.PLAYER, 0.8f, 1.0f));
        msg(p, "<yellow>Whoosh, " + where + ". Enjoy your pepernoten!");
    }

    private String homeButton() {
        return "<click:run_command:'/sint home'><hover:show_text:'<yellow>Back to where you were before /sint'>"
                + getConfig().getString("home-button", "[Back home]") + "</hover></click>";
    }

    private void loadBack() {
        back.clear();
        if (!backFile.exists()) return;
        try {
            for (String line : Files.readAllLines(backFile.toPath(), StandardCharsets.UTF_8)) {
                String[] f = line.trim().split(",");
                if (f.length != 7) continue;
                World w = Bukkit.getWorld(f[1]);
                if (w == null) continue;
                back.put(UUID.fromString(f[0]), new Location(w, Double.parseDouble(f[2]), Double.parseDouble(f[3]),
                        Double.parseDouble(f[4]), Float.parseFloat(f[5]), Float.parseFloat(f[6])));
            }
        } catch (Exception e) {
            getLogger().warning("Could not read back.txt: " + e.getMessage());
        }
    }

    private void saveBack() {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<UUID, Location> e : back.entrySet()) {
            Location l = e.getValue();
            if (l.getWorld() == null) continue;
            lines.add(e.getKey() + "," + l.getWorld().getName() + "," + l.getX() + "," + l.getY() + "," + l.getZ()
                    + "," + l.getYaw() + "," + l.getPitch());
        }
        try {
            getDataFolder().mkdirs();
            Files.write(backFile.toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            getLogger().warning("Could not save back.txt: " + e.getMessage());
        }
    }

    private boolean noPerm(CommandSender s) {
        msg(s, "<red>Only the Sint's helpers can do that.");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> opts = new ArrayList<>(List.of("home", "letter"));
        if (sender.hasPermission("sint.admin")) {
            if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
                opts = new ArrayList<>(List.of("all"));
                for (String[] r : players.values()) opts.add(r[0]);
            } else {
                opts.addAll(List.of("setlocation", "on", "off", "preview", "status", "reset", "reload"));
            }
        }
        String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if (args.length <= 2) for (String o : opts) if (o.toLowerCase(Locale.ROOT).startsWith(typed)) out.add(o);
        return out;
    }

    // ---------- state ----------

    private boolean isActive() {
        return getConfig().getBoolean("active");
    }

    private Location getGiftLocation() {
        FileConfiguration c = getConfig();
        String worldName = c.getString("location.world");
        if (worldName == null || worldName.isEmpty()) return null;
        World w = Bukkit.getWorld(worldName);
        if (w == null) return null;
        return new Location(w, c.getDouble("location.x"), c.getDouble("location.y"), c.getDouble("location.z"),
                (float) c.getDouble("location.yaw"), (float) c.getDouble("location.pitch"));
    }

    private void setStatus(Player p, String status) {
        players.put(p.getUniqueId(), new String[]{p.getName(), status});
        saveData();
    }

    private void loadData() {
        players.clear();
        if (!dataFile.exists()) return;
        try {
            for (String line : Files.readAllLines(dataFile.toPath(), StandardCharsets.UTF_8)) {
                String[] parts = line.trim().split(",");
                if (parts.length == 3) players.put(UUID.fromString(parts[0]), new String[]{parts[1], parts[2]});
            }
        } catch (Exception e) {
            getLogger().warning("Could not read players.txt: " + e.getMessage());
        }
    }

    private void saveData() {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<UUID, String[]> e : players.entrySet())
            lines.add(e.getKey() + "," + e.getValue()[0] + "," + e.getValue()[1]);
        try {
            getDataFolder().mkdirs();
            Files.write(dataFile.toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            getLogger().warning("Could not save players.txt: " + e.getMessage());
        }
    }
}
