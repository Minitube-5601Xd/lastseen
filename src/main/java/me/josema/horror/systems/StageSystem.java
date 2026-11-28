package me.josema.horror.systems;

import me.josema.horror.Main;
import me.josema.horror.data.StoryStore;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * Etapas del terror, POR JUGADOR. No son estrictamente lineales: dependen del tiempo
 * jugado, de lo que cada uno ha presenciado, de una "sensibilidad" propia (estable,
 * derivada de su UUID) y, para las dos últimas, de la presencia global de THEPROOFERIA.
 * Dos amigos jugando juntos pueden estar en etapas distintas y vivir cosas distintas.
 *
 *  1 Normalidad · 2 Sospecha · 3 Reconocimiento · 4 Interferencia · 5 Manifestación · 6 La sesión perdida
 */
public final class StageSystem {

    public static final String[] NAMES = {
            "?", "Normalidad", "Sospecha", "Reconocimiento", "Interferencia", "Manifestación", "La sesión perdida"
    };

    private final Main plugin;
    private double[] thresholds = {0, 40, 110, 220, 360, 520};
    private double[] multipliers = {0.35, 0.7, 1.0, 1.15, 1.3, 1.45};
    private double minutesPerWitness = 4;
    private double sensitivitySpread = 0.15;
    private double presenceFor5 = 30;
    private double presenceFor6 = 75;

    public StageSystem(Main plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        FileConfiguration c = plugin.getConfig();
        thresholds = readList(c.getDoubleList("stages.thresholds-minutes"), thresholds);
        multipliers = readList(c.getDoubleList("stages.chance-multiplier"), multipliers);
        minutesPerWitness = c.getDouble("stages.minutes-per-witnessed-anomaly", 4);
        sensitivitySpread = c.getDouble("stages.sensitivity-spread", 0.15);
        presenceFor5 = c.getDouble("stages.presence-for-manifestation", 30);
        presenceFor6 = c.getDouble("stages.presence-for-lost-session", 75);
    }

    private static double[] readList(List<Double> list, double[] fallback) {
        if (list == null || list.size() != 6) return fallback;
        double[] out = new double[6];
        for (int i = 0; i < 6; i++) out[i] = list.get(i);
        return out;
    }

    /** Etapa actual (1-6) del jugador. */
    public int stageOf(Player p) {
        return stageOf(p.getUniqueId());
    }

    public int stageOf(UUID id) {
        StoryStore store = plugin.story();
        StoryStore.PlayerRecord r = store.record(id);
        if (r.forcedStage >= 1 && r.forcedStage <= 6) return r.forcedStage;
        double effective = (r.exposureMinutes + r.witnessed * minutesPerWitness) * sensitivity(id);
        int stage = 1;
        for (int i = 5; i >= 0; i--) {
            if (effective >= thresholds[i]) {
                stage = i + 1;
                break;
            }
        }
        // Las dos últimas etapas necesitan que "él" esté de verdad presente.
        if (stage >= 6 && store.presence < presenceFor6) stage = 5;
        if (stage >= 5 && store.presence < presenceFor5) stage = 4;
        return stage;
    }

    /** Factor estable por jugador (0.85 - 1.15 con la config por defecto). */
    public double sensitivity(UUID id) {
        long h = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        double unit = ((h >>> 11) % 10_000) / 10_000.0; // 0..1
        return 1.0 - sensitivitySpread + unit * sensitivitySpread * 2;
    }

    public double chanceMultiplier(int stage) {
        return multipliers[Math.max(1, Math.min(6, stage)) - 1];
    }

    public static String name(int stage) {
        return NAMES[Math.max(0, Math.min(6, stage))];
    }
}
