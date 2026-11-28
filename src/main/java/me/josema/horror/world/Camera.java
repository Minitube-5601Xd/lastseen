package me.josema.horror.world;

import me.josema.horror.Main;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.awt.image.BufferedImage;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * LA CÁMARA COMPACTA (1.4.3). La de aquella tarde. Está en el último cofre de la habitación de abajo,
 * con las fotos. Clic derecho: flash, clic, y al rato tienes la foto (un mapa de 128×128).
 *
 * <p>El servidor no puede ver tu pantalla, así que la foto la "hace" él: lanza un rayo por cada píxel
 * desde tus ojos (unos 70° de campo de visión) a través de copias de solo lectura de los chunks
 * ({@link ChunkSnapshot}, tomadas en el hilo principal) y lo dibuja FUERA del hilo principal: el color de
 * cada bloque es su color de mapa, con sombra según la cara, la luz que le llega (cielo y antorchas) y
 * niebla con la distancia. Cielo según la hora. Viñeta y la fecha naranja en la esquina.
 *
 * <p>Y a veces, en la foto, entre los árboles o al final del camino, hay una figura que no estaba ahí.
 * Se dibuja con la misma profundidad que el mundo: si hay un árbol delante, el árbol la tapa.
 */
public final class Camera implements Listener {

    private final Main plugin;
    private final NamespacedKey key;
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private final Map<UUID, Boolean> lastHadFigure = new ConcurrentHashMap<>();

    static final int S = 128;

