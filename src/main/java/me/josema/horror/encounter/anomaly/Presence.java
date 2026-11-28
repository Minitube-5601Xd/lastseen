package me.josema.horror.encounter.anomaly;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import me.josema.horror.world.FakeBlocks;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Lidded;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * PRESENCIA (1.5): lo que pasa delante de ti sin que haya nada. Menos texto y más cosas que se ven.
 *
 *  poltergeist   una puerta, una trampilla o un cofre se abren solos DELANTE de ti, y se vuelven a cerrar
 *  blackout      un instante de pantalla completamente negra (uno, nunca un parpadeo repetido)
 *  corruption    un trozo del mundo se ve "roto" (textura que falta) unos segundos; solo en tu pantalla
 *  home-visit    al volver a casa, algo ha cambiado: la puerta abierta, pan en el cofre, una antorcha movida
 *
 * Nada de esto rompe ni roba: lo que se abre se cierra, la corrupción es falsa (solo tu cliente) y en
 * casa solo se abre una puerta, se deja pan o se mueve una antorcha suelta.
 */
public final class Presence {

    private Presence() {}

    private static final BlockFace[] AROUND = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    /** Bloques que "abre alguien": puertas y trampillas de madera, puertas de valla, cofres y barriles. */
    static boolean openable(Block b) {
        Material m = b.getType();
        if (Tag.WOODEN_DOORS.isTagged(m) || Tag.WOODEN_TRAPDOORS.isTagged(m) || Tag.FENCE_GATES.isTagged(m)) return true;
        return m == Material.CHEST || m == Material.BARREL || m == Material.TRAPPED_CHEST;
    }

    /** Abre o cierra una puerta entera (las dos mitades) o una trampilla/puerta de valla. */
    static boolean setOpen(Block b, boolean open) {
        if (!(b.getBlockData() instanceof Openable o)) return false;
        if (o.isOpen() == open) return false;
        o.setOpen(open);
        b.setBlockData(o, false);
        if (o instanceof Bisected bi) {
            Block other = b.getRelative(bi.getHalf() == Bisected.Half.BOTTOM ? BlockFace.UP : BlockFace.DOWN);
            if (other.getType() == b.getType() && other.getBlockData() instanceof Openable oo) {
                oo.setOpen(open);
                other.setBlockData(oo, false);
            }
        }
        return true;
    }

    // ------------------------------------------------------------------
    //  Poltergeist
    // ------------------------------------------------------------------

    public static final class Poltergeist extends Encounter {
        public Poltergeist(Main plugin) { super(plugin, "poltergeist", Category.ANOMALY); }

