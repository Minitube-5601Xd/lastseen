package me.josema.horror.events;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Solo los eventos de jugador realmente útiles. No se usa PlayerMoveEvent (se dispara
 * constantemente): el movimiento se muestrea en SanitySystem y Breadcrumbs.
 */
public final class PlayerEvents implements Listener {

    private final Main plugin;

    public PlayerEvents(Main plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        plugin.dataOf(e.getPlayer()); // crea datos con el periodo de gracia inicial
        plugin.story().record(e.getPlayer().getUniqueId()).lastName = e.getPlayer().getName();
        // Las figuras son invisibles por defecto (setVisibleByDefault(false)): quien entra no ve nada.
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        plugin.sessions().cancelFor(p.getUniqueId()); // quita figuras y restaura bloques falsos
        plugin.director().forget(p);
        plugin.passive().resetClient(p);
        // El rastro NO se borra: "La Repetición" puede reproducir una sesión anterior.
        plugin.removeData(p);                          // cancela tareas y libera memoria
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        PlayerData d = plugin.dataOf(e.getPlayer());
        plugin.sessions().cancelFor(e.getPlayer().getUniqueId());
        d.cancelTasks();
        d.lastLocation = null;
        d.protectedUntil = Math.max(d.protectedUntil, System.currentTimeMillis() + 60_000L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombat(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        long now = System.currentTimeMillis();
        if (e.getEntity() instanceof Player victim && !plugin.puppets().isOurs(e.getDamager())) plugin.dataOf(victim).lastCombat = now;
        if (e.getDamager() instanceof Player attacker) plugin.dataOf(attacker).lastCombat = now;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        PlayerData d = plugin.dataOf(e.getEntity());
        plugin.sessions().cancelFor(e.getEntity().getUniqueId());
        d.cancelTasks();
        d.protectedUntil = System.currentTimeMillis() + plugin.events().deathGraceMillis();
    }
}
