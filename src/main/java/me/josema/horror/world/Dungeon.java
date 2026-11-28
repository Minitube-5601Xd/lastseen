package me.josema.horror.world;

import me.josema.horror.Main;
import me.josema.horror.puppet.Puppet;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * LA OTRA ABERTURA (1.5): la mazmorra corta, de un solo uso, que cierra la historia.
 *
 * <p>Detrás del muro de la galería de memoria está el hueco sellado con la placa (la que pisó Ale en
 * la novela, y no pasó nada). En el juego, a partir de la etapa {@code dungeon.min-stage}, al pisarla
 * el suelo cede: un pozo con escalera de mano, y abajo un túnel con agua por las rodillas, sin luz.
 * La voz llama (con nombres que conoces, y al final con el tuyo). A mitad, el cofre con el móvil de
 * Abel (Documento 19). Al fondo, de espaldas, la tibicena. Cuando te acercas gira la cabeza, y todo
 * se apaga. Al volver la luz ya no está, y empieza EL FINAL (si no había ocurrido).
 *
 * <p>Cuando ya no queda nadie dentro, la abertura se cierra sola: el registro de estructuras devuelve
 * cada bloque a como estaba (la placa incluida). No se puede repetir en ese mundo.
 */
public final class Dungeon implements Listener {

    private final Main plugin;
    private BukkitTask task;
    private Location plate;
    private boolean open, opening, climax;
    private Puppet figure;
    private int empty, age;
    private final Set<String> beats = new HashSet<>();

    public Dungeon(Main plugin) {
        this.plugin = plugin;
    }

    private boolean enabled() { return plugin.getConfig().getBoolean("dungeon.enabled", true); }

    public boolean done() { return plugin.story().storyFlags.contains("dungeon-done"); }

    public String status() {
        if (done()) return "ya ocurrió en este mundo";
        if (open) return "abierta (" + (climax ? "después del final" : "esperando") + ", " + age / 2 + " s)";
        return plugin.story().galleryChamber == null ? "no hay galería todavía" : "cerrada, esperando la placa";
    }

    @EventHandler
    public void onPlate(PlayerInteractEvent e) {
        if (e.getAction() != Action.PHYSICAL || e.getClickedBlock() == null) return;
        Location ch = plugin.story().galleryChamber;
        Block b = e.getClickedBlock();
        if (ch == null || ch.getWorld() != b.getWorld() || !b.getLocation().toVector().toBlockVector().equals(ch.getBlock().getLocation().toVector().toBlockVector())) return;
        if (!enabled() || done() || open || opening) return;
        Player p = e.getPlayer();
        if (plugin.stages().stageOf(p) < plugin.getConfig().getInt("dungeon.min-stage", 5)) return;   // como Ale: no pasa nada
        String r = start(p, ch.getBlock().getLocation());
        plugin.debug("otra abertura: " + (r == null ? "se abre bajo " + p.getName() : "no se abre (" + r + ")"));
    }

