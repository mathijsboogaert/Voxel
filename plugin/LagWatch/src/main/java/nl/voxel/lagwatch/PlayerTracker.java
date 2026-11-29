package nl.voxel.lagwatch;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Once a second: how fast each player moved and how. Every 5 seconds: their ping. Keeps one minute. */
public final class PlayerTracker {
    public enum Mode { FOOT, VEHICLE, FLYING, ELYTRA }

    record Move(long at, double speed, Mode mode) {}
    record Ping(long at, int ms) {}

    static final class Data {
        Location last;
        final Deque<Move> moves = new ArrayDeque<>();
        final Deque<Ping> pings = new ArrayDeque<>();
        int chunkMoves;
    }

    private final Map<UUID, Data> data = new HashMap<>();
    private int ticker;

    /** Call once a second on the main thread. */
    public void tick() {
        long now = System.currentTimeMillis();
        boolean pingTurn = (ticker++ % 5) == 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Data d = data.computeIfAbsent(p.getUniqueId(), k -> new Data());
            Location loc = p.getLocation();
            if (d.last != null && d.last.getWorld() == loc.getWorld()) {
                double dist = d.last.distance(loc);
                if (dist < 200) { // larger jumps are teleports, not travel
                    d.moves.addLast(new Move(now, dist, mode(p)));
                }
                if ((d.last.getBlockX() >> 4) != (loc.getBlockX() >> 4) || (d.last.getBlockZ() >> 4) != (loc.getBlockZ() >> 4)) {
                    d.chunkMoves++;
                }
            }
            d.last = loc;
            if (pingTurn) d.pings.addLast(new Ping(now, p.getPing()));
            while (!d.moves.isEmpty() && d.moves.peekFirst().at() < now - 60_000) d.moves.removeFirst();
            while (!d.pings.isEmpty() && d.pings.peekFirst().at() < now - 60_000) d.pings.removeFirst();
        }
        data.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
    }

    private static Mode mode(Player p) {
        if (p.isGliding()) return Mode.ELYTRA;
        if (p.isInsideVehicle()) return Mode.VEHICLE;
        if (p.isFlying()) return Mode.FLYING;
        return Mode.FOOT;
    }

    /** Lowest and highest ping in the last minute, or null with fewer than 3 readings. */
    public int[] pingRange(Player p) {
        Data d = data.get(p.getUniqueId());
        if (d == null || d.pings.size() < 3) return null;
        int min = Integer.MAX_VALUE, max = 0;
        for (Ping ping : d.pings) {
            min = Math.min(min, ping.ms());
            max = Math.max(max, ping.ms());
        }
        return new int[] {min, max};
    }

    /** Fastest elytra speed in the last minute, and whether each mode was used. */
    public Travel travel(Player p) {
        Data d = data.get(p.getUniqueId());
        Travel t = new Travel();
        if (d == null) return t;
        for (Move m : d.moves) {
            switch (m.mode()) {
                case ELYTRA -> t.elytraTop = Math.max(t.elytraTop, m.speed());
                case VEHICLE -> t.vehicle = true;
                case FLYING -> t.flying = true;
                default -> { }
            }
        }
        return t;
    }

    public int takeChunkMoves(Player p) {
        Data d = data.get(p.getUniqueId());
        if (d == null) return 0;
        int n = d.chunkMoves;
        d.chunkMoves = 0;
        return n;
    }

    public static final class Travel {
        public double elytraTop = -1;
        public boolean vehicle;
        public boolean flying;
    }
}
