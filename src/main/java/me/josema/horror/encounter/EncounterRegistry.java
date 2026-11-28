package me.josema.horror.encounter;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Todos los encuentros registrados, la ruleta ponderada y el disparo con sus cooldowns.
 */
public final class EncounterRegistry {

    private final Main plugin;
    private final Map<String, Encounter> byKey = new LinkedHashMap<>();
    /** Cooldown global por encuentro (que no le pase lo mismo a dos jugadores seguidos). */
    private final Map<String, Long> globalCooldowns = new HashMap<>();

    public EncounterRegistry(Main plugin) {
        this.plugin = plugin;
    }

    public void register(Encounter e) {
        byKey.put(e.key(), e);
    }

    public Encounter get(String key) {
        return key == null ? null : byKey.get(key.toLowerCase(Locale.ROOT));
    }

    public Collection<Encounter> all() { return byKey.values(); }

    public List<Encounter> of(Category c) {
        List<Encounter> out = new ArrayList<>();
        for (Encounter e : byKey.values()) if (e.category() == c) out.add(e);
        return out;
    }

    /** ¿Puede salir este encuentro ahora para este jugador (sin azar)? */
    public boolean groupEnabled(Encounter e) {
        return plugin.getConfig().getBoolean("categories." + e.group() + ".enabled", true);
    }

    public boolean eligible(Encounter e, Player p, PlayerData d, int stage, long now) {
        if (!e.enabled() || !groupEnabled(e)) return false;
        // 1.4: min-stage/max-stage ya no bloquean (salvo stage-scaling.hard-gates: true);
        // fuera de su rango salen mucho menos (ver stageFactor).
        if (hardGates() && (stage < e.minStage() || stage > e.maxStage())) return false;
        if (d.onCooldown(e.key(), now)) return false;
        Long g = globalCooldowns.get(e.key());
        if (g != null && now < g) return false;
        try {
            return e.available(p, d);
        } catch (RuntimeException | LinkageError ex) {
            plugin.debug("available() falló en " + e.key() + ": " + ex);
            return false;
        }
    }

    /** Elige y ejecuta algo para el jugador. Prueba hasta 3 candidatos si los primeros no encuentran sitio. */
    public Result roll(Player p, PlayerData d, int stage) {
        long now = System.currentTimeMillis();
        List<Encounter> options = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        for (Encounter e : byKey.values()) {
            if (!eligible(e, p, d, stage, now)) continue;
            double w = e.weight() * plugin.sanity().weightFactor(e.intense(), d)
                    * plugin.getConfig().getDouble("categories." + e.group() + ".weight-multiplier", 1.0)
                    * chainFactor(e, p)
                    * stageFactor(e, stage);
            if (w <= 0) continue;
            options.add(e);
            weights.add(w);
        }
        Result last = Result.fail("nada elegible");
        for (int attempt = 0; attempt < 3 && !options.isEmpty(); attempt++) {
            int i = pick(weights);
            Encounter e = options.remove(i);
            weights.remove(i);
            last = trigger(e, p, d, false, null);
            if (last.ok()) return last;
            plugin.debug(e.key() + " no pudo ocurrir para " + p.getName() + ": " + last.message());
        }
        return last;
    }

    private static int pick(List<Double> weights) {
        double total = 0;
        for (double w : weights) total += w;
        double roll = ThreadLocalRandom.current().nextDouble() * total;
        for (int i = 0; i < weights.size(); i++) {
            roll -= weights.get(i);
            if (roll <= 0) return i;
        }
        return weights.size() - 1;
    }

    /**
     * Ejecuta un encuentro. Las pruebas (force) no gastan cooldowns ni cuentan para la historia.
     * Nunca propaga excepciones: devuelven un fallo con el motivo.
     */
    public Result trigger(Encounter e, Player p, PlayerData d, boolean force, String variant) {
        if (!force && !e.enabled()) return Result.fail("desactivado en config.yml (" + e.path() + "enabled)");
        if (p.isDead()) return Result.fail("el jugador está muerto");
        // Las pruebas forzadas reintentan: casi todos los "no hay sitio" vienen de puntos al azar
        // (testing.force-retries). Los encuentros normales no: si no hay sitio, no pasa nada.
        int attempts = force ? Math.max(1, plugin.getConfig().getInt("testing.force-retries", 4)) : 1;
        Result r = null;
        for (int i = 0; i < attempts; i++) {
            r = startSafely(e, p, d, force, variant);
            if (r.ok() || String.valueOf(r.message()).startsWith("error interno")) break;
        }
        if (r == null) r = Result.fail("sin resultado");
        if (!r.ok()) {
            if (attempts > 1 && !String.valueOf(r.message()).startsWith("error interno")) r = Result.fail(r.message() + " (" + attempts + " intentos)");
            return r;
        }

        long now = System.currentTimeMillis();
        if (!force) {
            double k = plugin.events().cooldownScale();
            d.cooldowns.put(e.key(), now + (long) (e.cooldownMillis() * k));
            if (e.globalCooldownMillis() > 0) globalCooldowns.put(e.key(), now + (long) (e.globalCooldownMillis() * k));
            d.lastEventMillis = now;
            d.anomaliesSeen++;
            plugin.sanity().onAnomaly(d);
            plugin.story().countSeen(p.getUniqueId(), e.key());
        }
        plugin.story().log(p.getUniqueId(), e.key() + (force ? " (test)" : ""), r.message());
        plugin.debug(e.key() + " -> " + p.getName() + (force ? " (forzada)" : "") + ": " + r.message());
        return r;
    }

