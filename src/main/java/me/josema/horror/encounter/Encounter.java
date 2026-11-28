package me.josema.horror.encounter;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Base de todo lo que le puede pasar a un jugador. Cada encuentro lee su propia
 * sección de config.yml: {@code <categoría>.<clave>.*}.
 *
 * Claves comunes: enabled, weight, cooldown-seconds, global-cooldown-seconds,
 * min-stage, max-stage.
 */
public abstract class Encounter {

    protected final Main plugin;
    private final String key;
    private final Category category;

    protected Encounter(Main plugin, String key, Category category) {
        this.plugin = plugin;
        this.key = key;
        this.category = category;
    }

    public final String key() { return key; }
    public final Category category() { return category; }

    /** Ruta en config: "anomalies.footsteps." */
    public final String path() { return category.section() + "." + key + "."; }

    // ---- valores por defecto que cada encuentro puede ajustar -----------------
    protected double defaultWeight() { return 1.0; }
    protected long defaultCooldownSeconds() { return 1800; }
    protected long defaultGlobalCooldownSeconds() { return 0; }
    protected int defaultMinStage() { return 1; }

    /**
     * Grupo para activar/desactivar familias enteras (config: categories.<grupo>.enabled).
     * sound, chat, world, entity, structure, archive.
     */
    public String group() {
        return switch (category) {
            case ENTITY -> "entity";
            case STRUCTURE -> "structure";
            default -> "world";
        };
    }

    /**
     * Alcance de lo que ocurre (no mezclar): personal = alucinación solo en tu cliente;
     * individual = algo real que solo ves tú; shared = cambia el mundo para todos;
     * server = lo vive todo el servidor.
     */
    public String scope() {
        return switch (category) {
            case ENTITY -> "individual";
            case STRUCTURE -> "shared";
            default -> "personal";
        };
    }

    /** Las "intensas" ganan peso cuando baja la cordura. */
    public boolean intense() { return false; }

    /** Variantes que se pueden pedir con /lastseen test. */
    public List<String> variants() { return List.of(); }

    /** Descripción corta (solo para admins). */
    public abstract String describe();

    // ---- configuración ----------------------------------------------------
    protected final FileConfiguration cfg() { return plugin.getConfig(); }

    protected final double num(String name, double def) { return cfg().getDouble(path() + name, def); }
    protected final int integer(String name, int def) { return cfg().getInt(path() + name, def); }
    protected final boolean bool(String name, boolean def) { return cfg().getBoolean(path() + name, def); }
    protected final String str(String name, String def) { return cfg().getString(path() + name, def); }
    protected final List<String> list(String name) { return cfg().getStringList(path() + name); }

    public final boolean enabled() { return bool("enabled", true); }
    public final double weight() { return Math.max(0, num("weight", defaultWeight())); }
    public final long cooldownMillis() { return Math.max(0, cfg().getLong(path() + "cooldown-seconds", defaultCooldownSeconds())) * 1000L; }
    public final long globalCooldownMillis() { return Math.max(0, cfg().getLong(path() + "global-cooldown-seconds", defaultGlobalCooldownSeconds())) * 1000L; }
    public final int minStage() { return integer("min-stage", defaultMinStage()); }

    /**
     * 1.4 — Factor para probabilidades internas con "etapa mínima" (variantes hostiles, revelaciones):
     * por debajo de la etapa, stage-scaling.below-min-hostile (0.25); por encima, sube
     * stage-scaling.hostile-per-stage (0.3) por cada etapa. Nunca bloquea del todo.
     */
    protected double stageChance(Player p, int minStage) {
        var c = plugin.getConfig();
        if (c.getBoolean("stage-scaling.hard-gates", false))
            return plugin.events().effectiveStage(p) >= minStage ? 1.0 : 0.0;
        int st = plugin.events().effectiveStage(p);
        if (st < minStage) return c.getDouble("stage-scaling.below-min-hostile", 0.25);
        return 1.0 + c.getDouble("stage-scaling.hostile-per-stage", 0.3) * (st - minStage);
    }
    public final int maxStage() { return integer("max-stage", 6); }

    // ---- ejecución --------------------------------------------------------

    /** Comprobación barata para decidir si puede salir en la ruleta. */
    public boolean available(Player p, PlayerData d) { return true; }

    /**
     * Intenta iniciar el encuentro.
     * @param force   true desde /lastseen test: ignora azar, etapa y cooldowns, y relaja
     *                condiciones "blandas"; las de seguridad se mantienen.
     * @param variant variante pedida (o null = aleatoria).
     */
    public abstract Result start(Player p, PlayerData d, boolean force, String variant);

    /** Elige una variante ponderada leyendo {@code variants.<nombre>} de la config. */
    protected final String pickVariant(String requested, List<String> names, double... defaults) {
        if (requested != null) {
            String r = requested.toLowerCase(Locale.ROOT);
            for (String n : names) if (n.equals(r)) return n;
            return null;
        }
        double total = 0;
        double[] w = new double[names.size()];
        for (int i = 0; i < names.size(); i++) {
            w[i] = Math.max(0, num("variants." + names.get(i), i < defaults.length ? defaults[i] : 1.0));
            total += w[i];
        }
        if (total <= 0) return names.get(0);
        double roll = ThreadLocalRandom.current().nextDouble() * total;
        for (int i = 0; i < names.size(); i++) {
            roll -= w[i];
            if (roll <= 0) return names.get(i);
        }
        return names.get(names.size() - 1);
    }

    protected static double chance() { return ThreadLocalRandom.current().nextDouble(); }
}
