package me.josema.horror.puppet;

import me.josema.horror.utils.LocationUtils;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.HashMap;
import java.util.Map;

/**
 * El mundo visto por {@link GridPath}. Una instancia por búsqueda (cachea lo que consulta).
 *
 *  - Pisable: pies y cabeza caben, suelo firme (no hojas, ni vallas, ni cactus...).
 *  - Peligro: nunca pisa lava, fuego, magma, cactus, bayas, nieve polvo ni campamentos;
 *    tampoco junto a lava. El agua se evita (configurable).
 *  - Puertas: una puerta cerrada es una pared (él no abre puertas). Las vallas, también.
 */
public final class WorldCells implements GridPath.Cells {

    private final World world;
    private final boolean allowWater;
    private final Map<Long, Boolean> passCache = new HashMap<>();
    private final Map<Long, Boolean> walkCache = new HashMap<>();

    public WorldCells(World world, boolean allowWater) {
        this.world = world;
        this.allowWater = allowWater;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    @Override
    public boolean loaded(int x, int z) {
        return world.isChunkLoaded(x >> 4, z >> 4);
    }

    @Override
    public boolean passable(int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) return false;
        return passCache.computeIfAbsent(key(x, y, z), k -> {
            Block b = world.getBlockAt(x, y, z);
            if (b.isLiquid()) return allowWater && b.getType() == Material.WATER;
            if (dangerous(b.getType())) return false;
            return LocationUtils.isBodySpace(b);
        });
    }

    @Override
    public boolean walkable(int x, int y, int z) {
        return walkCache.computeIfAbsent(key(x, y, z), k -> {
            if (!passable(x, y, z) || !passable(x, y + 1, z)) return false;
            Block floor = world.getBlockAt(x, y - 1, z);
            if (dangerous(floor.getType())) return false;
            if (!LocationUtils.isFloor(floor)) return false;
            // tampoco al lado de lava (podría caer)
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                Material m = world.getBlockAt(x + d[0], y, z + d[1]).getType();
                if (m == Material.LAVA) return false;
            }
            return true;
        });
    }

    static boolean dangerous(Material m) {
        return m == Material.LAVA || m == Material.FIRE || m == Material.SOUL_FIRE || m == Material.MAGMA_BLOCK
                || m == Material.CACTUS || m == Material.SWEET_BERRY_BUSH || m == Material.POWDER_SNOW
                || m == Material.CAMPFIRE || m == Material.SOUL_CAMPFIRE || m == Material.WITHER_ROSE
                || m == Material.POINTED_DRIPSTONE || Tag.FIRE.isTagged(m);
    }
}
