package me.josema.horror.world;

import me.josema.horror.encounter.Session;
import me.josema.horror.utils.Sight;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Cambios de bloque que existen SOLO en el cliente de un jugador (Player#sendBlockChange).
 * El mundo real nunca se modifica: sin duplicados, sin griefing, sin riesgo para las bases.
 *
 * Se restaura (reenviando el bloque real) cuando:
 *  - se acaba el tiempo,
 *  - el jugador se acerca demasiado (para que no "choque" con un bloque fantasma),
 *  - el jugador se va, muere o cambia de mundo, o el plugin se apaga.
 */
public final class FakeBlocks implements Session {

    private final UUID owner;
    private final String name;
    private final World world;
    private final Map<Location, BlockData> changes = new LinkedHashMap<>();
    private final int duration;
    private final double restoreDistance2;
    private int age;
    private boolean applied;
    private boolean onlyWhenUnseen;
    private boolean pending;

    public FakeBlocks(String name, Player owner, int durationTicks, double restoreDistance) {
        this.owner = owner.getUniqueId();
        this.name = name;
        this.world = owner.getWorld();
        this.duration = Math.max(20, durationTicks);
        this.restoreDistance2 = restoreDistance * restoreDistance;
    }

    public FakeBlocks put(Location loc, BlockData fake) {
        changes.put(loc.getBlock().getLocation(), fake);
        return this;
    }

    /** Al acercarse, espera a que el jugador no lo esté mirando para restaurar (o a estar pegado). */
    public FakeBlocks restoreOnlyWhenUnseen() {
        this.onlyWhenUnseen = true;
        return this;
    }

    public boolean isEmpty() { return changes.isEmpty(); }
    public int size() { return changes.size(); }

    /** Envía los cambios al cliente (llamar una vez, al registrar la sesión). */
    public FakeBlocks apply() {
        Player p = Bukkit.getPlayer(owner);
        if (p == null) return this;
        for (Map.Entry<Location, BlockData> e : changes.entrySet()) p.sendBlockChange(e.getKey(), e.getValue());
        applied = true;
        return this;
    }

    @Override public UUID owner() { return owner; }
    @Override public String name() { return name; }

    @Override
    public boolean tick() {
        Player p = Bukkit.getPlayer(owner);
        if (p == null || !p.isOnline() || p.isDead() || p.getWorld() != world) return false;
        if (++age >= duration) return false;
        if ((age & 3) == 0) {
            Location feet = p.getLocation();
            for (Location l : changes.keySet()) {
                Location c = l.clone().add(0.5, 0.5, 0.5);
                double d2 = c.distanceSquared(feet);
                if (d2 < restoreDistance2) {
                    if (!onlyWhenUnseen || d2 < 6.25) return false;
                    pending = true;
                }
                if (pending && !Sight.sees(p, c)) return false;
            }
        }
        return true;
    }

    @Override
    public void end() {
        if (!applied) return;
        applied = false;
        Player p = Bukkit.getPlayer(owner);
        if (p == null || !p.isOnline() || p.getWorld() != world) return; // al volver, el cliente recibe el mundo real
        List<Location> locs = new ArrayList<>(changes.keySet());
        for (Location l : locs) {
            if (!world.isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) continue;
            p.sendBlockChange(l, l.getBlock().getBlockData());
        }
    }
}
