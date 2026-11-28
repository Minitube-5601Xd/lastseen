package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.puppet.Chaser;
import me.josema.horror.puppet.Forms;
import me.josema.horror.puppet.Forms.Species;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.PuppetManager;
import me.josema.horror.puppet.Silhouette;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Cow;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sheep;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * LOS PRESTADOS. Animales reconstruidos a partir de registros incompletos.
 *
 * Cuando el mundo se corrompió el 19/11/2016, muchas entidades se perdieron y el servidor las
 * "rellenó" con lo que tenía a mano. Parecen vacas, ovejas o cerdos normales. No hacen ruido.
 * Miran demasiado. Por dentro, cada especie se rellenó de una forma distinta (ver {@link Forms}).
 *
 *  watch    quieto entre los árboles, con la cabeza girada hacia ti. No deja de mirarte.
 *  follow   te sigue de lejos, sin sonidos, y solo se mueve cuando no miras
 *  wrong    un poco demasiado grande. Anda hacia atrás.
 *  reveal   (rara) se despliega en su forma de verdad, te mira y casi siempre se vuelve a plegar
 *           y deja de estar. A veces viene a por ti.
 *
 * 1.3.1 — si le PEGAS (en cualquier variante) o te le echas encima, se transforma y es hostil:
 *   1. convulsión (12 ticks): el animal se queda rígido, la cabeza se te clava de golpe, crujidos;
 *   2. el cambio: en el mismo tick se oculta el animal y aparece su forma, PLEGADA con el tamaño
 *      del animal (sin saltos, sin duplicados: el animal se borra y la forma pasa a ser la figura
 *      de la sesión);
 *   3. se despliega en ~24 ticks, interpolado, y abre los ojos;
 *   4. caza con su propia forma de andar y su propio ataque (embestida / caída / mordiscos);
 *   5. se le puede repeler a golpes (caja de golpes invisible) o perderle de vista: se pliega y
 *      se deshace. Si te mata, si te vas, si cambias de mundo o se apaga el plugin, todo se limpia.
 */
public final class Borrowed extends Encounter {

    private static final List<String> VARIANTS = List.of("watch", "follow", "wrong", "reveal");

    public Borrowed(Main plugin) {
        super(plugin, "borrowed", Category.ENTITY);
    }

    @Override public String describe() { return "animales que no son animales: miran demasiado, te siguen sin ruido; si les pegas, se despliegan"; }
    @Override protected double defaultWeight() { return 0.5; }
    @Override protected long defaultCooldownSeconds() { return 2400; }
    @Override protected long defaultGlobalCooldownSeconds() { return 600; }
    @Override protected int defaultMinStage() { return 2; }
    @Override public boolean intense() { return true; }
    @Override public List<String> variants() { return VARIANTS; }