    /** Abre la otra abertura bajo {@code plateBlock}. @return null si empieza, o por qué no. */
    public String start(Player p, Location plateBlock) {
        if (open || opening) return "ya está abierta";
        opening = true;
        World w = plateBlock.getWorld();
        Location c = plateBlock.clone().add(0.5, 0, 0.5);
        w.playSound(c, "minecraft:block.stone_pressure_plate.click_on", SoundCategory.BLOCKS, 1f, 0.6f);
        plugin.pack().sound(p, c, "lastseen:mine.rumble", "minecraft:entity.warden.dig", SoundCategory.AMBIENT, 1.0, 0.5f);
        plugin.music().hush(p);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            String r = plugin.structures().buildDungeon(plateBlock, ok -> {
                open = true;
                opening = false;
                plate = plateBlock.clone();
                climax = false;
                figure = null;
                empty = 0;
                age = 0;
                beats.clear();
                if (task != null) task.cancel();
                task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 10L, 10L);
            });
            if (r != null) {
                opening = false;
                plugin.debug("otra abertura: " + r);
                if (p.isOnline() && p.hasPermission("lastseen.admin")) p.sendActionBar(Component.text("(otra abertura: " + r + ")", NamedTextColor.DARK_GRAY));
            }
        }, 30L);
        return null;
    }

    private Location rel(double x, double y, double z) { return plate.clone().add(x, y, z); }

    private void tick() {
        if (!open || plate == null || plate.getWorld() == null) return;
        age++;
        List<Player> inside = new ArrayList<>();
        for (Player p : plate.getWorld().getPlayers()) if (plugin.structures().inDungeon(p.getLocation())) inside.add(p);
        if (inside.isEmpty()) {
            empty++;
            // se cierra cuando no queda nadie (o al rato, si nadie llegó a bajar)
            int wait = climax ? 40 : 2400;
            if (empty > wait) close();
            return;
        }
        empty = 0;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Player p : inside) {
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 80, 0, false, false, false));
            double z = p.getLocation().getZ() - plate.getBlockZ();
            if (r.nextInt(8) == 0) {
                Location drip = p.getLocation().add(r.nextDouble(-4, 4), 2, r.nextDouble(-2, 8));
                plugin.pack().sound(p, drip, "lastseen:mine.drip", "minecraft:block.pointed_dripstone.drip_water", SoundCategory.AMBIENT, 0.8, 0.8f);
            }
            if (age % 24 == 0) plugin.pack().sound(p, p.getLocation(), "lastseen:mine.water", "minecraft:ambient.underwater.loop", SoundCategory.AMBIENT, 0.5, 1f);
            if (climax) continue;
            String abel = plugin.wiki().cast("missing", "Abel");
            String me = p.getName().toLowerCase(Locale.ROOT);
            beat(p, "voz1", z >= 5, () -> say(p, abel, me));
            beat(p, "voz2", z >= 14, () -> say(p, someone(p), "estoy aqui"));
            beat(p, "voz3", z >= 23, () -> say(p, abel, "por que no entras"));
            beat(p, "voz4", z >= 31, () -> say(p, plugin.lore().prooName(), "no entres"));
            if (z >= 30 && figure == null && !plugin.story().storyFlags.contains("finale-done")) spawnFigure(p);
            if (figure != null && figure.valid() && figure.location().distance(p.getLocation()) < 9) climax(p, inside);
            else if (z >= StructureSystem.DUNGEON_LEN - 3 && figure == null) climax(p, inside);
        }
    }

    private void beat(Player p, String id, boolean when, Runnable r) {
        if (when && beats.add(p.getUniqueId() + ":" + id)) r.run();
    }

    private void say(Player p, String name, String text) {
        p.sendMessage(plugin.lore().chat(name, text));
        plugin.pack().sound(p, p.getLocation().add(p.getLocation().getDirection().multiply(8)), "lastseen:mine.voice", null, SoundCategory.AMBIENT, 0.7, 1f);
    }

    /** Un nombre conocido que NO está conectado (la voz nunca usa a alguien que podría contestar). */
    private String someone(Player p) {
        List<String> names = new ArrayList<>();
        for (OfflinePlayer o : plugin.getServer().getOfflinePlayers()) {
            if (o.getName() != null && !o.isOnline()) names.add(o.getName());
            if (names.size() > 40) break;
        }
        if (names.isEmpty()) return plugin.lore().prooName();
        return names.get(ThreadLocalRandom.current().nextInt(names.size()));
    }

    private void spawnFigure(Player p) {
        var e = plugin.encounters().get("tibicena");
        if (!(e instanceof me.josema.horror.encounter.entity.Tibicena t)) return;
        Location at = rel(0.5, StructureSystem.DUNGEON_WATER, StructureSystem.DUNGEON_LEN - 0.5);
        figure = t.figure(p, at);
        if (figure == null) return;
        for (Player o : plate.getWorld().getPlayers()) if (plugin.structures().inDungeon(o.getLocation())) figure.addViewer(o);
        figure.face(at.clone().add(0, 2, 5));   // de espaldas: mirando la pared del fondo
        figure.crouch(0.55f, 1);
        figure.eyes(false);
    }

    private void climax(Player p, List<Player> inside) {
        climax = true;
        Puppet f = figure;
        final int[] t = {0};
        BukkitTask[] h = new BukkitTask[1];
        h[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            t[0]++;
            if (f != null && f.valid() && p.isOnline()) {
                if (t[0] < 50) f.turnTowards(p.getEyeLocation(), 2.2f, true);   // gira la cabeza. Despacio.
                if (t[0] == 30) {
                    f.eyes(true);
                    f.eyeLight(12);
                }
            }
            if (t[0] == 45 && p.isOnline()) p.sendMessage(plugin.lore().chat(p.getName(), "ven"));   // con TU nombre
            if (t[0] == 60) for (Player o : inside) if (o.isOnline()) plugin.pack().blackout(o, 24);
            if (t[0] == 70) {
                if (f != null) f.remove();
                figure = null;
                plugin.story().storyFlags.add("dungeon-done");
                plugin.story().markDirty();
                plugin.getLogger().info("La otra abertura: " + p.getName() + " llegó al fondo.");
            }
            if (t[0] == 110) {
                if (!plugin.story().storyFlags.contains("finale-done")) {
                    String r = plugin.keeper().finale(null);
                    if (r != null) plugin.debug("otra abertura → final: " + r);
                }
                h[0].cancel();
            }
        }, 1L, 1L);
    }

    /** Se cierra: todo vuelve a como estaba (la placa incluida). */
    private void close() {
        open = false;
        if (task != null) task.cancel();
        task = null;
        if (figure != null) figure.remove();
        figure = null;
        var c = plugin.structures().cleanup("abel-dungeon");
        plugin.debug("otra abertura cerrada: " + c.restored() + " bloques devueltos");
    }

    /** Al apagar el servidor: si estaba abierta, se cierra (nadie se queda dentro de un túnel a medias). */
    public void shutdown() {
        if (open) close();
    }

    /** Para pruebas: abre la otra abertura bajo la placa (aunque no toque). */
    public String test(Player p) {
        Location ch = plugin.story().galleryChamber;
        if (ch == null) return "no hay galería de memoria (usa /lastseen test gallery)";
        if (open || opening) return "ya está abierta";
        plugin.story().storyFlags.remove("dungeon-done");
        String r = start(p, ch.getBlock().getLocation());
        if (r == null && (ch.getWorld() != p.getWorld() || p.getLocation().distance(ch) > 6)) p.sendMessage(Component.text("La otra abertura se abre bajo la placa de la galería: " + (int) ch.getX() + " " + (int) ch.getY() + " " + (int) ch.getZ(), NamedTextColor.GRAY));
        return r;
    }

    /** Material de la placa (para comprobar que el hueco sigue como lo dejó la galería). */
    static boolean isPlate(Block b) { return b.getType() == Material.STONE_PRESSURE_PLATE; }
}
