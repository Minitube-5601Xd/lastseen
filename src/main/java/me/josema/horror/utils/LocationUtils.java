package me.josema.horror.utils;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.concurrent.ThreadLocalRandom;

/** Utilidades geométricas y de entorno. Sin estado. */
public final class LocationUtils {

    private LocationUtils() {}

    /** Punto a {@code distance} bloques detrás del jugador (según hacia dónde mira). */
    public static Location behind(Player p, double distance) {
        Location loc = p.getLocation();
        Vector back = flatDirection(loc);
        back.multiply(-distance);
        return loc.clone().add(back);
    }

    /** Dirección horizontal (normalizada) hacia la que mira una ubicación. */
    public static Vector flatDirection(Location loc) {
        Vector v = loc.getDirection().setY(0);
        if (v.lengthSquared() < 1.0E-4) v = new Vector(0, 0, 1);
        return v.normalize();
    }

    /** Punto aleatorio a una distancia entre min y max, en horizontal. */
    public static Location around(Player p, double min, double max) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        double angle = r.nextDouble() * Math.PI * 2;
        double dist = min + r.nextDouble() * Math.max(0, max - min);
        return p.getLocation().add(Math.cos(angle) * dist, 0, Math.sin(angle) * dist);
    }

    /** true si el jugador está mirando hacia el punto (producto escalar > umbral). */
    public static boolean isLooking(Player p, Location target, double cosThreshold) {
        Location eye = p.getEyeLocation();
        Vector to = target.toVector().subtract(eye.toVector());
        if (to.lengthSquared() < 1.0E-4) return true;
        return eye.getDirection().dot(to.normalize()) > cosThreshold;
    }

    /** Bajo tierra: mundo normal y sin luz de cielo en la cabeza. */
    public static boolean isUnderground(Player p) {
        if (p.getWorld().getEnvironment() != World.Environment.NORMAL) return false;
        return p.getEyeLocation().getBlock().getLightFromSky() < 4;
    }

    public static boolean isDark(Player p) {
        return p.getEyeLocation().getBlock().getLightLevel() <= 3;
    }

    /** Bajo techo (interior de una casa): hay algo sólido encima, cerca, y poca luz de cielo. */
    public static boolean isIndoors(Player p) {
        Block head = p.getEyeLocation().getBlock();
        if (head.getLightFromSky() > 12) return false;
        for (int dy = 1; dy <= 6; dy++) {
            if (head.getRelative(0, dy, 0).getType().isOccluding()) return true;
        }
        return false;
    }

    /** true si no hay otro jugador del mismo mundo dentro del radio. */
    public static boolean isIsolated(Player p, double radius) {
        double r2 = radius * radius;
        Location loc = p.getLocation();
        for (Player other : p.getWorld().getPlayers()) {
            if (other.equals(p)) continue;
            if (other.getLocation().distanceSquared(loc) <= r2) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------
    //  Suelo y espacio libre
    // ------------------------------------------------------------------

    /** Un bloque sobre el que una figura puede estar de pie (sólido, no hojas, no vallas). */
    public static boolean isFloor(Block b) {
        Material m = b.getType();
        if (!m.isSolid()) return false;
        if (Tag.LEAVES.isTagged(m) || Tag.FENCES.isTagged(m) || Tag.WALLS.isTagged(m)
                || Tag.FENCE_GATES.isTagged(m)) return false;
        return m != Material.CACTUS && m != Material.MAGMA_BLOCK && m != Material.POWDER_SNOW;
    }

    /** Espacio que el cuerpo puede ocupar (aire, hierba, flores, nieve fina...). */
    public static boolean isBodySpace(Block b) {
        if (b.isLiquid()) return false;
        Material m = b.getType();
        if (m == Material.FIRE || m == Material.SOUL_FIRE || m == Material.LAVA
                || m == Material.SWEET_BERRY_BUSH || m == Material.COBWEB
                || m == Material.POWDER_SNOW) return false;
        return b.isPassable();
    }

    /**
     * Busca, en la columna (x,z), un punto donde se pueda estar de pie cerca de {@code nearY}.
     * Devuelve los pies (centro del bloque) o null.
     */
    public static Location ground(World w, int x, int z, int nearY, int up, int down) {
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return null;
        int top = Math.min(w.getMaxHeight() - 3, nearY + up);
        int bottom = Math.max(w.getMinHeight() + 1, nearY - down);
        for (int y = top; y >= bottom; y--) {
            Block feet = w.getBlockAt(x, y, z);
            if (!isBodySpace(feet)) continue;
            if (!isBodySpace(feet.getRelative(0, 1, 0))) continue;
            if (!isFloor(feet.getRelative(0, -1, 0))) continue;
            return new Location(w, x + 0.5, y, z + 0.5);
        }
        return null;
    }

    /** Igual que {@link #ground} pero partiendo de una ubicación con decimales (conserva x/z exactos). */
    public static Location groundExact(Location at, int up, int down) {
        Location g = ground(at.getWorld(), at.getBlockX(), at.getBlockZ(), at.getBlockY(), up, down);
        if (g == null) return null;
        g.setX(at.getX());
        g.setZ(at.getZ());
        return g;
    }

    /** Yaw (grados Minecraft) para mirar desde {@code from} hacia {@code to}. */
    public static float yawTo(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** Pitch (grados) para mirar desde unos ojos hacia un punto. */
    public static float pitchTo(Location eyes, Location to) {
        double dx = to.getX() - eyes.getX();
        double dy = to.getY() - eyes.getY();
        double dz = to.getZ() - eyes.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        return (float) -Math.toDegrees(Math.atan2(dy, flat));
    }

    public static double flatDistance(Location a, Location b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Normaliza un ángulo a [-180, 180). */
    public static float wrap(float deg) {
        float d = deg % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    public static int randomBetween(int a, int b) {
        int lo = Math.min(a, b), hi = Math.max(a, b);
        return ThreadLocalRandom.current().nextInt(lo, hi + 1);
    }

    public static double randomBetween(double a, double b) {
        double lo = Math.min(a, b), hi = Math.max(a, b);
        if (hi - lo < 1.0E-9) return lo;
        return ThreadLocalRandom.current().nextDouble(lo, hi);
    }

    public static String format(Location l) {
        if (l == null) return "-";
        return (l.getWorld() != null ? l.getWorld().getName() : "?") + " "
                + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ();
    }
}
