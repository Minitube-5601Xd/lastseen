package me.josema.horror.encounter.entity;

import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Búsqueda de sitios creíbles para las figuras: detrás de troncos, entre árboles,
 * al fondo de túneles, dentro de casas. Todo con muestreo acotado (nunca escanea
 * volúmenes enormes) y solo en chunks cargados.
 */
public final class Spots {

    private Spots() {}

    /** Un tronco de árbol: el bloque de tronco más bajo y su altura. */
    public record Trunk(Block base, int height) {
        public Location center() { return base.getLocation().add(0.5, 0, 0.5); }
    }

    // ------------------------------------------------------------------
    //  Bosque
    // ------------------------------------------------------------------

    public static Trunk trunkAt(World w, int x, int z, int nearY) {
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return null;
        int top = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING);
        if (top < nearY - 12 || top > nearY + 40) return null;
        int y = top;
        int limit = Math.max(w.getMinHeight() + 1, top - 30);
        // baja por las hojas hasta encontrar tronco
        while (y > limit && !Tag.LOGS.isTagged(w.getBlockAt(x, y, z).getType())) {
            Material m = w.getBlockAt(x, y, z).getType();
            if (!(m.isAir() || Tag.LEAVES.isTagged(m) || m == Material.VINE || m == Material.SNOW)) return null;
            y--;
        }
        if (!Tag.LOGS.isTagged(w.getBlockAt(x, y, z).getType())) return null;
        int height = 0;
        while (y > limit && Tag.LOGS.isTagged(w.getBlockAt(x, y - 1, z).getType())) {
            y--;
            height++;
        }
        height++;
        Block base = w.getBlockAt(x, y, z);
        if (height < 3) return null;
        if (!LocationUtils.isFloor(base.getRelative(BlockFace.DOWN))) return null;
        if (Math.abs(base.getY() - nearY) > 8) return null;
        return new Trunk(base, height);
    }

    /** Troncos en el anillo [min, max] alrededor del jugador. */
    public static List<Trunk> trunks(Player p, double min, double max, int tries, int wanted) {
        List<Trunk> out = new ArrayList<>();
        World w = p.getWorld();
        Location base = p.getLocation();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < tries && out.size() < wanted; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            double dist = LocationUtils.randomBetween(min, max);
            int x = (int) Math.floor(base.getX() + Math.cos(ang) * dist);
            int z = (int) Math.floor(base.getZ() + Math.sin(ang) * dist);
            Trunk t = trunkAt(w, x, z, base.getBlockY());
            if (t == null) continue;
            boolean dup = false;
            for (Trunk o : out) if (o.base().equals(t.base())) dup = true;
            if (!dup) out.add(t);
        }
        return out;
    }

    /** Cuántos troncos hay alrededor (muestreo). Sirve para saber si es "bosque". */
    public static int treeDensity(Location at, int radius) {
        World w = at.getWorld();
        int n = 0;
        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dz = -radius; dz <= radius; dz += 2) {
                int x = at.getBlockX() + dx, z = at.getBlockZ() + dz;
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int dy = -1; dy <= 3; dy++) {
                    if (Tag.LOGS.isTagged(w.getBlockAt(x, at.getBlockY() + dy, z).getType())) {
                        n++;
                        break;
                    }
                }
            }
        }
        return n;
    }

    public static boolean forestBiome(Location at, List<String> keywords) {
        try {
            String key = at.getBlock().getBiome().getKey().getKey().toLowerCase(Locale.ROOT);
            for (String k : keywords) if (key.contains(k.toLowerCase(Locale.ROOT))) return true;
        } catch (Exception ignored) {
            return true; // si no se puede leer el bioma, no se bloquea
        }
        return false;
    }

    /** Punto pegado detrás del tronco, visto desde el jugador. Null si no cabe o no queda oculto. */
    public static Location behind(Player p, Trunk t, double back) {
        Location c = t.center();
        Vector dir = new Vector(c.getX() - p.getLocation().getX(), 0, c.getZ() - p.getLocation().getZ());
        if (dir.lengthSquared() < 1) return null;
        dir.normalize();
        Location spot = c.clone().add(dir.multiply(back));
        Location g = LocationUtils.groundExact(spot.add(0, 1, 0), 2, 3);
        if (g == null) return null;
        if (Math.abs(g.getY() - t.base().getY()) > 1.5) return null;
        if (!Sight.occluded(p, g)) return null;
        return g;
    }

    /** Desde detrás del tronco, el punto lateral desde el que "se asoma" (cabeza visible). */
    public static Location peek(Player p, Trunk t, Location hidden, double lateral) {
        Location c = t.center();
        Vector dir = new Vector(c.getX() - p.getLocation().getX(), 0, c.getZ() - p.getLocation().getZ()).normalize();
        Vector perp = new Vector(-dir.getZ(), 0, dir.getX());
        int first = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
        for (int side : new int[]{first, -first}) {
            Location spot = hidden.clone().add(perp.clone().multiply(lateral * side));
            Location g = LocationUtils.groundExact(spot.clone().add(0, 1, 0), 1, 2);
            if (g == null || Math.abs(g.getY() - hidden.getY()) > 0.6) continue;
            g.setY(hidden.getY());
            if (Sight.clearLine(p, g.clone().add(0, 1.62, 0))) return g;
        }
        return null;
    }

    /** Un sitio oculto tras un tronco cerca de {@code around} (para retirarse a cubierto). */
    public static Location coverNear(Player p, Location around, double radius) {
        World w = around.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location best = null;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < 40; i++) {
            int x = (int) Math.floor(around.getX() + r.nextDouble(-radius, radius));
            int z = (int) Math.floor(around.getZ() + r.nextDouble(-radius, radius));
            Trunk t = trunkAt(w, x, z, around.getBlockY());
            if (t == null) continue;
            Location h = behind(p, t, 0.95);
            if (h == null) continue;
            double d = h.distanceSquared(around);
            if (d < bestD && d <= (radius + 1) * (radius + 1)) {
                bestD = d;
                best = h;
            }
        }
        return best;
    }

    /**
     * Suelo cerca de un punto recordado (memoria de testigos), a una distancia razonable
     * del jugador. Mismas reglas que {@link #ground}.
     */
    public static Location groundNear(Player p, Location center, double radius, double minFromPlayer, double maxFromPlayer,
                                      boolean visibleLine, boolean outOfView, int tries) {
        if (center == null || center.getWorld() != p.getWorld()) return null;
        World w = p.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < tries; i++) {
            int x = (int) Math.floor(center.getX() + r.nextDouble(-radius, radius));
            int z = (int) Math.floor(center.getZ() + r.nextDouble(-radius, radius));
            Location g = LocationUtils.ground(w, x, z, center.getBlockY(), 8, 10);
            if (g == null || g.getBlock().isLiquid()) continue;
            double d = LocationUtils.flatDistance(g, p.getLocation());
            if (d < minFromPlayer || d > maxFromPlayer) continue;
            Location head = g.clone().add(0, 1.62, 0);
            if (outOfView && Sight.viewDot(p, head) > Sight.OUT_OF_VIEW && !Sight.occluded(p, g)) continue;
            if (visibleLine && !Sight.clearLine(p, head)) continue;
            return g;
        }
        return null;
    }

    /** El punto más alto (colina) de varias muestras de {@link #ground}. */
    public static Location highGround(Player p, double min, double max, boolean outOfView, int samples) {
        Location best = null;
        for (int i = 0; i < samples; i++) {
            Location g = ground(p, min, max, true, outOfView, 12);
            if (g != null && (best == null || g.getY() > best.getY())) best = g;
        }
        return best;
    }

    // ------------------------------------------------------------------
    //  Suelo abierto
    // ------------------------------------------------------------------

    /**
     * Suelo libre en el anillo [min, max].
     * @param visibleLine exige que haya línea de visión desde los ojos del jugador hasta la cabeza
     * @param outOfView   exige que AHORA mismo esté fuera de su pantalla (para aparecer sin que lo vea)
     */
    public static Location ground(Player p, double min, double max, boolean visibleLine, boolean outOfView, int tries) {
        World w = p.getWorld();
        Location base = p.getLocation();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < tries; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            double dist = LocationUtils.randomBetween(min, max);
            int x = (int) Math.floor(base.getX() + Math.cos(ang) * dist);
            int z = (int) Math.floor(base.getZ() + Math.sin(ang) * dist);
            Location g = LocationUtils.ground(w, x, z, base.getBlockY(), 10, 12);
            if (g == null) continue;
            if (g.getBlock().isLiquid() || g.getBlock().getRelative(BlockFace.DOWN).isLiquid()) continue;
            Location head = g.clone().add(0, 1.62, 0);
            if (outOfView && Sight.viewDot(p, head) > Sight.OUT_OF_VIEW && !Sight.occluded(p, g)) continue;
            if (visibleLine && !Sight.clearLine(p, head)) continue;
            return g;
        }
        return null;
    }

    /** Suelo detrás del jugador (en la dirección contraria a la que mira), fuera de su vista. */
    public static Location behindPlayer(Player p, double min, double max, int tries) {
        World w = p.getWorld();
        Vector back = LocationUtils.flatDirection(p.getLocation()).multiply(-1);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < tries; i++) {
            double spread = r.nextDouble(-0.9, 0.9);
            Vector v = back.clone().rotateAroundY(spread);
            double dist = LocationUtils.randomBetween(min, max);
            Location at = p.getLocation().add(v.multiply(dist));
            Location g = LocationUtils.ground(w, at.getBlockX(), at.getBlockZ(), p.getLocation().getBlockY(), 4, 6);
            if (g == null) continue;
            if (!Sight.hiddenFrom(p, g)) continue;
            return g;
        }
        return null;
    }

    /** Camino caminable (comprobación por pasos de 0.5) entre dos puntos. */
    public static boolean walkable(Location a, Location b) {
        Vector d = b.toVector().subtract(a.toVector()).setY(0);
        double len = d.length();
        if (len < 0.5) return true;
        d.multiply(0.5 / len);
        Location cur = a.clone();
        for (double t = 0; t < len; t += 0.5) {
            cur.add(d);
            Location g = LocationUtils.groundExact(cur.clone().add(0, 1, 0), 1, 3);
            if (g == null || Math.abs(g.getY() - cur.getY()) > 1.1) return false;
            cur.setY(g.getY());
        }
        return true;
    }

    // ------------------------------------------------------------------
    //  Interiores
    // ------------------------------------------------------------------

    /** Una celda "dentro de un edificio": techo encima a poca altura, suelo, espacio para el cuerpo. */
    public static boolean interior(Block feet) {
        if (!LocationUtils.isBodySpace(feet) || !LocationUtils.isBodySpace(feet.getRelative(BlockFace.UP))) return false;
        if (!LocationUtils.isFloor(feet.getRelative(BlockFace.DOWN))) return false;
        for (int dy = 2; dy <= 5; dy++) {
            Material m = feet.getRelative(0, dy, 0).getType();
            if (m.isSolid()) return true;
        }
        return false;
    }

    /** Puertas de madera (mitad inferior) en un radio. */
    public static List<Block> doors(Location at, int radius, int dy) {
        List<Block> out = new ArrayList<>();
        World w = at.getWorld();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                int bx = at.getBlockX() + x, bz = at.getBlockZ() + z;
                if (!w.isChunkLoaded(bx >> 4, bz >> 4)) continue;
                for (int y = -dy; y <= dy; y++) {
                    Block b = w.getBlockAt(bx, at.getBlockY() + y, bz);
                    if (Tag.WOODEN_DOORS.isTagged(b.getType())
                            && Tag.WOODEN_DOORS.isTagged(b.getRelative(BlockFace.UP).getType())
                            && !Tag.WOODEN_DOORS.isTagged(b.getRelative(BlockFace.DOWN).getType())) {
                        out.add(b);
                    }
                }
            }
        }
        return out;
    }

    /** Dado una puerta, celdas interiores (lado con techo) a 1-3 bloques de ella. */
    public static List<Block> roomCells(Block door) {
        List<Block> out = new ArrayList<>();
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block first = door.getRelative(f);
            if (!interior(first)) continue;
            for (int i = 1; i <= 4; i++) {
                Block c = door.getRelative(f, i);
                if (!interior(c)) break;
                out.add(c);
                for (BlockFace side : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                    Block s = c.getRelative(side);
                    if (interior(s) && !out.contains(s) && !s.equals(door)) out.add(s);
                }
            }
        }
        return out;
    }

    /** Hacia dónde está la pared más cercana (para "mirar a la pared"). */
    public static BlockFace nearestWall(Block feet) {
        for (int dist = 1; dist <= 3; dist++) {
            for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                if (feet.getRelative(f, dist).getRelative(BlockFace.UP).getType().isOccluding()) return f;
            }
        }
        return null;
    }

    public static float yawOf(BlockFace f) {
        if (f == BlockFace.SOUTH) return 0f;
        if (f == BlockFace.WEST) return 90f;
        if (f == BlockFace.NORTH) return 180f;
        return -90f; // EAST
    }

    /** Distancia de un tramo de túnel recto (pies y cabeza libres, con suelo) en una dirección. */
    public static int tunnelLength(Location from, Vector dir, int max) {
        Location cur = from.clone();
        Vector step = dir.clone().normalize();
        int n = 0;
        for (int i = 0; i < max; i++) {
            cur.add(step);
            Location g = LocationUtils.groundExact(cur.clone().add(0, 1, 0), 1, 2);
            if (g == null || Math.abs(g.getY() - cur.getY()) > 1.1) break;
            cur.setY(g.getY());
            n++;
        }
        return n;
    }
}
