package me.josema.horror.systems;

import me.josema.horror.Main;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * EL ZUMBIDO (1.4.1). Sonidos de Minecraft lanzados tan seguidos, tan graves y con el tono tan
 * movido que dejan de sonar a lo que son y se convierten en un ruido distorsionado.
 *
 *  - {@link #chase}: mientras THEPROOFERIA o la Tibicena te persiguen (lo llama el
 *    {@code Chaser} cada tick). Cuanto más cerca, más capas, más volumen y más se abre el tono.
 *    Al acabar la persecución se corta de golpe: silencio.
 *  - {@link #burst}: una ráfaga corta suelta (la anomalía "distortion"): zumbido, voz rota o estática.
 *
 * Solo lo oye el jugador afectado. Cada capa es un sonido vanilla (sin paquete de recursos).
 */
public final class Drone {

    /** Una capa: sonido, tono mínimo/máximo, volumen, cada cuántos ticks. */
    record Layer(String sound, float minPitch, float maxPitch, double volume, int every, double fromCloseness) {}

    private static final List<Layer> DEFAULT_LAYERS = List.of(
            new Layer("minecraft:block.portal.ambient", 0.5f, 0.62f, 0.35, 2, 0.0),     // siseo
            new Layer("minecraft:entity.minecart.riding", 0.5f, 0.58f, 0.6, 2, 0.0),    // retumbo
            new Layer("minecraft:block.fire.ambient", 0.5f, 0.9f, 0.7, 1, 0.25),        // estática
            new Layer("minecraft:block.beacon.ambient", 0.5f, 0.56f, 0.9, 3, 0.4),      // zumbido grave
            new Layer("minecraft:entity.warden.heartbeat", 0.5f, 0.6f, 1.0, 14, 0.55),  // latido
            new Layer("minecraft:entity.elder_guardian.ambient", 0.5f, 0.55f, 0.5, 9, 0.75));

    private final Main plugin;
    /** Qué sonidos se han lanzado a cada jugador (para cortarlos de golpe). */
    private final Map<UUID, Long> chasing = new HashMap<>();
    private int tick;

    public Drone(Main plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection cfg() { return plugin.getConfig().getConfigurationSection("chase-drone"); }

    private List<Layer> layers() {
        ConfigurationSection c = cfg();
        List<Layer> out = new ArrayList<>();
        if (c != null) {
            for (Map<?, ?> m : c.getMapList("layers")) {
                try {
                    out.add(new Layer(String.valueOf(m.get("sound")),
                            (float) num(m, "min-pitch", 0.5), (float) num(m, "max-pitch", 0.6),
                            num(m, "volume", 0.5), Math.max(1, (int) num(m, "every", 2)),
                            num(m, "from-closeness", 0.0)));
                } catch (RuntimeException ex) {
                    plugin.debug("capa de chase-drone mal escrita: " + m);
                }
            }
        }
        return out.isEmpty() ? DEFAULT_LAYERS : out;
    }

    private static double num(Map<?, ?> m, String key, double def) {
        Object v = m.get(key);
        return v instanceof Number n ? n.doubleValue() : def;
    }

    /** ¿Suena el zumbido para este tipo de entidad? (chase-drone.entities: {tipo: intensidad}). */
    public double intensityFor(String kind) {
        ConfigurationSection c = cfg();
        if (c != null && !c.getBoolean("enabled", true)) return 0;
        if (c == null || !c.isConfigurationSection("entities")) {
            return kind.equals("theprooferia") || kind.equals("tibicena") ? 1.0 : 0.0;
        }
        return c.getDouble("entities." + kind, 0.0);
    }

    /**
     * Un tick de persecución. @param distance a cuánto está el que te persigue.
     */
    public void chase(Player p, String kind, double distance) {
        double k = intensityFor(kind);
        if (k <= 0 || p == null || !p.isOnline()) return;
        tick++;
        double range = cfg() == null ? 32 : cfg().getDouble("range", 32);
        double closeness = Math.max(0, Math.min(1, 1 - distance / range));   // 0 lejos, 1 encima
        double master = (cfg() == null ? 1.0 : cfg().getDouble("volume", 1.0)) * k;
        Location at = p.getLocation();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        // 1.5: con el pack, en vez de muchas capas (y el "tic tic"): EL MOTOR. Un sample repetido tan rápido
        // que deja de ser un tic y se convierte en una nota. Sube de tono al acercarse; de cerca entra la capa áspera.
        if (plugin.pack().has(p) && (cfg() == null || cfg().getBoolean("pack-motor", true))) {
            if (tick % 60 == 1) p.playSound(at, "lastseen:chase.motor", SoundCategory.HOSTILE, (float) Math.min(1.0, master * (0.45 + 0.55 * closeness)),
                    (float) (0.8 + 0.45 * closeness));
            if (closeness > 0.6 && tick % 40 == 7) p.playSound(at, "lastseen:chase.motor_close", SoundCategory.HOSTILE, (float) Math.min(1.0, master * closeness), 1f);
            chasing.put(p.getUniqueId(), System.currentTimeMillis());
            return;
        }
        for (Layer l : layers()) {
            if (closeness < l.fromCloseness() || tick % l.every() != 0) continue;
            // de cerca, el tono se abre más (más distorsión)
            float spread = (float) (0.4 + 0.6 * closeness);
            float pitch = l.minPitch() + (float) r.nextDouble() * (l.maxPitch() - l.minPitch()) * spread;
            double vol = l.volume() * master * (0.35 + 0.65 * closeness);
            plugin.ambient().play(p, at, l.sound(), SoundCategory.HOSTILE, vol, Math.max(0.5f, Math.min(2f, pitch)));
        }
        chasing.put(p.getUniqueId(), System.currentTimeMillis());
    }

    /** Fin de la persecución: el ruido se corta de golpe. */
    public void stop(Player p) {
        if (p == null || chasing.remove(p.getUniqueId()) == null) return;
        if (cfg() != null && !cfg().getBoolean("cut-to-silence", true)) return;
        for (Layer l : layers()) p.stopSound(l.sound(), SoundCategory.HOSTILE);
        p.stopSound("lastseen:chase.motor", SoundCategory.HOSTILE);
        p.stopSound("lastseen:chase.motor_close", SoundCategory.HOSTILE);
    }

    /**
     * Ráfaga suelta de sonido distorsionado (la anomalía "distortion").
     *  drone  zumbido que sube y se corta
     *  voice  una voz que no se entiende (aldeano y respiración, rotos)
     *  static estática de radio
     * @return lo que dura en ticks
     */
    public int burst(Player p, String kind, int ticks) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        me.josema.horror.encounter.Timeline t = new me.josema.horror.encounter.Timeline("distortion:" + kind, p);
        List<String> used = new ArrayList<>();
        for (int i = 0; i < ticks; i++) {
            final int n = i;
            double env = Math.sin(Math.PI * n / ticks);   // sube y baja
            switch (kind) {
                case "voice" -> {
                    if (n % 2 == 0) {
                        String s = r.nextBoolean() ? "minecraft:entity.villager.ambient" : "minecraft:entity.player.breath";
                        used.add(s);
                        float pitch = 0.5f + (float) r.nextDouble() * 0.15f;
                        t.at(n, () -> plugin.ambient().play(p, p.getLocation(), s, SoundCategory.AMBIENT, 0.6 * env + 0.1, pitch));
                    }
                }
                case "static" -> {
                    used.add("minecraft:block.fire.ambient");
                    used.add("minecraft:block.note_block.hat");
                    float pitch = 0.5f + (float) r.nextDouble() * 1.4f;
                    t.at(n, () -> plugin.ambient().play(p, p.getLocation(), "minecraft:block.fire.ambient", SoundCategory.AMBIENT, 0.8, pitch));
                    if (n % 3 == 0) t.at(n, () -> plugin.ambient().play(p, p.getLocation(), "minecraft:block.note_block.hat",
                            SoundCategory.AMBIENT, 0.25, 0.5f + (float) Math.random()));
                }
                default -> {   // drone
                    used.add("minecraft:block.beacon.ambient");
                    used.add("minecraft:block.portal.ambient");
                    float pitch = 0.5f + 0.2f * (float) n / ticks;
                    if (n % 2 == 0) t.at(n, () -> plugin.ambient().play(p, p.getLocation(), "minecraft:block.beacon.ambient", SoundCategory.AMBIENT, 1.0 * env + 0.2, pitch));
                    if (n % 3 == 0) t.at(n, () -> plugin.ambient().play(p, p.getLocation(), "minecraft:block.portal.ambient", SoundCategory.AMBIENT, 0.4 * env, pitch));
                }
            }
        }
        // y se corta de golpe
        t.at(ticks + 1, () -> {
            for (String s : new java.util.LinkedHashSet<>(used)) p.stopSound(s, SoundCategory.AMBIENT);
        });
        plugin.sessions().add(t);
        return ticks + 1;
    }
}
