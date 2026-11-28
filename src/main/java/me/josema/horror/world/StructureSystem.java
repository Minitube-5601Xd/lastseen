package me.josema.horror.world;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.EncounterRegistry;
import me.josema.horror.encounter.Result;
import me.josema.horror.encounter.Session;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Sign;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.sign.Side;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * Estructuras que aparecen en el mundo. ESTO SÍ modifica bloques reales, así que:
 *
 *  - solo se construye en chunks YA cargados (nunca genera terreno) y casi sin explorar
 *    (Chunk#getInhabitedTime bajo), lejos de jugadores, camas y del spawn;
 *  - nunca se construye donde haya bloques "de jugador" (tablones, cristal, antorchas, cofres...);
 *  - se construye por tandas (sin lag) y fuera de la vista;
 *  - cada bloque cambiado queda registrado (structures.yml) con su estado original, y
 *    /lastseen cleanup structures lo deja todo como estaba (si nadie lo ha tocado después).
 */
public final class StructureSystem {

    /** Un bloque cambiado: posición, estado original y estado colocado. */
    record Change(int x, int y, int z, String original, String placed) {}

    /** Una estructura del registro. */
    static final class Entry {
        int id;
        String kind;
        String world;
        int minX, minY, minZ, maxX, maxY, maxZ;
        long created;
        final List<Change> changes = new ArrayList<>();
        /** "x,y,z" -> huella del contenido que puso LASTSEEN (para no borrar cosas de jugadores). */
        final Map<String, String> chests = new LinkedHashMap<>();

        boolean contains(Location l, int margin) {
            return l.getWorld() != null && l.getWorld().getName().equals(world)
                    && l.getBlockX() >= minX - margin && l.getBlockX() <= maxX + margin
                    && l.getBlockY() >= minY - margin && l.getBlockY() <= maxY + margin
                    && l.getBlockZ() >= minZ - margin && l.getBlockZ() <= maxZ + margin;
        }

        Location center() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, (minX + maxX) / 2.0 + 0.5, minY + 1, (minZ + maxZ) / 2.0 + 0.5);
        }
    }

    /** Un bloque a colocar (relativo al origen). */
    record Op(int dx, int dy, int dz, BlockData data) {}

    private final Main plugin;
    private final File file;
    private final List<Entry> entries = new ArrayList<>();
    private int nextId = 1;

    public StructureSystem(Main plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "structures.yml");
    }

    // ------------------------------------------------------------------
    //  Registro (persistente)
    // ------------------------------------------------------------------

    public void load() {
        entries.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        nextId = y.getInt("next-id", 1);
        ConfigurationSection s = y.getConfigurationSection("structures");
        if (s == null) return;
        for (String k : s.getKeys(false)) {
            ConfigurationSection e = s.getConfigurationSection(k);
            if (e == null) continue;
            Entry en = new Entry();
            en.id = e.getInt("id");
            en.kind = e.getString("kind", "?");
            en.world = e.getString("world", "world");
            en.created = e.getLong("created");
            List<Integer> box = e.getIntegerList("box");
            if (box.size() == 6) {
                en.minX = box.get(0); en.minY = box.get(1); en.minZ = box.get(2);
                en.maxX = box.get(3); en.maxY = box.get(4); en.maxZ = box.get(5);
            }
            for (String c : e.getStringList("chests")) {
                String[] parts = c.split("\\|", 2);
                if (parts.length == 2) en.chests.put(parts[0], parts[1]);
            }
            for (String c : e.getStringList("changes")) {
                String[] parts = c.split("\\|", 3);
                if (parts.length != 3) continue;
                String[] xyz = parts[0].split(",");
                if (xyz.length != 3) continue;
                try {
                    en.changes.add(new Change(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]), parts[1], parts[2]));
                } catch (NumberFormatException ignored) {
                    // línea corrupta
                }
            }
            entries.add(en);
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("LASTSEEN - registro de estructuras colocadas (para poder deshacerlas).",
                "No lo edites a mano. /lastseen cleanup structures las retira."));
        y.set("next-id", nextId);
        for (Entry e : entries) {
            String b = "structures.s" + e.id + ".";
            y.set(b + "id", e.id);
            y.set(b + "kind", e.kind);
            y.set(b + "world", e.world);
            y.set(b + "created", e.created);
            y.set(b + "box", List.of(e.minX, e.minY, e.minZ, e.maxX, e.maxY, e.maxZ));
            List<String> ch = new ArrayList<>();
            for (Change c : e.changes) ch.add(c.x() + "," + c.y() + "," + c.z() + "|" + c.original() + "|" + c.placed());
            y.set(b + "changes", ch);
            List<String> chs = new ArrayList<>();
            for (Map.Entry<String, String> c : e.chests.entrySet()) chs.add(c.getKey() + "|" + c.getValue());
            y.set(b + "chests", chs);
        }
        try {
            if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar structures.yml: " + ex.getMessage());
        }
    }

    public int count() { return entries.size(); }

    public List<String> summary() {
        List<String> out = new ArrayList<>();
        for (Entry e : entries) {
            out.add("#" + e.id + " " + e.kind + " en " + e.world + " " + e.minX + " " + e.minY + " " + e.minZ
                    + " (" + e.changes.size() + " bloques)");
        }
        return out;
    }

    public boolean isInsideKind(Location l, int margin, String... kinds) {
        for (Entry e : entries) {
            for (String k : kinds) if (e.kind.equals(k) && e.contains(l, margin)) return true;
        }
        return false;
    }

    public boolean isInside(Location l, int margin) {
        for (Entry e : entries) if (e.contains(l, margin)) return true;
        return false;
    }

    /** Centro de la estructura más cercana dentro del radio, o null. */
    public Location nearest(Location l, double radius) {
        Location best = null;
        double bestD = radius * radius;
        for (Entry e : entries) {
            Location c = e.center();
            if (c == null || c.getWorld() != l.getWorld()) continue;
            double d = c.distanceSquared(l);
            if (d < bestD) {
                bestD = d;
                best = c;
            }
        }
        return best;
    }

    /** Resultado de una limpieza. */
    public record Cleanup(int restored, int keptChanged, int keptChests, int structures) {}

    /**
     * Deshace estructuras. Solo restaura bloques que siguen EXACTAMENTE como los dejó LASTSEEN:
     * si un jugador ha cambiado algo, ese bloque se respeta. Los cofres solo se retiran si su
     * contenido es el que puso LASTSEEN (o solo libros); con cosas de jugadores se quedan.
     * @param kind tipo concreto, "#id", o null para todas.
     */
    public Cleanup cleanup(String kind) {
        int restored = 0, changed = 0, chestsKept = 0, n = 0;
        List<Entry> remove = new ArrayList<>();
        for (Entry e : entries) {
            if (kind != null && !e.kind.equalsIgnoreCase(kind) && !("#" + e.id).equals(kind)) continue;
            World w = Bukkit.getWorld(e.world);
            if (w == null) continue;
            n++;
            for (int i = e.changes.size() - 1; i >= 0; i--) {
                Change c = e.changes.get(i);
                if (!w.isChunkLoaded(c.x() >> 4, c.z() >> 4)) w.getChunkAt(c.x() >> 4, c.z() >> 4); // carga puntual (comando de admin)
                Block b = w.getBlockAt(c.x(), c.y(), c.z());
                if (!b.getBlockData().getAsString().equals(c.placed())) {
                    changed++;
                    continue;
                }
                // cofres, barriles... cualquier contenedor: si tiene cosas que no puso LASTSEEN, se queda
                org.bukkit.inventory.Inventory inv = b.getState() instanceof Chest chest ? chest.getBlockInventory()
                        : b.getState() instanceof org.bukkit.block.Container ct ? ct.getInventory() : null;
                if (inv != null && !inv.isEmpty()) {
                    String fp = e.chests.get(c.x() + "," + c.y() + "," + c.z());
                    boolean ours = onlyBooks(inv) || (fp != null && fp.equals(fingerprint(inv)));
                    if (!ours) {
                        chestsKept++;
                        continue;
                    }
                    inv.clear();
                }
                try {
                    b.setBlockData(Bukkit.createBlockData(c.original()), false);
                    restored++;
                } catch (IllegalArgumentException ex) {
                    changed++; // estado original ilegible en esta versión: se deja
                }
            }
            remove.add(e);
            if ("prooferia-house".equals(e.kind)) {
                StoryStore s = plugin.story();
                s.prooHouse = null;
                s.prooChest = null;
                s.prooPen = null;
                s.prooLectern = null;
                s.hiddenRoom = null;
                s.markDirty();
            }
            switch (e.kind) {
                case "abel-statue" -> { plugin.story().statue = null; plugin.story().markDirty(); }
                case "abel-path" -> { plugin.story().pathEnd = null; plugin.story().markDirty(); }
                case "abel-gallery" -> {
                    plugin.story().gallery = null;
                    plugin.story().galleryChamber = null;
                    plugin.story().markDirty();
                }
                default -> { }
            }
        }
        entries.removeAll(remove);
        save();
        return new Cleanup(restored, changed, chestsKept, n);
    }

    private static boolean onlyBooks(org.bukkit.inventory.Inventory inv) {
        for (var item : inv.getContents()) {
            if (item != null && item.getType() != Material.WRITTEN_BOOK) return false;
        }
        return true;
    }

    static String fingerprint(org.bukkit.inventory.Inventory inv) {
        List<String> parts = new ArrayList<>();
        for (var item : inv.getContents()) if (item != null) parts.add(item.getType().name() + "x" + item.getAmount());
        java.util.Collections.sort(parts);
        return String.join(",", parts);
    }

    /** Señales colocadas por LASTSEEN en un mundo (para el cartel que cambia). */
    public List<Location> signs(World w) {
        List<Location> out = new ArrayList<>();
        for (Entry e : entries) {
            if (!e.world.equals(w.getName())) continue;
            for (Change c : e.changes) {
                if (c.placed().contains("_sign")) out.add(new Location(w, c.x(), c.y(), c.z()));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    //  Búsqueda de sitio
    // ------------------------------------------------------------------

    private static final String[] ARTIFICIAL = {
            "PLANKS", "GLASS", "BRICK", "WOOL", "TORCH", "DOOR", "_BED", "SIGN", "FENCE", "CHEST", "BARREL",
            "FURNACE", "LANTERN", "CARPET", "CONCRETE", "CRAFTING", "LADDER", "RAIL", "SLAB", "STAIRS", "BOOKSHELF"
    };

    private static boolean artificial(Material m) {
        String n = m.name();
        for (String a : ARTIFICIAL) if (n.contains(a)) return true;
        return m == Material.COBBLESTONE || m == Material.HAY_BLOCK || m == Material.BELL;
    }

    /**
     * Sitio elegido: esquina a la altura del suelo final, y el mapa de alturas del terreno
     * (huella + un borde de 1) para hacer los cimientos.
     */
    public record Site(Location corner, int w, int d, int[][] heights) {
        int heightAt(int dx, int dz) { return heights[dx + 1][dz + 1]; }
    }

    /** Un sitio validado y los bloques EXACTOS que se van a colocar en él. */
    public record Placement(Site site, List<Op> ops, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}

    /**
     * Busca un sitio seguro (1.3). Por cada candidato: comprobaciones baratas primero (cargado,
     * poco habitado, suelo natural, pendiente, barranco, cuevas debajo, lejos de jugadores y
     * camas); luego se genera la plantilla y se valida la CAJA COMPLETA con {@link BuildGuard}:
     * cada bloque que se va a tocar tiene que ser sustituible, y el margen alrededor tiene que
     * parecer natural. Si nada vale, no se construye.
     */
    public Placement findPlacement(Player p, int w, int d, double minDist, double maxDist,
                                   java.util.function.Function<Site, List<Op>> template, StringBuilder why) {
        return findPlacement(p, null, w, d, minDist, maxDist, template, why);
    }

    /**
     * Igual, pero alrededor de {@code around} (p. ej. la casa de Juan Manuel) en cualquier dirección,
     * en vez de detrás del jugador. Las comprobaciones de seguridad son las mismas.
     */
    public Placement findPlacement(Player p, Location around, int w, int d, double minDist, double maxDist,
                                   java.util.function.Function<Site, List<Op>> template, StringBuilder why) {
        World world = p.getWorld();
        if (around != null && around.getWorld() != world) {
            if (why != null) why.append("el punto de referencia está en otro mundo");
            return null;
        }
        int budget = Math.max(1, plugin.getConfig().getInt("structures.safety.max-full-checks", 8));
        int[] fails = new int[9];
        Map<String, Integer> deep = new LinkedHashMap<>();
        String lastDeep = "";
        for (int i = 0; i < 120 && budget > 0; i++) {
            Site site = candidate(p, around, w, d, minDist, maxDist, fails);
            if (site == null) continue;
            List<Op> ops = template.apply(site);
            Location o = site.corner();
            int x1 = Integer.MAX_VALUE, y1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE;
            int x2 = Integer.MIN_VALUE, y2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
            List<int[]> targets = new ArrayList<>();
            for (Op op : ops) {
                int x = o.getBlockX() + op.dx(), y = o.getBlockY() + op.dy(), z = o.getBlockZ() + op.dz();
                x1 = Math.min(x1, x); y1 = Math.min(y1, y); z1 = Math.min(z1, z);
                x2 = Math.max(x2, x); y2 = Math.max(y2, y); z2 = Math.max(z2, z);
                targets.add(new int[]{x, y, z});
            }
            budget--;
            String bad = plugin.guard().checkTargets(world, targets);
            if (bad == null) bad = plugin.guard().checkArea(world, x1, y1, z1, x2, y2, z2);
            if (bad == null) {
                StringBuilder fb = new StringBuilder();
                double tr = plugin.getConfig().getDouble("structures.safety.container-radius", 32);
                if (!farFromBuilds(new Location(world, (x1 + x2) / 2.0, y1, (z1 + z2) / 2.0), tr, fb)) bad = fb.toString();
            }
            if (bad == null) return new Placement(site, ops, x1, y1, z1, x2, y2, z2);
            String cat = bad.contains(" en ") ? bad.substring(0, bad.indexOf(" en ")) : bad;
            deep.merge(cat, 1, Integer::sum);
            lastDeep = bad;
        }
        if (why != null) {
            why.append("sin sitio seguro: no cargado ").append(fails[0]).append(", muy visitado ").append(fails[1])
                    .append(", suelo no natural/agua ").append(fails[2]).append(", pendiente ").append(fails[3])
                    .append(", barranco ").append(fails[6]).append(", cueva debajo ").append(fails[7])
                    .append(", cerca de jugadores/camas/spawn ").append(fails[5]).append(", a la vista ").append(fails[8]);
            if (!deep.isEmpty()) why.append("; revisión completa: ").append(deep).append(" (último: ").append(lastDeep).append(")");
        }
        return null;
    }

    /** En una prueba forzada de un sitio junto a la casa, la distancia mínima a jugadores baja a esto. */
    private double forcedMinFromPlayers = -1;

    /** Un candidato que pasa las comprobaciones baratas, o null (y suma el motivo en {@code fails}). */
    private Site candidate(Player p, Location around, int w, int d, double minDist, double maxDist, int[] fails) {
        World world = p.getWorld();
        long maxInhabited = plugin.getConfig().getLong("structures.max-inhabited-ticks", 36_000L);
        double minFromPlayers = forcedMinFromPlayers > 0 ? forcedMinFromPlayers
                : plugin.getConfig().getDouble("structures.min-distance-from-players", 64);
        int maxFill = plugin.getConfig().getInt("structures.max-fill", 3);
        int maxCut = plugin.getConfig().getInt("structures.max-cut", 3);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        float backYaw = p.getLocation().getYaw() + 180f;
        double ang = around != null ? r.nextDouble(0, Math.PI * 2) : Math.toRadians(backYaw + r.nextDouble(-110, 110) + 90);
        double dist = LocationUtils.randomBetween(minDist, maxDist);
        Location from = around != null ? around : p.getLocation();
        int x0 = (int) Math.floor(from.getX() + Math.cos(ang) * dist - w / 2.0);
        int z0 = (int) Math.floor(from.getZ() + Math.sin(ang) * dist - d / 2.0);
        if (!loaded(world, x0 - 12, z0 - 12, x0 + w + 12, z0 + d + 12)) { fails[0]++; return null; }
        for (int cx = (x0 - 4) >> 4; cx <= (x0 + w + 4) >> 4; cx++) {
            for (int cz = (z0 - 4) >> 4; cz <= (z0 + d + 4) >> 4; cz++) {
                if (world.getChunkAt(cx, cz).getInhabitedTime() > maxInhabited) { fails[1]++; return null; }
            }
        }
        int[][] h = new int[w + 2][d + 2];
        List<Integer> inside = new ArrayList<>();
        for (int dx = -1; dx <= w; dx++) {
            for (int dz = -1; dz <= d; dz++) {
                int y = world.getHighestBlockYAt(x0 + dx, z0 + dz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                Block top = world.getBlockAt(x0 + dx, y, z0 + dz);
                if (!naturalGround(top)) { fails[2]++; return null; }
                h[dx + 1][dz + 1] = y;
                if (dx >= 0 && dx < w && dz >= 0 && dz < d) inside.add(y);
            }
        }
        java.util.Collections.sort(inside);
        int floor = inside.get(inside.size() / 2);
        if (inside.get(inside.size() - 1) - floor > maxCut || floor - inside.get(0) > maxFill) { fails[3]++; return null; }
        // Barranco: el borde no puede caer mucho más que lo que se rellena (quedaría un pedestal).
        for (int dx = -1; dx <= w; dx++) {
            for (int dz = -1; dz <= d; dz++) {
                boolean ring = dx == -1 || dx == w || dz == -1 || dz == d;
                if (ring && h[dx + 1][dz + 1] < floor - maxFill - 1) { fails[6]++; return null; }
            }
        }
        // Cuevas: huecos justo debajo del suelo (se hundiría o quedaría colgando).
        int holes = 0;
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < d; dz++) {
                int top = h[dx + 1][dz + 1];
                for (int y = Math.min(top, floor) - 1; y >= Math.min(top, floor) - 4; y--) {
                    Block b = world.getBlockAt(x0 + dx, y, z0 + dz);
                    if (b.getType().isAir() || b.isLiquid()) { holes++; break; }
                }
            }
        }
        if (holes > Math.max(1, w * d / 12)) { fails[7]++; return null; }
        Location corner = new Location(world, x0, floor, z0);
        Location center = corner.clone().add(w / 2.0, 1, d / 2.0);
        int sep = around != null ? 6 + Math.max(w, d) : 24 + Math.max(w, d);   // junto a la casa: solo que no se pisen
        if (tooCloseToPlayers(center, minFromPlayers) || isInside(center, sep)) { fails[5]++; return null; }
        if (Sight.sees(p, center.clone().add(0, 2, 0)) && Sight.viewDot(p, center) > 0.2) { fails[8]++; return null; }
        return new Site(corner, w, d, h);
    }

    private static boolean loaded(World w, int x1, int z1, int x2, int z2) {
        for (int cx = x1 >> 4; cx <= x2 >> 4; cx++) for (int cz = z1 >> 4; cz <= z2 >> 4; cz++) if (!w.isChunkLoaded(cx, cz)) return false;
        return true;
    }

    /**
     * Cimientos: rellena con tierra donde el terreno queda por debajo del suelo (máx. 3) y
     * deja un borde de un escalón alrededor para que no quede un "pedestal". Lo que sobresale
     * por encima del suelo lo despejan las propias plantillas.
     */
    List<Op> foundation(Site site) {
        List<Op> ops = new ArrayList<>();
        int floor = site.corner().getBlockY();
        for (int dx = -1; dx <= site.w(); dx++) {
            for (int dz = -1; dz <= site.d(); dz++) {
                int h = site.heightAt(dx, dz);
                boolean inside = dx >= 0 && dx < site.w() && dz >= 0 && dz < site.d();
                if (inside) {
                    for (int y = h + 1; y < floor; y++) ops.add(new Op(dx, y - floor, dz, bd(Material.DIRT)));
                    ops.add(new Op(dx, 0, dz, bd(Material.GRASS_BLOCK)));
                } else if (h < floor - 1) {
                    for (int y = h + 1; y < floor - 1; y++) ops.add(new Op(dx, y - floor, dz, bd(Material.DIRT)));
                    ops.add(new Op(dx, -1, dz, bd(Material.GRASS_BLOCK)));
                }
            }
        }
        return ops;
    }

    private static boolean naturalGround(Block b) {
        Material m = b.getType();
        if (b.isLiquid() || Tag.LOGS.isTagged(m) || Tag.LEAVES.isTagged(m) || Tag.ICE.isTagged(m)) return false;
        if (!m.isSolid() || artificial(m)) return false;
        return !b.getRelative(0, 1, 0).isLiquid();
    }

    private static boolean hasArtificial(World w, int x1, int y1, int z1, int x2, int y2, int z2) {
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                for (int y = y1; y <= y2; y++) {
                    if (artificial(w.getBlockAt(x, y, z).getType())) return true;
                }
            }
        }
        return false;
    }

    private boolean tooCloseToPlayers(Location l, double min) {
        double m2 = min * min;
        // Las camas de jugadores DESCONECTADOS también cuentan (sus casas siguen ahí).
        for (Location bed : plugin.story().knownBeds(l.getWorld())) {
            double beds0 = plugin.getConfig().getDouble("structures.safety.bed-radius", 80);
            if (bed.distanceSquared(l) < beds0 * beds0) return true;
        }
        double spawn = plugin.getConfig().getDouble("structures.safety.spawn-radius", 96);
        double beds = plugin.getConfig().getDouble("structures.safety.bed-radius", 80);
        if (l.getWorld().getSpawnLocation().distanceSquared(l) < spawn * spawn) return true;
        for (Player o : l.getWorld().getPlayers()) {
            if (o.getLocation().distanceSquared(l) < m2) return true;
            Location bed = o.getRespawnLocation();
            if (bed != null && bed.getWorld() == l.getWorld() && bed.distanceSquared(l) < beds * beds) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    //  Construcción por tandas
    // ------------------------------------------------------------------

    private final class Build implements Session {
        private final Entry entry;
        private final World world;
        private final Location origin;
        private final List<Op> ops;
        private final Consumer<Entry> after;
        private int cursor;
        private int ticks;
        private String aborted;
        private final java.util.Set<Long> mine = new java.util.HashSet<>();
        /** 1.4.3: el camino es largo y cruza muchos chunks: si un trozo no se puede, se salta ESE trozo. */
        private boolean tolerant;

        Build(Entry entry, Location origin, List<Op> ops, Consumer<Entry> after) {
            this.entry = entry;
            this.world = origin.getWorld();
            this.origin = origin;
            this.ops = ops;
            this.after = after;
        }

        @Override public UUID owner() { return null; }
        @Override public String name() { return "build:" + entry.kind; }

        @Override
        public boolean tick() {
            int perTick = Math.max(20, plugin.getConfig().getInt("structures.blocks-per-tick", 150));
            for (int n = 0; n < perTick && cursor < ops.size(); n++, cursor++) {
                Op op = ops.get(cursor);
                int x = origin.getBlockX() + op.dx(), y = origin.getBlockY() + op.dy(), z = origin.getBlockZ() + op.dz();
                if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
                if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                    if (tolerant) continue;
                    aborted = "se descargó un chunk a mitad de la construcción";
                    return false;
                }
                Block b = world.getBlockAt(x, y, z);
                if (b.getBlockData().equals(op.data())) continue; // ya está así: no se toca ni se apunta
                long k = (((long) x & 0x3FFFFFF) << 38) | (((long) z & 0x3FFFFFF) << 12) | (y & 0xFFF);
                // Se vuelve a comprobar AHORA: si un jugador puso algo desde que se eligió el sitio,
                // se para todo y se deshace.
                if (!mine.contains(k) && (!BuildGuard.replaceable(b) || plugin.guard().isTouched(world.getName(), x, z))) {
                    if (tolerant) continue;   // ese bloque no: el resto del camino sí
                    aborted = "apareció " + b.getType().name().toLowerCase(Locale.ROOT) + " en " + x + " " + y + " " + z;
                    return false;
                }
                String orig = b.getBlockData().getAsString();
                b.setBlockData(op.data(), false);
                mine.add(k);
                entry.changes.add(new Change(x, y, z, orig, b.getBlockData().getAsString()));
            }
            // Guardado incremental: si el servidor se cae a mitad, lo colocado ya está registrado.
            if (++ticks % 40 == 0) save();
            return cursor < ops.size();
        }

        @Override
        public void end() {
            if (aborted != null || cursor < ops.size()) {
                String why = aborted != null ? aborted : "interrumpida";
                plugin.getLogger().warning("Estructura " + entry.kind + " #" + entry.id + " cancelada y deshecha: " + why);
                Cleanup c = cleanup("#" + entry.id);
                plugin.debug("deshecha: " + c.restored() + " bloques restaurados, " + c.keptChanged() + " respetados");
                return;
            }
            if (cursor >= ops.size()) {
                try {
                    if (after != null) after.accept(entry);
                } catch (RuntimeException | LinkageError ex) {
                    plugin.getLogger().log(java.util.logging.Level.WARNING, "Error terminando estructura " + entry.kind, ex);
                }
            }
            save();
            plugin.debug("estructura " + entry.kind + " #" + entry.id + ": " + entry.changes.size() + " bloques");
        }
    }

    private Entry begin(String kind, Location origin, int w, int h, int d) {
        Entry e = new Entry();
        e.id = nextId++;
        e.kind = kind;
        e.world = origin.getWorld().getName();
        e.minX = origin.getBlockX() - 2;
        e.minY = origin.getBlockY() - 1;
        e.minZ = origin.getBlockZ() - 2;
        e.maxX = origin.getBlockX() + w + 1;
        e.maxY = origin.getBlockY() + h;
        e.maxZ = origin.getBlockZ() + d + 1;
        e.created = System.currentTimeMillis();
        entries.add(e);
        return e;
    }

    /** Registro con la caja exacta de la colocación validada. */
    private Entry begin(String kind, Placement pl) {
        Entry e = begin(kind, pl.site().corner(), 1, 1, 1);
        e.minX = pl.minX(); e.minY = pl.minY(); e.minZ = pl.minZ();
        e.maxX = pl.maxX(); e.maxY = pl.maxY(); e.maxZ = pl.maxZ();
        return e;
    }

    private void build(Entry e, Location origin, List<Op> ops, Consumer<Entry> after) {
        plugin.sessions().add(new Build(e, origin, ops, after));
    }

    private void buildTolerant(Entry e, Location origin, List<Op> ops, Consumer<Entry> after) {
        Build b = new Build(e, origin, ops, after);
        b.tolerant = true;
        plugin.sessions().add(b);
    }

    // ------------------------------------------------------------------
    //  Plantillas
    // ------------------------------------------------------------------

    private static BlockData bd(String s) { return Bukkit.createBlockData(s); }

    private static BlockData bd(Material m) { return m.createBlockData(); }

    private static boolean roll(double p) { return ThreadLocalRandom.current().nextDouble() < p; }

    /** Altura (relativa al suelo de la casa) del suelo de la habitación oculta: dos de alto. */
    static final int HIDDEN_Y = -3;

    /**
     * La habitación de abajo (1.4). Interior x1..5, z hz+1..hz+5, de y=-3 a -2. Paredes, suelo y
     * techo de piedra; la trampilla en el suelo de la casa, justo debajo del horno, y una escalera.
     */
    static List<Op> hiddenRoom(int hz) {
        List<Op> ops = new ArrayList<>();
        int fy = HIDDEN_Y - 1;       // suelo de la habitación
        for (int x = 0; x <= 6; x++) {
            for (int z = hz; z <= hz + 6; z++) {
                boolean wall = x == 0 || x == 6 || z == hz || z == hz + 6;
                for (int y = fy; y <= -1; y++) {
                    boolean floorOrCeil = y == fy || y == -1;
                    if (wall || floorOrCeil) {
                        ops.add(new Op(x, y, z, bd(roll(0.15) ? Material.MOSSY_COBBLESTONE : roll(0.3) ? Material.STONE : Material.COBBLESTONE)));
                    } else {
                        ops.add(new Op(x, y, z, bd(Material.AIR)));
                    }
                }
            }
        }
        // el acceso: trampilla en el suelo de la casa bajo el horno (4,1,hz+5) y escalera
        ops.add(new Op(4, 0, hz + 5, bd("minecraft:spruce_trapdoor[facing=north,half=top,open=false]")));
        for (int y = HIDDEN_Y; y <= -1; y++) ops.add(new Op(4, y, hz + 5, bd("minecraft:ladder[facing=north]")));
        // lo que dejó: una mesa, un barril y una antorcha
        ops.add(new Op(1, HIDDEN_Y, hz + 1, bd(Material.CRAFTING_TABLE)));
        ops.add(new Op(2, HIDDEN_Y, hz + 1, bd("minecraft:barrel[facing=up]")));
        ops.add(new Op(3, HIDDEN_Y + 1, hz + 5, bd("minecraft:wall_torch[facing=north]")));
        // carteles (el texto se pone al terminar): pared norte, pared oeste y uno de espaldas
        ops.add(new Op(1, HIDDEN_Y + 1, hz + 1, bd("minecraft:oak_wall_sign[facing=south]")));
        ops.add(new Op(2, HIDDEN_Y + 1, hz + 1, bd("minecraft:oak_wall_sign[facing=south]")));
        ops.add(new Op(3, HIDDEN_Y + 1, hz + 1, bd("minecraft:oak_wall_sign[facing=south]")));
        ops.add(new Op(5, HIDDEN_Y + 1, hz + 1, bd("minecraft:oak_wall_sign[facing=south]")));
        ops.add(new Op(1, HIDDEN_Y + 1, hz + 3, bd("minecraft:oak_wall_sign[facing=east]")));
        ops.add(new Op(5, HIDDEN_Y, hz + 3, bd("minecraft:oak_sign[rotation=12]")));   // mirando a la pared este
        // el último cofre: las capturas (convertidas en mapas). 1.4.3: al otro lado de la escalera de
        // mano, en el rincón que queda a tu izquierda al bajar, bajo la antorcha
        ops.add(new Op(3, HIDDEN_Y, hz + 5, bd("minecraft:chest[facing=north]")));
        return ops;
    }

    /** Huella de la casa v2 (casa + corral + huerto + camino). */
    static final int HOUSE_W = 17, HOUSE_D = 13, HZ = 2;

    /**
     * Su casa (v2). Una casa de jugador normal de las primeras semanas: piedra y troncos,
     * una cama, un horno, una mesa de trabajo, un cofre con cosas sin valor, antorchas, un
     * cartel en la pared. Destruida a medias. Con una segunda planta que nunca terminó, el
     * corral de los aldeanos (vacío, con su campana) y un huerto que alguien dejó de regar.
     * Lo que dicen los libros no siempre coincide con lo que hay (la cama no es roja).
     */
    List<Op> prooHouse() {
        List<Op> ops = new ArrayList<>();
        int hz = HZ;
        for (int x = 0; x < HOUSE_W; x++) for (int z = 0; z < HOUSE_D; z++) for (int y = 1; y <= 7; y++) ops.add(new Op(x, y, z, bd(Material.AIR)));
        // camino de tierra: puerta -> fuera -> corral
        for (int z = 0; z < hz; z++) ops.add(new Op(3, 0, z, bd(Material.DIRT_PATH)));
        for (int x = 4; x <= 11; x++) ops.add(new Op(x, 0, 1, bd(Material.DIRT_PATH)));

        // ---- casa ----
        for (int x = 0; x <= 6; x++) {
            for (int z = 0; z <= 6; z++) {
                int zz = z + hz;
                ops.add(new Op(x, 0, zz, roll(0.06) ? bd(Material.COARSE_DIRT) : bd(Material.OAK_PLANKS)));
                boolean edge = x == 0 || x == 6 || z == 0 || z == 6;
                boolean corner = (x == 0 || x == 6) && (z == 0 || z == 6);
                if (edge) {
                    for (int y = 1; y <= 3; y++) {
                        double gone = y == 3 ? 0.10 : y == 2 ? 0.03 : 0.0;
                        if (x == 6) gone *= 3.0; // el lado este es el que rompieron
                        if (!corner && roll(gone)) continue;
                        // ...y el que intentó arreglar con lo que tenía a mano
                        if (x == 6 && !corner && roll(0.25)) {
                            ops.add(new Op(x, y, zz, bd(roll(0.5) ? Material.DIRT : Material.OAK_PLANKS)));
                            continue;
                        }
                        ops.add(new Op(x, y, zz, corner ? bd(Material.OAK_LOG) : roll(0.12) ? bd(Material.MOSSY_COBBLESTONE) : bd(Material.COBBLESTONE)));
                    }
                }
                // techo de tablones; falta un trozo al este y hay un hueco para la escalera
                boolean hole = (x == 1 && z == 5) || (x >= 5 && roll(0.35));
                if (!hole) ops.add(new Op(x, 4, zz, roll(0.05) ? bd(Material.COAL_BLOCK) : bd(Material.OAK_PLANKS)));
            }
        }
        // segunda planta empezada y abandonada
        ops.add(new Op(0, 5, hz, bd(Material.OAK_LOG)));
        ops.add(new Op(0, 6, hz, bd(Material.OAK_LOG)));
        ops.add(new Op(0, 5, hz + 6, bd(Material.OAK_LOG)));
        for (int x = 1; x <= 3; x++) ops.add(new Op(x, 5, hz + 6, bd(Material.OAK_PLANKS)));
        ops.add(new Op(1, 6, hz + 6, bd(Material.OAK_PLANKS)));
        for (int y = 1; y <= 4; y++) ops.add(new Op(1, y, hz + 5, bd("minecraft:ladder[facing=north]")));
        // ventanas (una rota)
        ops.add(new Op(3, 2, hz + 6, bd("minecraft:glass_pane[east=true,west=true]")));
        ops.add(new Op(0, 2, hz + 3, bd("minecraft:glass_pane[north=true,south=true]")));
        ops.add(new Op(1, 2, hz, bd("minecraft:glass_pane[east=true,west=true]")));
        ops.add(new Op(5, 2, hz, bd("minecraft:glass_pane[east=true,west=true]")));
        ops.add(new Op(6, 2, hz + 3, bd(Material.AIR)));
        // puerta abierta (norte)
        ops.add(new Op(3, 1, hz, bd("minecraft:oak_door[facing=south,half=lower,hinge=left,open=true]")));
        ops.add(new Op(3, 2, hz, bd("minecraft:oak_door[facing=south,half=upper,hinge=left,open=true]")));
        // 1.4.2 — sobre la puerta, un cartel: su nombre
        ops.add(new Op(3, 3, hz, bd(Material.OAK_PLANKS)));
        ops.add(new Op(3, 3, hz - 1, bd("minecraft:oak_wall_sign[facing=north]")));
        // interior: una vida normal
        ops.add(new Op(2, 1, hz + 4, bd("minecraft:white_bed[facing=south,part=foot]")));
        ops.add(new Op(2, 1, hz + 5, bd("minecraft:white_bed[facing=south,part=head]")));
        ops.add(new Op(5, 1, hz + 5, bd("minecraft:chest[facing=north]")));
        ops.add(new Op(4, 1, hz + 5, bd("minecraft:furnace[facing=north]")));
        ops.add(new Op(5, 1, hz + 1, bd(Material.CRAFTING_TABLE)));
        // el segundo cofre, con su cartel: era ordenado
        ops.add(new Op(4, 1, hz + 1, bd("minecraft:chest[facing=south]")));
        ops.add(new Op(4, 2, hz + 1, bd("minecraft:oak_wall_sign[facing=south]")));
        ops.add(new Op(1, 1, hz + 1, bd(Material.BOOKSHELF)));
        ops.add(new Op(1, 2, hz + 1, bd(Material.POTTED_POPPY)));
        ops.add(new Op(3, 1, hz + 3, bd("minecraft:lectern[facing=north,has_book=true]")));
        ops.add(new Op(1, 2, hz + 2, bd("minecraft:wall_torch[facing=east]")));
        ops.add(new Op(5, 2, hz + 2, bd("minecraft:wall_torch[facing=west]")));
        ops.add(new Op(6, 2, hz + 2, bd(Material.COBBLESTONE))); // la antorcha necesita su pared
        ops.add(new Op(4, 2, hz + 5, bd("minecraft:oak_wall_sign[facing=north]")));
        ops.add(new Op(5, 3, hz + 5, bd(Material.COBWEB)));
        ops.add(new Op(1, 3, hz + 1, bd(Material.COBWEB)));
        // fuera: cartel, y una ampliación que se quedó en dos bloques
        ops.add(new Op(5, 1, 1, bd("minecraft:oak_sign[rotation=8]")));
        ops.add(new Op(7, 1, hz + 3, bd(Material.COBBLESTONE)));
        ops.add(new Op(7, 1, hz + 4, bd(Material.COBBLESTONE)));
        ops.add(new Op(7, 2, hz + 3, bd(Material.COBBLESTONE)));
        ops.add(new Op(8, 1, hz + 4, bd(Material.CRAFTING_TABLE)));

        // ---- 1.3: LA AMPLIACIÓN que nunca terminó (detrás de la casa) ----
        // hueco en la pared sur donde iba la puerta del taller
        ops.add(new Op(3, 1, hz + 6, bd(Material.AIR)));
        ops.add(new Op(3, 2, hz + 6, bd(Material.AIR)));
        int ez = hz + 7; // 9..12
        for (int x = 1; x <= 5; x++) {
            for (int z = ez; z <= ez + 3; z++) {
                if (roll(0.3)) continue;             // suelo a medias
                ops.add(new Op(x, 0, z, bd(Material.OAK_PLANKS)));
            }
        }
        for (int y = 1; y <= 3; y++) {               // esquinas de troncos
            ops.add(new Op(1, y, ez + 3, bd(Material.OAK_LOG)));
            ops.add(new Op(5, y, ez + 3, bd(Material.OAK_LOG)));
        }
        for (int x = 1; x <= 3; x++) ops.add(new Op(x, 3, ez + 3, bd("minecraft:oak_log[axis=x]")));   // la viga, a medias
        for (int z = ez; z <= ez + 2; z++) ops.add(new Op(1, 3, z, bd("minecraft:oak_log[axis=z]")));
        ops.add(new Op(1, 1, ez + 1, bd(Material.COBBLESTONE)));   // una pared empezada
        ops.add(new Op(1, 1, ez + 2, bd(Material.COBBLESTONE)));
        ops.add(new Op(1, 2, ez + 1, bd(Material.COBBLESTONE)));
        ops.add(new Op(4, 1, ez + 2, bd("minecraft:oak_log[axis=x]")));   // materiales apilados
        ops.add(new Op(4, 2, ez + 2, bd("minecraft:oak_log[axis=x]")));
        ops.add(new Op(5, 1, ez + 1, bd(Material.COBBLESTONE)));
        ops.add(new Op(3, 1, ez + 2, bd("minecraft:chest[facing=north]")));
        ops.add(new Op(2, 1, ez + 2, bd("minecraft:oak_sign[rotation=8]")));

        // ---- 1.4: LA HABITACIÓN DE ABAJO (después del 19/11) ----
        // Bajo los cimientos, con la entrada donde está el horno: quitas el horno y debajo hay una
        // trampilla. Una mesa, un barril con sus libros y carteles: horas y frases sueltas.
        ops.addAll(hiddenRoom(hz));
        // el cartel de la segunda vez que le rompieron la casa
        ops.add(new Op(6, 1, 0, bd("minecraft:oak_sign[rotation=8]")));

        // ---- corral de aldeanos: vacío ----
        int ox = 9;
        for (int x = 0; x <= 6; x++) {
            for (int z = 0; z <= 6; z++) {
                boolean edge = x == 0 || x == 6 || z == 0 || z == 6;
                if (!edge) continue;
                int zz = z + hz;
                if (x == 3 && z == 0) {
                    ops.add(new Op(ox + x, 1, zz, bd("minecraft:oak_fence_gate[facing=north,open=true]")));
                    continue;
                }
                if (roll(0.08)) continue; // valla rota
                boolean n = z > 0 && (x == 0 || x == 6);
                boolean so = z < 6 && (x == 0 || x == 6);
                boolean e = x < 6 && (z == 0 || z == 6);
                boolean wv = x > 0 && (z == 0 || z == 6);
                ops.add(new Op(ox + x, 1, zz, bd("minecraft:oak_fence[north=" + n + ",south=" + so + ",east=" + e + ",west=" + wv + "]")));
            }
        }
        ops.add(new Op(ox + 1, 1, hz + 1, bd(Material.HAY_BLOCK)));
        ops.add(new Op(ox + 2, 1, hz + 1, bd(Material.HAY_BLOCK)));
        ops.add(new Op(ox + 1, 1, hz + 4, bd("minecraft:white_bed[facing=south,part=foot]")));
        ops.add(new Op(ox + 1, 1, hz + 5, bd("minecraft:white_bed[facing=south,part=head]")));
        ops.add(new Op(ox + 4, 1, hz + 4, bd("minecraft:white_bed[facing=south,part=foot]")));
        ops.add(new Op(ox + 4, 1, hz + 5, bd("minecraft:white_bed[facing=south,part=head]")));
        ops.add(new Op(ox + 5, 1, hz + 1, bd("minecraft:composter[level=3]")));
        ops.add(new Op(ox + 5, 1, hz + 3, bd("minecraft:bell[attachment=floor,facing=north]")));
        ops.add(new Op(ox + 2, 1, 1, bd("minecraft:oak_sign[rotation=8]")));
        // los nombres de los aldeanos, en un cartel dentro del corral
        ops.add(new Op(ox + 3, 1, hz + 5, bd("minecraft:oak_sign[rotation=8]")));

        // ---- huerto: trigo a medio crecer que nadie recogió ----
        for (int x = 9; x <= 12; x++) {
            for (int z = 10; z <= 12; z++) {
                if (x == 10 && z == 11) {
                    ops.add(new Op(x, 0, z, bd(Material.WATER)));
                    continue;
                }
                ops.add(new Op(x, 0, z, bd("minecraft:farmland[moisture=7]")));
                ops.add(new Op(x, 1, z, bd("minecraft:wheat[age=" + ThreadLocalRandom.current().nextInt(2, 8) + "]")));
            }
        }
        return ops;
    }

    /** Un poste de tierra de 1x1 hasta muy arriba. Alguien quiso salir por arriba. */
    List<Op> nerdPole(int height) {
        List<Op> ops = new ArrayList<>();
        for (int y = 1; y <= height; y++) ops.add(new Op(1, y, 1, bd(Material.DIRT)));
        ops.add(new Op(1, height + 1, 1, bd(Material.TORCH)));
        ops.add(new Op(0, 1, 1, bd(Material.CRAFTING_TABLE)));
        ops.add(new Op(2, 1, 1, bd("minecraft:oak_sign[rotation=" + ThreadLocalRandom.current().nextInt(16) + "]")));
        return ops;
    }

    /**
     * La copia: la casa de un jugador (alrededor de su cama), reconstruida lejos, casi igual.
     * Sin cofres ni nada con contenido. Con algún bloque de menos, algún bloque equivocado
     * y las puertas abiertas. Algo intentó recordarla.
     */
    List<Op> echo(Location bed, int radius, int height) {
        List<Op> ops = new ArrayList<>();
        World w = bed.getWorld();
        int bx = bed.getBlockX(), by = bed.getBlockY(), bz = bed.getBlockZ();
        double missing = plugin.getConfig().getDouble("structures.echo-house.missing-chance", 0.07);
        double wrong = plugin.getConfig().getDouble("structures.echo-house.wrong-chance", 0.025);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -1; dy <= height; dy++) {
                    Block src = w.getBlockAt(bx + dx, by + dy, bz + dz);
                    BlockState st = src.getState();
                    BlockData data;
                    if (st instanceof TileState || src.isLiquid() || src.getType() == Material.FIRE
                            || src.getType() == Material.NETHER_PORTAL) {
                        data = bd(Material.AIR);
                    } else {
                        data = src.getBlockData().clone();
                        if (!src.getType().isAir() && dy >= 0 && roll(missing)) data = bd(Material.AIR);
                        else if (src.getType().isOccluding() && roll(wrong)) data = bd(roll(0.5) ? Material.COBBLESTONE : Material.MOSSY_COBBLESTONE);
                        if (data instanceof Openable o && Tag.WOODEN_DOORS.isTagged(src.getType())) o.setOpen(true);
                    }
                    ops.add(new Op(dx + radius, dy + 1, dz + radius, data));
                }
            }
        }
        return ops;
    }

    // ------------------------------------------------------------------
    //  Detalles tras construir
    // ------------------------------------------------------------------

    private void sign(World w, int x, int y, int z, List<String> lines) {
        Block b = w.getBlockAt(x, y, z);
        if (!(b.getState() instanceof Sign sign)) return;
        for (int i = 0; i < 4 && i < lines.size(); i++) {
            sign.getSide(Side.FRONT).line(i, Component.text(lines.get(i).replace("{proo}", plugin.lore().prooName())));
        }
        sign.setWaxed(true);
        sign.update(true, false);
    }

    private List<String> lines(String path, List<String> def) {
        List<String> l = plugin.getConfig().getStringList(path);
        return l.isEmpty() ? def : l;
    }

    // ------------------------------------------------------------------
    //  Encuentros
    // ------------------------------------------------------------------

    public void registerEncounters(EncounterRegistry reg) {
        reg.register(new ProoHouseEncounter());
        reg.register(new NerdPoleEncounter());
        reg.register(new EchoHouseEncounter());
        reg.register(new ArchiveSignEncounter());
        reg.register(new StatueEncounter());
        reg.register(new AbelPathEncounter());
        reg.register(new GalleryEncounter());
        reg.register(new InvestigationEncounter());
        reg.register(new ShelterEncounter());
    }

    /**
     * Lejos de construcciones de jugadores: en los chunks del radio (cargados) no hay mucho
     * tiempo habitado ni bloques con contenido (cofres, barriles, hornos, carteles...) que no
     * sean de LASTSEEN. Los chunks sin cargar no se cargan (se consideran desconocidos).
     */
    boolean farFromBuilds(Location center, double dist, StringBuilder why) {
        World w = center.getWorld();
        long maxInhabited = plugin.getConfig().getLong("structures.max-inhabited-ticks", 36_000L);
        int r = (int) Math.ceil(dist / 16.0);
        int cx = center.getBlockX() >> 4, cz = center.getBlockZ() >> 4;
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                if (!w.isChunkLoaded(x, z)) continue;
                org.bukkit.Chunk c = w.getChunkAt(x, z);
                if (c.getInhabitedTime() > maxInhabited * 2) {
                    if (why != null) why.append("chunk muy habitado cerca (").append(x).append(",").append(z).append(")");
                    return false;
                }
                for (BlockState st : c.getTileEntities()) {
                    if (!(st instanceof org.bukkit.inventory.InventoryHolder || st instanceof Sign)) continue;
                    if (st.getLocation().distanceSquared(center) > dist * dist) continue;
                    if (isInside(st.getLocation(), 1)) continue;
                    if (why != null) why.append("bloques de jugador o aldea cerca (").append(st.getType().name().toLowerCase(Locale.ROOT))
                            .append(" en ").append(LocationUtils.format(st.getLocation())).append(")");
                    return false;
                }
            }
        }
        return true;
    }

    /** Un sitio para un cartel suelto cerca de un punto recordado (terreno natural, nada de bases). */
    Location signSpotNear(Player p, Location anchor, boolean force) {
        World w = anchor.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 50; i++) {
            int x = anchor.getBlockX() + r.nextInt(-8, 9), z = anchor.getBlockZ() + r.nextInt(-8, 9);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            int y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Block top = w.getBlockAt(x, y, z);
            Block above = top.getRelative(0, 1, 0);
            if (!naturalGround(top) || !(above.getType().isAir() || Tag.REPLACEABLE.isTagged(above.getType())) || above.isLiquid()) continue;
            if (hasArtificial(w, x - 3, y - 2, z - 3, x + 3, y + 4, z + 3)) continue;
            if (!BuildGuard.replaceable(above)) continue;
            if (plugin.guard().checkArea(w, x - 1, y, z - 1, x + 1, y + 2, z + 1) != null) continue;
            Location at = new Location(w, x + 0.5, y + 1, z + 0.5);
            if (isInside(at, 4)) continue;
            boolean nearPlayer = false;
            for (Player o : w.getPlayers()) {
                if (o.getLocation().distanceSquared(at) < 20 * 20) nearPlayer = true;
                Location bed = o.getRespawnLocation();
                if (bed != null && bed.getWorld() == w && bed.distanceSquared(at) < 40 * 40) nearPlayer = true;
            }
            if (nearPlayer && !force) continue;
            if (!force && !Sight.hiddenFrom(p, at)) continue;
            return at;
        }
        return null;
    }

    /**
     * ARCHIVO: carteles sueltos que aparecen donde pasó algo (memoria de testigos).
     *  coords    cerca de donde alguien vio al Observador: solo unas coordenadas (las de su casa)
     *  trace     donde THEPROOFERIA visitó a OTRO jugador: "estuvo aquí"
     *  devercly  cerca de algún lugar recordado: Devercly pasó por aquí (o eso dice el cartel)
     * Son físicos (los ve todo el mundo) y quedan en el registro para poder deshacerse.
     */
    private final class ArchiveSignEncounter extends StructureEncounter {
        ArchiveSignEncounter() { super("archive-sign"); }

        @Override public String describe() { return "un cartel donde pasó algo: coordenadas, 'estuvo aquí', Devercly..."; }
        @Override public String group() { return "archive"; }
        @Override protected double defaultWeight() { return 1.0; }
        @Override protected long defaultCooldownSeconds() { return 14400; }
        @Override protected int defaultMinStage() { return 3; }
        @Override public List<String> variants() { return List.of("coords", "trace", "devercly"); }

        @Override
        public boolean available(Player p, PlayerData d) {
            return super.available(p, d) && countKind(key(), p.getWorld()) < maxPerWorld()
                    && !plugin.story().marksNear(null, p.getLocation(), 200).isEmpty();
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            String v = pickVariant(variant, variants(), 2.0, 1.5, 1.0);
            if (v == null) return Result.fail("variante desconocida: " + variant);
            StoryStore st = plugin.story();
            StoryStore.Mark anchor = null;
            List<String> lines;
            String date = new java.text.SimpleDateFormat("dd/MM").format(new java.util.Date(System.currentTimeMillis()
                    - ThreadLocalRandom.current().nextLong(1, 40) * 86_400_000L));
            switch (v) {
                case "coords" -> {
                    anchor = pick(st.marksNear("watcher-sighting", p.getLocation(), 200));
                    Location target = st.prooHouse != null ? st.prooHouse : nearest(p.getLocation(), 5000);
                    if (target == null) return Result.fail("todavía no hay ningún sitio al que apuntar (ni su casa)");
                    lines = List.of("", target.getBlockX() + " " + target.getBlockZ(), "", "");
                }
                case "trace" -> {
                    List<StoryStore.Mark> marks = new ArrayList<>();
                    for (StoryStore.Mark m : st.marksByOthers(p.getUniqueId(), p.getWorld().getName())) {
                        if (m.type.startsWith("proo-") && !m.type.equals("proo-house")) marks.add(m);
                    }
                    if (marks.isEmpty() && force) marks.addAll(st.marksNear(null, p.getLocation(), 300));
                    anchor = pick(marks);
                    if (anchor == null) return Result.fail("THEPROOFERIA no ha visitado a nadie más todavía");
                    lines = List.of(plugin.lore().prooName(), "estuvo aqui", date, "");
                }
                default -> {
                    anchor = pick(st.marksNear(null, p.getLocation(), 250));
                    List<String> l = plugin.getConfig().getStringList(path() + "devercly-lines");
                    String raw = l.isEmpty() ? "Devercly|paso por aqui||" : l.get(ThreadLocalRandom.current().nextInt(l.size()));
                    String[] parts = (raw.replace("{date}", date) + "|||").split("\\|", -1);
                    lines = List.of(parts[0], parts[1], parts[2], parts[3]);
                    st.storyFlags.add("devercly");
                }
            }
            if (anchor == null) anchor = pick(st.marksNear(null, p.getLocation(), 250));
            if (anchor == null || anchor.location() == null) return Result.fail("no hay ningún lugar recordado cerca");
            Location at = signSpotNear(p, anchor.location(), force);
            if (at == null) return Result.fail("no hay terreno libre cerca del lugar recordado");
            Entry e = begin(key(), at.clone().subtract(0.5, 1, 0.5), 1, 2, 1);
            World w = at.getWorld();
            int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
            float yaw = LocationUtils.yawTo(at, p.getLocation());
            int rot = Math.floorMod(Math.round((yaw + 180f) / 22.5f), 16);
            List<Op> ops = List.of(new Op(0, 1, 0, bd("minecraft:oak_sign[rotation=" + rot + "]")));
            final List<String> text = lines;
            build(e, at.clone().subtract(0.5, 1, 0.5), new ArrayList<>(ops), en -> sign(w, x, y, z, text));
            st.remember("archive", at, p);
            return Result.ok(v + " en " + LocationUtils.format(at) + ": " + String.join(" / ", lines));
        }

        private StoryStore.Mark pick(List<StoryStore.Mark> l) {
            return l.isEmpty() ? null : l.get(ThreadLocalRandom.current().nextInt(l.size()));
        }
    }

    private abstract class StructureEncounter extends Encounter {
        StructureEncounter(String key) { super(StructureSystem.this.plugin, key, Category.STRUCTURE); }
        @Override protected long defaultGlobalCooldownSeconds() { return 3600; }
        @Override public boolean available(Player p, PlayerData d) {
            return p.getWorld().getEnvironment() == World.Environment.NORMAL && !LocationUtils.isUnderground(p)
                    && !plugin.sessions().hasNamed("build:");
        }
        protected int maxPerWorld() { return integer("max-per-world", 3); }
        protected int countKind(String kind, World w) {
            int n = 0;
            for (Entry e : entries) if (e.kind.equals(kind) && e.world.equals(w.getName())) n++;
            return n;
        }
    }

    private final class ProoHouseEncounter extends StructureEncounter {
        ProoHouseEncounter() { super("prooferia-house"); }

        @Override public String describe() { return "su casa destruida y su base de aldeanos vacía (una por mundo; con su cofre y sus libros)"; }
        @Override protected double defaultWeight() { return 3.5; }
        @Override protected long defaultCooldownSeconds() { return 86400; }
        @Override protected int defaultMinStage() { return 2; }

        @Override
        public boolean available(Player p, PlayerData d) {
            return super.available(p, d) && plugin.story().prooHouse == null;
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (plugin.story().prooHouse != null && !force) return Result.fail("su casa ya existe en " + LocationUtils.format(plugin.story().prooHouse));
            if (p.getWorld().getEnvironment() != World.Environment.NORMAL) return Result.fail("solo en el mundo normal");
            StringBuilder why = new StringBuilder();
            Placement pl = findPlacement(p, HOUSE_W, HOUSE_D, num("min-distance", 90), num("max-distance", 150), site -> {
                List<Op> l = foundation(site);
                l.addAll(prooHouse());
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            if ("check".equals(variant)) return Result.ok("sitio seguro en " + LocationUtils.format(o) + " (NO construido: solo comprobación)");
            Entry e = begin(key(), pl);
            World w = o.getWorld();
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ(), hz = HZ;
            build(e, o, pl.ops(), en -> {
                sign(w, ox + 5, oy + 1, oz + 1, lines(path() + "sign-lines", List.of("casa de", "{proo}", "no tocar", "")));
                sign(w, ox + 11, oy + 1, oz + 1, lines(path() + "pen-sign-lines", List.of("aldeanos", "(4)", "", "")));
                sign(w, ox + 4, oy + 2, oz + hz + 5, lines(path() + "wall-sign-lines", List.of("no tocar", "mis cosas", "", "volver mañana")));
                sign(w, ox + 4, oy + 2, oz + hz + 1, lines(path() + "food-sign-lines", List.of("", "comida", "", "")));
                sign(w, ox + 12, oy + 1, oz + hz + 5, lines(path() + "villager-sign-lines", List.of("Paco", "Luis", "Manolo", "y el otro")));
                sign(w, ox + 2, oy + 1, oz + hz + 9, lines(path() + "extension-sign-lines", List.of("ampliacion", "(taller)", "no tocar", "")));
                sign(w, ox + 6, oy + 1, oz, lines(path() + "fixed-sign-lines", List.of("TE LO HEMOS", "ARREGLADO", "", "")));
                // la habitación de abajo
                int ry = oy + HIDDEN_Y;
                sign(w, ox + 3, oy + 3, oz + hz - 1, List.of("", "{proo}", "", ""));
                // 1.4.2 — los carteles de «El último registro»
                sign(w, ox + 1, ry + 1, oz + hz + 1, List.of("", "NO CAMBIAR", "", ""));
                sign(w, ox + 2, ry + 1, oz + hz + 1, List.of("", "18:41", "", ""));
                sign(w, ox + 3, ry + 1, oz + hz + 1, List.of("", "AQUÍ ESTABA", "", ""));
                sign(w, ox + 5, ry + 1, oz + hz + 1, List.of("NO ERA", "UN PERRO", "NI UN", "HOMBRE"));
                sign(w, ox + 1, ry + 1, oz + hz + 3, List.of("NO LO DEJÉ", "PORQUE", "QUISIERA", ""));
                // de espaldas, contra la pared: para leerlo hay que agacharse a su lado y asomarse
                sign(w, ox + 5, ry, oz + hz + 3, List.of(plugin.wiki().cast("missing", "Abel").toUpperCase(java.util.Locale.ROOT), "NO SALIÓ", "", ""));
                Block caps = w.getBlockAt(ox + 3, ry, oz + hz + 5);
                if (caps.getState() instanceof Chest cc) {
                    var ci = cc.getBlockInventory();
                    // la misma captura en dos copias distintas del mundo: la figura aparece en ambas
                    ci.addItem(plugin.photos().photo(w, "captura-0811"));
                    ci.addItem(plugin.photos().photo(w, "captura-0811"));
                    ci.addItem(plugin.photos().photo(w, "camara-1911"));
                    ci.addItem(plugin.camera().item());   // 1.4.3: la cámara de aquella tarde
                    en.chests.put(caps.getX() + "," + caps.getY() + "," + caps.getZ(), fingerprint(ci));
                }
                Block barrel = w.getBlockAt(ox + 2, ry, oz + hz + 1);
                if (barrel.getState() instanceof org.bukkit.block.Barrel bb) {
                    var bi = bb.getInventory();
                    for (var book : plugin.lore().hiddenRoomBooks()) bi.addItem(book);
                    bi.addItem(new org.bukkit.inventory.ItemStack(Material.COMPASS));
                    en.chests.put(barrel.getX() + "," + barrel.getY() + "," + barrel.getZ(), fingerprint(bi));
                }
                Block ext = w.getBlockAt(ox + 3, oy + 1, oz + hz + 9);
                if (ext.getState() instanceof Chest xc) {
                    var xi = xc.getBlockInventory();
                    xi.addItem(plugin.lore().book(4));          // el recorte del periódico (inventado)
                    xi.addItem(plugin.lore().chatLog());        // un chat normal de octubre
                    xi.addItem(new org.bukkit.inventory.ItemStack(Material.COBBLESTONE, 32));
                    xi.addItem(new org.bukkit.inventory.ItemStack(Material.OAK_LOG, 12));
                    xi.addItem(new org.bukkit.inventory.ItemStack(Material.GLASS, 4));
                    en.chests.put(ext.getX() + "," + ext.getY() + "," + ext.getZ(), fingerprint(xi));
                }
                Block food = w.getBlockAt(ox + 4, oy + 1, oz + hz + 1);
                if (food.getState() instanceof Chest fc) {
                    var fi = fc.getBlockInventory();
                    fi.addItem(new org.bukkit.inventory.ItemStack(Material.WHEAT, 9));
                    fi.addItem(new org.bukkit.inventory.ItemStack(Material.CARROT, 4));
                    fi.addItem(new org.bukkit.inventory.ItemStack(Material.WHEAT_SEEDS, 12));
                    en.chests.put(food.getX() + "," + food.getY() + "," + food.getZ(), fingerprint(fi));
                }
                Block chestBlock = w.getBlockAt(ox + 5, oy + 1, oz + hz + 5);
                // Primero la historia (el cuaderno de Devercly apunta a esta casa).
                StoryStore s = plugin.story();
                s.prooHouse = new Location(w, ox + 3.5, oy + 1, oz + hz + 3.5);
                s.prooChest = chestBlock.getLocation();
                s.prooPen = new Location(w, ox + 12.5, oy + 1, oz + hz + 3.5);
                s.prooLectern = new Location(w, ox + 3, oy + 1, oz + hz + 3);
                s.hiddenRoom = new Location(w, ox + 3.5, oy + HIDDEN_Y, oz + hz + 3.5);
                s.remember("abel-room", s.hiddenRoom, null);
                s.remember("proo-house", s.prooHouse, null);
                if (chestBlock.getState() instanceof Chest chest) {
                    var inv = chest.getBlockInventory();
                    inv.addItem(plugin.lore().book(0));   // sin título: "Si encuentras esto, no cambies nada."
                    inv.addItem(plugin.lore().book(1));   // "cosas": lo suyo y lo de Abel, separado
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.COBBLESTONE, 23));
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.WHEAT_SEEDS, 7));
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.TORCH, 5));
                    org.bukkit.inventory.ItemStack pick = new org.bukkit.inventory.ItemStack(Material.STONE_PICKAXE);
                    if (pick.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable dm) {
                        dm.setDamage(118);
                        pick.setItemMeta(dm);
                    }
                    inv.addItem(pick);
                    en.chests.put(chestBlock.getX() + "," + chestBlock.getY() + "," + chestBlock.getZ(), fingerprint(inv));
                }
                s.markDirty();
                s.save();
            });
            return Result.ok("casa de " + plugin.lore().prooName() + " en " + LocationUtils.format(o) + " (" + (int) o.distance(p.getLocation()) + " bloques)");
        }
    }


    // ------------------------------------------------------------------
    //  1.4 — Los sitios de la desaparición de Abel
    // ------------------------------------------------------------------

    /** Algo de la historia que necesita la casa de Juan Manuel ya construida. */
    private abstract class AbelSite extends StructureEncounter {
        AbelSite(String key) { super(key); }
        @Override protected long defaultCooldownSeconds() { return 86400; }
        @Override protected long defaultGlobalCooldownSeconds() { return 7200; }
        protected Location house() { return plugin.story().prooHouse; }
        @Override public boolean available(Player p, PlayerData d) {
            Location h = house();
            return super.available(p, d) && h != null && h.getWorld() == p.getWorld() && countKind(key(), p.getWorld()) < 1;
        }
        /** findPlacement alrededor de la casa; en pruebas forzadas, se puede estar cerca. */
        protected Placement nearHouse(Player p, boolean force, int w, int d, double min, double max,
                                      java.util.function.Function<Site, List<Op>> t, StringBuilder why) {
            forcedMinFromPlayers = force ? num("forced-min-distance-from-players", 12) : -1;
            try {
                return findPlacement(p, house(), w, d, min, max, t, why);
            } finally {
                forcedMinFromPlayers = -1;
            }
        }

        protected String needHouse(Player p, boolean force) {
            Location h = house();
            if (h == null) return "antes tiene que existir la casa de " + plugin.lore().prooName() + " (/lastseen test structure prooferia-house)";
            if (h.getWorld() != p.getWorld()) return "la casa está en otro mundo";
            if (!force && countKind(key(), p.getWorld()) >= 1) return "ya existe en este mundo";
            return null;
        }
    }

    /**
     * LA ESTATUA (13/11/2016). Juan Manuel la levantó en una colina cerca de su casa para enseñar lo
     * que había visto: alta y estrecha, de bloques oscuros, las piernas largas, los brazos demasiado
     * bajos, una cabeza pequeña inclinada hacia un lado y la cara vacía. No está terminada, y a su
     * lado hay un cofre con bloques: alguien empezó a desmontarla (diciembre).
     */
    private final class StatueEncounter extends AbelSite {
        StatueEncounter() { super("abel-statue"); }
        @Override public String describe() { return "la estatua inacabada de lo que vio: alta, delgada, con cuernos y cola, en una loma cerca de su casa"; }
        @Override protected double defaultWeight() { return 1.0; }
        @Override protected int defaultMinStage() { return 3; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            String no = needHouse(p, force);
            if (no != null) return Result.fail(no);
            StringBuilder why = new StringBuilder();
            Placement pl = nearHouse(p, force, 5, 7, num("min-distance", 18), num("max-distance", 42), site -> {
                List<Op> l = foundation(site);
                l.addAll(statue());
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            if ("check".equals(variant)) return Result.ok("sitio seguro en " + LocationUtils.format(o) + " (NO construido)");
            Entry e = begin(key(), pl);
            World w = o.getWorld();
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ();
            build(e, o, pl.ops(), en -> {
                Block c = w.getBlockAt(ox, oy + 1, oz + 6);
                if (c.getState() instanceof Chest ch) {
                    ch.getBlockInventory().addItem(new org.bukkit.inventory.ItemStack(Material.BLACKSTONE, 14));
                    ch.getBlockInventory().addItem(new org.bukkit.inventory.ItemStack(Material.BLACK_WOOL, 3));
                    en.chests.put(c.getX() + "," + c.getY() + "," + c.getZ(), fingerprint(ch.getBlockInventory()));
                }
                plugin.story().statue = new Location(w, ox + 2.5, oy + 1, oz + 3.5);
                plugin.story().remember("abel-statue", plugin.story().statue, null);
                plugin.story().markDirty();
            });
            return Result.ok("estatua en " + LocationUtils.format(o) + " (" + (int) o.distance(house()) + " bloques de su casa)");
        }
    }

    /**
     * La estatua (1.4.3, rediseñada): lo que vio, levantado en bloques oscuros en una loma cerca de su
     * casa, sin terminar. Alta y delgada; piernas largas que doblan hacia atrás (como las de un perro de
     * pie), un torso estrecho inclinado hacia delante, brazos que bajan más que la cadera (uno sin
     * acabar), una cabeza pequeña con un hocico apenas marcado, dos cuernos que se curvan hacia atrás y
     * una cola. Sin ojos. Huella 5×7 (x 0..4, z 0..6); mira hacia z=0.
     */
    static List<Op> statue() {
        List<Op> ops = new ArrayList<>();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 7; z++) for (int y = 1; y <= 15; y++) ops.add(new Op(x, y, z, bd(Material.AIR)));
        BlockData dark = bd(Material.BLACKSTONE), wool = bd(Material.BLACK_WOOL), coal = bd(Material.COAL_BLOCK),
                head = bd(Material.BLACK_CONCRETE), horn = bd("minecraft:blackstone_wall[up=true]");
        for (int x : new int[]{1, 3}) {
            ops.add(new Op(x, 1, 4, dark));       // los pies, atrás
            ops.add(new Op(x, 2, 4, dark));
            ops.add(new Op(x, 3, 3, dark));       // la rodilla dobla al revés
            ops.add(new Op(x, 4, 3, dark));
            ops.add(new Op(x, 5, 3, dark));
        }
        for (int x = 1; x <= 3; x++) ops.add(new Op(x, 6, 3, dark));     // cadera
        ops.add(new Op(2, 7, 3, wool));                                    // torso estrecho, echado hacia delante
        ops.add(new Op(2, 8, 3, wool));
        ops.add(new Op(2, 9, 2, wool));
        for (int x = 1; x <= 3; x++) ops.add(new Op(x, 10, 2, dark));    // hombros
        for (int y = 3; y <= 9; y++) ops.add(new Op(0, y, 2, coal));      // un brazo: baja más que la cadera
        ops.add(new Op(0, 2, 1, coal));                                    // la mano, hacia delante
        for (int y = 8; y <= 9; y++) ops.add(new Op(4, y, 2, coal));      // el otro, sin terminar
        ops.add(new Op(2, 11, 2, dark));                                   // cuello, adelantado
        ops.add(new Op(2, 12, 1, head));                                   // cabeza pequeña, sin cara
        ops.add(new Op(2, 12, 0, bd("minecraft:blackstone_slab[type=top]")));   // el hocico, apenas
        ops.add(new Op(1, 13, 1, horn));                                   // los cuernos, hacia atrás
        ops.add(new Op(3, 13, 1, horn));
        ops.add(new Op(1, 14, 2, horn));
        ops.add(new Op(3, 14, 2, horn));
        ops.add(new Op(2, 5, 4, wool));                                    // la cola, hacia abajo
        ops.add(new Op(2, 4, 5, wool));
        ops.add(new Op(2, 3, 6, wool));
        // lo que usó para subir: un pilar de tierra a medio quitar, y lo que le sobró
        ops.add(new Op(4, 1, 5, bd(Material.DIRT)));
        ops.add(new Op(4, 2, 5, bd(Material.DIRT)));
        ops.add(new Op(4, 3, 5, bd(Material.DIRT)));
        ops.add(new Op(0, 1, 6, bd("minecraft:chest[facing=north]")));
        return ops;
    }

    /**
     * LA CASA DE ABEL Y EL CAMINO (1.4.2, «El último registro»). Abel eligió una ladera con vistas;
     * su casa es pequeña: base de piedra, paredes de madera, una terraza estrecha con flores y una
     * ventana hacia el paisaje. Junto a la puerta, la lámpara que le
     * puso Juan Manuel. Dentro: la cama, el atril con PARA CUANDO VUELVAS y un cofre con lo de siempre.
     *
     * <p>El camino va de la puerta de Juan Manuel a la de Abel siguiendo el terreno: tierra, con piedra
     * en los tramos inclinados, una curva (la de "no talar medio árbol") y antorchas a distancias
     * irregulares. Los dos van al registro y se pueden deshacer como cualquier estructura.
     */
    private final class AbelPathEncounter extends AbelSite {
        AbelPathEncounter() { super("abel-path"); }
        @Override public String describe() { return "la casa de Abel al final del camino de tierra (con antorchas) que la une a la de Juan Manuel"; }
        @Override protected double defaultWeight() { return 3.0; }
        @Override protected int defaultMinStage() { return 2; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            String no = needHouse(p, force);
            if (no != null) return Result.fail(no);
            Location h = house();
            World w = h.getWorld();
            StringBuilder why = new StringBuilder();
            Placement pl = nearHouse(p, force, ABEL_W, ABEL_D, num("min-distance", 22), num("max-distance", 44), site -> {
                List<Op> l = foundation(site);
                l.addAll(abelHouse());
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            // las dos puertas: delante de la de Juan Manuel (x+3, z=0 de su casa) y delante de la de Abel
            Location from = h.clone().add(-0.5, -1, -3.5 - HZ - 1);   // prooHouse = (ox+3.5, oy+1, oz+HZ+3.5): delante de su puerta
            Location to = new Location(w, o.getBlockX() + ABEL_DOOR_X, o.getBlockY(), o.getBlockZ() - 1);
            List<int[]> cells = new ArrayList<>();
            List<Op> road = road(w, from, to, pl, cells);
            if ("check".equals(variant)) return Result.ok("casa de Abel en " + LocationUtils.format(o) + " y camino de " + cells.size() + " bloques (NO construido)");
            // 1.4.3: antes, UN bloque dudoso tiraba el camino entero (y la casa salía sin camino).
            // Ahora se quita solo ese trozo, y al construir se salta lo que no se pueda.
            int before = road.size();
            for (java.util.Iterator<Op> it = road.iterator(); it.hasNext(); ) {
                Op op = it.next();
                if (plugin.guard().checkTargets(w, List.of(new int[]{op.dx(), op.dy(), op.dz()})) != null) it.remove();
            }
            if (road.size() < before) plugin.debug("abel-path: " + (before - road.size()) + " trozos del camino descartados (tocados por jugadores)");
            Entry e = begin(key(), pl);
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ();
            build(e, o, pl.ops(), en -> {
                Block lec = w.getBlockAt(ox + 4, oy + 1, oz + 3);
                plugin.archive().placeLectern(lec, "para-cuando-vuelvas");
                Block c = w.getBlockAt(ox + 5, oy + 1, oz + 5);
                if (c.getState() instanceof Chest ch) {
                    var inv = ch.getBlockInventory();
                    inv.addItem(plugin.lore().path());
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.BREAD, 3));
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.WHEAT_SEEDS, 11));
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.OAK_SAPLING, 2));
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.STONE_SHOVEL));
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.TORCH, 6));
                    en.chests.put(c.getX() + "," + c.getY() + "," + c.getZ(), fingerprint(inv));
                }
                sign(w, ox + 3, oy + 3, oz, List.of("", plugin.wiki().cast("missing", "Abel"), "", ""));
                // 1.4.3: lo que "alguien" sigue cuidando (Keeper)
                plugin.keeper().remember("abel-lamp", w.getBlockAt(ox + 4, oy + 1, oz));
                plugin.keeper().remember("abel-door", w.getBlockAt(ox + 3, oy + 1, oz + 1));
                plugin.keeper().remember("poppy", w.getBlockAt(ox + 1, oy + 1, oz));
                plugin.keeper().remember("cornflower", w.getBlockAt(ox + 2, oy + 1, oz));
                plugin.keeper().remember("dandelion", w.getBlockAt(ox + 5, oy + 1, oz));
                plugin.story().pathEnd = new Location(w, ox + ABEL_DOOR_X + 0.5, oy + 1, oz + 3.5);
                plugin.story().remember("abel-path", plugin.story().pathEnd, null);
                plugin.story().storyFlags.add("abel-house");
                plugin.story().markDirty();
                if (!road.isEmpty()) {
                    int x1 = Integer.MAX_VALUE, y1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, y2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
                    for (int[] cc : cells) {
                        x1 = Math.min(x1, cc[0]); y1 = Math.min(y1, cc[1]); z1 = Math.min(z1, cc[2]);
                        x2 = Math.max(x2, cc[0]); y2 = Math.max(y2, cc[1]); z2 = Math.max(z2, cc[2]);
                    }
                    Location origin = new Location(w, 0, 0, 0);
                    Entry r = begin(key(), origin, 1, 1, 1);
                    r.minX = x1; r.minY = y1; r.minZ = z1; r.maxX = x2; r.maxY = y2; r.maxZ = z2;
                    buildTolerant(r, origin, road, done -> {
                        for (Op op : road) {
                            if (op.data().getMaterial() != Material.TORCH) continue;
                            Block tb = w.getBlockAt(op.dx(), op.dy(), op.dz());
                            if (tb.getType() == Material.TORCH) plugin.keeper().remember("torch", tb);
                        }
                    });
                }
            });
            return Result.ok("casa de Abel en " + LocationUtils.format(o) + " (" + (int) o.distance(h) + " bloques de la de "
                    + plugin.lore().prooName() + "), camino de " + road.size() + " bloques"
                    + (road.isEmpty() ? " (NO hay camino posible: ¿agua o construcciones entre las dos puertas?)" : ""));
        }
    }

    /** Huella de la casa de Abel (con la terraza y la ampliación) y dónde está su puerta. */
    static final int ABEL_W = 9, ABEL_D = 8, ABEL_DOOR_X = 3;

    /**
     * La casa de Abel: interior x1..5, z1..6; puerta en (3,1,1) mirando al norte (al camino, z=0);
     * terraza al este (x=7..8). (1.4.3: sin almacén a medias: la casa sin terminar es la de Juan Manuel.)
     */
    static List<Op> abelHouse() {
        List<Op> ops = new ArrayList<>();
        for (int x = 0; x < ABEL_W; x++) for (int z = 0; z < ABEL_D; z++) for (int y = 1; y <= 5; y++) ops.add(new Op(x, y, z, bd(Material.AIR)));
        // la entrada: tierra pisada hasta la puerta, y flores a los lados
        ops.add(new Op(3, 0, 0, bd(Material.DIRT_PATH)));
        ops.add(new Op(1, 1, 0, bd(Material.POPPY)));
        ops.add(new Op(2, 1, 0, bd(Material.CORNFLOWER)));
        ops.add(new Op(5, 1, 0, bd(Material.DANDELION)));
        // la lámpara que puso Juan Manuel (la entrada quedaba demasiado oscura)
        ops.add(new Op(4, 1, 0, bd("minecraft:lantern[hanging=false]")));
        for (int x = 0; x <= 6; x++) {
            for (int z = 1; z <= 7; z++) {
                boolean edge = x == 0 || x == 6 || z == 1 || z == 7;
                boolean corner = (x == 0 || x == 6) && (z == 1 || z == 7);
                ops.add(new Op(x, 0, z, bd(Material.COBBLESTONE)));                       // la base de piedra
                if (edge) {
                    ops.add(new Op(x, 1, z, bd(corner ? Material.OAK_LOG : roll(0.2) ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE)));
                    for (int y = 2; y <= 3; y++) ops.add(new Op(x, y, z, bd(corner ? Material.OAK_LOG : Material.OAK_PLANKS)));
                } else {
                    ops.add(new Op(x, 0, z, bd(Material.SPRUCE_PLANKS)));                 // suelo de madera dentro
                }
                ops.add(new Op(x, 4, z, bd("minecraft:oak_slab[type=bottom]")));           // tejado (este sí, entero)
            }
        }
        // puerta (cerrada) y el cartel con su nombre encima
        ops.add(new Op(3, 1, 1, bd("minecraft:oak_door[facing=north,half=lower,hinge=left,open=false]")));
        ops.add(new Op(3, 2, 1, bd("minecraft:oak_door[facing=north,half=upper,hinge=left,open=false]")));
        ops.add(new Op(3, 3, 0, bd("minecraft:oak_wall_sign[facing=north]")));
        // la ventana hacia el paisaje (oeste) y otra pequeña junto a la cama
        for (int z = 3; z <= 5; z++) ops.add(new Op(0, 2, z, bd("minecraft:glass_pane[north=true,south=true]")));
        ops.add(new Op(6, 2, 4, bd("minecraft:glass_pane[north=true,south=true]")));
        // dentro: la cama contra la pared, el atril (PARA CUANDO VUELVAS), un cofre, una mesa
        ops.add(new Op(1, 1, 5, bd("minecraft:light_blue_bed[facing=south,part=foot]")));
        ops.add(new Op(1, 1, 6, bd("minecraft:light_blue_bed[facing=south,part=head]")));
        ops.add(new Op(4, 1, 3, bd("minecraft:lectern[facing=north,has_book=true]")));
        ops.add(new Op(5, 1, 5, bd("minecraft:chest[facing=west]")));
        ops.add(new Op(5, 1, 6, bd(Material.CRAFTING_TABLE)));
        ops.add(new Op(1, 1, 2, bd(Material.FLOWER_POT)));
        ops.add(new Op(2, 2, 6, bd("minecraft:wall_torch[facing=north]")));
        ops.add(new Op(5, 2, 2, bd("minecraft:wall_torch[facing=south]")));
        // la terraza estrecha (este): tablones, barandilla y flores en macetas
        for (int z = 1; z <= 7; z++) {
            ops.add(new Op(7, 0, z, bd(Material.OAK_PLANKS)));
            ops.add(new Op(8, 0, z, bd(Material.OAK_PLANKS)));
            boolean end = z == 1 || z == 7;
            ops.add(new Op(8, 1, z, bd("minecraft:oak_fence[north=" + (z > 1) + ",south=" + (z < 7) + ",east=false,west=" + end + "]")));
        }
        ops.add(new Op(7, 1, 7, bd("minecraft:oak_fence[north=false,south=false,east=true,west=false]")));
        ops.add(new Op(7, 1, 1, bd("minecraft:oak_fence[north=false,south=false,east=true,west=false]")));
        ops.add(new Op(7, 1, 3, bd(Material.POTTED_POPPY)));
        ops.add(new Op(7, 1, 6, bd(Material.POTTED_CORNFLOWER)));
        ops.add(new Op(7, 1, 5, bd(Material.POTTED_AZURE_BLUET)));
        ops.add(new Op(6, 1, 4, bd(Material.AIR)));                         // sale a la terraza por aquí
        ops.add(new Op(6, 2, 4, bd(Material.AIR)));
        return ops;
    }

    /**
     * El camino entre las dos puertas, pegado al terreno: una curva hacia un lado (la de "no talar
     * medio árbol"), tierra en lo llano y piedra en lo inclinado, antorchas a distancias irregulares.
     * No pisa la casa nueva ni nada que no sea suelo natural (esos tramos se saltan).
     */
    private List<Op> road(World w, Location a, Location b, Placement house, List<int[]> cells) {
        List<Op> ops = new ArrayList<>();
        double dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ(), len = Math.hypot(dx, dz);
        if (len < 4) return ops;
        double nx = -dz / len, nz = dx / len, bend = (ThreadLocalRandom.current().nextBoolean() ? 1 : -1) * Math.min(9, len * 0.22);
        double cx = (a.getX() + b.getX()) / 2 + nx * bend, cz = (a.getZ() + b.getZ()) / 2 + nz * bend;
        java.util.Set<Long> done = new java.util.HashSet<>();
        int prevY = Integer.MIN_VALUE, sinceTorch = 0, nextTorch = 4 + ThreadLocalRandom.current().nextInt(5);
        int steps = (int) (len * 3);
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps, u = 1 - t;
            int x = (int) Math.floor(u * u * a.getX() + 2 * u * t * cx + t * t * b.getX());
            int z = (int) Math.floor(u * u * a.getZ() + 2 * u * t * cz + t * t * b.getZ());
            if (!done.add(((long) x << 32) ^ (z & 0xFFFFFFFFL))) continue;
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            if (x >= house.minX() && x <= house.maxX() && z >= house.minZ() && z <= house.maxZ()) continue;
            int y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Block top = w.getBlockAt(x, y, z);
            if (isInside(top.getLocation(), 0)) continue;           // dentro de una estructura: ya hay suelo
            if (!naturalGround(top)) { prevY = Integer.MIN_VALUE; continue; }
            boolean steep = prevY != Integer.MIN_VALUE && y != prevY;
            ops.add(new Op(x, y, z, bd(steep ? (roll(0.5) ? Material.COBBLESTONE : Material.STONE) : roll(0.12) ? Material.COARSE_DIRT : Material.DIRT_PATH)));
            cells.add(new int[]{x, y, z});
            // 1.4.3: en lo llano, a veces un bloque más de ancho (un camino de jugador, no una línea)
            if (!steep && roll(0.45)) {
                int wx = x + (Math.abs(nx) > Math.abs(nz) ? (nx > 0 ? 1 : -1) : 0), wz = z + (Math.abs(nz) >= Math.abs(nx) ? (nz > 0 ? 1 : -1) : 0);
                if (done.add(((long) wx << 32) ^ (wz & 0xFFFFFFFFL)) && w.getHighestBlockYAt(wx, wz, HeightMap.MOTION_BLOCKING_NO_LEAVES) == y) {
                    Block side = w.getBlockAt(wx, y, wz);
                    if (naturalGround(side) && !isInside(side.getLocation(), 0)
                            && !(wx >= house.minX() && wx <= house.maxX() && wz >= house.minZ() && wz <= house.maxZ())) {
                        ops.add(new Op(wx, y, wz, bd(Material.DIRT_PATH)));
                        cells.add(new int[]{wx, y, wz});
                        Block up = side.getRelative(0, 1, 0);
                        if (!up.getType().isAir() && Tag.REPLACEABLE.isTagged(up.getType())) {
                            ops.add(new Op(wx, y + 1, wz, bd(Material.AIR)));
                            cells.add(new int[]{wx, y + 1, wz});
                        }
                    }
                }
            }
            Block above = top.getRelative(0, 1, 0);
            if (!above.getType().isAir() && Tag.REPLACEABLE.isTagged(above.getType())) {
                ops.add(new Op(x, y + 1, z, bd(Material.AIR)));
                cells.add(new int[]{x, y + 1, z});
            }
            prevY = y;
            if (++sinceTorch >= nextTorch) {           // una antorcha al lado, en el suelo natural
                int sx = x + (int) Math.round(nx * (roll(0.5) ? 1.5 : -1.5)), sz = z + (int) Math.round(nz * 1.5);
                int sy = w.getHighestBlockYAt(sx, sz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                Block st = w.getBlockAt(sx, sy, sz), up = st.getRelative(0, 1, 0);
                if (Math.abs(sy - y) <= 1 && naturalGround(st) && (up.getType().isAir() || Tag.REPLACEABLE.isTagged(up.getType()))
                        && !isInside(st.getLocation(), 0) && done.add(((long) sx << 32) ^ (sz & 0xFFFFFFFFL))) {
                    ops.add(new Op(sx, sy + 1, sz, bd(Material.TORCH)));
                    cells.add(new int[]{sx, sy + 1, sz});
                    sinceTorch = 0;
                    nextTorch = 4 + ThreadLocalRandom.current().nextInt(7);   // a distancias irregulares
                }
            }
        }
        return ops;
    }

    /**
     * LA GALERÍA DE MEMORIA. La mina de agua de Los Llanetes (Valsequillo) hecha de memoria por Juan Manuel:
     * entrada de piedra en una loma, la verja apartada a un lado (estaba abierta), un tramo de
     * escalones y un túnel con el suelo cubierto de agua y piedras. Al fondo, una segunda salida
     * tapada por un muro de piedra. Y detrás de la pared del final, sin entrada: un solo bloque de
     * aire rodeado de piedra, con una placa de presión. Todo el túnel va forrado de piedra (el agua
     * no puede salirse a ninguna cueva) y queda en el registro para poder deshacerse.
     */
    private final class GalleryEncounter extends AbelSite {
        GalleryEncounter() { super("abel-gallery"); }
        @Override public String describe() { return "la mina de Los Llanetes hecha de memoria: el dintel 14-4-1914, escalera, túnel inundado, la otra abertura tapada, la placa"; }
        @Override protected double defaultWeight() { return 0.9; }
        @Override protected int defaultMinStage() { return 4; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            String no = needHouse(p, force);
            if (no != null) return Result.fail(no);
            StringBuilder why = new StringBuilder();
            Placement pl = nearHouse(p, force, 5, 5, num("min-distance", 55), num("max-distance", 120), site -> {
                List<Op> l = foundation(site);
                l.addAll(gallery());
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            if ("check".equals(variant)) return Result.ok("sitio seguro en " + LocationUtils.format(o) + " (NO construido)");
            Entry e = begin(key(), pl);
            World w = o.getWorld();
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ();
            build(e, o, pl.ops(), en -> {
                sign(w, ox + 2, oy + GALLERY_FLOOR + 2, oz + GALLERY_END - 1,
                        lines(path() + "exit-sign-lines", List.of("la otra", "abertura", "estaba aquí", "")));
                sign(w, ox + 2, oy + 4, oz, lines(path() + "lintel-sign-lines", List.of("", "14-4-1914", "", "")));
                sign(w, ox + 4, oy + 1, oz, lines(path() + "entrance-sign-lines", List.of("LOS LLANETES", "de memoria", "", "no es la real")));
                Block gc = w.getBlockAt(ox + 2, oy + GALLERY_FLOOR + 1, oz + GALLERY_END - 1);
                if (gc.getState() instanceof Chest ch) {
                    var gi = ch.getBlockInventory();
                    gi.addItem(plugin.photos().photo(w, "segunda-entrada"));   // "Volvió conmigo."
                    en.chests.put(gc.getX() + "," + gc.getY() + "," + gc.getZ(), fingerprint(gi));
                }
                plugin.story().gallery = new Location(w, ox + 2.5, oy + 1, oz + 0.5);
                plugin.story().galleryChamber = new Location(w, ox + 2.5, oy + GALLERY_FLOOR + 1, oz + GALLERY_END + 2.5);
                plugin.story().remember("abel-gallery", plugin.story().gallery, null);
                plugin.story().markDirty();
            });
            return Result.ok("galería en " + LocationUtils.format(o) + " (" + (int) o.distance(house()) + " bloques de su casa)");
        }
    }

    /** Profundidad del túnel (suelo) y dónde termina (z). */
    static final int GALLERY_FLOOR = -7, GALLERY_END = 24;
    /** 1.5: dónde sube el respiradero (z) y dónde acaba la atarjea antes del estanque (z, hacia el norte). */
    static final int GALLERY_VENT = 15, ATARJEA_END = -6;

    /** Mampostería canaria: piedra del barranco, oscura, con musgo y alguna toba. */
    private static BlockData masonry() {
        double r = ThreadLocalRandom.current().nextDouble();
        return bd(r < 0.32 ? Material.COBBLESTONE : r < 0.5 ? Material.MOSSY_COBBLESTONE : r < 0.66 ? Material.TUFF
                : r < 0.8 ? Material.ANDESITE : r < 0.9 ? Material.POLISHED_BASALT : Material.STONE);
    }

    // ------------------------------------------------------------------
    //  1.5 — La otra abertura (la mazmorra de un solo uso)
    // ------------------------------------------------------------------

    /** Largo del túnel de la otra abertura y profundidad (relativo a la placa). */
    static final int DUNGEON_LEN = 46, DUNGEON_FLOOR = -8, DUNGEON_WATER = -7, DUNGEON_ROOM = 38;

    /**
     * LA OTRA ABERTURA. Debajo de la placa del hueco sellado: un pozo con escalera de mano y, abajo, un
     * túnel de mampostería de 2 de ancho con agua por las rodillas, sin una sola luz. Una marca de Abel en
     * la pared, un cofre medio hundido con su móvil, y al fondo una sala algo más ancha. Origen = la placa.
     */
    static List<Op> dungeon() {
        List<Op> ops = new ArrayList<>();
        Material[] mason = {Material.COBBLESTONE, Material.MOSSY_COBBLESTONE, Material.ANDESITE, Material.TUFF, Material.COBBLESTONE, Material.STONE};
        java.util.Random r = new java.util.Random(1914);
        java.util.function.Supplier<BlockData> wall = () -> mason[r.nextInt(mason.length)].createBlockData();
        int F = DUNGEON_FLOOR, W = DUNGEON_WATER, top = -4;   // aire en W+1..top-1? no: el agua ocupa W; aire W+1..-5; techo -4
        // el pozo: de la placa (y=0) al agua, con la escalera en la pared norte
        for (int y = W; y <= 0; y++) {
            ops.add(new Op(0, y, -1, wall.get()));                                     // la pared de la escalera
            if (y >= top) {                                                            // por encima del túnel: anillo completo
                ops.add(new Op(-1, y, 0, wall.get()));
                ops.add(new Op(1, y, 0, wall.get()));
                ops.add(new Op(0, y, 1, wall.get()));
            }
            String ladder = "minecraft:ladder[facing=south,waterlogged=" + (y == W) + "]";
            ops.add(new Op(0, y, 0, bd(ladder)));
        }
        // el túnel: x = 0..1 (en la sala, -2..3), z = 0..LEN
        for (int z = 0; z <= DUNGEON_LEN; z++) {
            boolean room = z >= DUNGEON_ROOM;
            int x0 = room ? -2 : 0, x1 = room ? 3 : 1, ceil = room ? top + 1 : top;
            for (int x = x0 - 1; x <= x1 + 1; x++) {
                boolean side = x == x0 - 1 || x == x1 + 1;
                for (int y = F; y <= ceil; y++) {
                    if (x == 0 && z == 0 && y > W) continue;                          // el hueco del pozo
                    BlockData b;
                    if (side || y == F || y == ceil) b = (y == F && !side) ? (r.nextInt(4) == 0 ? Material.GRAVEL : Material.COBBLESTONE).createBlockData() : wall.get();
                    else if (y == W) b = Material.WATER.createBlockData();
                    else b = Material.AIR.createBlockData();
                    if (x == 0 && z == 0 && y == W) continue;                          // la escalera (ya puesta)
                    ops.add(new Op(x, y, z, b));
                }
            }
        }
        // los extremos del túnel
        for (int x = -3; x <= 4; x++) for (int y = F; y <= top + 1; y++) {
            ops.add(new Op(x, y, DUNGEON_LEN + 1, wall.get()));
            if (x >= -1 && x <= 2) ops.add(new Op(x, y, -1, wall.get()));
        }
        // el escalón de pared donde el túnel se abre a la sala (si no, el agua de la sala se escapaba)
        for (int x : new int[]{-3, -2, 3, 4}) for (int y = F; y <= top + 1; y++) ops.add(new Op(x, y, DUNGEON_ROOM - 1, wall.get()));
        // la marca de Abel (cartel en la pared oeste, por encima del agua)
        ops.add(new Op(0, W + 1, 9, bd("minecraft:oak_wall_sign[facing=east]")));
        // otra, más adentro
        ops.add(new Op(1, W + 1, 19, bd("minecraft:oak_wall_sign[facing=west]")));
        // su cofre, medio hundido
        ops.add(new Op(1, W, 27, bd("minecraft:chest[facing=west,waterlogged=true]")));
        return ops;
    }

    /**
     * Construye la otra abertura bajo la placa {@code plate}. @return null si empieza, o por qué no.
     * Va al registro como "abel-dungeon": {@link #cleanup(String)} lo deja todo como estaba (la placa incluida).
     */
    public String buildDungeon(Location plate, Consumer<Boolean> done) {
        World w = plate.getWorld();
        if (w == null) return "sin mundo";
        for (Entry en0 : entries) if (en0.kind.equals("abel-dungeon") && en0.world.equals(w.getName())) return "ya está abierta";
        int ox = plate.getBlockX(), oy = plate.getBlockY(), oz = plate.getBlockZ();
        List<Op> ops = dungeon();
        List<int[]> targets = new ArrayList<>();
        int x1 = Integer.MAX_VALUE, y1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, y2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
        for (Op op : ops) {
            int x = ox + op.dx(), y = oy + op.dy(), z = oz + op.dz();
            if (op.dy() == 0 && op.dx() == 0 && op.dz() == 0) continue;               // la placa es nuestra
            targets.add(new int[]{x, y, z});
            x1 = Math.min(x1, x); y1 = Math.min(y1, y); z1 = Math.min(z1, z);
            x2 = Math.max(x2, x); y2 = Math.max(y2, y); z2 = Math.max(z2, z);
        }
        for (int cx = x1 >> 4; cx <= x2 >> 4; cx++) for (int cz = z1 >> 4; cz <= z2 >> 4; cz++) {
            if (!w.isChunkLoaded(cx, cz)) return "parte del túnel está en un chunk sin cargar";
        }
        String bad = plugin.guard().checkTargets(w, targets);
        if (bad != null) return "no es seguro excavar ahí (" + bad + ")";
        Location o = new Location(w, ox, oy, oz);
        Entry e = begin("abel-dungeon", o, 1, 1, 1);
        e.minX = Math.min(x1, ox); e.minY = y1; e.minZ = Math.min(z1, oz);
        e.maxX = Math.max(x2, ox); e.maxY = Math.max(y2, oy); e.maxZ = Math.max(z2, oz);
        build(e, o, ops, en -> {
            String abel = plugin.wiki().cast("missing", "Abel");
            sign(w, ox, oy + DUNGEON_WATER + 1, oz + 9, List.of("", abel.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + ".", "por aquí", ""));
            sign(w, ox + 1, oy + DUNGEON_WATER + 1, oz + 19, List.of("no es", "su voz", "", ""));
            Block c = w.getBlockAt(ox + 1, oy + DUNGEON_WATER, oz + 27);
            if (c.getState() instanceof Chest ch) {
                var inv = ch.getBlockInventory();
                inv.addItem(plugin.lore().doc(19));
                org.bukkit.inventory.ItemStack lamp = new org.bukkit.inventory.ItemStack(Material.LANTERN);
                var m = lamp.getItemMeta();
                m.displayName(net.kyori.adventure.text.Component.text("su linterna").decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                m.lore(List.of(net.kyori.adventure.text.Component.text("apagada.", net.kyori.adventure.text.format.NamedTextColor.GRAY)));
                lamp.setItemMeta(m);
                inv.addItem(lamp);
                en.chests.put(c.getX() + "," + c.getY() + "," + c.getZ(), fingerprint(inv));
            }
            if (done != null) done.accept(true);
        });
        return null;
    }

    /** ¿Está {@code l} dentro de la otra abertura (abierta ahora)? */
    public boolean inDungeon(Location l) { return isInsideKind(l, 0, "abel-dungeon"); }

    /** La galería, con la entrada en la cara norte (z=0) y el túnel hacia +z por x=2. */
    static List<Op> gallery() {
        List<Op> ops = new ArrayList<>();
        BlockData brick = bd(Material.STONE_BRICKS), mossy = bd(Material.MOSSY_STONE_BRICKS);
        // la loma de la entrada (5x4x4 de roca, con algo de tierra encima)
        for (int x = 0; x <= 4; x++) for (int z = 1; z <= 4; z++) for (int y = 1; y <= 4; y++) {
            boolean top = y == 4;
            ops.add(new Op(x, y, z, top ? bd(roll(0.6) ? Material.GRASS_BLOCK : Material.COARSE_DIRT) : bd(roll(0.3) ? Material.ANDESITE : Material.STONE)));
        }
        // 1.5 — la boca, como las de verdad: mampostería de piedra del barranco alrededor de un arco de
        // cantería (medio punto: las dos esquinas de arriba redondeadas con escalones del revés)
        for (int x = 0; x <= 4; x++) for (int y = 1; y <= 4; y++) {
            if (x == 2 && y <= 3) continue;                                           // el hueco
            ops.add(new Op(x, y, 1, masonry()));
        }
        for (int y = 1; y <= 2; y++) {
            ops.add(new Op(1, y, 1, roll(0.4) ? mossy : brick));                      // las jambas
            ops.add(new Op(3, y, 1, roll(0.4) ? mossy : brick));
        }
        ops.add(new Op(1, 3, 1, bd("minecraft:stone_brick_stairs[facing=west,half=top]")));
        ops.add(new Op(3, 3, 1, bd("minecraft:stone_brick_stairs[facing=east,half=top]")));
        ops.add(new Op(2, 4, 1, mossy));                                              // la clave
        ops.add(new Op(2, 4, 0, bd("minecraft:oak_wall_sign[facing=north]")));   // la fecha, sobre el arco
        ops.add(new Op(1, 5, 1, bd(Material.MOSSY_COBBLESTONE_SLAB)));                // el remate, con musgo
        ops.add(new Op(2, 5, 1, bd(Material.COBBLESTONE_SLAB)));
        ops.add(new Op(3, 5, 1, bd(Material.MOSSY_COBBLESTONE_SLAB)));
        // la verja, apartada (estaba abierta)
        ops.add(new Op(0, 1, 0, bd("minecraft:iron_bars[north=false,south=false,east=false,west=false]")));
        ops.add(new Op(0, 2, 0, bd("minecraft:iron_bars[north=false,south=false,east=false,west=false]")));
        // escalones hacia abajo: en z=1+k el suelo está en y=-k (k = 0..6)
        int depth = -GALLERY_FLOOR;     // 7
        for (int k = 0; k <= depth; k++) {
            int z = 1 + k, fy = -k;
            lined(ops, z, fy, k == depth, 3);   // 3 de alto; el último escalón ya tiene agua
        }
        // túnel horizontal inundado
        for (int z = depth + 2; z < GALLERY_END; z++) {
            lined(ops, z, GALLERY_FLOOR, z < GALLERY_END - 1, 2);   // agua continua (antes se cortaba de golpe)
            if (roll(0.15)) ops.add(new Op(2, GALLERY_FLOOR + 2, z, bd(Material.COBWEB)));
        }
        // piedras en el agua
        ops.add(new Op(2, GALLERY_FLOOR + 1, depth + 6, bd(Material.COBBLESTONE)));
        ops.add(new Op(2, GALLERY_FLOOR + 1, depth + 11, bd(Material.MOSSY_COBBLESTONE)));
        // la pared del final y, al lado, la segunda salida tapada (un muro de piedra)
        for (int y = GALLERY_FLOOR; y <= GALLERY_FLOOR + 3; y++) for (int x = 1; x <= 3; x++) ops.add(new Op(x, y, GALLERY_END, bd(Material.STONE)));
        ops.add(new Op(2, GALLERY_FLOOR + 2, GALLERY_END - 1, bd("minecraft:oak_wall_sign[facing=north]")));
        // 1.4.2 — el cofre bajo el cartel (la foto del 20-11) y el cartel de la entrada: "de memoria"
        ops.add(new Op(2, GALLERY_FLOOR + 1, GALLERY_END - 1, bd("minecraft:chest[facing=north]")));
        ops.add(new Op(4, 1, 0, bd("minecraft:oak_sign[rotation=8]")));
        ops.add(new Op(3, GALLERY_FLOOR + 1, GALLERY_END - 1, bd(Material.MOSSY_COBBLESTONE)));
        ops.add(new Op(3, GALLERY_FLOOR + 2, GALLERY_END - 1, bd(Material.MOSSY_COBBLESTONE)));
        // 1.5 — el respiradero: un pozo de ventilación de mampostería que sube del túnel a la loma,
        // tapado con una reja (desde arriba se oye el agua; desde abajo se ve un cuadrado de cielo)
        int vz = GALLERY_VENT;
        for (int y = GALLERY_FLOOR + 3; y <= 1; y++) {
            ops.add(new Op(2, y, vz, bd(y == 1 ? "minecraft:iron_bars[north=true,south=true,east=true,west=true]" : "minecraft:air")));
            ops.add(new Op(1, y, vz, masonry()));
            ops.add(new Op(3, y, vz, masonry()));
            ops.add(new Op(2, y, vz - 1, masonry()));
            ops.add(new Op(2, y, vz + 1, masonry()));
        }
        for (int x = 1; x <= 3; x++) for (int z = vz - 1; z <= vz + 1; z++)          // el brocal, un palmo
            if (x != 2 || z != vz) ops.add(new Op(x, 2, z, bd(roll(0.5) ? Material.MOSSY_COBBLESTONE_WALL : Material.COBBLESTONE_WALL)));
        // 1.5 — la atarjea: el canalillo de piedra por el que salía el agua, de la boca hasta un
        // estanque pequeño. Va por el lado de la verja (x=-1), al ras del suelo o algo levantada.
        for (int z = ATARJEA_END; z <= 1; z++) {
            ops.add(new Op(-1, -1, z, masonry()));                                    // el fondo
            ops.add(new Op(-2, 0, z, masonry()));                                     // los bordes
            if (z <= -1) ops.add(new Op(0, 0, z, masonry()));
            ops.add(new Op(-1, 0, z, bd(Material.WATER)));
        }
        ops.add(new Op(-1, 0, 2, masonry()));                                         // nace en la loma
        ops.add(new Op(0, 0, 0, masonry()));
        ops.add(new Op(0, 0, 1, masonry()));
        // el estanque (3x3, dos de hondo) al final de la atarjea
        int cz0 = ATARJEA_END - 3;
        for (int x = -4; x <= 0; x++) for (int z = cz0 - 1; z <= ATARJEA_END; z++) {
            boolean in = x >= -3 && x <= -1 && z >= cz0 && z <= cz0 + 2;
            ops.add(new Op(x, -2, z, masonry()));
            if (in) {
                ops.add(new Op(x, -1, z, bd(Material.WATER)));
                ops.add(new Op(x, 0, z, bd(Material.WATER)));
                if (roll(0.25)) ops.add(new Op(x, -1, z, bd("minecraft:seagrass")));
            } else if (z < ATARJEA_END || x != -1) {
                ops.add(new Op(x, -1, z, masonry()));
                ops.add(new Op(x, 0, z, masonry()));
                if (z < ATARJEA_END) ops.add(new Op(x, 1, z, bd(roll(0.4) ? Material.MOSSY_COBBLESTONE_WALL : Material.COBBLESTONE_WALL)));
            }
        }
        // la cámara: UN bloque de aire con una placa, rodeado de piedra (sin entrada)
        int cz = GALLERY_END + 2, cy = GALLERY_FLOOR + 1;
        for (int x = 1; x <= 3; x++) for (int y = cy - 1; y <= cy + 1; y++) for (int z = cz - 1; z <= cz + 1; z++)
            ops.add(new Op(x, y, z, bd(Material.STONE)));
        ops.add(new Op(2, cy, cz, bd("minecraft:stone_pressure_plate")));
        return ops;
    }

    /**
     * Una sección del túnel en x=2, z dado, con el suelo en {@code fy}: dos bloques de aire (o agua
     * en el de abajo) y TODO lo de alrededor forrado de piedra, para que el agua no se salga.
     */
    private static void lined(List<Op> ops, int z, int fy, boolean water, int height) {
        for (int x = 1; x <= 3; x++) {
            for (int y = fy; y <= fy + height + 1; y++) {
                boolean inside = x == 2 && y >= fy + 1 && y <= fy + height;
                if (inside) {
                    ops.add(new Op(x, y, z, water && y == fy + 1 ? bd(Material.WATER) : bd(Material.AIR)));
                } else if (!(y > 0)) {   // por encima del suelo no se forra (la entrada)
                    ops.add(new Op(x, y, z, bd(roll(0.25) ? Material.COBBLESTONE : roll(0.2) ? Material.ANDESITE : Material.STONE)));
                }
            }
        }
    }

    // ------------------------------------------------------------------
    //  1.4.2 — La investigación (2026) y los refugios de Devercly (2016)
    // ------------------------------------------------------------------

    /**
     * EL PUESTO (2026). Dani y Ale no quisieron tocar nada de la casa de Juan Manuel: montaron un puesto
     * a unos metros con cuatro postes, techo de lana, una mesa de cartografía, un atril y un cofre, y un
     * cartel: NO ROMPER NADA. Dentro, las copias de lo que encontraron: las normas del spawn, las notas
     * de la recuperación, last_position, un chat normal de octubre y la "segunda copia" de LO QUE RECUERDO.
     */
    private final class InvestigationEncounter extends AbelSite {
        InvestigationEncounter() { super("investigation"); }
        @Override public String describe() { return "el puesto de la recuperación (2026): techo de lana, atril, cofre con copias, NO ROMPER NADA"; }
        @Override protected double defaultWeight() { return 1.0; }
        @Override protected int defaultMinStage() { return 4; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            String no = needHouse(p, force);
            if (no != null) return Result.fail(no);
            StringBuilder why = new StringBuilder();
            Placement pl = nearHouse(p, force, 5, 5, num("min-distance", 10), num("max-distance", 26), site -> {
                List<Op> l = foundation(site);
                l.addAll(post());
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            if ("check".equals(variant)) return Result.ok("sitio seguro en " + LocationUtils.format(o) + " (NO construido)");
            Entry e = begin(key(), pl);
            World w = o.getWorld();
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ();
            build(e, o, pl.ops(), en -> {
                sign(w, ox + 2, oy + 1, oz, lines(path() + "sign-lines", List.of("NO ROMPER", "NADA", "", "— D. y A.")));
                Block lec = w.getBlockAt(ox + 2, oy + 1, oz + 3);
                plugin.archive().placeLectern(lec, "reconstruccion");
                Block c = w.getBlockAt(ox + 3, oy + 1, oz + 3);
                if (c.getState() instanceof Chest ch) {
                    var inv = ch.getBlockInventory();
                    inv.addItem(plugin.lore().rules());          // Documento 01
                    inv.addItem(plugin.lore().lastSeen());       // Documento 09
                    inv.addItem(plugin.lore().emergencyCall());  // Documento 16: las llamadas de esa noche
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.MAP, 2));
                    en.chests.put(c.getX() + "," + c.getY() + "," + c.getZ(), fingerprint(inv));
                }
                plugin.story().storyFlags.add("investigation");
                plugin.story().remember("investigation", new Location(w, ox + 2.5, oy + 1, oz + 2.5), null);
                plugin.story().markDirty();
            });
            return Result.ok("puesto de la recuperación en " + LocationUtils.format(o));
        }
    }

    /** El puesto: 5×5, cuatro postes, techo de lana, cartel delante (z=0). */
    static List<Op> post() {
        List<Op> ops = new ArrayList<>();
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) for (int y = 1; y <= 4; y++) ops.add(new Op(x, y, z, bd(Material.AIR)));
        for (int[] c : new int[][]{{0, 1}, {4, 1}, {0, 4}, {4, 4}}) for (int y = 1; y <= 2; y++) ops.add(new Op(c[0], y, c[1], bd("minecraft:oak_fence")));
        for (int x = 0; x < 5; x++) for (int z = 1; z < 5; z++) ops.add(new Op(x, 3, z, bd(x == 0 || x == 4 || z == 1 || z == 4 ? Material.LIGHT_GRAY_WOOL : Material.WHITE_WOOL)));
        ops.add(new Op(1, 1, 3, bd(Material.CARTOGRAPHY_TABLE)));
        ops.add(new Op(2, 1, 3, bd("minecraft:lectern[facing=north,has_book=true]")));
        ops.add(new Op(3, 1, 3, bd("minecraft:chest[facing=north]")));
        ops.add(new Op(1, 1, 2, bd("minecraft:oak_stairs[facing=south]")));   // un asiento
        ops.add(new Op(3, 2, 3, bd(Material.LANTERN)));
        ops.add(new Op(2, 1, 0, bd("minecraft:oak_sign[rotation=8]")));
        return ops;
    }

    /**
     * UN REFUGIO DE DEVERCLY (2016). Le gustaba encontrar entradas, dejar pequeños refugios y colocar
     * carteles para recordar por dónde había llegado: un agujero en una ladera con una antorcha, una
     * mesa de trabajo, un cofre con pan y su cuaderno, y el cartel con la vuelta. En uno de ellos,
     * el cartel tiene una línea más: "algo alto en el borde". Hasta {@code max-per-world} por mundo.
     */
    private final class ShelterEncounter extends StructureEncounter {
        ShelterEncounter() { super("devercly-shelter"); }
        @Override public String describe() { return "un refugio de Devercly: antorcha, mesa, cofre con su cuaderno y el cartel con la vuelta"; }
        @Override protected double defaultWeight() { return 0.8; }
        @Override protected long defaultCooldownSeconds() { return 43200; }
        @Override protected int defaultMinStage() { return 2; }

        @Override
        public boolean available(Player p, PlayerData d) {
            return super.available(p, d) && countKind(key(), p.getWorld()) < maxPerWorld();
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (p.getWorld().getEnvironment() != World.Environment.NORMAL) return Result.fail("solo en el mundo normal");
            if (!force && countKind(key(), p.getWorld()) >= maxPerWorld()) return Result.fail("ya hay " + maxPerWorld() + " refugios en este mundo");
            StringBuilder why = new StringBuilder();
            Placement pl = findPlacement(p, 4, 4, num("min-distance", 50), num("max-distance", 120), site -> {
                List<Op> l = foundation(site);
                l.addAll(shelter());
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            if ("check".equals(variant)) return Result.ok("sitio seguro en " + LocationUtils.format(o) + " (NO construido)");
            boolean saw = !plugin.story().storyFlags.contains("shelter-saw") && plugin.stages().stageOf(p) >= 3;
            Entry e = begin(key(), pl);
            World w = o.getWorld();
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ();
            build(e, o, pl.ops(), en -> {
                Location back = plugin.story().prooHouse != null && plugin.story().prooHouse.getWorld() == w ? plugin.story().prooHouse : w.getSpawnLocation();
                String dir = direction(new Location(w, ox, oy, oz), back);
                sign(w, ox + 1, oy + 1, oz - 1, saw ? List.of("refugio D.", "vuelta: " + dir, "algo alto", "en el borde")
                        : List.of("refugio D.", "vuelta:", dir, ""));
                Block c = w.getBlockAt(ox + 2, oy + 1, oz + 2);
                if (c.getState() instanceof Chest ch) {
                    var inv = ch.getBlockInventory();
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.BREAD, 4));
                    inv.addItem(new org.bukkit.inventory.ItemStack(Material.TORCH, 8));
                    if (countKind(key(), w) <= 1) inv.addItem(plugin.lore().book(2));   // su cuaderno, en el primero
                    en.chests.put(c.getX() + "," + c.getY() + "," + c.getZ(), fingerprint(inv));
                }
                if (saw) plugin.story().storyFlags.add("shelter-saw");
                plugin.story().remember("devercly-shelter", new Location(w, ox + 1.5, oy + 1, oz + 1.5), null);
                plugin.story().markDirty();
            });
            return Result.ok("refugio de " + plugin.wiki().cast("helper", "Devercly") + " en " + LocationUtils.format(o) + (saw ? " (con la línea de más)" : ""));
        }
    }

    /** "N-E 54": hacia dónde (y a cuántos bloques) queda {@code to} desde {@code from}. Cabe en un cartel. */
    static String direction(Location from, Location to) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        String ns = Math.abs(dz) < 8 ? "" : dz < 0 ? "N" : "S";
        String ew = Math.abs(dx) < 8 ? "" : dx > 0 ? "E" : "O";
        String d = ns.isEmpty() ? ew : ew.isEmpty() ? ns : ns + "-" + ew;
        return (d.isEmpty() ? "aquí" : d) + " " + (int) Math.hypot(dx, dz);
    }

    /** El refugio: 4×4, paredes de tierra y piedra, puerta abierta al norte, techo de tierra. */
    static List<Op> shelter() {
        List<Op> ops = new ArrayList<>();
        for (int x = 0; x < 4; x++) for (int z = 0; z < 4; z++) {
            boolean edge = x == 0 || x == 3 || z == 0 || z == 3;
            for (int y = 1; y <= 2; y++) {
                if (edge && !(x == 1 && z == 0)) ops.add(new Op(x, y, z, bd(roll(0.3) ? Material.COBBLESTONE : Material.DIRT)));
                else ops.add(new Op(x, y, z, bd(Material.AIR)));
            }
            ops.add(new Op(x, 3, z, bd(roll(0.5) ? Material.DIRT : Material.COARSE_DIRT)));
        }
        ops.add(new Op(1, 1, 0, bd(Material.AIR)));   // la entrada
        ops.add(new Op(1, 2, 0, bd(Material.AIR)));
        ops.add(new Op(2, 1, 1, bd(Material.CRAFTING_TABLE)));
        ops.add(new Op(2, 1, 2, bd("minecraft:chest[facing=west]")));
        ops.add(new Op(1, 2, 2, bd("minecraft:wall_torch[facing=north]")));
        ops.add(new Op(1, 1, -1, bd("minecraft:oak_sign[rotation=8]")));
        return ops;
    }

    private final class NerdPoleEncounter extends StructureEncounter {
        NerdPoleEncounter() { super("nerd-pole"); }

        @Override public String describe() { return "un poste de tierra 1x1 hacia el cielo, con un cartel: 'no puedo salir'"; }
        @Override protected double defaultWeight() { return 1.0; }
        @Override protected long defaultCooldownSeconds() { return 43200; }
        @Override protected int defaultMinStage() { return 2; }

        @Override
        public boolean available(Player p, PlayerData d) {
            return super.available(p, d) && countKind(key(), p.getWorld()) < maxPerWorld();
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            StringBuilder why = new StringBuilder();
            int h = LocationUtils.randomBetween(integer("min-height", 22), integer("max-height", 40));
            Placement pl = findPlacement(p, 3, 3, num("min-distance", 70), num("max-distance", 140), site -> {
                List<Op> l = foundation(site);
                l.addAll(nerdPole(h));
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            if ("check".equals(variant)) return Result.ok("sitio seguro en " + LocationUtils.format(o) + " (NO construido: solo comprobación)");
            Entry e = begin(key(), pl);
            World w = o.getWorld();
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ();
            build(e, o, pl.ops(), en -> sign(w, ox + 2, oy + 1, oz + 1,
                    lines(path() + "sign-lines", List.of("", "no puedo", "salir", ""))));
            return Result.ok("poste de " + h + " bloques en " + LocationUtils.format(o));
        }
    }

    private final class EchoHouseEncounter extends StructureEncounter {
        EchoHouseEncounter() { super("echo-house"); }

        @Override public String describe() { return "una copia imperfecta de TU casa (alrededor de tu cama), lejos, vacía"; }
        @Override protected double defaultWeight() { return 1.2; }
        @Override protected long defaultCooldownSeconds() { return 86400; }
        @Override protected int defaultMinStage() { return 3; }
        @Override public boolean intense() { return true; }

        @Override
        public boolean available(Player p, PlayerData d) {
            Location bed = p.getRespawnLocation();
            StoryStore.PlayerRecord r = plugin.story().record(p.getUniqueId());
            long gap = integer("min-days-between", 3) * 86_400_000L;
            return super.available(p, d) && bed != null && bed.getWorld() == p.getWorld()
                    && System.currentTimeMillis() - r.lastEcho > gap && countKind(key(), p.getWorld()) < maxPerWorld();
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            Location bed = p.getRespawnLocation();
            if (bed == null || bed.getWorld() != p.getWorld()) return Result.fail("el jugador no tiene cama en este mundo");
            int r = Math.max(3, Math.min(8, integer("radius", 5)));
            int h = Math.max(3, Math.min(10, integer("height", 6)));
            int size = r * 2 + 1;
            World bw = bed.getWorld();
            for (int cx = bed.getBlockX() - r; cx <= bed.getBlockX() + r; cx += r) {
                for (int cz = bed.getBlockZ() - r; cz <= bed.getBlockZ() + r; cz += r) {
                    if (!bw.isChunkLoaded(cx >> 4, cz >> 4)) return Result.fail("la casa del jugador no está cargada (tiene que estar cerca)");
                }
            }
            StringBuilder why = new StringBuilder();
            Placement pl = findPlacement(p, size, size, num("min-distance", 100), num("max-distance", 150), site -> {
                List<Op> l = foundation(site);
                l.addAll(echo(bed, r, h));
                return l;
            }, why);
            if (pl == null) return Result.fail(why.toString());
            Location o = pl.site().corner();
            if ("check".equals(variant)) return Result.ok("sitio seguro en " + LocationUtils.format(o) + " (NO construido: solo comprobación)");
            Entry e = begin(key(), pl);
            World w = o.getWorld();
            int ox = o.getBlockX(), oy = o.getBlockY(), oz = o.getBlockZ();
            build(e, o, pl.ops(), en -> {
                // Un cartel dentro, donde estaba la cama.
                Block at = w.getBlockAt(ox + r + 1, oy + 1, oz + r);
                if (at.getType().isAir() && at.getRelative(0, -1, 0).getType().isSolid() && !plugin.guard().isTouched(w.getName(), at.getX(), at.getZ())) {
                    String before = at.getBlockData().getAsString();
                    at.setBlockData(bd("minecraft:oak_sign[rotation=" + ThreadLocalRandom.current().nextInt(16) + "]"), false);
                    en.changes.add(new Change(at.getX(), at.getY(), at.getZ(), before, at.getBlockData().getAsString()));
                    sign(w, at.getX(), at.getY(), at.getZ(), lines(path() + "sign-lines", List.of("", "¿era así?", "", "")));
                }
            });
            plugin.story().record(p.getUniqueId()).lastEcho = System.currentTimeMillis();
            return Result.ok("copia de la casa de " + p.getName() + " en " + LocationUtils.format(o));
        }
    }

    /** Tipos de estructura para /lastseen cleanup. */
    public List<String> kinds() {
        Map<String, Boolean> m = new LinkedHashMap<>();
        for (Entry e : entries) m.put(e.kind.toLowerCase(Locale.ROOT), true);
        return new ArrayList<>(m.keySet());
    }
}
