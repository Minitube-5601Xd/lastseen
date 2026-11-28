package me.josema.horror.systems;

import me.josema.horror.Main;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Rastro de posiciones de cada jugador (una muestra por segundo, en memoria, máx. ~2 h).
 * Lo usa "La Repetición": algo que recorre, exactamente, el camino que hiciste hace un rato.
 * Nunca se guarda en disco.
 */
public final class Breadcrumbs {

    /** Una muestra. valid = estaba de pie en el suelo (no volando, ni en barca, ni nadando). */
    public record Crumb(UUID world, double x, double y, double z, float yaw, boolean valid, long time) {
        public Location toLocation() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, 0f);
        }
    }

    /** Buffer circular por jugador. */
    public static final class Trail {
        private final Crumb[] data;
        private int head;
        private int size;

        Trail(int capacity) { data = new Crumb[capacity]; }

        void add(Crumb c) {
            data[head] = c;
            head = (head + 1) % data.length;
            if (size < data.length) size++;
        }

        public int size() { return size; }

        /** i = 0 es la más antigua. */
        public Crumb get(int i) {
            int start = (head - size + data.length) % data.length;
            return data[(start + i) % data.length];
        }
    }

    private final Main plugin;
    private final Map<UUID, Trail> trails = new HashMap<>();
    private BukkitTask task;
    private int capacity = 7200;

    public Breadcrumbs(Main plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        capacity = Math.max(600, plugin.getConfig().getInt("breadcrumbs.max-samples", 7200));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::sample, 40L, 20L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void sample() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            boolean valid = p.getLocation().subtract(0, 0.2, 0).getBlock().getType().isSolid() && !p.isFlying() && !p.isGliding() && !p.isInsideVehicle()
                    && !p.isSwimming() && !p.isInWater() && p.getGameMode() != GameMode.SPECTATOR;
            trails.computeIfAbsent(p.getUniqueId(), k -> new Trail(capacity))
                    .add(new Crumb(l.getWorld().getUID(), l.getX(), l.getY(), l.getZ(), l.getYaw(), valid, now));
        }
    }

    public Trail trail(UUID id) { return trails.get(id); }

    public void forget(UUID id) { trails.remove(id); }

    /** ¿Ha estado este jugador cerca de este punto en las últimas ~2 h? */
    public boolean hasBeenNear(UUID id, Location loc, double radius) {
        Trail t = trails.get(id);
        if (t == null) return false;
        double r2 = radius * radius;
        UUID w = loc.getWorld().getUID();
        for (int i = 0; i < t.size(); i += 5) {
            Crumb c = t.get(i);
            if (!c.world().equals(w)) continue;
            double dx = c.x() - loc.getX(), dz = c.z() - loc.getZ();
            if (dx * dx + dz * dz <= r2) return true;
        }
        return false;
    }
}
