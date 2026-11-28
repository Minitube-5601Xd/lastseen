package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Skins;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * EL DOBLE (Stand-In). Reconstrucción incompleta de un jugador: cuando el guardado se corrompió
 * el 19/11/2016, el servidor intentó rehacer a los que estaban conectados con lo que tenía
 * (skin, nombre, forma de moverse). Ahora lo hace con cualquiera que juegue aquí. Cuanto más
 * se aleja de los datos originales, peor imita; los más deteriorados atacan a quien los mira.
 * No obedecen a THEPROOFERIA.
 *
 * Tiene la skin, el nombre y el equipo de un jugador que está conectado
 * AHORA MISMO... pero en otro sitio. Pasivo: su único propósito es la duda.
 * "Oye, ¿estás en el lago?" "No, estoy en la mina."
 *
 *  distant    quieto a lo lejos, mirándote
 *  walk-away  camina despacio en dirección contraria; nunca se gira
 *  at-home    de pie fuera de la casa (cama) del jugador copiado, mirando la puerta
 *  sneak      agachado, medio escondido, sin moverse
 *  gaze       (prueba) quieto; te mira antes de que tú le mires, y no aparta la vista
 *  hostile    (rarísimo) deja de fingir. Ver HostileSession.
 *
 * Mientras finge, su cabeza imita la del jugador real en tiempo real (mira hacia donde él
 * mira), y a veces se vuelve hacia donde está el original. Cuando te acercas, la cabeza se
 * gira hacia ti despacio, con retraso, mientras el cuerpo sigue donde estaba.
 */
public final class StandIn extends Encounter {

    private static final List<String> VARIANTS = List.of("distant", "walk-away", "at-home", "sneak", "gaze", "hostile");

    public StandIn(Main plugin) {
        super(plugin, "stand-in", Category.ENTITY);
    }

    @Override public String describe() { return "reconstrucción de un jugador conectado, donde él no está; los deteriorados atacan"; }
    @Override protected double defaultWeight() { return 1.0; }
    @Override protected long defaultCooldownSeconds() { return 2700; }
    @Override protected long defaultGlobalCooldownSeconds() { return 600; }
    @Override protected int defaultMinStage() { return 2; }
    @Override public List<String> variants() { return VARIANTS; }

    @Override
    public boolean available(Player p, PlayerData d) {
        return !p.isFlying() && !p.isInsideVehicle() && copyTarget(p, false) != null;
    }

    /** Un jugador al que copiar: conectado y lejos del que lo va a ver (o en otro mundo). */
    private Player copyTarget(Player viewer, boolean force) {
        List<Player> options = new ArrayList<>();
        double far = num("min-distance-from-original", 90);
        for (Player o : viewer.getServer().getOnlinePlayers()) {
            if (o.equals(viewer) || o.getGameMode() == GameMode.SPECTATOR) continue;
            if (o.getWorld() != viewer.getWorld() || o.getLocation().distance(viewer.getLocation()) >= far) options.add(o);
        }
        if (options.isEmpty() && (force || bool("allow-self-copy", false))) return viewer;
        if (options.isEmpty()) return null;
        Collections.shuffle(options);
        return options.get(0);
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        Player original = copyTarget(p, force);
        if (original == null) return Result.fail("no hay otro jugador conectado lejos al que copiar");
        String v = pickVariant(variant, VARIANTS, 3.0, 2.0, 1.5, 1.0, 0.0, 0.0);
        if (v == null) return Result.fail("variante desconocida: " + variant);
        boolean hostile = v.equals("hostile");
        if (!hostile && variant == null && bool("hostile.enabled", true)
                && !d.onCooldown("stand-in-hostile", System.currentTimeMillis())
                && chance() < num("hostile.chance", 0.05) * stageChance(p, integer("hostile.min-stage", 4)) * plugin.events().rareScale()) {
            hostile = true;
        }
        if (hostile) {
            if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR) return Result.fail("el jugador está en espectador");
            d.cooldowns.put("stand-in-hostile", System.currentTimeMillis() + (long) (cfg().getLong(path() + "hostile.cooldown-seconds", 14400) * 1000L * plugin.events().cooldownScale()));
            v = "distant";
        }
        if (v.equals("gaze")) v = "distant";

