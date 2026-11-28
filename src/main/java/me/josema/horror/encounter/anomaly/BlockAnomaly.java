package me.josema.horror.encounter.anomaly;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import me.josema.horror.world.FakeBlocks;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Bloques que cambian SOLO en el cliente del jugador, fuera de su vista.
 *
 * ARREGLO del error "No se pudo ejecutar block anomaly":
 * la versión anterior solo aceptaba (a) antorchas, (b) puertas o (c) un bloque de AIRE con
 * suelo sólido, opaco y SIN gravedad debajo y aire encima, y lo buscaba con 30 muestras
 * al azar en ±2 de altura. En terreno normal casi nunca encaja: la hierba alta, las flores,
 * los helechos o la nieve fina ocupan el hueco (no son aire), la arena/grava se descartaba
 * por gravedad, en laderas el suelo no está a la altura de los pies y 4 de cada 5 muestras
 * caían bajo tierra o en el aire. Resultado: 30 fallos seguidos -> false -> el mensaje.
 * Además las puertas se cambiaban solo a medias (una mitad abierta y otra cerrada).
 *
 * Ahora: se escanea el entorno una vez (barato, solo cuando ocurre), se detecta la superficie
 * de verdad (contando plantas y nieve como hueco), hay varios tipos de anomalía con
 * alternativas si una no encaja, las puertas cambian entera y el fallo explica el motivo.
 */
public final class BlockAnomaly extends Encounter {

    private static final List<String> KINDS = List.of("torch", "door", "phantom", "wrong", "hollow");

    private record Candidates(List<Block> torches, List<Block> doors, List<Block> surface, List<Block> trunks) {}

    public BlockAnomaly(Main plugin) {
        super(plugin, "block-anomaly", Category.ANOMALY);
    }

    @Override public String describe() { return "bloques que cambian solo para ti (antorchas, puertas, árboles...)"; }
    @Override protected double defaultWeight() { return 1.5; }
    @Override protected long defaultCooldownSeconds() { return 1800; }
    @Override public boolean intense() { return true; }
    @Override public List<String> variants() { return KINDS; }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        String chosen = pickVariant(variant, KINDS, 2.0, 2.0, 1.5, 1.0, 1.0);
        if (chosen == null) return Result.fail("variante desconocida: " + variant + " (usa " + String.join("|", KINDS) + ")");

        int radius = Math.max(4, integer("radius", 10));
        Candidates c = scan(p, radius);

        // Orden de intento: la elegida primero; si no se pidió una concreta, las demás como alternativa.
        List<String> order = new ArrayList<>();
        order.add(chosen);
        if (variant == null) {
            List<String> rest = new ArrayList<>(KINDS);
            rest.remove(chosen);
            Collections.shuffle(rest);
            order.addAll(rest);
        }