    @Override
    public boolean available(Player p, PlayerData d) {
        return p.getWorld().getEnvironment() == World.Environment.NORMAL && !LocationUtils.isUnderground(p)
                && !LocationUtils.isIndoors(p) && !p.isFlying() && !p.isGliding() && !p.isInsideVehicle();
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        if (!force && !available(p, d)) return Result.fail("hay que estar al aire libre, en el mundo normal");
        // variantes de prueba: reveal-hostile, y cow|sheep|pig tras dos puntos (reveal-hostile:sheep)
        Species forced = null;
        if (variant != null && variant.contains(":")) {
            String[] sp = variant.split(":", 2);
            variant = sp[0];
            forced = species(sp[1]);
            if (forced == null) return Result.fail("especie desconocida: " + sp[1] + " (usa cow|sheep|pig)");
        }
        boolean forceHostile = "reveal-hostile".equalsIgnoreCase(variant);
        if (forceHostile) variant = "reveal";
        String v = pickVariant(variant, VARIANTS, 3.0, 2.0, 1.5, 0.0);
        if (v == null) return Result.fail("variante desconocida: " + variant + " (usa " + String.join("|", VARIANTS) + "|reveal-hostile[:cow|sheep|pig])");
        // reveal no sale por peso: tiene su propia probabilidad y etapa
        if (variant == null
                && chance() < num("reveal.chance", 0.12) * stageChance(p, integer("reveal.min-stage", 4)) * plugin.events().rareScale()) v = "reveal";

        Species kind = forced != null ? forced : pickKind();
        double min = num(v + ".min-distance", v.equals("follow") ? 16 : 18), max = num(v + ".max-distance", 38);
        Location g = Spots.ground(p, min, max, true, !force, 60);
        if (g == null && force) g = Spots.ground(p, Math.max(8, min * 0.6), max * 1.3, false, false, 80);
        if (g == null) return Result.fail("no hay suelo libre a " + (int) min + "-" + (int) max + " bloques (ni agua ni hojas)");
        g.setYaw((float) (Math.random() * 360 - 180));
        double scale = v.equals("wrong") ? num("wrong.scale", 1.35) : 1.0;
        Puppet animal = plugin.puppets().spawnAnimal(g, entityOf(kind), "borrowed", scale);
        if (animal == null) return Result.fail("no se pudo crear el animal (¿mundo descargándose?)");
        if (animal.body() instanceof Sheep s) s.setColor(org.bukkit.DyeColor.WHITE);
        animal.addViewer(p);
        boolean hostile = forceHostile || (v.equals("reveal") && bool("reveal.hostile.enabled", true)
                && chance() < num("reveal.hostile.chance", 0.25) * plugin.events().rareScale());
        BorrowedSession s = new BorrowedSession(p, animal, kind, v, hostile);
        plugin.sessions().add(s);
        return Result.ok(v + (hostile ? " (hostil)" : "") + " · " + formName(kind) + " a " + (int) g.distance(p.getLocation())
                + " bloques" + (v.equals("reveal") ? "" : " · pégale para provocarlo"));
    }

    // ------------------------------------------------------------------

