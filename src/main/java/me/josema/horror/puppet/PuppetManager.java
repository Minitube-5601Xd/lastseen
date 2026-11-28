package me.josema.horror.puppet;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import me.josema.horror.Main;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Crea, protege y limpia todas las figuras de LASTSEEN.
 *
 * Cada entidad lleva una marca en su PersistentDataContainer. Si el servidor se cae con
 * alguna fuera, al recargarse el chunk se elimina sola (nunca quedan restos en el mundo).
 */
public final class PuppetManager implements Listener {

    private final Main plugin;
    private final NamespacedKey tag;
    private final Map<UUID, Puppet> puppets = new HashMap<>();
    private final Map<UUID, Mob> drivers = new HashMap<>();
    /** UUID de TODAS las entidades vivas de LASTSEEN (cada pieza de una silueta incluida). */
    private final java.util.Set<UUID> live = new java.util.HashSet<>();

    public PuppetManager(Main plugin) {
        this.plugin = plugin;
        this.tag = new NamespacedKey(plugin, "puppet");
    }

    public boolean isOurs(Entity e) {
        return e.getPersistentDataContainer().has(tag, PersistentDataType.STRING);
    }

    public String kindOf(Entity e) {
        return e.getPersistentDataContainer().get(tag, PersistentDataType.STRING);
    }

    public int count() { return puppets.size() + drivers.size(); }

    public int entityCount() { return live.size(); }

    /**
     * Silueta de BlockDisplays (negro puro con brillo 0, sin hitbox).
     * @param block bloque del que está "hecha" (p. ej. minecraft:black_concrete)
     */
    public Puppet spawnSilhouette(Location at, Silhouette.Proportions prop, String blockData, float viewRange, String kind) {
        return spawnSilhouette(at, prop, Silhouette.Style.solid(block(blockData, "minecraft:black_concrete")), viewRange, kind);
    }

    /** Bloque de una cadena de config, con un valor de respaldo si está mal escrito. */
    public static org.bukkit.block.data.BlockData block(String data, String fallback) {
        try {
            return Bukkit.createBlockData(data);
        } catch (IllegalArgumentException | NullPointerException ex) {
            return Bukkit.createBlockData(fallback);
        }
    }

    /** Silueta con aspecto propio (materiales por pieza, brillo, ojos). */
    public Puppet spawnSilhouette(Location at, Silhouette.Proportions prop, Silhouette.Style style, float viewRange, String kind) {
        if (at.getWorld() == null) return null;
        java.util.List<org.bukkit.entity.Display> parts = Silhouette.spawnParts(at, style, viewRange,
                d -> d.getPersistentDataContainer().set(tag, PersistentDataType.STRING, kind));
        Silhouette rig = new Silhouette(parts, prop, at.getYaw());
        Puppet p = new Puppet(plugin, rig, kind);
        puppets.put(p.id(), p);
        for (Entity e : parts) live.add(e.getUniqueId());
        return p;
    }

    // ------------------------------------------------------------------
    //  Creación
    // ------------------------------------------------------------------

