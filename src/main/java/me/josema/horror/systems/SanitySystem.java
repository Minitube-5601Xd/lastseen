package me.josema.horror.systems;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.events.WorldEvents;
import me.josema.horror.utils.LocationUtils;
import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

/**
 * Cordura interna. No hay barra ni mensajes: solo un número que
 * modula ligeramente la probabilidad y el tipo de anomalías.
 */
public final class SanitySystem {

    private final Main plugin;
    private final WorldEvents worldEvents;

    private double start, min, maxBoost, isolationRadius;
    private double drainPlay, drainCave, drainDark, drainIsolated, drainNight;
    private double recovery, lossPerAnomaly;

    public SanitySystem(Main plugin, WorldEvents worldEvents) {
        this.plugin = plugin;
        this.worldEvents = worldEvents;
    }

    public void reload() {
        FileConfiguration c = plugin.getConfig();
        start = c.getDouble("sanity.start", 100.0);
        min = c.getDouble("sanity.minimum", 10.0);
        maxBoost = c.getDouble("sanity.max-chance-boost", 1.5);
        isolationRadius = c.getDouble("sanity.isolation-radius", 48.0);
        drainPlay = c.getDouble("sanity.drain-per-minute.playing", 0.05);
        drainCave = c.getDouble("sanity.drain-per-minute.cave", 0.40);
        drainDark = c.getDouble("sanity.drain-per-minute.dark", 0.30);
        drainIsolated = c.getDouble("sanity.drain-per-minute.isolated", 0.20);
        drainNight = c.getDouble("sanity.drain-per-minute.night", 0.10);
        recovery = c.getDouble("sanity.recovery-per-minute", 0.50);
        lossPerAnomaly = c.getDouble("sanity.loss-per-anomaly", 0.5);
    }

    public double startValue() { return start; }

    /** Se llama desde el cerebro en cada revisión; {@code dt} son los segundos transcurridos. */
    public void update(Player p, PlayerData d, double dt) {
        // Movimiento muestreado aquí en lugar de con PlayerMoveEvent (mucho más barato).
        Location loc = p.getLocation();
        if (d.lastLocation != null && d.lastLocation.getWorld() == loc.getWorld()
                && d.lastLocation.distanceSquared(loc) < 0.25) {
            d.idleSeconds += dt;
        } else {
            d.idleSeconds = 0;
        }
        d.lastLocation = loc;

        boolean underground = LocationUtils.isUnderground(p);
        boolean dark = LocationUtils.isDark(p);
        boolean isolated = LocationUtils.isIsolated(p, isolationRadius);
        boolean night = worldEvents.isNight(p.getWorld());

        double perMinute = drainPlay;
        if (underground) { perMinute += drainCave; d.caveSeconds += dt; }
        if (dark) { perMinute += drainDark; d.darkSeconds += dt; }
        if (isolated) { perMinute += drainIsolated; d.isolatedSeconds += dt; }
        if (night) perMinute += drainNight;
        if (!underground && !dark && !isolated && !night) perMinute -= recovery;

        d.sanity = Math.max(min, Math.min(100.0, d.sanity - perMinute * dt / 60.0));
    }

    public void onAnomaly(PlayerData d) {
        d.sanity = Math.max(min, d.sanity - lossPerAnomaly);
    }

    /** Multiplicador de la probabilidad base: 1.0 con cordura plena, hasta 1 + maxBoost. */
    public double chanceFactor(PlayerData d) {
        return 1.0 + ((100.0 - d.sanity) / 100.0) * maxBoost;
    }

    /** Multiplicador del peso de cada anomalía: solo afecta a las "intensas". */
    public double weightFactor(boolean intense, PlayerData d) {
        if (!intense) return 1.0;
        return 1.0 + ((100.0 - d.sanity) / 100.0) * 1.5;
    }
}
