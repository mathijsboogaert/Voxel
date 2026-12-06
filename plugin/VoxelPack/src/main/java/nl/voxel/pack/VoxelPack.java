package nl.voxel.pack;

import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Sends the Voxel resource pack (hosted on GitHub Pages) to players, so server.properties needs no resource-pack
 * lines. The plugin downloads the pack itself to work out its SHA1: players then cache it and only download it again
 * when it changed. /pack reload picks up a new pack and sends it to everyone online, without a restart.
 */
public final class VoxelPack extends JavaPlugin implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("voxel-pack".getBytes(StandardCharsets.UTF_8));

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private volatile String hash;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        refresh().thenAccept(r -> getLogger().info(r.message()));

        long minutes = getConfig().getLong("check-minutes", 0);
        if (minutes > 0) {
            long ticks = minutes * 60 * 20;
            Bukkit.getScheduler().runTaskTimer(this, () -> refresh().thenAccept(r -> {
                if (r.changed()) {
                    getLogger().info(r.message());
                    Bukkit.getScheduler().runTask(this, this::sendAll);
                }
            }), ticks, ticks);
        }
    }

    // ---------- pack ----------

    private record Result(boolean changed, String message) {}

    /** Downloads the pack off the main thread and updates the hash. */
    private CompletableFuture<Result> refresh() {
        String url = getConfig().getString("url", "");
        HttpRequest req = HttpRequest.newBuilder(URI.create(url + "?nocache=" + System.currentTimeMillis()))
                .timeout(Duration.ofSeconds(20)).GET().build();
        return http.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray()).handle((res, err) -> {
            if (err != null) return new Result(false, "Could not download the pack: " + err.getMessage());
            if (res.statusCode() != 200) return new Result(false, "Could not download the pack: HTTP " + res.statusCode());
            String newHash = sha1(res.body());
            boolean changed = !newHash.equals(hash);
            hash = newHash;
            return new Result(changed, (changed ? "Pack loaded" : "Pack unchanged") + " (" + newHash.substring(0, 8)
                    + ", " + res.body().length / 1024.0 + " KB)");
        });
    }

    private void send(Player p) {
        String h = hash;
        if (h == null) return;
        String url = getConfig().getString("url", "") + "?v=" + h;
        ResourcePackInfo info = ResourcePackInfo.resourcePackInfo(PACK_ID, URI.create(url), h);
        ResourcePackRequest request = ResourcePackRequest.resourcePackRequest()
                .packs(info)
                .replace(true)
                .required(getConfig().getBoolean("required", false))
                .prompt(MM.deserialize(getConfig().getString("prompt", "")))
                .build();
        p.sendResourcePacks(request);
    }

    private int sendAll() {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            send(p);
            n++;
        }
        return n;
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- events + commands ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (p.isOnline()) send(p);
        }, 20L);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("voxelpack.admin")) {
                sender.sendMessage(MM.deserialize("<red>Only admins can reload the pack."));
                return true;
            }
            reloadConfig();
            sender.sendMessage(MM.deserialize("<gray>Checking the pack..."));
            refresh().thenAccept(r -> Bukkit.getScheduler().runTask(this, () -> {
                if (r.changed()) {
                    int n = sendAll();
                    sender.sendMessage(MM.deserialize("<green>" + r.message() + ", sent to " + n + " player(s)."));
                } else {
                    sender.sendMessage(MM.deserialize("<yellow>" + r.message() + ". Nothing sent."
                            + " <gray>(Just pushed? GitHub Pages can take a minute.)"));
                }
            }));
            return true;
        }
        if (sender instanceof Player p) {
            if (hash == null) {
                p.sendMessage(MM.deserialize("<red>The pack isn't loaded yet. Try again in a moment."));
            } else {
                send(p);
                p.sendMessage(MM.deserialize("<gray>Pack sent again."));
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 && sender.hasPermission("voxelpack.admin") && "reload".startsWith(args[0].toLowerCase())
                ? List.of("reload") : List.of();
    }
}
