package me.josema.horror.utils;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * "¿Lo está viendo?" Comprueba campo de visión (FOV aproximado del cliente) y
 * línea de visión real con raycast de bloques. Todo lo que aparece o desaparece
 * pasa por aquí: la regla de oro es no aparecer ni desaparecer delante de los ojos.
 */
public final class Sight {

    /** cos del semiángulo horizontal típico (FOV 70 en 16:9 ~ 51 grados). */
    public static final double IN_VIEW = 0.62;
    /** Por debajo de esto, seguro que está fuera de pantalla (~75 grados o más). */
    public static final double OUT_OF_VIEW = 0.25;

    private Sight() {}

    public static double viewDot(Player p, Location target) {
        Location eye = p.getEyeLocation();
        Vector to = target.toVector().subtract(eye.toVector());
        if (to.lengthSquared() < 1.0E-4) return 1.0;
        return eye.getDirection().dot(to.normalize());
    }

    public static boolean inFov(Player p, Location target, double cos) {
        return viewDot(p, target) > cos;
    }

    /** Línea libre desde los ojos hasta el punto (ignora hierba, flores, etc.). */
    public static boolean clearLine(Player p, Location target) {
        return clearLine(p.getEyeLocation(), target, false);
    }

    /**
     * Línea libre entre dos puntos. Con {@code glassIsClear} el cristal no tapa
     * (para ventanas).
     */
    public static boolean clearLine(Location from, Location target, boolean glassIsClear) {
        if (from.getWorld() == null || from.getWorld() != target.getWorld()) return false;
        Vector dir = target.toVector().subtract(from.toVector());
        double dist = dir.length();
        if (dist < 0.3) return true;
        dir.multiply(1.0 / dist);
        Location start = from.clone();
        for (int hop = 0; hop < 4; hop++) {
            RayTraceResult hit = start.getWorld().rayTraceBlocks(start, dir, dist, FluidCollisionMode.NEVER, true);
            if (hit == null) return true;
            double hitDist = hit.getHitPosition().distance(start.toVector());
            if (hitDist >= dist - 0.45) return true;
            Block b = hit.getHitBlock();
            if (glassIsClear && b != null && isGlass(b.getType())) {
                // Atraviesa el cristal y sigue comprobando.
                double advance = hitDist + 0.6;
                start = start.clone().add(dir.clone().multiply(advance));
                dist -= advance;
                if (dist <= 0.45) return true;
                continue;
            }
            return false;
        }
        return false;
    }

    public static boolean isGlass(Material m) {
        String n = m.name();
        return n.endsWith("GLASS") || n.endsWith("GLASS_PANE") || m == Material.IRON_BARS
                || Tag.FENCES.isTagged(m);
    }

    /** El jugador ve el punto: está en su FOV y nada lo tapa. */
    public static boolean sees(Player p, Location point) {
        return inFov(p, point, IN_VIEW) && clearLine(p, point);
    }

    /** El jugador ve una figura de 1.8 bloques en {@code feet} (cabeza o pecho visibles). */
    public static boolean seesFigure(Player p, Location feet, double maxDistance) {
        return seesFigure(p, feet, maxDistance, 1.8);
    }

    /** Igual, para una figura de cualquier altura (la Tibicena mide ~3.9). */
    public static boolean seesFigure(Player p, Location feet, double maxDistance, double height) {
        if (feet.getWorld() != p.getWorld()) return false;
        if (p.getEyeLocation().distanceSquared(feet) > maxDistance * maxDistance) return false;
        Location head = feet.clone().add(0, height * 0.9, 0);
        Location chest = feet.clone().add(0, height * 0.55, 0);
        if (!inFov(p, chest, IN_VIEW) && !inFov(p, head, IN_VIEW)) return false;
        return clearLine(p, head) || clearLine(p, chest);
    }

    public static boolean seesFigureThroughGlass(Player p, Location feet, double maxDistance) {
        if (feet.getWorld() != p.getWorld()) return false;
        if (p.getEyeLocation().distanceSquared(feet) > maxDistance * maxDistance) return false;
        Location head = feet.clone().add(0, 1.62, 0);
        Location chest = feet.clone().add(0, 1.0, 0);
        if (!inFov(p, chest, IN_VIEW) && !inFov(p, head, IN_VIEW)) return false;
        return clearLine(p.getEyeLocation(), head, true) || clearLine(p.getEyeLocation(), chest, true);
    }

    public static boolean seesEntity(Player p, Entity e, double maxDistance) {
        return seesFigure(p, e.getLocation(), maxDistance);
    }

    /** La figura está totalmente oculta para el jugador (tapada o fuera de pantalla). */
    public static boolean hiddenFrom(Player p, Location feet) {
        return hiddenFrom(p, feet, 1.8);
    }

    public static boolean hiddenFrom(Player p, Location feet, double height) {
        if (feet.getWorld() != p.getWorld()) return true;
        Location head = feet.clone().add(0, height * 0.9, 0);
        Location knees = feet.clone().add(0, Math.min(0.4, height * 0.2), 0);
        double dot = Math.max(viewDot(p, head), viewDot(p, knees));
        if (dot < OUT_OF_VIEW) return true;
        return occluded(p, feet, height);
    }

    /** Oculta por bloques (aunque el jugador mire hacia allí). */
    public static boolean occluded(Player p, Location feet) {
        return occluded(p, feet, 1.8);
    }

    public static boolean occluded(Player p, Location feet, double height) {
        Location head = feet.clone().add(0, height * 0.9, 0);
        Location chest = feet.clone().add(0, height * 0.55, 0);
        Location knees = feet.clone().add(0, Math.min(0.4, height * 0.2), 0);
        return !clearLine(p, head) && !clearLine(p, chest) && !clearLine(p, knees);
    }
}
