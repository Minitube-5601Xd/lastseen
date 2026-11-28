package me.josema.horror.encounter;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Secuencia guionizada de pasos con retardo (sonidos, mensajes...).
 * Se cancela sola si el jugador se desconecta, muere o cambia de mundo.
 */
public final class Timeline implements Session {

    private record Step(int at, Runnable action) {}

    private final UUID owner;
    private final String name;
    private final List<Step> steps = new ArrayList<>();
    private final List<Runnable> onEnd = new ArrayList<>();
    private final String worldName;
    private int tick;
    private int cursor;

    public Timeline(String name, Player owner) {
        this.name = name;
        this.owner = owner == null ? null : owner.getUniqueId();
        this.worldName = owner == null ? null : owner.getWorld().getName();
    }

    /** Añade un paso a {@code ticks} desde el inicio. */
    public Timeline at(int ticks, Runnable action) {
        steps.add(new Step(Math.max(0, ticks), action));
        steps.sort((a, b) -> Integer.compare(a.at, b.at));
        return this;
    }

    public Timeline onEnd(Runnable r) {
        onEnd.add(r);
        return this;
    }

    public int length() { return steps.isEmpty() ? 0 : steps.get(steps.size() - 1).at; }

    @Override public UUID owner() { return owner; }
    @Override public String name() { return name; }

    @Override
    public boolean tick() {
        if (owner != null) {
            Player p = Bukkit.getPlayer(owner);
            if (p == null || !p.isOnline() || p.isDead() || !p.getWorld().getName().equals(worldName)) return false;
        }
        while (cursor < steps.size() && steps.get(cursor).at <= tick) {
            steps.get(cursor).action.run();
            cursor++;
        }
        tick++;
        return cursor < steps.size();
    }

    @Override
    public void end() {
        for (Runnable r : onEnd) r.run();
        onEnd.clear();
    }
}
