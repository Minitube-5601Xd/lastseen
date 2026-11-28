package me.josema.horror.utils;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Partículas sin sustos (1.5). En 26.3 varias partículas que antes no llevaban datos ahora los piden
 * (el FLASH de la cámara pedía un {@link Color} y tiraba "missing required data class"). Aquí se le
 * da a cada partícula el dato que pida SU tipo, y si aun así la versión del servidor la rechaza, no
 * se ve y ya: nunca rompe el evento que la lanza.
 */
public final class Fx {

    private Fx() {}

    /** El dato por defecto para el tipo que pida la partícula (o null si no pide nada o no se sabe). */
    static Object dataFor(Particle p, Color color, Material block) {
        Class<?> t = p.getDataType();
        if (t == null || t == Void.class) return null;
        Color c = color == null ? Color.BLACK : color;
        Material m = block == null ? Material.STONE : block;
        if (t == Color.class) return c;
        if (t == Particle.DustOptions.class) return new Particle.DustOptions(c, 1.2f);
        if (t == Particle.DustTransition.class) return new Particle.DustTransition(c, Color.BLACK, 1.2f);
        if (t == org.bukkit.block.data.BlockData.class) return m.createBlockData();
        if (t == ItemStack.class) return new ItemStack(m.isItem() ? m : Material.STONE);
        if (t == Float.class) return 1.0f;
        if (t == Integer.class) return 0;
        return MISSING;
    }

    private static final Object MISSING = new Object();

    public static void world(World w, Particle p, Location at, int n, double dx, double dy, double dz, double speed, Color color, Material block) {
        if (w == null || at == null) return;
        try {
            Object d = dataFor(p, color, block);
            if (d == MISSING) return;
            if (d == null) w.spawnParticle(p, at, n, dx, dy, dz, speed);
            else w.spawnParticle(p, at, n, dx, dy, dz, speed, d);
        } catch (RuntimeException ex) {
            // esta versión no acepta la partícula así: sin partícula
        }
    }

    public static void to(Player viewer, Particle p, Location at, int n, double dx, double dy, double dz, double speed, Color color, Material block) {
        if (viewer == null || at == null) return;
        try {
            Object d = dataFor(p, color, block);
            if (d == MISSING) return;
            if (d == null) viewer.spawnParticle(p, at, n, dx, dy, dz, speed);
            else viewer.spawnParticle(p, at, n, dx, dy, dz, speed, d);
        } catch (RuntimeException ex) {
            // sin partícula
        }
    }
}