    public Camera(Main plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "camera");
    }

    /** La cámara (un reloj con nombre: el clic derecho de un reloj no hace nada en vanilla). */
    public ItemStack item() {
        ItemStack it = new ItemStack(Material.CLOCK);
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("cámara compacta", NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(Component.text("La de aquella tarde.", NamedTextColor.GRAY),
                Component.text("Todavía tiene batería.", NamedTextColor.DARK_GRAY)));
        m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    public boolean isCamera(ItemStack it) {
        return it != null && it.getType() == Material.CLOCK && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!isCamera(p.getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        if (!plugin.getConfig().getBoolean("camera.enabled", true)) return;
        long now = System.currentTimeMillis();
        long cd = (long) (plugin.getConfig().getDouble("camera.cooldown-seconds", 10) * 1000);
        if (now - cooldown.getOrDefault(p.getUniqueId(), 0L) < cd) {
            p.sendActionBar(Component.text("…el flash todavía se está cargando", NamedTextColor.DARK_GRAY));
            return;
        }
        cooldown.put(p.getUniqueId(), now);
        try {
            shoot(p);
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().warning("La cámara falló (" + ex + "). La foto no se ha hecho.");
            p.sendActionBar(Component.text("…la cámara no responde", NamedTextColor.DARK_GRAY));
        }
    }

    // ------------------------------------------------------------------
    //  La foto
    // ------------------------------------------------------------------

    /** Todo lo que el hilo de dibujo necesita, copiado en el hilo principal. */
    record Shot(UUID who, String world, Vector eye, Vector fwd, Vector right, Vector up, double tanHalf,
                        Map<Long, ChunkSnapshot> chunks, int minY, int maxY, long time, boolean storm,
                        Vector figureAt, boolean eyes, long seed, List<PhotoBodies.Box> bodies) {
        Shot {
            bodies = bodies == null ? List.of() : List.copyOf(bodies);
        }
    }

    /**
     * El destello. En 26.3 el FLASH pide un color (antes no llevaba datos): se le da el que pida su
     * tipo de datos, y si aun así la versión del servidor no lo acepta, se queda sin destello en vez
     * de romper el clic (1.4.3: "missing required data class org.bukkit.Color").
     */
    static void flash(World w, Location at) {
        try {
            Class<?> type = Particle.FLASH.getDataType();
            if (type == org.bukkit.Color.class) w.spawnParticle(Particle.FLASH, at, 1, 0, 0, 0, 0, org.bukkit.Color.WHITE);
            else if (type == Void.class) w.spawnParticle(Particle.FLASH, at, 1, 0, 0, 0, 0);
            else w.spawnParticle(Particle.END_ROD, at, 6, 0.1, 0.1, 0.1, 0.02);
        } catch (IllegalArgumentException | UnsupportedOperationException ex) {
            // sin destello: la foto se hace igual
        }
    }

    private void shoot(Player p) {
        World w = p.getWorld();
        Location eye = p.getEyeLocation();
        // 1.5: con el pack, el obturador de una compacta de verdad y el visor un instante
        for (Player o : w.getPlayers()) {
            if (o.getLocation().distanceSquared(eye) > 24 * 24) continue;
            if (plugin.pack().has(o)) o.playSound(eye, "lastseen:camera.shutter", SoundCategory.PLAYERS, 0.9f, 1f);
            else {
                o.playSound(eye, "minecraft:block.lever.click", SoundCategory.PLAYERS, 0.7f, 1.8f);
                o.playSound(eye, "minecraft:ui.cartography_table.take_result", SoundCategory.PLAYERS, 0.8f, 1.4f);
            }
        }
        plugin.pack().viewfinder(p);
        flash(p.getWorld(), eye.clone().add(eye.getDirection().multiply(0.6)));

        double range = plugin.getConfig().getDouble("camera.range", 48);
        int cr = (int) Math.ceil(range / 16.0);
        int cx = eye.getBlockX() >> 4, cz = eye.getBlockZ() >> 4;
        Map<Long, ChunkSnapshot> chunks = new HashMap<>();
        for (int x = cx - cr; x <= cx + cr; x++) {
            for (int z = cz - cr; z <= cz + cr; z++) {
                if (!w.isChunkLoaded(x, z)) continue;
                chunks.put(((long) x << 32) ^ (z & 0xFFFFFFFFL), w.getChunkAt(x, z).getChunkSnapshot(true, false, false));
            }
        }
        Vector fwd = eye.getDirection().normalize();
        Vector worldUp = new Vector(0, 1, 0);
        Vector right = Math.abs(fwd.getY()) > 0.99 ? new Vector(1, 0, 0) : fwd.clone().crossProduct(worldUp).normalize();
        Vector up = right.clone().crossProduct(fwd).normalize();
        double tanHalf = Math.tan(Math.toRadians(plugin.getConfig().getDouble("camera.fov", 70) / 2));

        // ¿sale la figura? (nunca dos fotos seguidas; más de noche, en etapas altas y cerca de los sitios)
        Vector figure = null;
        boolean eyes = false;
        Random r = new Random();
        if (!lastHadFigure.getOrDefault(p.getUniqueId(), false) && !plugin.story().storyFlags.contains("finale-done")) {
            double c = plugin.getConfig().getDouble("camera.figure-chance", 0.12) * Math.max(0.25, plugin.stages().stageOf(p) / 6.0);
            if (plugin.worldEvents().isNight(w)) c *= 1.6;
            if (nearStory(p)) c *= 1.8;
            c = Math.min(0.45, c * plugin.events().rareScale());
            if (r.nextDouble() < c) {
                figure = figureSpot(p, chunks, eye, fwd, right, tanHalf, r);
                eyes = figure != null && r.nextDouble() < 0.15;
            }
        }
        lastHadFigure.put(p.getUniqueId(), figure != null);
        Shot shot = new Shot(p.getUniqueId(), w.getName(), eye.toVector(), fwd, right, up, tanHalf, chunks,
                w.getMinHeight(), w.getMaxHeight(), w.getTime(), w.hasStorm(), figure, eyes, r.nextLong(),
                bodies(p, eye, fwd, tanHalf, range));
        if (figure != null) plugin.debug("cámara: " + p.getName() + " ha fotografiado algo que no estaba");

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            BufferedImage im;
            try {
                im = render(shot, range);
            } catch (RuntimeException | LinkageError ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "cámara: no se pudo revelar la foto", ex);
                return;
            }
            Bukkit.getScheduler().runTask(plugin, () -> deliver(shot, im));
        });
    }

    /**
     * 1.4.4 — Copia (en el hilo principal) los cuerpos que hay delante: jugadores, criaturas, y cada
     * pieza de las figuras (BlockDisplays). La cámara ve lo que HAY: también una figura que solo le
     * están enseñando a otro jugador. La única excepción: el THEPROOFERIA de verdad nunca sale con su
     * propia figura (como en el resto del plugin).
     */
    private List<PhotoBodies.Box> bodies(Player p, Location eye, Vector fwd, double tanHalf, double range) {
        List<PhotoBodies.Box> out = new java.util.ArrayList<>();
        if (!plugin.getConfig().getBoolean("camera.capture-entities", true)) return out;
        boolean realProo = p.getName().equalsIgnoreCase(plugin.lore().prooName());
        double cone = Math.cos(Math.atan(tanHalf * 1.45));
        List<org.bukkit.entity.Entity> near = new java.util.ArrayList<>(p.getWorld().getNearbyEntities(eye, range, range * 0.6, range));
        near.sort(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(eye)));
        int max = plugin.getConfig().getInt("camera.max-entities", 120), n = 0;
        for (org.bukkit.entity.Entity e : near) {
            if (n >= max) break;
            if (e == p || !e.isValid()) continue;
            String tag = plugin.puppets().kindOf(e);
            if (realProo && "theprooferia".equals(tag)) continue;
            Vector to = e.getLocation().toVector().add(new Vector(0, Math.min(1.0, e.getHeight() / 2), 0)).subtract(eye.toVector());
            double len = to.length();
            if (len > range || (len > 2.5 && to.clone().multiply(1 / len).dot(fwd) < cone)) continue;
            try {
                if (e instanceof org.bukkit.entity.BlockDisplay d) {
                    if ("mask".equals(tag) && realProo) continue;
                    org.bukkit.util.Transformation t = d.getTransformation();
                    BlockData bd = d.getBlock();
                    if (bd.getMaterial().isAir()) continue;
                    org.bukkit.entity.Display.Brightness br = d.getBrightness();
                    boolean glow = br != null && br.getBlockLight() >= 12;
                    Location l = d.getLocation();
                    PhotoBodies.Box b = PhotoBodies.display(l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch(),
                            new float[]{t.getTranslation().x, t.getTranslation().y, t.getTranslation().z},
                            new float[]{t.getLeftRotation().x, t.getLeftRotation().y, t.getLeftRotation().z, t.getLeftRotation().w},
                            new float[]{t.getScale().x, t.getScale().y, t.getScale().z},
                            new float[]{t.getRightRotation().x, t.getRightRotation().y, t.getRightRotation().z, t.getRightRotation().w},
                            colorOf(bd), glow);
                    if (b != null) { out.add(b); n++; }
                    continue;
                }
                // 1.5: las piezas con modelo (la tibicena con el pack) son ItemDisplays del bloque de siempre
                if (e instanceof org.bukkit.entity.ItemDisplay id && tag != null && id.getItemStack() != null
                        && id.getItemStack().getType().isBlock() && !id.getItemStack().getType().isAir()) {
                    org.bukkit.util.Transformation t = me.josema.horror.puppet.Silhouette.cornerOf(id.getTransformation());
                    BlockData bd = id.getItemStack().getType().createBlockData();
                    org.bukkit.entity.Display.Brightness br = id.getBrightness();
                    Location l = id.getLocation();
                    PhotoBodies.Box b = PhotoBodies.display(l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch(),
                            new float[]{t.getTranslation().x, t.getTranslation().y, t.getTranslation().z},
                            new float[]{t.getLeftRotation().x, t.getLeftRotation().y, t.getLeftRotation().z, t.getLeftRotation().w},
                            new float[]{t.getScale().x, t.getScale().y, t.getScale().z},
                            new float[]{t.getRightRotation().x, t.getRightRotation().y, t.getRightRotation().z, t.getRightRotation().w},
                            colorOf(bd), br != null && br.getBlockLight() >= 12);
                    if (b != null) { out.add(b); n++; }
                    continue;
                }
                if (e instanceof org.bukkit.entity.Display || e instanceof org.bukkit.entity.Interaction) continue;   // texto, objetos, cajas de golpes
                if (e instanceof org.bukkit.entity.Player other && !p.canSee(other)) continue;   // jugadores ocultos (vanish)
                if (e instanceof org.bukkit.entity.LivingEntity le) {
                    if (le.isInvisible()) continue;
                    if (le instanceof org.bukkit.entity.ArmorStand as && (as.isMarker() || !as.isVisible())) continue;
                    String type = e.getType().name();
                    boolean sneaking = le instanceof Player pl && pl.isSneaking();
                    boolean baby = le instanceof org.bukkit.entity.Ageable a && !a.isAdult();
                    Location l = le.getLocation();
                    PhotoBodies.creature(out, type, e.getName(), l.getX(), l.getY(), l.getZ(), le.getBodyYaw(),
                            le.getWidth(), le.getHeight(), sneaking, baby);
                    n++;
                    continue;
                }
                if (e instanceof org.bukkit.entity.Boat || e instanceof org.bukkit.entity.Minecart) {
                    Location l = e.getLocation();
                    PhotoBodies.creature(out, e instanceof org.bukkit.entity.Boat ? "BOAT" : "MINECART", "", l.getX(), l.getY(), l.getZ(),
                            l.getYaw(), e.getWidth(), e.getHeight(), false, false);
                    n++;
                } else if (e instanceof org.bukkit.entity.Item it) {
                    Location l = it.getLocation();
                    Material m = it.getItemStack().getType();
                    int c = m.isBlock() ? colorOf(m.createBlockData()) : 0xB0B0B0;
                    PhotoBodies.Box b = PhotoBodies.box(PhotoBodies.diag(0.25, 0.25, 0.25), l.getX() - 0.125, l.getY(), l.getZ() - 0.125, c, false,
                            l.getBlockX(), l.getBlockY(), l.getBlockZ());
                    if (b != null) { out.add(b); n++; }
                }
            } catch (RuntimeException | LinkageError ex) {
                // una entidad rara no estropea la foto
            }
        }
        return out;
    }

    private boolean nearStory(Player p) {
        var st = plugin.story();
        for (Location l : new Location[]{st.pathEnd, st.prooHouse, st.statue, st.gallery}) {
            if (l != null && l.getWorld() == p.getWorld() && l.distance(p.getLocation()) < 80) return true;
        }
        return false;
    }

    /** Un sitio delante (25-50 bloques, dentro del encuadre) en el suelo, mejor si hay árboles. */
    private Vector figureSpot(Player p, Map<Long, ChunkSnapshot> chunks, Location eye, Vector fwd, Vector right, double tanHalf, Random r) {
        Vector flat = fwd.clone().setY(0);
        if (flat.lengthSquared() < 1e-4) return null;
        flat.normalize();
        Vector side = right.clone().setY(0).normalize();
        Vector best = null;
        int bestTrees = -1;
        for (int i = 0; i < 24; i++) {
            double d = 25 + r.nextDouble() * 25, lat = (r.nextDouble() * 2 - 1) * d * tanHalf * 0.75;
            Vector at = eye.toVector().add(flat.clone().multiply(d)).add(side.clone().multiply(lat));
            int x = at.getBlockX(), z = at.getBlockZ();
            ChunkSnapshot cs = chunks.get(((long) (x >> 4) << 32) ^ ((z >> 4) & 0xFFFFFFFFL));
            if (cs == null) continue;
            int y = groundY(cs, x & 15, z & 15);
            if (y == Integer.MIN_VALUE) continue;
            int trees = 0;
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
                int tx = x + dx, tz = z + dz;
                ChunkSnapshot t = chunks.get(((long) (tx >> 4) << 32) ^ ((tz >> 4) & 0xFFFFFFFFL));
                if (t == null) continue;
                int top = t.getHighestBlockYAt(tx & 15, tz & 15);
                if (top > y + 3) trees++;
            }
            if (trees > bestTrees) {
                bestTrees = trees;
                best = new Vector(x + 0.5, y + 1, z + 0.5);
            }
        }
        return best;
    }

    /** El suelo (el primer bloque sólido que no son hojas, de arriba abajo). */
    private static int groundY(ChunkSnapshot cs, int x, int z) {
        int top = cs.getHighestBlockYAt(x, z);
        for (int y = top; y > top - 30; y--) {
            BlockData d = cs.getBlockData(x, y, z);
            Material m = d.getMaterial();
            if (m.isAir() || m.name().endsWith("_LEAVES") || !m.isSolid()) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    // ------------------------------------------------------------------
    //  El revelado (fuera del hilo principal)
    // ------------------------------------------------------------------

    private static final Map<BlockData, Integer> COLORS = new ConcurrentHashMap<>();

    private static int colorOf(BlockData d) {
        return COLORS.computeIfAbsent(d, k -> {
            try {
                org.bukkit.Color c = k.getMapColor();
                return (c.getRed() << 16) | (c.getGreen() << 8) | c.getBlue();
            } catch (RuntimeException | LinkageError ex) {
                return 0x808080;
            }
        });
    }

    private static final Map<Material, Integer> KINDS = new ConcurrentHashMap<>();

    /** Lo que el rayo atraviesa: 0 = aire/cristal, 1 = medio (hojas, hierba alta), 2 = sólido, 3 = agua. */
    static int kind(Material m) { return KINDS.computeIfAbsent(m, Camera::kind0); }

    private static int kind0(Material m) {
        String n = m.name();
        if (n.equals("AIR") || n.equals("CAVE_AIR") || n.equals("VOID_AIR")) return 0;
        if (n.contains("GLASS") || n.equals("BARRIER") || n.equals("LIGHT") || n.endsWith("_BUTTON") || n.contains("TORCH")
                || n.equals("STRUCTURE_VOID") || n.equals("TRIPWIRE") || n.endsWith("_SIGN") || n.equals("LADDER")) return 0;
        if (n.equals("WATER") || n.equals("BUBBLE_COLUMN") || n.equals("SEAGRASS") || n.equals("TALL_SEAGRASS") || n.startsWith("KELP")) return 3;
        if (n.endsWith("_LEAVES")) return 1;
        if (n.equals("SHORT_GRASS") || n.equals("TALL_GRASS") || n.endsWith("FERN") || n.endsWith("_SAPLING") || n.equals("DEAD_BUSH")) return 1;
        try {
            return m.isSolid() ? 2 : 1;
        } catch (RuntimeException | LinkageError ex) {
            return 2;
        }
    }

    private static int rgb(double r, double g, double b) {
        return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int clamp(double v) { return (int) Math.max(0, Math.min(255, Math.round(v))); }

    private static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        return rgb(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t, ((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t,
                (a & 255) * (1 - t) + (b & 255) * t);
    }

    static int mixPublic(int a, int b, double t) { return mix(a, b, t); }
    static int scalePublic(int c, double f) { return scale(c, f); }

    private static int scale(int c, double f) {
        return rgb(((c >> 16) & 255) * f, ((c >> 8) & 255) * f, (c & 255) * f);
    }

    /** Luz del cielo según la hora (1 de día, ~0.12 de noche). */
    static double daylight(long time) {
        double t = (time % 24000) / 24000.0;   // 0 = amanecer (6:00)
        double sun = Math.cos((t - 0.25) * Math.PI * 2);   // 1 a mediodía, -1 a medianoche
        return Math.max(0.12, Math.min(1, 0.55 + sun * 0.75));
    }

    static int sky(long time, boolean storm, double v) {
        double day = daylight(time);
        int top = mix(0x0E1022, 0x4A78C8, day), low = mix(0x262A48, 0x9CC0EC, day);
        double t = (time % 24000) / 24000.0;
        double dusk = Math.max(0, 1 - Math.min(Math.abs(t - 0.5), Math.abs(t - 0.98)) * 14);   // atardecer y amanecer
        low = mix(low, 0xD8845C, dusk * 0.8);
        int c = mix(low, top, Math.max(0, Math.min(1, v)));
        return storm ? mix(c, 0x5A5E66, 0.5) : c;
    }

    static BufferedImage render(Shot s, double range) {
        BufferedImage im = new BufferedImage(S, S, BufferedImage.TYPE_INT_RGB);
        double[] depth = new double[S * S];
        double[] dirs = new double[S * S * 3];
        Random r = new Random(s.seed());
        double day = daylight(s.time());
        boolean night = day < 0.3;
        for (int j = 0; j < S; j++) {
            for (int i = 0; i < S; i++) {
                double u = ((i + 0.5) / S * 2 - 1) * s.tanHalf(), v = (1 - (j + 0.5) / S * 2) * s.tanHalf();
                Vector dir = s.fwd().clone().add(s.right().clone().multiply(u)).add(s.up().clone().multiply(v)).normalize();
                int pi = (j * S + i) * 3;
                dirs[pi] = dir.getX(); dirs[pi + 1] = dir.getY(); dirs[pi + 2] = dir.getZ();
                int[] hit = new int[1];
                double[] dist = new double[1];
                int col = march(s, dir, range, r, hit, dist, day);
                if (hit[0] == 0) {
                    col = sky(s.time(), s.storm(), dir.getY() * 2 + 0.2);
                    if (night && r.nextDouble() < 0.004 && dir.getY() > 0.05) col = 0xC8C8DC;
                    depth[j * S + i] = Double.MAX_VALUE;
                } else {
                    // niebla con la distancia
                    double fog = Math.pow(dist[0] / range, 1.6);
                    col = mix(col, sky(s.time(), s.storm(), 0.05), fog * 0.85);
                    depth[j * S + i] = dist[0];
                }
                im.setRGB(i, j, col);
            }
        }
        // 1.4.4: lo que había delante (jugadores, animales, figuras), con su profundidad
        if (!s.bodies().isEmpty()) PhotoBodies.draw(im, depth, dirs, s, s.bodies(), range, day, sky(s.time(), s.storm(), 0.05));
        if (s.figureAt() != null) drawFigure(im, depth, s);
        // la cámara: un poco de grano, viñeta y la fecha naranja
        for (int x = 0; x < S; x++) for (int y = 0; y < S; y++) {
            double dx = (x - S / 2.0) / (S / 2.0), dy = (y - S / 2.0) / (S / 2.0);
            double f = (1 - 0.45 * Math.min(1, (dx * dx + dy * dy) * 0.6)) * (0.94 + r.nextDouble() * 0.1);
            im.setRGB(x, y, scale(im.getRGB(x, y) & 0xFFFFFF, f));
        }
        stamp(im, LocalDateTime.now().format(DateTimeFormatter.ofPattern("ddMMyyyy")));
        return im;
    }

    /** DDA por los bloques. Devuelve el color; hit[0]=0 si no da con nada. */
    private static int march(Shot s, Vector dir, double range, Random r, int[] hit, double[] dist, double day) {
        double ox = s.eye().getX(), oy = s.eye().getY(), oz = s.eye().getZ();
        int x = (int) Math.floor(ox), y = (int) Math.floor(oy), z = (int) Math.floor(oz);
        double dx = dir.getX(), dy = dir.getY(), dz = dir.getZ();
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double tdx = Math.abs(1 / (dx == 0 ? 1e-9 : dx)), tdy = Math.abs(1 / (dy == 0 ? 1e-9 : dy)), tdz = Math.abs(1 / (dz == 0 ? 1e-9 : dz));
        double tx = (dx > 0 ? x + 1 - ox : ox - x) * tdx, ty = (dy > 0 ? y + 1 - oy : oy - y) * tdy, tz = (dz > 0 ? z + 1 - oz : oz - z) * tdz;
        int face = 1;
        double t = 0;
        int water = -1;
        double waterAt = 0;
        int lastAirX = x, lastAirY = y, lastAirZ = z;
        while (t < range) {
            if (tx < ty && tx < tz) { x += sx; t = tx; tx += tdx; face = 0; }
            else if (ty < tz) { y += sy; t = ty; ty += tdy; face = 1; }
            else { z += sz; t = tz; tz += tdz; face = 2; }
            if (y < s.minY() || y >= s.maxY()) break;
            ChunkSnapshot cs = s.chunks().get(((long) (x >> 4) << 32) ^ ((z >> 4) & 0xFFFFFFFFL));
            if (cs == null) break;
            BlockData d = cs.getBlockData(x & 15, y, z & 15);
            int k = kind(d.getMaterial());
            if (k == 0) { lastAirX = x; lastAirY = y; lastAirZ = z; continue; }
            if (k == 3) {
                if (water < 0) { water = colorOf(d); waterAt = t; }
                lastAirX = x; lastAirY = y; lastAirZ = z;
                if (t - waterAt > 6) { hit[0] = 1; dist[0] = t; return scale(water, 0.55); }
                continue;
            }
            if (k == 1 && r.nextDouble() < 0.4) continue;   // entre las hojas a veces se ve
            int c = colorOf(d);
            double shade = face == 1 ? (sy < 0 ? 1.0 : 0.5) : face == 0 ? 0.82 : 0.7;
            // la luz que le llega a la cara que vemos (cielo según la hora, y antorchas)
            ChunkSnapshot la = s.chunks().get(((long) (lastAirX >> 4) << 32) ^ ((lastAirZ >> 4) & 0xFFFFFFFFL));
            double light = 1;
            if (la != null && lastAirY >= s.minY() && lastAirY < s.maxY()) {
                int sky = la.getBlockSkyLight(lastAirX & 15, lastAirY, lastAirZ & 15);
                int emit = la.getBlockEmittedLight(lastAirX & 15, lastAirY, lastAirZ & 15);
                light = Math.max(sky / 15.0 * day, emit / 15.0 * 0.9);
                light = 0.08 + 0.92 * Math.pow(light, 1.3);
                if (emit > 6 && emit / 15.0 * 0.9 > sky / 15.0 * day) c = mix(c, 0xFFC070, 0.15);
            }
            c = scale(c, shade * light);
            if (water >= 0) c = mix(c, water, 0.55);
            hit[0] = 1;
            dist[0] = t;
            return c;
        }
        if (water >= 0) { hit[0] = 1; dist[0] = waterAt; return scale(water, 0.7 * day + 0.1); }
        hit[0] = 0;
        return 0;
    }

    /** La figura, proyectada en la foto, tapada por lo que tenga delante. */
    private static void drawFigure(BufferedImage im, double[] depth, Shot s) {
        Vector v = s.figureAt().clone().subtract(s.eye());
        double z = v.dot(s.fwd());
        if (z < 4) return;
        double fx = v.dot(s.right()) / z / s.tanHalf(), fy = v.dot(s.up()) / z / s.tanHalf();
        int px = (int) Math.round((fx + 1) / 2 * S), feet = (int) Math.round((1 - fy) / 2 * S);
        int h = (int) Math.round(3.9 / z / s.tanHalf() * S / 2);
        if (h < 5) return;
        double dist = v.length();
        int col = 0x060608;
        int legH = (int) (h * 0.48), torso = (int) (h * 0.3), head = Math.max(2, h / 9);
        int hip = feet - legH, sh = hip - torso;
        java.util.function.BiConsumer<Integer, Integer> dot = (x, y) -> {
            if (x < 0 || y < 0 || x >= S || y >= S) return;
            if (depth[y * S + x] < dist - 0.5) return;   // hay algo delante (un tronco, una pared)
            im.setRGB(x, y, col);
        };
        int w = Math.max(1, h / 24);
        for (int y = hip; y <= feet; y++) for (int k = 0; k < w; k++) { dot.accept(px - 1 - k, y); dot.accept(px + 1 + k, y); }
        for (int y = sh; y <= hip; y++) for (int k = -w; k <= w - 1; k++) dot.accept(px + k, y);
        int armEnd = (int) (feet - h * 0.27);   // por debajo de la cadera: demasiado largos, pero se lee el cuerpo
        for (int y = sh + 1; y <= armEnd; y++) { dot.accept(px - 2 - w - (y - sh) / 8, y); dot.accept(px + 2 + w, y); }
        dot.accept(px, sh - 1);
        for (int a = 0; a < head; a++) for (int b = 0; b < head; b++) dot.accept(px + 1 + a, sh - 2 - head + b);
        dot.accept(px + 1 + head, sh - 2 - head / 2);
        dot.accept(px + 1, sh - 3 - head);
        dot.accept(px + head, sh - 3 - head);
        if (s.eyes()) {
            int ey = sh - 2 - head + Math.max(1, head / 3);
            if (depth[ey * S + Math.min(S - 1, Math.max(0, px + 2))] >= dist - 0.5) {
                im.setRGB(Math.min(S - 1, Math.max(0, px + 2)), Math.max(0, ey), 0xD6CEBA);
                im.setRGB(Math.min(S - 1, Math.max(0, px + head)), Math.max(0, ey), 0xCEC6B0);
            }
        }
    }

    private static final String[] GLYPH = {
            "111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
            "111100111001111", "111100111101111", "111001010010010", "111101111101111", "111101111001111"};

    private static void stamp(BufferedImage im, String digits) {
        int x = S - 4 * digits.length() - 4, y = S - 10;
        for (char ch : digits.toCharArray()) {
            if (ch >= '0' && ch <= '9') {
                String g = GLYPH[ch - '0'];
                for (int i = 0; i < 15; i++) if (g.charAt(i) == '1') im.setRGB(x + i % 3, y + i / 3, 0xFF8C28);
            }
            x += 4;
        }
    }

    // ------------------------------------------------------------------
    //  Entregar
    // ------------------------------------------------------------------

    private void deliver(Shot s, BufferedImage im) {
        Player p = Bukkit.getPlayer(s.who());
        World w = Bukkit.getWorld(s.world());
        if (w == null) return;
        String name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss")) + ".JPG";
        ItemStack photo;
        try {
            photo = plugin.photos().custom(w, im, name, List.of("cámara compacta"));
        } catch (java.io.IOException ex) {
            plugin.getLogger().warning("cámara: no se pudo guardar la foto (" + ex.getMessage() + ")");
            return;
        }
        if (p == null || !p.isOnline()) return;
        var left = p.getInventory().addItem(photo);
        for (ItemStack it : left.values()) p.getWorld().dropItemNaturally(p.getLocation(), it);
        p.playSound(p.getLocation(), "minecraft:item.book.page_turn", SoundCategory.PLAYERS, 0.6f, 1.2f);
    }
}
