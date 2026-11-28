package me.josema.horror.data;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Estado temporal de un jugador. Vive en memoria y se borra al salir.
 * Lo que debe sobrevivir a reinicios (exposición, etapa...) está en {@link StoryStore.PlayerRecord}.
 */
public final class PlayerData {

    public final UUID id;

    /** Cordura interna (0-100). Nunca se muestra. */
    public double sanity;
    /** Hasta cuándo no se le molesta (entrada, muerte, cambio de mundo). */
    public long protectedUntil;
    /** Hasta cuándo hay una anomalía en curso sobre él. */
    public long busyUntil;
    public long lastEventMillis;
    public long lastMessageMillis;
    public long lastSoundMillis;
    public int anomaliesSeen;

    public Location lastLocation;
    public double idleSeconds;
    public double caveSeconds;
    public double darkSeconds;
    public double isolatedSeconds;

    /** Cooldowns por clave de encuentro (milisegundos de fin). */
    public final Map<String, Long> cooldowns = new HashMap<>();

    /** Cambios temporales en el cliente que hay que deshacer al salir/apagar. */
    public boolean playerTimeAltered;
    public boolean playerWeatherAltered;
    public long compassResetAt;

    /** Última vez que pegó o le pegaron (no se le molesta en pleno combate). */
    public long lastCombat;

    /** Último golpe recibido de una entidad hostil, y de cuál (para el mensaje de muerte). */
    public long lastHunterHit;
    public String lastHunter = "";

    private final List<BukkitTask> tasks = new ArrayList<>();

    public PlayerData(UUID id, double startSanity, long protectedUntil) {
        this.id = id;
        this.sanity = startSanity;
        this.protectedUntil = protectedUntil;
    }

    public boolean isBusy(long now) {
        return now < busyUntil;
    }

    public boolean onCooldown(String key, long now) {
        Long until = cooldowns.get(key);
        return until != null && now < until;
    }

    /** Guarda una tarea para poder cancelarla si el jugador se va. */
    public void track(BukkitTask task) {
        tasks.removeIf(t -> !Bukkit.getScheduler().isQueued(t.getTaskId())
                && !Bukkit.getScheduler().isCurrentlyRunning(t.getTaskId()));
        tasks.add(task);
    }

    public void cancelTasks() {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        busyUntil = 0;
    }
}
