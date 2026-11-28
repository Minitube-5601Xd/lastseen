package me.josema.horror.systems;

import me.josema.horror.Main;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * MÚSICA POR ETAPAS (1.5, solo con el pack). Muy poca y con mucho silencio: el silencio es lo que
 * hace que la música dé miedo. En la etapa 1 casi nunca suena; a partir de la 4 aparecen los drones;
 * la canción buena solo en el final ({@link #finale}).
 *
 * <p>Las pistas del pack son {@code lastseen:music.stage1} … {@code stage6} y {@code lastseen:music.finale}
 * (en la beta, marcadores de posición; se cambian por las de verdad sin tocar el plugin). Suenan en la
 * categoría Música, así que respetan el volumen de música de cada jugador.
 */
public final class MusicSystem {

    private final Main plugin;
    private final Map<UUID, Long> next = new HashMap<>();
    private BukkitTask task;

    public MusicSystem(Main plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection cfg() { return plugin.getConfig().getConfigurationSection("music"); }

    public void start() {
        if (task != null) task.cancel();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L * 30, 20L * 20);
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
    }

    private void tick() {
        ConfigurationSection c = cfg();
        if (c == null || !c.getBoolean("enabled", true)) return;
        long now = System.currentTimeMillis();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!plugin.pack().has(p) || !plugin.events().activeIn(p.getWorld())) continue;
            long at = next.computeIfAbsent(p.getUniqueId(), k -> now + minutes(c, "first-delay-minutes", 6));
            if (now < at) continue;
            int stage = Math.max(1, Math.min(6, plugin.stages().stageOf(p)));
            double chance = c.getDoubleList("chance-by-stage").size() >= 6 ? c.getDoubleList("chance-by-stage").get(stage - 1)
                    : new double[]{0.05, 0.1, 0.18, 0.3, 0.4, 0.5}[stage - 1];
            if (ThreadLocalRandom.current().nextDouble() < chance) {
                play(p, "lastseen:music.stage" + stage);
                next.put(p.getUniqueId(), now + (long) (c.getDouble("track-seconds", 90) * 1000) + minutes(c, "silence-minutes", 12));
            } else {
                next.put(p.getUniqueId(), now + minutes(c, "retry-minutes", 4));
            }
        }
    }

    private static long minutes(ConfigurationSection c, String k, double def) {
        double m = c.getDouble(k, def);
        return (long) (m * 60_000L * (0.7 + ThreadLocalRandom.current().nextDouble() * 0.6));
    }

    private void play(Player p, String key) {
        p.stopSound(SoundCategory.MUSIC);
        p.playSound(p.getLocation(), key, SoundCategory.MUSIC, 1f, 1f);
        plugin.debug("música: " + key + " para " + p.getName());
    }

    /** La canción del final, para todos los que tengan el pack. */
    public void finale() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (!plugin.pack().has(p)) continue;
            play(p, "lastseen:music.finale");
            next.put(p.getUniqueId(), System.currentTimeMillis() + 30 * 60_000L);
        }
    }

    /** Corta la música (persecuciones, el apagón…). */
    public void hush(Player p) {
        p.stopSound(SoundCategory.MUSIC);
        next.put(p.getUniqueId(), Math.max(next.getOrDefault(p.getUniqueId(), 0L), System.currentTimeMillis() + 5 * 60_000L));
    }

    public void forget(Player p) { next.remove(p.getUniqueId()); }
}
