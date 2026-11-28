package me.josema.horror.systems;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.events.WorldEvents;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * El "cerebro". UNA sola tarea repetitiva para todo el servidor (no una por jugador)
 * que decide si algún jugador recibe algo. La mayoría de las veces, no pasa nada.
 */
public final class EventSystem {

    private final Main plugin;
    private final WorldEvents worldEvents;
    private final SanitySystem sanity;

    private BukkitTask task;
    private long lastGlobalEvent;
    private long lastSave;

    private boolean enabled;
    private Set<String> worlds = new HashSet<>();
    private int intervalSeconds;
    private double baseChance;
    private long globalGapMillis, playerGapMillis, joinGraceMillis, deathGraceMillis;
    private int maxSimultaneous;
    private double idleSkipSeconds;
    private double presencePerPlayerHour;

    /** MODO CAOS (pruebas): mucha más frecuencia, sin huecos ni periodos de gracia. */
    private boolean chaos;
    private double chaosChance = 30;

    public EventSystem(Main plugin, WorldEvents worldEvents, SanitySystem sanity) {
        this.plugin = plugin;
        this.worldEvents = worldEvents;
        this.sanity = sanity;
    }

    public void reload() {
        FileConfiguration c = plugin.getConfig();
        enabled = c.getBoolean("enabled", true);
        worlds = new HashSet<>(c.getStringList("worlds"));
        intervalSeconds = Math.max(1, c.getInt("timing.check-interval-seconds", 10));
        // 1.5: ritmo general (preset: lento | normal | intenso) encima de lo que tengas en timing
        preset = c.getString("preset", "normal").toLowerCase(java.util.Locale.ROOT).trim();
        if (!c.isConfigurationSection("presets." + preset)) preset = "normal";
        presetChance = c.getDouble("presets." + preset + ".chance-multiplier", 1.0);
        presetCooldown = c.getDouble("presets." + preset + ".cooldown-multiplier", 1.0);
        baseChance = c.getDouble("timing.base-chance-per-check", 0.012) * presetChance;
        globalGapMillis = c.getLong("timing.global-min-gap-seconds", 45) * 1000L;
        playerGapMillis = c.getLong("timing.player-min-gap-seconds", 420) * 1000L;
        maxSimultaneous = Math.max(1, c.getInt("timing.max-simultaneous-events", 2));
        joinGraceMillis = c.getLong("timing.join-grace-seconds", 600) * 1000L;
        deathGraceMillis = c.getLong("timing.death-grace-seconds", 900) * 1000L;
        idleSkipSeconds = c.getDouble("timing.idle-skip-seconds", 120);
        presencePerPlayerHour = c.getDouble("theprooferia-presence.per-player-hour", 2.5);
        chaos = c.getBoolean("testing.chaos.enabled", false);
        chaosChance = c.getDouble("testing.chaos.chance-multiplier", 30);
    }

    public void start() {
        stop();
        long ticks = intervalSeconds * 20L;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, ticks, ticks);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    public boolean isEnabled() { return enabled; }

    public boolean chaos() { return chaos; }
    public double chaosMultiplier() { return chaosChance; }

    /** Factor de cooldowns (1 normal; muy pequeño en caos). */
    /** Factor de TODOS los cooldowns de encuentros: timing.cooldown-multiplier (1.4.1), o el del caos. */
    public double cooldownScale() {
        return chaos ? plugin.getConfig().getDouble("testing.chaos.cooldown-multiplier", 0.005)
                : plugin.getConfig().getDouble("timing.cooldown-multiplier", 0.5) * presetCooldown;
    }

    /** 1.5: el ritmo elegido en config (preset) y sus factores. */
    private String preset = "normal";
    private double presetChance = 1.0, presetCooldown = 1.0;

    public String preset() { return preset + " (probabilidad ×" + presetChance + ", cooldowns ×" + presetCooldown + ")"; }

    /** Factor para las probabilidades de variantes raras (hostiles) en caos. */
    public double rareScale() {
        return chaos ? plugin.getConfig().getDouble("testing.chaos.rare-variant-multiplier", 6) : 1.0;
    }

    public void setChaos(boolean on, double multiplier) {
        chaos = on;
        if (multiplier > 0) chaosChance = multiplier;
        lastGlobalEvent = 0;
    }

    /** Etapa que se usa para elegir encuentros (en caos, como mínimo testing.chaos.min-stage). */
    public int effectiveStage(Player p) {
        int s = plugin.stages().stageOf(p);
        if (chaos) s = Math.max(s, plugin.getConfig().getInt("testing.chaos.min-stage", 5));
        return s;
    }
    public Set<String> worlds() { return worlds; }
    public boolean activeIn(org.bukkit.World w) { return worlds.isEmpty() || worlds.contains(w.getName()); }
    public int intervalSeconds() { return intervalSeconds; }
    public long joinGraceMillis() { return joinGraceMillis; }
    public long deathGraceMillis() { return deathGraceMillis; }
    public double baseChance() { return baseChance; }