    /**
     * Lanza el encuentro sin que nada se escape: atrapa también los errores de enlace
     * (NoSuchMethodError, NoClassDefFoundError: un jar que no casa con la versión de Paper) y, si
     * falla, borra cualquier figura que se hubiera creado a medias y que no tenga sesión.
     */
    private Result startSafely(Encounter e, Player p, PlayerData d, boolean force, String variant) {
        java.util.Set<java.util.UUID> before = new java.util.HashSet<>();
        for (me.josema.horror.puppet.Puppet pu : plugin.puppets().all()) before.add(pu.id());
        int sessionsBefore = plugin.sessions().active().size();
        Result r;
        try {
            r = e.start(p, d, force, variant);
            if (r == null) r = Result.fail("sin resultado");
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Encuentro " + e.key() + " cancelado por error", ex);
            r = Result.fail("error interno: " + ex.getClass().getSimpleName()
                    + (ex.getMessage() != null ? " - " + ex.getMessage() : "") + " (traza en la consola)");
        }
        if (!r.ok() && plugin.sessions().active().size() == sessionsBefore) {
            int n = 0;
            for (me.josema.horror.puppet.Puppet pu : plugin.puppets().all()) {
                if (!before.contains(pu.id())) {
                    pu.remove();
                    n++;
                }
            }
            if (n > 0) plugin.debug(e.key() + ": retiradas " + n + " figuras huérfanas tras un fallo");
        }
        return r;
    }

    public void clearCooldowns() { globalCooldowns.clear(); }

    private boolean hardGates() { return plugin.getConfig().getBoolean("stage-scaling.hard-gates", false); }

    /**
     * 1.4 — TODO puede salir en TODAS las etapas; las etapas altas lo hacen más frecuente,
     * sobre todo lo peligroso (THEPROOFERIA, la Tibicena, Los Prestados, los dobles, Los de Abajo).
     * Fuera de su rango "natural" (min/max-stage) solo se multiplica por stage-scaling.outside-range.
     */
    public double stageFactor(Encounter e, int stage) {
        var c = plugin.getConfig();
        if (!c.getBoolean("stage-scaling.enabled", true)) return 1.0;
        boolean danger = c.getStringList("stage-scaling.dangerous").contains(e.key());
        double per = danger ? c.getDouble("stage-scaling.dangerous-per-stage", 0.45) : c.getDouble("stage-scaling.per-stage", 0.12);
        double f = 1.0 + per * Math.max(0, stage - 1);
        if (stage < e.minStage() || stage > e.maxStage()) f *= c.getDouble("stage-scaling.outside-range", 0.3);
        return f;
    }

    // ------------------------------------------------------------------
    //  Cadenas: unos encuentros hacen más probables otros (config: chains.links)
    // ------------------------------------------------------------------

    /** Algo significativo le ha pasado a este jugador ("watcher-noticed", "archive-read"...). */
    public void fire(Player p, String event) {
        if (!plugin.getConfig().getBoolean("chains.enabled", true)) return;
        for (Map<?, ?> link : plugin.getConfig().getMapList("chains.links")) {
            if (!event.equals(String.valueOf(link.get("after")))) continue;
            double hours = toDouble(link.get("hours"), 6);
            plugin.story().flag(p.getUniqueId(), "chain:" + event, System.currentTimeMillis() + (long) (hours * 3_600_000L));
            plugin.debug("cadena: " + p.getName() + " -> " + event + " (" + hours + " h)");
        }
    }

    /** Multiplicador de peso por cadenas activas. */
    public double chainFactor(Encounter e, Player p) {
        if (!plugin.getConfig().getBoolean("chains.enabled", true)) return 1.0;
        double f = 1.0;
        for (Map<?, ?> link : plugin.getConfig().getMapList("chains.links")) {
            if (!e.key().equals(String.valueOf(link.get("boost")))) continue;
            if (plugin.story().hasFlag(p.getUniqueId(), "chain:" + link.get("after"))) f *= toDouble(link.get("factor"), 2.0);
        }
        return f;
    }

    private static double toDouble(Object o, double def) {
        if (o instanceof Number n) return n.doubleValue();
        try {
            return o == null ? def : Double.parseDouble(o.toString());
        } catch (NumberFormatException ex) {
            return def;
        }
    }
}
