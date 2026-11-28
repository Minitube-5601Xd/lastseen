package me.josema.horror.encounter;

import me.josema.horror.Main;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * UNA sola tarea por tick para todas las sesiones activas. Si una sesión lanza una
 * excepción se termina (y se limpia) sin afectar a las demás ni al servidor.
 */
public final class SessionRunner {

    private final Main plugin;
    private final List<Session> sessions = new ArrayList<>();
    private BukkitTask task;

    public SessionRunner(Main plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    public void add(Session s) {
        sessions.add(s);
        plugin.debug("sesión iniciada: " + s.name());
    }

    private void tick() {
        if (sessions.isEmpty()) return;
        long start = System.nanoTime();
        // Copia: una sesión puede crear otra durante su tick.
        for (Session s : new ArrayList<>(sessions)) {
            boolean alive;
            long t0 = System.nanoTime();
            try {
                alive = s.tick();
                me.josema.horror.systems.Perf.record("sesión " + s.name().split(":")[0], System.nanoTime() - t0);
            } catch (RuntimeException | LinkageError ex) {
                // LinkageError incluido (NoSuchMethodError...): si no, el error se salía del bucle,
                // la sesión rota nunca se quitaba y las demás dejaban de avanzar.
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Sesión " + s.name() + " terminada por error", ex);
                alive = false;
            }
            if (!alive) {
                sessions.remove(s);
                safeEnd(s);
            }
        }
        me.josema.horror.systems.Perf.record("sesiones (total/tick)", System.nanoTime() - start);
    }

    private void safeEnd(Session s) {
        try {
            s.end();
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Error limpiando " + s.name(), ex);
        }
        plugin.debug("sesión terminada: " + s.name());
    }

    /** Termina todas las sesiones de un jugador (salida, muerte, cambio de mundo). */
    public void cancelFor(UUID owner) {
        Iterator<Session> it = sessions.iterator();
        List<Session> ended = new ArrayList<>();
        while (it.hasNext()) {
            Session s = it.next();
            if (owner.equals(s.owner())) {
                it.remove();
                ended.add(s);
            }
        }
        ended.forEach(this::safeEnd);
    }

    public void cancelAll() {
        List<Session> all = new ArrayList<>(sessions);
        sessions.clear();
        all.forEach(this::safeEnd);
    }

    public int countFor(UUID owner) {
        int n = 0;
        for (Session s : sessions) if (owner.equals(s.owner())) n++;
        return n;
    }

    public boolean hasNamed(String prefix) {
        for (Session s : sessions) if (s.name().startsWith(prefix)) return true;
        return false;
    }

    public List<Session> active() { return List.copyOf(sessions); }
}
