package me.josema.horror.world;

import me.josema.horror.Main;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Powerable;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * EL QUE MANTIENE (1.4.3). Nadie lo ve, pero el mundo se comporta como si alguien siguiera cuidándolo.
 *
 * <ul>
 *   <li><b>El camino se arregla solo.</b> Si rompes una antorcha del camino, a la mañana siguiente está
 *       otra vez. Las flores de la entrada de Abel, igual. (Solo si el hueco sigue vacío: nunca pisa nada
 *       que haya puesto un jugador.)</li>
 *   <li><b>La casa de Abel cambia con las etapas.</b> La lámpara de Juanma está encendida hasta la etapa 5;
 *       después, en su sitio, una vela apagada. En la etapa 6 la puerta está abierta.</li>
 *   <li><b>EL FINAL.</b> Una sola vez por mundo (etapa 6, de noche, alguien cerca del camino; o
 *       {@code /lastseen finale}): las antorchas del camino se apagan una a una, de la puerta de Juan Manuel a
 *       la de Abel; la puerta de Abel se abre; la placa de la galería hace clic sola; el servidor escribe
 *       {@code last_position updated} y, después, {@code World saved successfully.} A partir de ahí la
 *       tibicena no vuelve a aparecer en ese mundo. El silencio es el final.</li>
 * </ul>
 * Todo lo que toca está apuntado en la historia (storyFlags) y solo actúa si el bloque sigue siendo el
 * que se espera; si se deshacen las estructuras, deja de hacer nada.
 */
public final class Keeper {

    private final Main plugin;
    private BukkitTask task;
    private long lastDay = Long.MIN_VALUE;

