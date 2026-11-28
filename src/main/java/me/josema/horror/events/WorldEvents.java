package me.josema.horror.events;

import me.josema.horror.Main;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldUnloadEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Estado del mundo: ciclo día/noche. El cambio se detecta en el ciclo del cerebro
 * (sin tarea propia) y solo en mundos con jugadores.
 */
public final class WorldEvents implements Listener {

    private final Main plugin;
    private final Map<UUID, Boolean> night = new HashMap<>();

    public WorldEvents(Main plugin) {
        this.plugin = plugin;
    }

    /** Llamado por EventSystem en cada revisión. */
    public void tick() {
        for (World w : plugin.getServer().getWorlds()) {
            if (w.getPlayers().isEmpty()) continue;
            boolean now = computeNight(w);
            Boolean before = night.put(w.getUID(), now);
            if (before != null && before != now) {
                plugin.debug("Mundo " + w.getName() + ": ahora es " + (now ? "de noche" : "de día"));
            }
        }
    }

    public boolean isNight(World w) {
        Boolean cached = night.get(w.getUID());
        return cached != null ? cached : computeNight(w);
    }

    private boolean computeNight(World w) {
        if (w.getEnvironment() != World.Environment.NORMAL) return false;
        long t = w.getTime();
        return t >= 13000 && t < 23000;
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent e) {
        night.remove(e.getWorld().getUID());
        // Ninguna figura debe quedarse en un mundo que se descarga.
        plugin.puppets().removeIn(e.getWorld());
    }
}
