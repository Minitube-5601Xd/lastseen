package me.josema.horror.world;

import me.josema.horror.Main;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * GUARDIA DE CONSTRUCCIONES (1.3). Regla: nunca se sacrifica una construcción de un jugador
 * por un encuentro de terror.
 *
 * No existe un modo perfecto de saber qué bloques puso un jugador ANTES de instalar el plugin
 * (Minecraft no lo guarda), así que se combinan varias capas, todas conservadoras:
 *
 *  1. Rastreo desde ahora: cada bloque que un jugador pone, rompe, rellena con cubo, escribe
 *     (carteles) o trabaja con una herramienta (azada, pala, hacha) marca su COLUMNA (x, z) en
 *     {@code safety.yml}. Las estructuras no se acercan a columnas marcadas.
 *  2. Zonas protegidas: las que añade el admin (/lastseen protect), el spawn, las camas.
 *  3. Lista BLANCA para sustituir: una estructura solo puede escribir sobre aire, plantas y
 *     terreno natural simple. Si en cualquier bloque que va a tocar hay otra cosa (troncos,
 *     menas, hojas puestas a mano, cultivos, cualquier contenedor...), el sitio se rechaza.
 *  4. Margen: alrededor de la caja completa (cimientos, paredes, techo) todo tiene que
 *     "parecer generado por el mundo". Una sola cosa rara (tablones, cristal, antorchas,
 *     raíles, lana, aldeas...) y el sitio se rechaza: tampoco se construye AL LADO de una base.
 *  5. En el momento de colocar, cada bloque se vuelve a comprobar. Si algo cambió desde que se
 *     eligió el sitio, la construcción se para y se deshace.
 */
public final class BuildGuard implements Listener {

    private final Main plugin;
    private final File file;
    /** mundo -> clave de chunk -> 256 bits (una por columna). */
    private final Map<String, Map<Long, long[]>> touched = new HashMap<>();
    private final List<Area> areas = new ArrayList<>();
    private boolean dirty;

    /** Zona protegida por el admin. */
    public record Area(String world, int x1, int z1, int x2, int z2, String note) {
        boolean overlaps(String w, int ax1, int az1, int ax2, int az2) {
            return world.equals(w) && ax1 <= x2 && ax2 >= x1 && az1 <= z2 && az2 >= z1;
        }
    }

    public BuildGuard(Main plugin) {
        this.plugin = plugin;
        this.file = plugin == null ? null : new File(plugin.getDataFolder(), "safety.yml");
    }

    // ------------------------------------------------------------------
    //  Persistencia
    // ------------------------------------------------------------------

    public void load() {
        touched.clear();
        areas.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection t = y.getConfigurationSection("touched");
        if (t != null) {
            for (String w : t.getKeys(false)) {
                Map<Long, long[]> m = new HashMap<>();
                for (String line : t.getStringList(w)) {
                    String[] p = line.split(":");
                    if (p.length != 2) continue;
                    String[] c = p[0].split(",");
                    String[] bits = p[1].split(",");
                    if (c.length != 2 || bits.length != 4) continue;
                    try {
                        long[] b = new long[4];
                        for (int i = 0; i < 4; i++) b[i] = Long.parseUnsignedLong(bits[i], 16);
                        m.put(key(Integer.parseInt(c[0]), Integer.parseInt(c[1])), b);
                    } catch (NumberFormatException ignored) {
                        // línea corrupta: se ignora
                    }
                }
                touched.put(w, m);
            }
        }
        for (String line : y.getStringList("protected-areas")) {
            String[] p = line.split("\\|", -1);
            if (p.length < 5) continue;
            try {
                areas.add(new Area(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                        Integer.parseInt(p[4]), p.length > 5 ? p[5] : ""));
            } catch (NumberFormatException ignored) {
                // línea corrupta
            }
        }
        dirty = false;
    }