    public Keeper(Main plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 200L, 200L);
    }

    public void stop() {
        if (task != null) task.cancel();
        task = null;
    }

    // ------------------------------------------------------------------
    //  Apuntar (lo llama StructureSystem al construir)
    // ------------------------------------------------------------------

    static String key(String kind, Block b) {
        return "keep:" + kind + ":" + b.getWorld().getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    public void remember(String kind, Block b) {
        if (plugin.story().storyFlags.add(key(kind, b))) plugin.story().markDirty();
    }

    private List<Block> all(String kind) {
        List<Block> out = new ArrayList<>();
        String pre = "keep:" + kind + ":";
        for (String f : plugin.story().storyFlags) {
            if (!f.startsWith(pre)) continue;
            String[] p = f.substring(pre.length()).split(",");
            if (p.length != 4) continue;
            World w = Bukkit.getWorld(p[0]);
            if (w == null) continue;
            try {
                int x = Integer.parseInt(p[1]), y = Integer.parseInt(p[2]), z = Integer.parseInt(p[3]);
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                out.add(w.getBlockAt(x, y, z));
            } catch (NumberFormatException ignored) {
                // apunte roto: se ignora
            }
        }
        return out;
    }

    private boolean ours(Block b) {
        StructureSystem st = plugin.structures();
        return st != null && st.isInsideKind(b.getLocation(), 1, "abel-path", "abel-gallery", "prooferia-house");
    }

    private boolean finished() { return plugin.story().storyFlags.contains("finale-done"); }

    // ------------------------------------------------------------------
    //  Cada 10 s
    // ------------------------------------------------------------------

    private void tick() {
        try {
            repairAtDawn();
            abelHouse();
            maybeFinale();
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "keeper", ex);
        }
    }

    /** Al amanecer: antorchas del camino y flores de Abel, otra vez en su sitio (si el hueco sigue libre). */
    private void repairAtDawn() {
        if (finished() || !plugin.getConfig().getBoolean("keeper.repair-path", true)) return;
        World main = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
        if (main == null) return;
        long day = main.getFullTime() / 24000L;
        long t = main.getTime();
        if (day == lastDay || t > 1000) return;   // una vez, al empezar el día
        lastDay = day;
        int fixed = 0;
        for (Block b : all("torch")) {
            if (!b.getType().isAir() || !ours(b) || !b.getRelative(0, -1, 0).getType().isSolid()) continue;
            b.setType(Material.TORCH, false);
            fixed++;
        }
        for (String kind : List.of("poppy", "cornflower", "dandelion")) {
            for (Block b : all(kind)) {
                if (!b.getType().isAir() || !ours(b)) continue;
                Material m = Material.matchMaterial(kind);
                if (m != null && b.getRelative(0, -1, 0).getType() == Material.GRASS_BLOCK) {
                    b.setType(m, false);
                    fixed++;
                }
            }
        }
        if (fixed > 0) plugin.debug("keeper: el camino amanece arreglado (" + fixed + " bloques)");
    }

    /** La etapa más alta de los que están conectados. */
    private int stage() {
        int s = 0;
        for (Player p : Bukkit.getOnlinePlayers()) s = Math.max(s, plugin.stages().stageOf(p));
        return s;
    }

    private void abelHouse() {
        int st = stage();
        if (st == 0) return;
        for (Block b : all("abel-lamp")) {
            if (!ours(b)) continue;
            boolean off = st >= 5 || finished();
            if (!off && b.getType() == Material.CANDLE) b.setBlockData(Bukkit.createBlockData("minecraft:lantern[hanging=false]"), false);
            if (off && b.getType() == Material.LANTERN) b.setBlockData(Bukkit.createBlockData("minecraft:candle[candles=1,lit=false]"), false);
        }
        if (st >= 6) {
            for (Block b : all("abel-door")) {
                if (!ours(b)) continue;
                setOpen(b, true, false);
            }
        }
    }

    private boolean setOpen(Block lower, boolean open, boolean sound) {
        boolean changed = false;
        for (Block b : new Block[]{lower, lower.getRelative(0, 1, 0)}) {
            BlockData d = b.getBlockData();
            if (d instanceof Openable o && o.isOpen() != open) {
                o.setOpen(open);
                b.setBlockData(o, false);
                changed = true;
            }
        }
        if (changed && sound) lower.getWorld().playSound(lower.getLocation(), "minecraft:block.wooden_door.open", SoundCategory.BLOCKS, 1f, 0.7f);
        return changed;
    }

    // ------------------------------------------------------------------
    //  El final
    // ------------------------------------------------------------------

    private void maybeFinale() {
        var c = plugin.getConfig();
        if (finished() || !c.getBoolean("finale.enabled", true) || !c.getBoolean("finale.auto", true)) return;
        if (plugin.story().pathEnd == null || all("torch").isEmpty()) return;
        Player who = null;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (plugin.stages().stageOf(p) < 6 || !plugin.worldEvents().isNight(p.getWorld())) continue;
            Location end = plugin.story().pathEnd, house = plugin.story().prooHouse;
            double r = c.getDouble("finale.radius", 80);
            if (near(p, end, r) || near(p, house, r)) { who = p; break; }
        }
        if (who == null) return;
        if (Bukkit.getOnlinePlayers().size() < c.getInt("finale.min-players", 1)) return;
        if (ThreadLocalRandom.current().nextDouble() > c.getDouble("finale.chance-per-check", 0.04)) return;
        finale(null);
    }

    private static boolean near(Player p, Location l, double r) {
        return l != null && l.getWorld() == p.getWorld() && l.distance(p.getLocation()) <= r;
    }

    /** @return null si empieza, o por qué no. */
    public String finale(String forcedBy) {
        if (finished() && forcedBy == null) return "el final ya ocurrió en este mundo";
        List<Block> torches = all("torch");
        Location from = plugin.story().prooHouse;
        if (torches.isEmpty() && plugin.story().pathEnd == null) return "no hay camino entre las dos casas (aún no se ha construido)";
        if (from != null) torches.sort(java.util.Comparator.comparingDouble(b -> b.getLocation().distanceSquared(from)));
        plugin.story().storyFlags.add("finale-done");
        plugin.story().markDirty();
        plugin.getLogger().info("EL FINAL" + (forcedBy == null ? "" : " (lo ha lanzado " + forcedBy + ")"));
        long t = 40;
        try { plugin.music().finale(); } catch (RuntimeException ignored) { }   // 1.5: la única pista que suena a todos
        // 1) las antorchas, una a una, de su puerta a la de Abel
        for (Block b : torches) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (b.getType() == Material.TORCH && ours(b)) {
                    b.setType(Material.AIR, false);
                    b.getWorld().playSound(b.getLocation(), "minecraft:block.fire.extinguish", SoundCategory.BLOCKS, 0.4f, 0.6f);
                }
            }, t);
            t += 14 + ThreadLocalRandom.current().nextInt(10);
        }
        // 2) la puerta de Abel
        t += 40;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Block b : all("abel-door")) if (ours(b)) setOpen(b, true, true);
            for (Block b : all("abel-lamp"))
                if (ours(b) && b.getType() == Material.LANTERN) b.setBlockData(Bukkit.createBlockData("minecraft:candle[candles=1,lit=false]"), false);
        }, t);
        // 3) la placa de la galería, sola
        t += 60;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Location ch = plugin.story().galleryChamber;
            if (ch == null || ch.getWorld() == null || !ch.getWorld().isChunkLoaded(ch.getBlockX() >> 4, ch.getBlockZ() >> 4)) return;
            Block plate = ch.getBlock();
            if (plate.getBlockData() instanceof Powerable pw) {
                pw.setPowered(true);
                plate.setBlockData(pw, false);
                plate.getWorld().playSound(plate.getLocation(), "minecraft:block.stone_pressure_plate.click_on", SoundCategory.BLOCKS, 1f, 0.6f);
            }
        }, t);
        // 4) el registro
        String abel = plugin.wiki().cast("missing", "Abel");
        t += 80;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Component c = Component.text("[LASTSEEN] last_position updated: " + abel, NamedTextColor.GRAY);
            for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(c);
            plugin.getLogger().info("last_position updated: " + abel);
        }, t);
        t += 160;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Component c = Component.text("[LASTSEEN] World saved successfully.", NamedTextColor.GRAY);
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.stopAllSounds();
                p.sendMessage(c);
            }
            plugin.getLogger().info("World saved successfully.");
            for (World w : Bukkit.getWorlds()) w.save();
        }, t);
        return null;
    }
}