        double min = num("min-distance", 26), max = num("max-distance", 50);
        Location spot = null;
        if (v.equals("at-home")) {
            Location bed = original.getRespawnLocation();
            if (bed == null || bed.getWorld() != p.getWorld() || bed.distance(p.getLocation()) > 80) {
                if (variant != null && !force) return Result.fail(original.getName() + " no tiene cama cerca");
                v = "distant";
            } else {
                spot = nearHome(p, bed);
                if (spot == null) v = "distant";
            }
        }
        if (spot == null && v.equals("walk-away")) {
            // Delante pero fuera de pantalla (a un lado), para que al girarse lo vea alejándose.
            spot = Spots.ground(p, min * 0.8, max * 0.8, true, true, 60);
        }
        if (spot == null) spot = Spots.ground(p, min, max, true, !force, 80);
        if (spot == null) return Result.fail("no hay sitio visible y fuera de la vista a " + (int) min + "-" + (int) max + " bloques");
        if (original != p && original.getWorld() == spot.getWorld()
                && original.getLocation().distance(spot) < num("min-distance-from-original", 90) && !force) {
            return Result.fail("el original está demasiado cerca del sitio");
        }

        Puppet body = plugin.puppets().spawnMannequin(spot, Skins.copyOf(original), "stand-in");
        if (body == null) return Result.fail("no se pudo crear la entidad");
        body.addViewer(p);
        if (bool("copy-equipment", true)) copyEquipment(original, body);
        if (hostile || chance() < num("nametag-chance", 0.6)) body.showName(Component.text(original.getName()));
        if (v.equals("sneak")) body.sneak(true);
        if (v.equals("walk-away")) {
            body.rotate(LocationUtils.yawTo(p.getLocation(), spot), 0f);
        } else if (v.equals("at-home")) {
            body.face(original.getRespawnLocation());
        } else {
            body.face(p.getEyeLocation());
        }
        if (hostile) {
            plugin.sessions().add(new HostileSession(p, body, original));
            return Result.ok("HOSTIL copiando a " + original.getName() + " a " + (int) spot.distance(p.getLocation()) + " bloques");
        }
        plugin.sessions().add(new StandInSession(p, body, v, original, "gaze".equalsIgnoreCase(variant)));
        return Result.ok(v + " copiando a " + original.getName() + " a " + (int) spot.distance(p.getLocation()) + " bloques");
    }

    private Location nearHome(Player p, Location bed) {
        for (int i = 0; i < 40; i++) {
            double ang = Math.random() * Math.PI * 2;
            Location at = bed.clone().add(Math.cos(ang) * 5, 0, Math.sin(ang) * 5);
            Location g = LocationUtils.ground(bed.getWorld(), at.getBlockX(), at.getBlockZ(), bed.getBlockY(), 3, 4);
            if (g == null) continue;
            if (g.getBlock().getLightFromSky() < 10) continue; // fuera, no dentro
            if (!Sight.hiddenFrom(p, g)) continue;
            return g;
        }
        return null;
    }

    static void copyEquipment(Player from, Puppet to) {
        EntityEquipment eq = to.body().getEquipment();
        if (eq == null) return;
        PlayerInventory inv = from.getInventory();
        eq.setHelmet(clone(inv.getHelmet()));
        eq.setChestplate(clone(inv.getChestplate()));
        eq.setLeggings(clone(inv.getLeggings()));
        eq.setBoots(clone(inv.getBoots()));
        eq.setItemInMainHand(clone(inv.getItemInMainHand()));
    }

    private static ItemStack clone(ItemStack i) { return i == null ? null : i.clone(); }

    private me.josema.horror.puppet.Gaze gaze() {
        return me.josema.horror.puppet.Gaze.of(cfg().getConfigurationSection("gaze"), cfg().getConfigurationSection(path() + "gaze"));
    }

    /** Copia la mirada del jugador real (hacia donde mira él, ahora mismo). */
    private static void mirror(Puppet body, Player original) {
        Location o = original.getEyeLocation();
        Location target = body.eyeLocation().add(o.getDirection().multiply(10));
        body.turnTowards(target, 6f, true);
    }

    private final class StandInSession extends PuppetSession {
        private final String variant;
        private final Player original;
        private final me.josema.horror.puppet.Gaze gaze = gaze();
        private final boolean forceGaze;
        private Vector walkDir;
        private int mode; // 0 imitando, 1 mira hacia el original, 2 te mira
        private int modeTimer;

        StandInSession(Player p, Puppet body, String variant, Player original, boolean forceGaze) {
            super(StandIn.this.plugin, p, "stand-in:" + variant, body);
            this.variant = variant;
            this.original = original;
            this.forceGaze = forceGaze;
            this.maxLife = integer("max-lifetime-seconds", 90) * 20;
            this.noticeTicks = 20;
            if (variant.equals("walk-away")) {
                walkDir = body.location().toVector().subtract(p.getLocation().toVector()).setY(0).normalize();
            }
            if (forceGaze) mode = 2;
        }

        @Override
        public String status() { return "modo=" + (mode == 0 ? "imitando" : mode == 1 ? "mira al original" : "te mira") + " mirada=" + gaze.mode(); }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (dist < num("approach-distance", 20) && !forceGaze) leave();
            if (variant.equals("walk-away")) {
                Location dest = puppet.location().add(walkDir.clone().multiply(2));
                if (!puppet.step(dest, num("walk-speed", 0.1), null)) leave();
                return true;
            }
            // Te nota ANTES de que tú le notes: depende de la distancia, no de si le miras.
            if (mode != 2 && dist < num("gaze.notice-distance", 34) && chance() < num("gaze.notice-chance", 0.02)) {
                mode = 2;
                gaze.set(chance() < 0.5 ? me.josema.horror.puppet.Gaze.Mode.TRACK : me.josema.horror.puppet.Gaze.Mode.LOCK);
            }
            if (mode == 0 && ++modeTimer > 120 && chance() < 0.01 && original != p && original.isOnline()
                    && original.getWorld() == world) {
                mode = 1; // se vuelve hacia donde está el de verdad
                modeTimer = 0;
            }
            switch (mode) {
                case 0 -> {
                    if (original.isOnline()) mirror(puppet, original);
                    puppet.sneak(original.isOnline() && original.isSneaking());
                }
                case 1 -> {
                    puppet.turnTowards(original.getEyeLocation(), 1.5f, true);
                    if (++modeTimer > 100) {
                        mode = 0;
                        modeTimer = 0;
                    }
                }
                default -> gaze.tick(puppet, p);
            }
            // Cuando ya lo has visto un buen rato y apartas la vista, se va.
            int hold = mode == 2 ? integer("gaze.hold-ticks", 160) : 60;
            if (noticed && totalSeen > hold && !seen) leave();
            return true;
        }
    }

    /**
     * EL SUPLENTE QUE DEJA DE FINGIR.
     *
     * 1. Imita al jugador real (cabeza, agacharse). Todo normal.
     * 2. Lo has visto. Se te queda mirando. Deja de copiar al original.
     * 3. El cuerpo se gira hacia ti despacio; la cabeza no se mueve de ti.
     * 4. Hace algo que el original nunca hizo (agacharse y levantarse, levantar el brazo).
     * 5. Camina hacia ti. Si sigues ahí, te persigue (andando, con ruta). Puede hacer daño.
     * Límites: pocos golpes, se cansa, te pierde si rompes la línea de visión, se va solo.
     * Solo empieza si TÚ te das cuenta: si te acercas o le miras demasiado rato.
     */
    private final class HostileSession extends PuppetSession {
        private final Player original;
        private final me.josema.horror.puppet.Chaser chaser;
        private final me.josema.horror.puppet.Gaze gaze = gaze();
        private int phase;
        private int timer;
        private int action;

        HostileSession(Player p, Puppet body, Player original) {
            super(StandIn.this.plugin, p, "stand-in:hostile", body);
            this.original = original;
            this.chaser = new me.josema.horror.puppet.Chaser(plugin, body, p, "stand-in", cfg().getConfigurationSection(path() + "hostile"));
            this.maxLife = integer("hostile.max-lifetime-seconds", 120) * 20;
            this.leaveTimeout = 200;
            this.noticeTicks = 15;
            this.maxDistance = 96;
        }

        @Override
        public String status() { return "fase=" + phase + " " + chaser.status(); }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            timer++;
            switch (phase) {
                case 0 -> { // finge
                    if (original.isOnline() && original != p) mirror(puppet, original);
                    else gaze.tick(puppet, p);
                    boolean recognised = noticed && (totalSeen > integer("hostile.recognise-seen-ticks", 80)
                            || dist < num("hostile.recognise-distance", 24));
                    if (recognised) next(1);
                    if (timer > 900) leave(); // nadie se dio cuenta: se queda en un avistamiento normal
                }
                case 1 -> { // te mira. ya no copia.
                    puppet.sneak(false);
                    gaze.set(me.josema.horror.puppet.Gaze.Mode.LOCK);
                    gaze.tick(puppet, p);
                    if (timer > integer("hostile.stare-ticks", 60)) next(2);
                }
                case 2 -> { // el cuerpo se gira; la cabeza sigue fija en ti
                    puppet.turnTowards(p.getEyeLocation(), 1.2f, false);
                    if (timer > 70) next(3);
                }
                case 3 -> { // algo que el real nunca hizo
                    if (timer % 8 == 0 && action < 6) {
                        action++;
                        if (action % 2 == 1) puppet.sneak(true);
                        else puppet.sneak(false);
                        if (action == 5) puppet.swing();
                    }
                    puppet.face(p.getEyeLocation());
                    if (timer > 60) {
                        chaser.setPassive(true);
                        chaser.setSpeed(num("hostile.approach-speed", 0.09));
                        next(4);
                    }
                }
                case 4 -> { // se acerca
                    me.josema.horror.puppet.Chaser.State st = chaser.tick();
                    if (dist < num("hostile.pursue-distance", 14) || timer > 200) {
                        chaser.setPassive(false);
                        chaser.setSpeed(num("hostile.move-speed", 0.21));
                        if (plugin.story().storyFlags.add("standin-turned")) plugin.story().markDirty();
                        next(5);
                    }
                    if (st == me.josema.horror.puppet.Chaser.State.RETREAT || st == me.josema.horror.puppet.Chaser.State.DONE) next(6);
                }
                case 5 -> { // persecución
                    me.josema.horror.puppet.Chaser.State st = chaser.tick();
                    if (timer > integer("hostile.pursuit-seconds", 20) * 20
                            || st == me.josema.horror.puppet.Chaser.State.RETREAT || st == me.josema.horror.puppet.Chaser.State.DONE) {
                        plugin.debug("suplente hostil termina: " + (timer > 400 ? "tiempo" : chaser.endReason()));
                        next(6);
                    }
                }
                default -> { // se para, te mira, y se va cuando no mires
                    puppet.turnTowards(p.getEyeLocation(), 4f, false);
                    if (timer > 40) leave();
                }
            }
            return true;
        }

        private void next(int ph) {
            phase = ph;
            timer = 0;
        }

        @Override
        protected void onEnd() { chaser.cleanup(); }
    }
}