    public void save() {
        if (!dirty && file.exists()) return;
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("LASTSEEN - columnas tocadas por jugadores y zonas protegidas.",
                "Las estructuras de LASTSEEN nunca se construyen cerca de esto. No lo edites a mano;",
                "usa /lastseen protect para las zonas."));
        for (Map.Entry<String, Map<Long, long[]>> w : touched.entrySet()) {
            List<String> lines = new ArrayList<>();
            for (Map.Entry<Long, long[]> c : w.getValue().entrySet()) {
                long k = c.getKey();
                long[] b = c.getValue();
                lines.add((int) (k >> 32) + "," + (int) k + ":" + Long.toHexString(b[0]) + "," + Long.toHexString(b[1])
                        + "," + Long.toHexString(b[2]) + "," + Long.toHexString(b[3]));
            }
            y.set("touched." + w.getKey(), lines);
        }
        List<String> a = new ArrayList<>();
        for (Area ar : areas) a.add(ar.world() + "|" + ar.x1() + "|" + ar.z1() + "|" + ar.x2() + "|" + ar.z2() + "|" + ar.note());
        y.set("protected-areas", a);
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            y.save(file);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar safety.yml: " + ex.getMessage());
        }
    }

    private static long key(int cx, int cz) { return ((long) cx << 32) | (cz & 0xFFFFFFFFL); }

    // ------------------------------------------------------------------
    //  Rastreo
    // ------------------------------------------------------------------

    public void mark(Block b) {
        if (b == null) return;
        mark(b.getWorld().getName(), b.getX(), b.getZ());
    }

    void mark(String world, int x, int z) {
        long[] bits = touched.computeIfAbsent(world, k -> new HashMap<>()).computeIfAbsent(key(x >> 4, z >> 4), k -> new long[4]);
        int i = ((x & 15) << 4) | (z & 15);
        long before = bits[i >> 6];
        bits[i >> 6] |= 1L << (i & 63);
        if (bits[i >> 6] != before) dirty = true;
    }

    public boolean isTouched(String world, int x, int z) {
        Map<Long, long[]> m = touched.get(world);
        if (m == null) return false;
        long[] bits = m.get(key(x >> 4, z >> 4));
        if (bits == null) return false;
        int i = ((x & 15) << 4) | (z & 15);
        return (bits[i >> 6] & (1L << (i & 63))) != 0;
    }

    /** ¿Hay alguna columna tocada en el rectángulo? Devuelve la primera, o null. */
    public int[] touchedIn(String world, int x1, int z1, int x2, int z2) {
        Map<Long, long[]> m = touched.get(world);
        if (m == null) return null;
        for (int cx = x1 >> 4; cx <= x2 >> 4; cx++) {
            for (int cz = z1 >> 4; cz <= z2 >> 4; cz++) {
                long[] bits = m.get(key(cx, cz));
                if (bits == null) continue;
                for (int lx = 0; lx < 16; lx++) {
                    int x = (cx << 4) + lx;
                    if (x < x1 || x > x2) continue;
                    for (int lz = 0; lz < 16; lz++) {
                        int z = (cz << 4) + lz;
                        if (z < z1 || z > z2) continue;
                        int i = (lx << 4) | lz;
                        if ((bits[i >> 6] & (1L << (i & 63))) != 0) return new int[]{x, z};
                    }
                }
            }
        }
        return null;
    }

    public int touchedColumns() {
        int n = 0;
        for (Map<Long, long[]> m : touched.values()) for (long[] b : m.values()) for (long l : b) n += Long.bitCount(l);
        return n;
    }

    private boolean ours(Block b) {
        return plugin.structures() != null && plugin.structures().isInside(b.getLocation(), 0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) { mark(e.getBlockPlaced()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent e) { plugin.story().rememberBed(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) { plugin.story().rememberBed(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBed(org.bukkit.event.player.PlayerBedEnterEvent e) {
        mark(e.getBed());
        plugin.getServer().getScheduler().runTask(plugin, () -> plugin.story().rememberBed(e.getPlayer()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMultiPlace(BlockMultiPlaceEvent e) {
        for (BlockState s : e.getReplacedBlockStates()) mark(s.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        // Picar piedra en una mina también cuenta: nadie quiere una casa encima de su mina.
        mark(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) { mark(e.getBlockClicked().getRelative(e.getBlockFace())); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) { mark(e.getBlockClicked()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSign(SignChangeEvent e) { mark(e.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTool(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null || e.getItem() == null) return;
        String n = e.getItem().getType().name();
        // azada (labrar), pala (caminos), hacha (descortezar), bonemeal
        if (n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.equals("BONE_MEAL")) mark(e.getClickedBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        // TNT o creepers cerca de alguien: el terreno ya no es "virgen"
        for (Block b : e.blockList()) if (!ours(b)) mark(b);
    }

    // ------------------------------------------------------------------
    //  Zonas protegidas
    // ------------------------------------------------------------------

    public List<Area> areas() { return areas; }

    public Area protect(Location center, int radius, String note) {
        Area a = new Area(center.getWorld().getName(), center.getBlockX() - radius, center.getBlockZ() - radius,
                center.getBlockX() + radius, center.getBlockZ() + radius, note == null ? "" : note);
        areas.add(a);
        dirty = true;
        save();
        return a;
    }

    public boolean unprotect(int index) {
        if (index < 0 || index >= areas.size()) return false;
        areas.remove(index);
        dirty = true;
        save();
        return true;
    }

    public Area areaOverlapping(String world, int x1, int z1, int x2, int z2) {
        for (Area a : areas) if (a.overlaps(world, x1, z1, x2, z2)) return a;
        return null;
    }

    // ------------------------------------------------------------------
    //  Qué se puede tocar y qué parece natural
    // ------------------------------------------------------------------

    /**
     * Bloques sobre los que una estructura PUEDE escribir: aire, plantas bajas y terreno
     * natural simple. Todo lo demás (troncos, menas, cultivos, hojas puestas a mano, cualquier
     * bloque con datos...) no se toca nunca.
     */
    public static boolean replaceable(Block b) {
        BlockData d = b.getBlockData();
        Material m = d.getMaterial();
        if (m.isAir()) return true;
        // (ninguno de los de abajo puede tener datos de bloque: no hace falta getState(), que es caro)
        if (m == Material.SHORT_GRASS || m == Material.TALL_GRASS || m == Material.FERN || m == Material.LARGE_FERN
                || m == Material.DEAD_BUSH || m == Material.SNOW || Tag.SMALL_FLOWERS.isTagged(m)) return true;
        return switch (m) {
            case GRASS_BLOCK, DIRT, COARSE_DIRT, PODZOL, ROOTED_DIRT, MYCELIUM, STONE, GRANITE, DIORITE, ANDESITE,
                 TUFF, DEEPSLATE, SAND, RED_SAND, GRAVEL, CLAY, SANDSTONE, RED_SANDSTONE, SNOW_BLOCK, MOSS_BLOCK,
                 CALCITE, MUD -> true;
            default -> false;
        };
    }

    /**
     * ¿Este bloque parece puesto por el mundo (generación natural)? Se usa en el margen
     * alrededor de la estructura. En la duda, NO (se rechaza el sitio).
     */
    public static boolean looksNatural(Block b) {
        BlockData d = b.getBlockData();
        Material m = d.getMaterial();
        if (m.isAir() || replaceable(b)) return true;
        if (d instanceof Leaves l) return !l.isPersistent();      // hojas puestas a mano = persistentes
        if (b.isLiquid() || m == Material.BUBBLE_COLUMN) return true;
        if (Tag.LOGS.isTagged(m)) {
            // Los troncos de los árboles crecen de pie. Tumbados suelen ser casas, tejados o vigas
            // (o un árbol caído: en la duda, se rechaza el sitio).
            if (d instanceof org.bukkit.block.data.Orientable o && o.getAxis() != org.bukkit.Axis.Y) return false;
            return !m.name().startsWith("STRIPPED_");
        }
        if (Tag.BASE_STONE_OVERWORLD.isTagged(m) || Tag.DIRT.isTagged(m) || Tag.SAND.isTagged(m)
                || Tag.ICE.isTagged(m) || Tag.FLOWERS.isTagged(m) || Tag.SAPLINGS.isTagged(m)
                || Tag.REPLACEABLE.isTagged(m) || Tag.CORALS.isTagged(m) || Tag.CORAL_BLOCKS.isTagged(m)
                || Tag.TERRACOTTA.isTagged(m)) return true;
        String n = m.name();
        if (n.endsWith("_ORE") || n.contains("AMETHYST") || n.contains("DRIPSTONE") || n.contains("SCULK")
                || n.contains("MUSHROOM") || n.contains("CORAL")) return true;
        return switch (m) {
            case TERRACOTTA, OBSIDIAN, BEDROCK, MAGMA_BLOCK, POWDER_SNOW, SNOW_BLOCK, PUMPKIN, MELON, BEE_NEST,
                 SUGAR_CANE, CACTUS, KELP, KELP_PLANT, SEAGRASS, TALL_SEAGRASS, BAMBOO, COCOA, VINE, LILY_PAD,
                 GLOW_LICHEN, BIG_DRIPLEAF, BIG_DRIPLEAF_STEM, SMALL_DRIPLEAF, SPORE_BLOSSOM, SWEET_BERRY_BUSH,
                 CAVE_VINES, CAVE_VINES_PLANT, HANGING_ROOTS, MANGROVE_ROOTS, MUDDY_MANGROVE_ROOTS, MOSS_CARPET,
                 AZALEA, FLOWERING_AZALEA, SEA_PICKLE, PACKED_ICE, BLUE_ICE, SANDSTONE, RED_SANDSTONE, SMOOTH_BASALT,
                 BASALT, PRISMARINE, SPONGE, WET_SPONGE, TUBE_CORAL_BLOCK, COBWEB -> true;
            default -> false;
        };
    }

    // ------------------------------------------------------------------
    //  Comprobaciones
    // ------------------------------------------------------------------

    /** Resultado de una comprobación: null = todo bien; si no, el motivo (y dónde). */
    public String checkArea(World w, int x1, int y1, int z1, int x2, int y2, int z2) {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("structures.safety");
        int touchMargin = c == null ? 16 : c.getInt("touched-margin", 16);
        int margin = c == null ? 8 : c.getInt("margin", 8);
        int below = c == null ? 6 : c.getInt("scan-below", 6);
        int above = c == null ? 6 : c.getInt("scan-above", 6);
        String wn = w.getName();
        Area a = areaOverlapping(wn, x1 - margin, z1 - margin, x2 + margin, z2 + margin);
        if (a != null) return "zona protegida" + (a.note().isEmpty() ? "" : " (" + a.note() + ")");
        int[] t = touchedIn(wn, x1 - touchMargin, z1 - touchMargin, x2 + touchMargin, z2 + touchMargin);
        if (t != null) return "un jugador ha tocado bloques cerca (" + t[0] + " " + t[1] + ")";
        int ylo = Math.max(w.getMinHeight(), y1 - below), yhi = Math.min(w.getMaxHeight() - 1, y2 + above);
        for (int x = x1 - margin; x <= x2 + margin; x++) {
            for (int z = z1 - margin; z <= z2 + margin; z++) {
                if (!w.isChunkLoaded(x >> 4, z >> 4)) return "chunk sin cargar en el margen";
                for (int y = ylo; y <= yhi; y++) {
                    Block b = w.getBlockAt(x, y, z);
                    if (!looksNatural(b)) {
                        return "algo que no parece natural cerca: " + b.getType().name().toLowerCase(Locale.ROOT)
                                + " en " + x + " " + y + " " + z;
                    }
                }
            }
        }
        return null;
    }

    /** ¿Todos los bloques que se van a tocar se pueden sustituir? null = sí. */
    public String checkTargets(World w, Iterable<int[]> targets) {
        String wn = w.getName();
        for (int[] p : targets) {
            if (p[1] < w.getMinHeight() || p[1] >= w.getMaxHeight()) continue;
            if (isTouched(wn, p[0], p[2])) return "columna tocada por un jugador en " + p[0] + " " + p[2];
            Block b = w.getBlockAt(p[0], p[1], p[2]);
            if (!replaceable(b)) {
                return "pisaría " + b.getType().name().toLowerCase(Locale.ROOT) + " en " + p[0] + " " + p[1] + " " + p[2];
            }
        }
        return null;
    }

    /** Resumen para /lastseen protect list. */
    public String summary() {
        return touchedColumns() + " columnas tocadas por jugadores, " + areas.size() + " zonas protegidas";
    }
}