    /** Un maniquí con apariencia de jugador, invisible para todos hasta que se añadan espectadores. */
    public Puppet spawnMannequin(Location at, ResolvableProfile profile, String kind) {
        World w = at.getWorld();
        if (w == null) return null;
        Mannequin m = w.spawn(at, Mannequin.class, e -> {
            e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, kind);
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setInvulnerable(true);
            e.setSilent(true);
            e.setCollidable(false);
            e.setRemoveWhenFarAway(false);
            e.setImmovable(true);
            e.setDescription(null);           // sin la etiqueta "NPC"
            e.setCustomNameVisible(false);
            if (profile != null) e.setProfile(profile);
        });
        Puppet p = new Puppet(plugin, m, kind);
        puppets.put(m.getUniqueId(), p);
        live.add(m.getUniqueId());
        return p;
    }

    /**
     * Un animal "normal" sin IA (Los Prestados). Invisible para todos salvo sus espectadores,
     * silencioso (no hace los sonidos de su especie), invulnerable y sin colisión.
     */
    public Puppet spawnAnimal(Location at, Class<? extends LivingEntity> type, String kind, double scale) {
        World w = at.getWorld();
        if (w == null) return null;
        LivingEntity a = w.spawn(at, type, e -> {
            e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, kind);
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            // NO invulnerable: Paper descarta el golpe antes del evento si lo es, y Los Prestados
            // necesitan saber que les han pegado. Todo daño se cancela igual (onDamage).
            e.setInvulnerable(false);
            e.setSilent(true);
            e.setCollidable(false);
            e.setAI(false);
            e.setGravity(false);
            e.setRemoveWhenFarAway(false);
            if (e instanceof org.bukkit.entity.Ageable ag) ag.setAdult();
            AttributeInstance s = e.getAttribute(Attribute.SCALE);
            if (s != null) s.setBaseValue(scale);
        });
        Puppet p = new Puppet(plugin, a, kind);
        puppets.put(a.getUniqueId(), p);
        live.add(a.getUniqueId());
        return p;
    }

    /**
     * Una forma con plan corporal propio (Los Prestados). Se crea OCULTA: hay que añadir espectadores.
     */
    public Puppet spawnCreature(Location at, Silhouette.Plan plan, Silhouette.Style style, float viewRange, String kind) {
        if (at.getWorld() == null) return null;
        if (style.blocks().length != plan.bodyParts())
            throw new IllegalArgumentException("el estilo tiene " + style.blocks().length + " piezas y el plan " + plan.bodyParts());
        java.util.List<org.bukkit.entity.Display> parts = Silhouette.spawnParts(at, style, viewRange,
                d -> d.getPersistentDataContainer().set(tag, PersistentDataType.STRING, kind));
        Silhouette rig = new Silhouette(parts, plan, at.getYaw());
        Puppet p = new Puppet(plugin, rig, kind);
        puppets.put(p.id(), p);
        for (Entity e : parts) live.add(e.getUniqueId());
        return p;
    }

    /**
     * Caja de golpes invisible ({@link org.bukkit.entity.Interaction}) para una figura sin cuerpo.
     * Solo la ven (y la pueden golpear) los jugadores a los que se muestre. Va marcada como nuestra:
     * se limpia sola tras un reinicio igual que el resto.
     */
    public org.bukkit.entity.Interaction spawnHitbox(Location at, float width, float height, String kind) {
        World w = at.getWorld();
        if (w == null) return null;
        org.bukkit.entity.Interaction box = w.spawn(at, org.bukkit.entity.Interaction.class, e -> {
            e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, kind);
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setInteractionWidth(width);
            e.setInteractionHeight(height);
            e.setResponsive(true);
        });
        live.add(box.getUniqueId());
        return box;
    }

    /**
     * 1.4.2 — Un corazón rosa que sube y se desvanece (texto flotante; solo lo ve {@code viewer}).
     * Se borra solo a los ~1,5 s y va marcado como nuestro (se limpia tras un reinicio).
     */
    public void heart(Location at, Player viewer) { heart(at, viewer, 28, false); }

    /**
     * @param life  ticks que dura (28 normal; más = "se queda flotando de más")
     * @param warped si al final se deforma un poco antes de desaparecer
     */
    public void heart(Location at, Player viewer, int life, boolean warped) {
        World w = at.getWorld();
        if (w == null || viewer == null) return;
        org.bukkit.entity.TextDisplay t = w.spawn(at, org.bukkit.entity.TextDisplay.class, e -> {
            e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, "heart");
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.text(net.kyori.adventure.text.Component.text("❤", net.kyori.adventure.text.format.TextColor.color(0xFF7EB6)));
            e.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
            e.setDefaultBackground(false);
            e.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
            e.setShadowed(false);
            e.setBrightness(new org.bukkit.entity.Display.Brightness(15, 15));
            // empieza grande (el texto de un TextDisplay es diminuto a escala 1) y sube encogiendo un poco
            e.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0, 0, 0),
                    new org.joml.Quaternionf(), new org.joml.Vector3f(2.6f, 2.6f, 2.6f), new org.joml.Quaternionf()));
        });
        live.add(t.getUniqueId());
        viewer.showEntity(plugin, t);
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!t.isValid()) return;
            t.setInterpolationDelay(0);
            t.setInterpolationDuration(24);
            t.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0, 0.9f, 0),
                    new org.joml.Quaternionf(), new org.joml.Vector3f(1.7f, 1.7f, 1.7f), new org.joml.Quaternionf()));
        }, 2L);
        if (warped) {
            org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!t.isValid()) return;
                t.setInterpolationDelay(0);
                t.setInterpolationDuration(10);
                t.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(0.05f, 1.0f, 0),
                        new org.joml.Quaternionf().rotateZ(0.35f), new org.joml.Vector3f(2.3f, 0.9f, 1.7f), new org.joml.Quaternionf()));
            }, Math.max(4L, life - 12L));
        }
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
            live.remove(t.getUniqueId());
            if (t.isValid()) t.remove();
        }, Math.max(10L, life));
        // y el corazón de vainilla (el de criar animales): este siempre se ve
        try {
            viewer.spawnParticle(org.bukkit.Particle.HEART, at, 2, 0.25, 0.15, 0.25, 0);
        } catch (IllegalArgumentException ex) {
            // si una versión futura le pide datos al corazón, se queda solo el de texto
        }
    }

    /** 1.4.2 — La placa negra de la cara borrada ({@link Puppet#faceMask}). Oculta por defecto. */
    public org.bukkit.entity.BlockDisplay spawnMask(Location at) {
        World w = at.getWorld();
        if (w == null) return null;
        org.bukkit.entity.BlockDisplay d = w.spawn(at, org.bukkit.entity.BlockDisplay.class, e -> {
            e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, "mask");
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setBlock(org.bukkit.Material.BLACK_CONCRETE.createBlockData());
            e.setBrightness(new org.bukkit.entity.Display.Brightness(0, 0));
            e.setTeleportDuration(1);
            e.setViewRange(1.5f);
        });
        live.add(d.getUniqueId());
        return d;
    }

    public void removeHitbox(org.bukkit.entity.Interaction box) {
        if (box == null) return;
        onUse.remove(box.getUniqueId());
        onHit.remove(box.getUniqueId());
        live.remove(box.getUniqueId());
        if (box.isValid()) box.remove();
    }

    /** Qué hacer cuando un jugador golpea una de nuestras entidades vivas (el daño se cancela igual). */
    private final Map<UUID, java.util.function.Consumer<Player>> onHit = new HashMap<>();

    /** 1.5: el daño del último golpe que se ha pasado a un manejador onHit (para {@link Wounds}). */
    private double lastDamage;
    public double lastDamage() { return lastDamage; }

    public void onHit(Entity e, java.util.function.Consumer<Player> handler) {
        if (handler == null) onHit.remove(e.getUniqueId());
        else onHit.put(e.getUniqueId(), handler);
    }

    /** Un aldeano quieto (El Último Residente). */
    public Puppet spawnVillager(Location at, String kind, double scale) {
        World w = at.getWorld();
        if (w == null) return null;
        Villager v = w.spawn(at, Villager.class, e -> {
            e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, kind);
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setInvulnerable(true);
            e.setSilent(true);
            e.setCollidable(false);
            e.setAI(false);
            e.setRemoveWhenFarAway(false);
            try {
                e.setProfession(Villager.Profession.NITWIT);
            } catch (Exception ignored) {
                // si la profesión no existe en esta versión, se queda la que tenga
            }
            AttributeInstance s = e.getAttribute(Attribute.SCALE);
            if (s != null) s.setBaseValue(scale);
        });
        Puppet p = new Puppet(plugin, v, kind);
        puppets.put(v.getUniqueId(), p);
        live.add(v.getUniqueId());
        return p;
    }

    /**
     * "Conductor": un zombi invisible para TODOS que solo sirve para calcular rutas
     * (pathfinding de Paper). La figura visible le sigue. No ataca (sin objetivos de IA),
     * no abre ni rompe puertas, no arde, no se transforma y nunca se guarda.
     */
    public Mob spawnDriver(Location at, double speed) {
        World w = at.getWorld();
        if (w == null) return null;
        Zombie z = w.spawn(at, Zombie.class, e -> {
            e.getPersistentDataContainer().set(tag, PersistentDataType.STRING, "driver");
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.setInvulnerable(true);
            e.setSilent(true);
            e.setCollidable(false);
            e.setInvisible(true);
            e.setCanPickupItems(false);
            e.setRemoveWhenFarAway(false);
            e.setAdult();
            e.setShouldBurnInDay(false);
            e.setCanBreakDoors(false);
            if (e.getEquipment() != null) e.getEquipment().clear();
            AttributeInstance s = e.getAttribute(Attribute.MOVEMENT_SPEED);
            if (s != null) s.setBaseValue(speed);
        });
        Bukkit.getMobGoals().removeAllGoals(z);
        z.setTarget(null);
        drivers.put(z.getUniqueId(), z);
        live.add(z.getUniqueId());
        return z;
    }

    public void removeDriver(Mob driver) {
        if (driver == null) return;
        drivers.remove(driver.getUniqueId());
        live.remove(driver.getUniqueId());
        if (driver.isValid()) driver.remove();
    }

    void forget(Puppet p) {
        puppets.remove(p.id());
        if (p.rig() != null) {
            for (Entity e : p.rig().parts()) live.remove(e.getUniqueId());
        } else if (p.body() != null) {
            live.remove(p.body().getUniqueId());
            onHit.remove(p.body().getUniqueId());
        }
    }

    // ------------------------------------------------------------------
    //  Limpieza
    // ------------------------------------------------------------------

    public void removeAll() {
        onHit.clear();
        onUse.clear();
        for (Puppet p : new ArrayList<>(puppets.values())) p.remove();
        puppets.clear();
        for (Mob m : new ArrayList<>(drivers.values())) if (m.isValid()) m.remove();
        drivers.clear();
        live.clear();
    }

    public void removeIn(World w) {
        for (Puppet p : new ArrayList<>(puppets.values())) if (p.world() == w) p.remove();
        for (Mob m : new ArrayList<>(drivers.values())) {
            if (m.getWorld() == w) removeDriver(m);
        }
    }

    /** Borra restos marcados en chunks cargados (por si el servidor se cayó). */
    public int sweep() {
        int n = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (isOurs(e) && !live.contains(e.getUniqueId())) {
                    e.remove();
                    n++;
                }
            }
        }
        return n;
    }

    public List<Puppet> all() { return List.copyOf(puppets.values()); }

    // ------------------------------------------------------------------
    //  Protección
    // ------------------------------------------------------------------

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) {
            if (isOurs(en) && !live.contains(en.getUniqueId())) {
                en.remove();
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!isOurs(e.getEntity())) return;
        e.setCancelled(true);
        if (e instanceof EntityDamageByEntityEvent by) {
            java.util.function.Consumer<Player> h = onHit.get(e.getEntity().getUniqueId());
            Player attacker = by.getDamager() instanceof Player pl ? pl
                    : by.getDamager() instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Player pl2 ? pl2 : null;
            if (h != null && attacker != null) {
                lastDamage = by.getDamage();
                try {
                    h.accept(attacker);
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("error al reaccionar a un golpe: " + ex);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamageBy(EntityDamageByEntityEvent e) {
        // El conductor nunca hace daño (el daño, si lo hay, lo aplica el encuentro a propósito).
        if (drivers.containsKey(e.getDamager().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (isOurs(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (isOurs(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent e) {
        if (isOurs(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (isOurs(e.getEntity())) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (!isOurs(e.getRightClicked())) return;
        e.setCancelled(true);
        // 1.4.2: clic derecho (solo mano principal) sobre una caja de golpes con manejador
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        java.util.function.Consumer<Player> h = onUse.get(e.getRightClicked().getUniqueId());
        if (h != null) {
            try {
                h.accept(e.getPlayer());
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("error al reaccionar a un clic: " + ex);
            }
        }
    }

    /** Qué hacer cuando un jugador hace clic derecho en una de nuestras entidades (se cancela igual). */
    private final Map<UUID, java.util.function.Consumer<Player>> onUse = new HashMap<>();

    public void onUse(Entity e, java.util.function.Consumer<Player> handler) {
        if (handler == null) onUse.remove(e.getUniqueId());
        else onUse.put(e.getUniqueId(), handler);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractAt(PlayerInteractAtEntityEvent e) {
        if (isOurs(e.getRightClicked())) e.setCancelled(true);
    }
}