        @Override public String describe() { return "una puerta, trampilla o cofre se abre solo delante de ti (y se vuelve a cerrar)"; }
        @Override protected double defaultWeight() { return 1.0; }
        @Override protected long defaultCooldownSeconds() { return 5400; }
        @Override protected int defaultMinStage() { return 3; }
        @Override public String group() { return "world"; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            Block b = find(p, num("min-distance", 3), num("max-distance", 14));
            if (b == null) return Result.fail("no hay puertas, trampillas ni cofres a la vista");
            World w = b.getWorld();
            Location c = b.getLocation().add(0.5, 0.5, 0.5);
            int back = LocationUtils.randomBetween(integer("min-open-ticks", 50), integer("max-open-ticks", 120));
            Material type = b.getType();
            if (b.getState() instanceof Lidded lid) {
                if (lid.isOpen()) return Result.fail("el cofre ya está abierto");
                lid.open();
                w.playSound(c, type == Material.BARREL ? "minecraft:block.barrel.open" : "minecraft:block.chest.open", SoundCategory.BLOCKS, 0.8f, 0.85f);
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (b.getType() == type && b.getState() instanceof Lidded l2 && l2.isOpen()) {
                        l2.close();
                        w.playSound(c, type == Material.BARREL ? "minecraft:block.barrel.close" : "minecraft:block.chest.close", SoundCategory.BLOCKS, 0.8f, 0.85f);
                    }
                }, back);
                return Result.ok("cofre que se abre solo en " + LocationUtils.format(c));
            }
            boolean wasOpen = b.getBlockData() instanceof Openable o && o.isOpen();
            if (!setOpen(b, !wasOpen)) return Result.fail("no se pudo mover");
            String snd = Tag.FENCE_GATES.isTagged(type) ? "minecraft:block.fence_gate." : Tag.WOODEN_TRAPDOORS.isTagged(type) ? "minecraft:block.wooden_trapdoor." : "minecraft:block.wooden_door.";
            w.playSound(c, snd + (wasOpen ? "close" : "open"), SoundCategory.BLOCKS, 0.9f, 0.8f);
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (b.getType() != type) return;
                // si alguien está justo en la puerta, se queda como está (nunca encierra a nadie)
                for (Player o : w.getPlayers()) if (o.getLocation().getBlock().equals(b) || o.getLocation().getBlock().equals(b.getRelative(BlockFace.UP))) return;
                if (setOpen(b, wasOpen)) w.playSound(c, snd + (wasOpen ? "open" : "close"), SoundCategory.BLOCKS, 0.9f, 0.8f);
            }, back);
            return Result.ok((wasOpen ? "se cierra" : "se abre") + " sola: " + type.name().toLowerCase() + " en " + LocationUtils.format(c));
        }

        private Block find(Player p, double min, double max) {
            List<Block> found = new ArrayList<>();
            Location eye = p.getEyeLocation();
            int r = (int) Math.ceil(max);
            for (int x = -r; x <= r; x++) for (int y = -4; y <= 4; y++) for (int z = -r; z <= r; z++) {
                Block b = eye.getBlock().getRelative(x, y, z);
                if (!openable(b)) continue;
                if (b.getBlockData() instanceof Bisected bi && bi.getHalf() == Bisected.Half.TOP && Tag.WOODEN_DOORS.isTagged(b.getType())) continue;
                Location c = b.getLocation().add(0.5, 0.5, 0.5);
                double dist = c.distance(eye);
                if (dist < min || dist > max) continue;
                if (Sight.viewDot(p, c) < 0.8) continue;                      // delante, donde estás mirando
                if (!Sight.clearLine(p, c) && !Sight.clearLine(p, c.clone().add(0, 0.45, 0))) continue;
                found.add(b);
            }
            return found.isEmpty() ? null : found.get(ThreadLocalRandom.current().nextInt(found.size()));
        }
    }

    // ------------------------------------------------------------------
    //  El apagón
    // ------------------------------------------------------------------

    public static final class Blackout extends Encounter {
        public Blackout(Main plugin) { super(plugin, "blackout", Category.ANOMALY); }

        @Override public String describe() { return "un instante de pantalla negra (uno solo, nunca parpadeo); con pack, negro total; sin pack, ceguera"; }
        @Override protected double defaultWeight() { return 0.6; }
        @Override protected long defaultCooldownSeconds() { return 5400; }
        @Override protected int defaultMinStage() { return 4; }
        @Override public String group() { return "world"; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            int ticks = LocationUtils.randomBetween(integer("min-ticks", 8), integer("max-ticks", 16));
            plugin.pack().blackout(p, ticks);
            // al volver la luz, a veces, algo ha dado un paso detrás de ti
            if (chance() < num("step-after-chance", 0.35)) {
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (!p.isOnline()) return;
                    Location behind = LocationUtils.behind(p, 3.5);
                    plugin.pack().sound(p, behind, "lastseen:tibicena.step", "minecraft:block.deepslate.step", SoundCategory.HOSTILE, 0.9, 0.6f);
                }, ticks + 6L);
            }
            return Result.ok("apagón de " + ticks + " ticks" + (plugin.pack().has(p) ? " (pack)" : " (sin pack: ceguera)"));
        }
    }

    // ------------------------------------------------------------------
    //  Corrupción (solo en el cliente)
    // ------------------------------------------------------------------

    public static final class Corruption extends Encounter {
        public Corruption(Main plugin) { super(plugin, "corruption", Category.ANOMALY); }

        @Override public String describe() { return "un trozo del mundo delante de ti se ve roto (textura que falta) unos segundos; solo en tu pantalla"; }
        @Override protected double defaultWeight() { return 0.8; }
        @Override protected long defaultCooldownSeconds() { return 4800; }
        @Override protected int defaultMinStage() { return 4; }
        @Override public String group() { return "world"; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            Block hit = null;
            for (int i = 0; i < 12 && hit == null; i++) {
                Location eye = p.getEyeLocation();
                org.bukkit.util.Vector dir = eye.getDirection().rotateAroundY(Math.toRadians(r.nextDouble(-25, 25)));
                dir.setY(dir.getY() + r.nextDouble(-0.15, 0.1));
                var res = p.getWorld().rayTraceBlocks(eye, dir.normalize(), num("max-distance", 18),
                        org.bukkit.FluidCollisionMode.NEVER, true);
                if (res == null || res.getHitBlock() == null) continue;
                double dist = res.getHitBlock().getLocation().add(0.5, 0.5, 0.5).distance(eye);
                if (dist >= num("min-distance", 5)) hit = res.getHitBlock();
            }
            if (hit == null) return Result.fail("no hay nada sólido delante a la distancia justa");
            int ticks = LocationUtils.randomBetween(integer("min-ticks", 40), integer("max-ticks", 110));
            FakeBlocks fb = new FakeBlocks("corruption", p, ticks, 2.5);
            BlockData black = Material.BLACK_CONCRETE.createBlockData(), pink = Material.MAGENTA_CONCRETE.createBlockData();
            int rad = integer("radius", 2), n = 0;
            for (int x = -rad; x <= rad; x++) for (int y = -rad; y <= rad; y++) for (int z = -rad; z <= rad; z++) {
                if (x * x + y * y + z * z > rad * rad + 1 || r.nextDouble() < 0.2) continue;
                Block b = hit.getRelative(x, y, z);
                if (!b.getType().isOccluding() || !exposed(b)) continue;
                fb.put(b.getLocation(), ((b.getX() + b.getY() + b.getZ()) & 1) == 0 ? black : pink);
                n++;
            }
            if (fb.isEmpty()) return Result.fail("no hay superficie que romper");
            plugin.sessions().add(fb.apply());
            plugin.pack().sound(p, hit.getLocation().add(0.5, 0.5, 0.5), "lastseen:fx.corruption", "minecraft:block.sculk_sensor.clicking",
                    SoundCategory.AMBIENT, 1.0, 0.5f);
            return Result.ok("corrupción de " + n + " bloques en " + LocationUtils.format(hit.getLocation()) + " (" + ticks / 20 + " s)");
        }

        private static boolean exposed(Block b) {
            for (BlockFace f : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                if (!b.getRelative(f).getType().isOccluding()) return true;
            }
            return false;
        }
    }

    // ------------------------------------------------------------------
    //  Visitas a casa
    // ------------------------------------------------------------------

    /**
     * Al volver a casa después de un rato fuera, algo ha cambiado. No pasa nada más.
     * Lo lanza {@link HomeWatch} cuando te acercas a tu cama (lo cambiado está fuera de tu vista).
     */
    public static final class HomeVisit extends Encounter {
        public HomeVisit(Main plugin) { super(plugin, "home-visit", Category.ANOMALY); }

        @Override public String describe() { return "al volver a casa: la puerta abierta, pan en un cofre (de Abel) o una antorcha movida"; }
        @Override protected double defaultWeight() { return 0.0; }   // no sale por azar: la lanza HomeWatch
        @Override protected long defaultCooldownSeconds() { return 10800; }
        @Override protected int defaultMinStage() { return 2; }
        @Override public String group() { return "world"; }
        @Override public java.util.List<String> variants() { return List.of("door", "bread", "torch"); }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            Location bed = p.getRespawnLocation();
            if (bed == null || bed.getWorld() != p.getWorld()) return Result.fail("el jugador no tiene cama en este mundo");
            List<String> order = new ArrayList<>(List.of("door", "bread", "torch"));
            java.util.Collections.shuffle(order);
            if (variant != null && order.remove(variant)) order.add(0, variant);
            for (String v : order) {
                String r = switch (v) {
                    case "door" -> door(p, bed, force);
                    case "bread" -> bread(p, bed, force);
                    default -> torch(p, bed, force);
                };
                if (r != null) {
                    plugin.story().remember("home-visit", bed, null);
                    return Result.ok(r);
                }
            }
            return Result.fail("no hay puerta cerrada, cofre con hueco ni antorcha suelta cerca de su cama (o se ven)");
        }

        private List<Block> near(Location bed, int r, java.util.function.Predicate<Block> ok) {
            List<Block> out = new ArrayList<>();
            Block c = bed.getBlock();
            for (int x = -r; x <= r; x++) for (int y = -3; y <= 3; y++) for (int z = -r; z <= r; z++) {
                Block b = c.getRelative(x, y, z);
                if (ok.test(b)) out.add(b);
            }
            java.util.Collections.shuffle(out);
            return out;
        }

        private boolean unseen(Player p, Block b, boolean force) {
            return force || !Sight.clearLine(p, b.getLocation().add(0.5, 0.5, 0.5)) || Sight.viewDot(p, b.getLocation().add(0.5, 0.5, 0.5)) < 0.2;
        }

        private String door(Player p, Location bed, boolean force) {
            for (Block b : near(bed, integer("radius", 10), x -> Tag.WOODEN_DOORS.isTagged(x.getType())
                    && x.getBlockData() instanceof Bisected bi && bi.getHalf() == Bisected.Half.BOTTOM
                    && x.getBlockData() instanceof Openable o && !o.isOpen())) {
                if (!unseen(p, b, force)) continue;
                if (setOpen(b, true)) return "puerta de su casa abierta en " + LocationUtils.format(b.getLocation());
            }
            return null;
        }

        private String bread(Player p, Location bed, boolean force) {
            for (Block b : near(bed, integer("radius", 10), x -> x.getType() == Material.CHEST || x.getType() == Material.BARREL)) {
                if (!(b.getState() instanceof Container c) || c.getInventory().firstEmpty() < 0) continue;
                ItemStack pan = new ItemStack(Material.BREAD);
                ItemMeta m = pan.getItemMeta();
                m.displayName(Component.text("pan", NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
                m.lore(List.of(Component.text("el que me dejó.", NamedTextColor.GRAY)));
                pan.setItemMeta(m);
                c.getInventory().addItem(pan);
                return "pan en su cofre en " + LocationUtils.format(b.getLocation());
            }
            return null;
        }

        private String torch(Player p, Location bed, boolean force) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (Block b : near(bed, integer("radius", 10), x -> x.getType() == Material.TORCH)) {
                if (!unseen(p, b, force)) continue;
                for (int i = 0; i < 20; i++) {
                    Block to = b.getRelative(r.nextInt(-3, 4), r.nextInt(-1, 2), r.nextInt(-3, 4));
                    if (to.equals(b) || !to.getType().isAir() || !to.getRelative(BlockFace.DOWN).getType().isSolid()) continue;
                    if (!unseen(p, to, force)) continue;
                    b.setType(Material.AIR, false);
                    to.setType(Material.TORCH, false);
                    return "antorcha movida de " + LocationUtils.format(b.getLocation()) + " a " + LocationUtils.format(to.getLocation());
                }
            }
            return null;
        }
    }

    /** Vigila cuándo vuelves a casa (cada 5 s): si has estado fuera un rato, a veces, HomeVisit. */
    public static final class HomeWatch {
        private final Main plugin;
        private final Map<UUID, Long> awaySince = new HashMap<>();
        private BukkitTask task;

        public HomeWatch(Main plugin) { this.plugin = plugin; }

        public void start() {
            task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 200L, 100L);
        }

        private void tick() {
            Encounter e = plugin.encounters().get("home-visit");
            if (e == null || !e.enabled()) return;
            long now = System.currentTimeMillis();
            double minAway = plugin.getConfig().getDouble("anomalies.home-visit.min-away-minutes", 10);
            double chance = plugin.getConfig().getDouble("anomalies.home-visit.chance", 0.35);
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                Location bed = p.getRespawnLocation();
                if (bed == null || bed.getWorld() != p.getWorld() || !plugin.events().activeIn(p.getWorld())) continue;
                double d = bed.distance(p.getLocation());
                if (d > 64) {
                    awaySince.putIfAbsent(p.getUniqueId(), now);
                    continue;
                }
                if (d > 30) continue;
                Long since = awaySince.remove(p.getUniqueId());
                if (since == null || now - since < minAway * 60_000L) continue;
                if (ThreadLocalRandom.current().nextDouble() >= chance * plugin.events().rareScale()) continue;
                PlayerData data = plugin.dataOf(p);
                if (plugin.stages().stageOf(p) < e.minStage() || data.cooldowns.getOrDefault("home-visit", 0L) > now) continue;
                Result r = plugin.encounters().trigger(e, p, data, false, null);
                plugin.debug("home-visit " + p.getName() + ": " + r.message());
            }
        }
    }
}