        StringJoiner why = new StringJoiner("; ");
        for (String kind : order) {
            Result r = tryKind(kind, p, c, force);
            if (r.ok()) return r;
            why.add(kind + ": " + r.message());
        }
        return Result.fail("ningún bloque adecuado en " + radius + " bloques (" + why + ")");
    }

    private Result tryKind(String kind, Player p, Candidates c, boolean force) {
        return switch (kind) {
            case "torch" -> torch(p, c, force);
            case "door" -> door(p, c, force, integer("door.min-duration-ticks", 120), integer("door.max-duration-ticks", 400));
            case "phantom" -> phantom(p, c, force);
            case "wrong" -> wrong(p, c, force);
            case "hollow" -> hollow(p, c, force);
            default -> Result.fail("desconocida");
        };
    }

    // ------------------------------------------------------------------
    //  Escaneo
    // ------------------------------------------------------------------

    private Candidates scan(Player p, int r) {
        World w = p.getWorld();
        Location base = p.getLocation();
        int bx = base.getBlockX(), by = base.getBlockY(), bz = base.getBlockZ();
        List<Block> torches = new ArrayList<>(), doors = new ArrayList<>(), surface = new ArrayList<>(), trunks = new ArrayList<>();
        int minY = Math.max(w.getMinHeight() + 1, by - 5);
        int maxY = Math.min(w.getMaxHeight() - 2, by + 6);
        for (int x = bx - r; x <= bx + r; x++) {
            for (int z = bz - r; z <= bz + r; z++) {
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = minY; y <= maxY; y++) {
                    Block b = w.getBlockAt(x, y, z);
                    Material m = b.getType();
                    if (isTorch(m)) {
                        torches.add(b);
                    } else if (Tag.WOODEN_DOORS.isTagged(m)) {
                        if (b.getBlockData() instanceof Bisected bi && bi.getHalf() == Bisected.Half.BOTTOM) doors.add(b);
                    } else if (Tag.WOODEN_TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m)) {
                        doors.add(b);
                    } else if (Tag.LOGS.isTagged(m)) {
                        if (Tag.LOGS.isTagged(b.getRelative(BlockFace.DOWN).getType())
                                && Tag.LOGS.isTagged(b.getRelative(BlockFace.UP).getType())) trunks.add(b);
                    } else if (isSurfaceGap(b)) {
                        surface.add(b);
                    }
                }
            }
        }
        return new Candidates(torches, doors, surface, trunks);
    }

    private static boolean isTorch(Material m) {
        return m == Material.TORCH || m == Material.WALL_TORCH || m == Material.SOUL_TORCH
                || m == Material.SOUL_WALL_TORCH || m == Material.LANTERN || m == Material.SOUL_LANTERN;
    }

    /** Hueco sobre el suelo: aire, hierba, flores o nieve fina, con suelo firme debajo y espacio encima. */
    private static boolean isSurfaceGap(Block b) {
        Material m = b.getType();
        boolean gap = m.isAir() || (!b.isLiquid()
                && (Tag.REPLACEABLE.isTagged(m) || Tag.SMALL_FLOWERS.isTagged(m)));
        if (!gap) return false;
        Block below = b.getRelative(BlockFace.DOWN);
        Material bm = below.getType();
        if (!bm.isSolid() || !bm.isOccluding()) return false;
        Block above = b.getRelative(BlockFace.UP);
        return above.isPassable() && !above.isLiquid();
    }

    /** Fuera de la vista ahora mismo y no pegado al jugador. */
    private static boolean offscreen(Player p, Block b, boolean force) {
        Location c = b.getLocation().add(0.5, 0.5, 0.5);
        if (c.distanceSquared(p.getEyeLocation()) < 9) return false;
        if (force) return Sight.viewDot(p, c) < 0.5; // en pruebas basta con que no esté en el centro
        return Sight.viewDot(p, c) < 0.3 || !Sight.clearLine(p, c);
    }

    private static Block anyOffscreen(Player p, List<Block> list, boolean force) {
        List<Block> copy = new ArrayList<>(list);
        Collections.shuffle(copy);
        for (Block b : copy) if (offscreen(p, b, force)) return b;
        return null;
    }

    private int duration(String kind, int min, int max) {
        return LocationUtils.randomBetween(integer(kind + ".min-duration-ticks", min), integer(kind + ".max-duration-ticks", max));
    }

    private Result run(Player p, FakeBlocks fb, String what) {
        plugin.sessions().add(fb.apply());
        return Result.ok(what);
    }

    // ------------------------------------------------------------------
    //  Tipos
    // ------------------------------------------------------------------

    /** Una luz cercana "se apaga". */
    private Result torch(Player p, Candidates c, boolean force) {
        if (c.torches().isEmpty()) return Result.fail("no hay antorchas cerca");
        Block b = anyOffscreen(p, c.torches(), force);
        if (b == null) return Result.fail("todas las antorchas están a la vista");
        int t = duration("torch", 100, 400);
        FakeBlocks fb = new FakeBlocks("block:torch", p, t, 2.0).put(b.getLocation(), Material.AIR.createBlockData());
        return run(p, fb, "antorcha apagada en " + LocationUtils.format(b.getLocation()) + " (" + t + " ticks)");
    }

    /** Una puerta cercana aparece abierta (o cerrada). Entera, con sus dos mitades. */
    private Result door(Player p, Candidates c, boolean force, int min, int max) {
        if (c.doors().isEmpty()) return Result.fail("no hay puertas, trampillas ni portillos cerca");
        Block b = anyOffscreen(p, c.doors(), force);
        if (b == null) return Result.fail("todas las puertas están a la vista");
        int t = LocationUtils.randomBetween(min, max);
        FakeBlocks fb = new FakeBlocks("block:door", p, t, 1.6);
        if (!toggle(fb, b)) return Result.fail("la puerta no se puede abrir");
        Block upper = b.getRelative(BlockFace.UP);
        if (Tag.WOODEN_DOORS.isTagged(b.getType()) && Tag.WOODEN_DOORS.isTagged(upper.getType())) toggle(fb, upper);
        return run(p, fb, "puerta cambiada en " + LocationUtils.format(b.getLocation()) + " (" + t + " ticks)");
    }

    private static boolean toggle(FakeBlocks fb, Block b) {
        BlockData data = b.getBlockData().clone();
        if (!(data instanceof Openable o)) return false;
        o.setOpen(!o.isOpen());
        fb.put(b.getLocation(), data);
        return true;
    }

    /** Un bloque que "no estaba": un adoquín solitario, un tablón, una mesa de trabajo... */
    private Result phantom(Player p, Candidates c, boolean force) {
        if (c.surface().isEmpty()) return Result.fail("no hay suelo libre cerca");
        Block b = anyOffscreen(p, c.surface(), force);
        if (b == null) return Result.fail("todo el suelo cercano está a la vista");
        Material m = randomMaterial("phantom.materials",
                List.of("COBBLESTONE", "COBBLESTONE", "MOSSY_COBBLESTONE", "OAK_PLANKS", "DIRT", "CRAFTING_TABLE"));
        int t = duration("phantom", 200, 600);
        FakeBlocks fb = new FakeBlocks("block:phantom", p, t, 2.5).put(b.getLocation(), m.createBlockData());
        return run(p, fb, m.name().toLowerCase(Locale.ROOT) + " fantasma en " + LocationUtils.format(b.getLocation()));
    }

    /** Un bloque del suelo que es "de otro material". */
    private Result wrong(Player p, Candidates c, boolean force) {
        if (c.surface().isEmpty()) return Result.fail("no hay suelo libre cerca");
        Block gap = anyOffscreen(p, c.surface(), force);
        if (gap == null) return Result.fail("todo el suelo cercano está a la vista");
        Block ground = gap.getRelative(BlockFace.DOWN);
        Material m = randomMaterial("wrong.materials",
                List.of("COBBLESTONE", "GRAVEL", "COARSE_DIRT", "OAK_PLANKS", "MOSSY_COBBLESTONE"));
        if (m == ground.getType()) m = Material.COBBLESTONE;
        int t = duration("wrong", 400, 1200);
        FakeBlocks fb = new FakeBlocks("block:wrong", p, t, 2.0).put(ground.getLocation(), m.createBlockData());
        // Si había hierba encima, se quita también (si no, flotaría rara sobre el adoquín).
        if (!gap.getType().isAir()) fb.put(gap.getLocation(), Material.AIR.createBlockData());
        return run(p, fb, "suelo cambiado a " + m.name().toLowerCase(Locale.ROOT) + " en " + LocationUtils.format(ground.getLocation()));
    }

    /** A un árbol le falta un trozo de tronco. */
    private Result hollow(Player p, Candidates c, boolean force) {
        if (c.trunks().isEmpty()) return Result.fail("no hay troncos de árbol cerca");
        Block b = anyOffscreen(p, c.trunks(), force);
        if (b == null) return Result.fail("todos los troncos están a la vista");
        int t = duration("hollow", 600, 1800);
        FakeBlocks fb = new FakeBlocks("block:hollow", p, t, 2.0).put(b.getLocation(), Material.AIR.createBlockData());
        Block up = b.getRelative(BlockFace.UP);
        if (ThreadLocalRandom.current().nextBoolean() && Tag.LOGS.isTagged(up.getType())
                && Tag.LOGS.isTagged(up.getRelative(BlockFace.UP).getType())) {
            fb.put(up.getLocation(), Material.AIR.createBlockData());
        }
        return run(p, fb, "tronco hueco en " + LocationUtils.format(b.getLocation()) + " (" + fb.size() + " bloques)");
    }

    private Material randomMaterial(String key, List<String> def) {
        List<String> l = list(key);
        if (l.isEmpty()) l = def;
        for (int i = 0; i < 6; i++) {
            Material m = Material.matchMaterial(l.get(ThreadLocalRandom.current().nextInt(l.size())));
            if (m != null && m.isBlock()) return m;
        }
        return Material.COBBLESTONE;
    }

    /** Usado al despertar: "alguien ha abierto la puerta mientras dormías". */
    public Result doorAfterSleep(Player p, int seconds) {
        Candidates c = scan(p, 8);
        return door(p, c, true, seconds * 20, seconds * 20);
    }
}