    static Species species(String s) {
        if (s == null) return null;
        try {
            return Species.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Class<? extends LivingEntity> entityOf(Species s) {
        return switch (s) {
            case COW -> Cow.class;
            case SHEEP -> Sheep.class;
            case PIG -> Pig.class;
        };
    }

    private static String formName(Species s) {
        return switch (s) {
            case COW -> "la Res (vaca)";
            case SHEEP -> "el Vellón (oveja)";
            case PIG -> "el Cebado (cerdo)";
        };
    }

    private static String sp(Species s) { return s.name().toLowerCase(Locale.ROOT); }

    private Species pickKind() {
        List<String> l = list("animals");
        if (l.isEmpty()) l = List.of("cow", "sheep", "pig");
        Species s = species(l.get(ThreadLocalRandom.current().nextInt(l.size())));
        return s == null ? Species.COW : s;
    }

    private ConfigurationSection formCfg(Species s) {
        return cfg().getConfigurationSection(path() + "forms." + sp(s));
    }

    private double formNum(Species s, String key, double def) {
        return cfg().getDouble(path() + "forms." + sp(s) + "." + key, def);
    }

    /** La forma verdadera. Se crea OCULTA y PLEGADA (tamaño de animal), mirando hacia {@code yaw}. */
    private Puppet spawnForm(Location at, Species s, float yaw) {
        String[] defs = Forms.defaultBlocks(s);
        List<String> custom = cfg().getStringList(path() + "forms." + sp(s) + ".blocks");
        BlockData[] blocks = new BlockData[defs.length];
        for (int i = 0; i < defs.length; i++) {
            String want = i < custom.size() ? custom.get(i) : defs[i];
            blocks[i] = PuppetManager.block(want, defs[i]);
        }
        Silhouette.Style style = new Silhouette.Style(blocks, null, true,
                PuppetManager.block(str("eye-block", "minecraft:white_concrete"), "minecraft:white_concrete"));
        Location l = at.clone();
        l.setYaw(yaw);
        Puppet form = plugin.puppets().spawnCreature(l, Forms.plan(s), style, (float) num("view-range", 2.0), "borrowed");
        if (form != null) {
            form.unfold(0f, 1);
            form.eyes(false);
            form.setHeadLimit((float) formNum(s, "head-limit", 180));
            form.setMaxBodyTurn((float) formNum(s, "body-turn", s == Species.SHEEP ? 180 : s == Species.COW ? 6 : 14));
        }
        return form;
    }

    /** Gira la cabeza del animal hacia el jugador, con el cuerpo quieto (hasta donde deja el juego). */
    private static void stare(Puppet a, Player p, float maxStep) {
        LivingEntity e = a.body();
        if (e == null) return;
        float by = e.getBodyYaw();
        float want = LocationUtils.yawTo(a.eyeLocation(), p.getEyeLocation());
        float cur = e.getLocation().getYaw();
        float d = LocationUtils.wrap(want - cur);
        float yaw = cur + Math.max(-maxStep, Math.min(maxStep, d));
        e.setRotation(yaw, Math.max(-40f, Math.min(40f, LocationUtils.pitchTo(a.eyeLocation(), p.getEyeLocation()))));
        e.setBodyYaw(by);
    }

    // ------------------------------------------------------------------

    private enum Phase { ANIMAL, CONVULSE, UNFOLD, STAND, HUNT, FOLD }

    /**
     * Una sola sesión para todo: el animal (watch/follow/wrong/reveal) y, si hace falta, su forma.
     * Tras el cambio la forma pasa a ser {@code puppet} y el animal se borra: nunca hay dos.
     */
    private final class BorrowedSession extends PuppetSession {
        private final Species kind;
        private final String mode;
        private boolean hostile;

        private Phase phase = Phase.ANIMAL;
        private int timer;
        private Player provokedBy;
        private boolean provoked;

        // modo wrong
        private Vector wrongDir;
        private float wrongFacing;
        // modo watch
        private int after;

        // forma
        private Puppet form;
        private Chaser chaser;
        private Interaction hitbox;
        private long lastAttackSeen;
        private int hp;
        private int lastHits;
        private int chargeArm;
        private String endWhy = "";

        BorrowedSession(Player p, Puppet animal, Species kind, String mode, boolean hostile) {
            super(Borrowed.this.plugin, p, "borrowed:" + mode + ":" + sp(kind) + (hostile ? "+hostil" : ""), animal);
            this.kind = kind;
            this.mode = mode;
            this.hostile = hostile;
            this.maxLife = (mode.equals("follow") ? integer("follow.max-seconds", 150) : integer("max-lifetime-seconds", 120)) * 20;
            this.noticeTicks = 20;
            this.leaveTimeout = 160;
            if (mode.equals("wrong")) {
                Vector toP = p.getLocation().toVector().subtract(animal.location().toVector()).setY(0);
                Vector side = new Vector(-toP.getZ(), 0, toP.getX());
                wrongDir = side.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : side.normalize().multiply(Math.random() < 0.5 ? 1 : -1);
                wrongFacing = LocationUtils.yawTo(animal.location(), animal.location().subtract(wrongDir));
            }
            // Si le pegan, se transforma (el daño ya lo cancela PuppetManager).
            if (animal.body() != null && bool("provoke.enabled", true)) {
                plugin.puppets().onHit(animal.body(), attacker -> {
                    if (phase == Phase.ANIMAL && attacker.getUniqueId().equals(owner)) {
                        provoked = true;
                        provokedBy = attacker;
                    }
                });
            }
        }

        @Override protected String memoryType() { return "borrowed"; }

        @Override
        public String status() {
            return formName(kind) + " · " + mode + " · fase=" + phase.name().toLowerCase(Locale.ROOT)
                    + (hostile ? " · hostil" : "") + (form != null ? " · unfold=" + String.format(Locale.ROOT, "%.2f", form.rig().unfold()) : "")
                    + (chaser != null ? " · " + chaser.status() : "") + (hp > 0 ? " · aguante=" + hp : "")
                    + (endWhy.isEmpty() ? "" : " · " + endWhy);
        }

        private boolean tooClose(Player p) {
            return LocationUtils.flatDistance(p.getLocation(), puppet.location()) < num("approach-distance", 9);
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            timer++;
            switch (phase) {
                case ANIMAL -> animal(p, seen);
                case CONVULSE -> convulse(p);
                case UNFOLD -> unfoldStep(p);
                case STAND -> stand(p);
                case HUNT -> hunt(p);
                case FOLD -> fold();
            }
            return true;
        }

        // ---- 0. animal ----

        private void animal(Player p, boolean seen) {
            if (provoked) {
                hostile = true;
                beginTransform(provokedBy != null ? provokedBy : p, "le pegaste");
                return;
            }
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            // "amenaza seria": te le echas encima mirándole
            if (seen && dist < num("provoke.threat-distance", 4.0) && chance() < num("provoke.threat-chance", 0.5)) {
                hostile = hostile || chance() < num("provoke.threat-hostile-chance", 0.6);
                beginTransform(p, "te le echaste encima");
                return;
            }
            switch (mode) {
                case "watch" -> {
                    stare(puppet, p, (float) num("watch.head-speed", 1.5));
                    if (noticed) after++;
                    if (tooClose(p) || after > integer("watch.stare-ticks", 260) || (noticed && !seen && after > 60)) leave();
                }
                case "follow" -> {
                    if (seen) {
                        stare(puppet, p, 2f);   // le pillas: se queda quieto, mirándote
                    } else if (dist > num("follow.keep-distance", 14)) {
                        if (!puppet.step(p.getLocation(), num("follow.speed", 0.14), null)) leave();
                    }
                    if (tooClose(p) || (noticed && totalSeen > integer("follow.seen-ticks", 160))) leave();
                }
                case "wrong" -> {
                    Location dest = puppet.location().add(wrongDir.clone().multiply(2));
                    Location before = puppet.location();
                    if (!puppet.step(dest, num("wrong.speed", 0.05), null)) leave();
                    LivingEntity e = puppet.body();
                    if (noticed && seenTicks > 40) stare(puppet, p, 3f);
                    else e.setRotation(wrongFacing, 0f);
                    e.setBodyYaw(wrongFacing);
                    if (before.distanceSquared(puppet.location()) < 1.0E-6) leave();
                    if (tooClose(p) || (noticed && totalSeen > 200)) leave();
                }
                default -> { // reveal
                    stare(puppet, p, 1.2f);
                    // 1.5: solo se transforma cerca (~20 bloques): de lejos es una vaca que te mira, y ya
                    boolean ready = noticed && seenTicks > integer("reveal.seen-ticks", 50)
                            && dist < Math.min(num("reveal.max-distance", 34), num("reveal.transform-distance", 20));
                    if (ready || (dist < num("reveal.trigger-distance", 12) && seen)) beginTransform(p, "le miraste demasiado");
                    else if (tooClose(p)) leave();
                }
            }
        }

        private void beginTransform(Player p, String why) {
            endWhy = why;
            stay();
            maxLife = age + 20 * 60;   // la transformación y la caza tienen sus propios límites
            plugin.puppets().onHit(puppet.body(), null);
            plugin.ambient().play(p, puppet.location(), sound("idle"), SoundCategory.NEUTRAL, 0.8, 0.5f);
            next(Phase.CONVULSE);
        }

        // ---- 1. convulsión ----

        private void convulse(Player p) {
            LivingEntity e = puppet.body();
            if (e != null) {
                stare(puppet, p, 180f);   // la cabeza se clava en ti de golpe
                if (timer % 2 == 0) e.setBodyYaw(e.getBodyYaw() + (timer % 4 == 0 ? 9f : -9f));
            }
            if (timer == 4 || timer == 9) {
                plugin.ambient().play(p, puppet.location(), "minecraft:block.bone_block.break", SoundCategory.HOSTILE, 1.0,
                        0.55f + (float) Math.random() * 0.15f);
            }
            if (timer >= integer("transform.convulse-ticks", 12)) swap(p);
        }

        /** El cambio: mismo sitio, misma dirección, mismo tick. El animal se borra. */
        private void swap(Player p) {
            Location at = puppet.location();
            LivingEntity e = puppet.body();
            float yaw = e != null ? e.getBodyYaw() : at.getYaw();
            form = spawnForm(at, kind, yaw);
            if (form == null) {
                endWhy = "no se pudo crear la forma";
                leave();
                next(Phase.FOLD);
                return;
            }
            form.place(at);
            form.rotate(yaw, 0f);
            for (java.util.UUID id : puppet.viewers()) {
                Player v = plugin.getServer().getPlayer(id);
                if (v != null) form.addViewer(v);
            }
            Puppet animal = puppet;
            puppet = form;          // a partir de aquí la sesión trata la forma como su figura
            animal.remove();
            plugin.ambient().play(p, at, sound("hurt"), SoundCategory.HOSTILE, 1.0, 0.4f);
            if (plugin.story().storyFlags.add("borrowed-seen")) plugin.story().markDirty();
            next(Phase.UNFOLD);
        }

        // ---- 2. desplegarse ----

        private void unfoldStep(Player p) {
            int total = Math.max(4, integer("transform.unfold-ticks", 24));
            if (timer % 2 == 0) form.unfold(Math.min(1f, timer / (float) total), 2);
            form.turnTowards(p.getEyeLocation(), 6f, true);
            if (timer % 6 == 0) {
                plugin.ambient().play(p, form.location(), "minecraft:block.bone_block.break", SoundCategory.HOSTILE, 0.7,
                        0.45f + timer / (float) total * 0.3f);
            }
            if (timer >= total) {
                form.unfold(1f, 2);
                form.eyes(true);
                plugin.ambient().play(p, form.location(), sound("death"), SoundCategory.HOSTILE, 0.9, 0.35f);
                next(Phase.STAND);
            }
        }

        // ---- 3. de pie, mirándote ----

        private void stand(Player p) {
            form.turnTowards(p.getEyeLocation(), 2.5f, true);
            form.idle();
            int wait = hostile ? integer("transform.hostile-stand-ticks", 20) : integer("reveal.stand-ticks", 60);
            if (timer < wait) return;
            if (!hostile) {
                next(Phase.FOLD);
                return;
            }
            startHunt(p);
        }

        private void startHunt(Player p) {
            ConfigurationSection c = formCfg(kind);
            chaser = new Chaser(plugin, form, p, "borrowed", c);
            chaser.setPassive(false);
            chaser.setSpeed(formNum(kind, "move-speed", kind == Species.SHEEP ? 0.24 : kind == Species.COW ? 0.22 : 0.2));
            float[] hb = Forms.hitbox(kind);
            hitbox = plugin.puppets().spawnHitbox(form.location(), hb[0], hb[1], "borrowed");
            if (hitbox != null) {
                for (java.util.UUID id : form.viewers()) {
                    Player v = plugin.getServer().getPlayer(id);
                    if (v != null) v.showEntity(plugin, hitbox);
                }
                lastAttackSeen = hitbox.getLastAttack() == null ? 0 : hitbox.getLastAttack().getTimestamp();
            }
            maxLife = age + integer("forms." + sp(kind) + ".pursuit-seconds", 30) * 20 + 20 * 20;
            hp = Math.max(1, (int) formNum(kind, "hits-to-repel", kind == Species.COW ? 6 : kind == Species.SHEEP ? 4 : 5));
            lastHits = 0;
            if (plugin.story().storyFlags.add("borrowed-hunted")) plugin.story().markDirty();
            next(Phase.HUNT);
        }

        // ---- 4. caza ----

        private void hunt(Player p) {
            double dist = form.location().distance(p.getLocation());
            // Firma de cada especie antes de cerrar distancia
            if (kind == Species.COW) {
                // La Res: se para a ~8 bloques con la cabeza girada del todo, y luego carga
                if (chargeArm <= 0 && dist < formNum(kind, "charge-distance", 9)) {
                    chaser.stagger(18);
                    chargeArm = 140;
                    plugin.ambient().play(p, form.location(), sound("idle"), SoundCategory.HOSTILE, 1.0, 0.3f);
                }
                if (chargeArm > 0) chargeArm--;
            }
            Chaser.State st = chaser.tick();
            form.idle();
            if (hitbox != null && hitbox.isValid()) {
                hitbox.teleport(form.location());
                pollHits(p);
            }
            if (chaser.hits() > lastHits) {
                lastHits = chaser.hits();
                onBite(p);
            }
            if (hp <= 0) {
                endWhy = "repelido a golpes";
                if (plugin.story().storyFlags.add("borrowed-repelled")) plugin.story().markDirty();
                next(Phase.FOLD);
                return;
            }
            if (timer > integer("forms." + sp(kind) + ".pursuit-seconds", 30) * 20) {
                endWhy = "se cansó";
                next(Phase.FOLD);
            } else if (st == Chaser.State.RETREAT || st == Chaser.State.DONE) {
                endWhy = chaser.endReason() == null ? "dejó de cazar" : chaser.endReason();
                next(Phase.FOLD);
            }
        }

        /** El jugador golpea la caja invisible: retrocede y pierde aguante. */
        private void pollHits(Player p) {
            Interaction.PreviousInteraction last = hitbox.getLastAttack();
            if (last == null || last.getTimestamp() == lastAttackSeen) return;
            lastAttackSeen = last.getTimestamp();
            hp--;
            chaser.stagger(integer("forms." + sp(kind) + ".stagger-ticks", 12));
            plugin.ambient().play(p, form.location(), sound("hurt"), SoundCategory.HOSTILE, 1.0, 0.5f + (float) Math.random() * 0.2f);
        }

        /** Acaba de hacer daño: el remate depende de la especie. */
        private void onBite(Player p) {
            switch (kind) {
                case COW -> { // embestida: te empuja lejos
                    Vector push = p.getLocation().toVector().subtract(form.location().toVector()).setY(0);
                    if (push.lengthSquared() > 0.01) p.setVelocity(push.normalize().multiply(0.9).setY(0.35));
                    plugin.ambient().play(p, form.location(), "minecraft:entity.ravager.attack", SoundCategory.HOSTILE, 0.8, 0.6f);
                }
                case SHEEP -> { // se te deja caer encima: te aplasta contra el suelo
                    p.setVelocity(p.getVelocity().setY(-0.6));
                    plugin.ambient().play(p, form.location(), "minecraft:block.wool.fall", SoundCategory.HOSTILE, 1.0, 0.5f);
                }
                case PIG -> plugin.ambient().play(p, form.location(), "minecraft:entity.fox.bite", SoundCategory.HOSTILE, 1.0, 0.5f);
            }
        }

        // ---- 5. plegarse y dejar de estar ----

        private void fold() {
            if (form == null) {           // nunca llegó a cambiar
                if (timer > 1) endNow();
                return;
            }
            if (timer == 1) {
                if (chaser != null) chaser.cleanup();
                chaser = null;
                plugin.puppets().removeHitbox(hitbox);
                hitbox = null;
                form.eyes(false);
                form.unfold(0.3f, 12);
            }
            if (timer == 14) form.thinOut(8);
            if (timer > 24) endNow();
        }

        private void next(Phase ph) {
            phase = ph;
            timer = 0;
        }

        /** Sonido del propio animal (idle → ambient, hurt, death), siempre grave. */
        private String sound(String what) {
            return "minecraft:entity." + sp(kind) + "." + (what.equals("idle") ? "ambient" : what);
        }

        @Override
        protected boolean canVanish(Player p) {
            // durante la caza no se va "porque no la miras": la caza tiene sus propias reglas
            if (phase == Phase.HUNT || phase == Phase.CONVULSE || phase == Phase.UNFOLD) return false;
            return Sight.hiddenFrom(p, puppet.location(), puppet.height()) && puppet.hiddenFromAllViewers();
        }

        @Override
        protected void onEnd() {
            if (chaser != null) chaser.cleanup();
            plugin.puppets().removeHitbox(hitbox);
            // puppet (animal o forma) lo borra PuppetSession.end()
        }
    }
}
