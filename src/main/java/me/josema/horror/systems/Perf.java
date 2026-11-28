package me.josema.horror.systems;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Medición ligera del coste de LASTSEEN en el hilo principal (media móvil y máximo por
 * nombre). Sin dependencias, sin hilos: solo System.nanoTime alrededor de las tareas.
 * Se consulta con /lastseen debug perf.
 */
public final class Perf {

    private static final class Stat {
        double avgMicros;
        double maxMicros;
        long calls;
    }

    private static final Map<String, Stat> STATS = new LinkedHashMap<>();

    private Perf() {}

    public static void record(String name, long nanos) {
        Stat s = STATS.computeIfAbsent(name, k -> new Stat());
        double us = nanos / 1000.0;
        s.avgMicros = s.calls == 0 ? us : s.avgMicros * 0.95 + us * 0.05;
        if (us > s.maxMicros) s.maxMicros = us;
        s.calls++;
    }

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Stat> e : STATS.entrySet()) {
            Stat s = e.getValue();
            out.add(String.format(Locale.ROOT, "%s: media %.0f µs · máx %.0f µs · %d llamadas",
                    e.getKey(), s.avgMicros, s.maxMicros, s.calls));
        }
        return out;
    }

    public static void reset() { STATS.clear(); }
}