    /** Marca un evento global (lo usan también los sistemas pasivos para no amontonar cosas). */
    public void markGlobalEvent() { lastGlobalEvent = System.currentTimeMillis(); }
    public boolean globalGapReady() { return System.currentTimeMillis() - lastGlobalEvent >= globalGapMillis; }

    private void tick() {
        long t0 = System.nanoTime();
        try {
            tickInner();
        } finally {
            Perf.record("cerebro (cada " + intervalSeconds + " s)", System.nanoTime() - t0);
        }
    }

    private void tickInner() {
        try {
            long now = System.currentTimeMillis();
            if (now - lastSave > 300_000L) {
                lastSave = now;
                plugin.story().save();
            }
            plugin.passive().tickCompasses(now);
            if (!enabled) return;
            worldEvents.tick();

            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            StoryStore store = plugin.story();

            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!activeIn(p.getWorld())) continue;
                if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR) continue;

                PlayerData d = plugin.dataOf(p);
                sanity.update(p, d, intervalSeconds);

                StoryStore.PlayerRecord rec = store.record(p.getUniqueId());
                rec.lastName = p.getName();
                if (d.idleSeconds < idleSkipSeconds) {
                    rec.exposureMinutes += intervalSeconds / 60.0;
                    // "Él" se hace más presente cuanta más gente juega.
                    store.addPresence(presencePerPlayerHour * intervalSeconds / 3600.0);
                }

                if (now < d.protectedUntil && !chaos) continue;
                if (now - d.lastCombat < 15_000L) continue; // en pleno combate, nada (ni en caos)
                if (d.isBusy(now) && !chaos) continue;
                // en caos, varias cosas a la vez sobre el mismo jugador
                int maxOwn = chaos ? plugin.getConfig().getInt("testing.chaos.max-sessions-per-player", 3) : 1;
                if (plugin.sessions().countFor(p.getUniqueId()) >= maxOwn) continue;
                if (d.idleSeconds >= idleSkipSeconds && !chaos) continue;
                if (!chaos && now - d.lastEventMillis < playerGapMillis) continue;
                if (!chaos && now - lastGlobalEvent < globalGapMillis) continue;
                if (!chaos && countBusy(now) >= maxSimultaneous) continue;

                int stage = effectiveStage(p);
                // 1.3: en la etapa del director, el ritmo lo lleva el director (no el azar).
                if (plugin.director().enabled() && stage >= plugin.director().minStage()) {
                    if (plugin.director().tick(p, d, now)) lastGlobalEvent = now;
                    if (!chaos) continue;   // en caos, además del director, tiradas normales
                }
                double chance = baseChance * plugin.stages().chanceMultiplier(stage) * sanity.chanceFactor(d)
                        * (chaos ? chaosChance : pacing(p, now));
                int rolls = chaos ? Math.max(1, plugin.getConfig().getInt("testing.chaos.rolls-per-check", 2)) : 1;
                for (int i = 0; i < rolls; i++) {
                    if (rnd.nextDouble() > chance) continue;
                    if (plugin.encounters().roll(p, d, stage).ok()) lastGlobalEvent = now;
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            // Un error aquí no debe matar la tarea ni afectar al servidor.
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Error en el ciclo de eventos", ex);
        }
    }

    /**
     * 1.5 — ritmo de la sesión: al entrar cuesta arrancar (calentamiento) y en sesiones muy largas
     * afloja un poco, para que lo raro no se vuelva ruido de fondo. 1.0 = sin cambios.
     */
    double pacing(Player p, long now) {
        var c = plugin.getConfig();
        if (!c.getBoolean("pacing.enabled", true)) return 1.0;
        long login = p.getLastLogin();
        if (login <= 0 || login > now) return 1.0;
        double minutes = (now - login) / 60_000.0;
        return pacingFactor(minutes, c.getDouble("pacing.warmup-minutes", 10), c.getDouble("pacing.warmup-start", 0.35),
                c.getDouble("pacing.long-session-minutes", 150), c.getDouble("pacing.long-session-factor", 0.75));
    }

    public static double pacingFactor(double minutes, double warm, double start, double longMin, double longFactor) {
        double f = warm <= 0 ? 1.0 : start + (1.0 - start) * Math.min(1.0, Math.max(0, minutes) / warm);
        if (longMin > 0 && minutes > longMin) f *= longFactor;
        return f;
    }

    private int countBusy(long now) {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.dataOf(p).isBusy(now) || plugin.sessions().countFor(p.getUniqueId()) > 0) n++;
        }
        return n;
    }
}
