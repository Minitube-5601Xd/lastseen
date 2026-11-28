package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Silhouette;
import me.josema.horror.puppet.Skins;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * EL OBSERVADOR. El registro de una mirada: la de THEPROOFERIA escondido entre los árboles
 * a las 22:10 del 19/11/2016, esperando a que llegaran los demás. Por eso es negro, sin cara,
 * y siempre está detrás de un tronco. No es él: es el recuerdo de cómo miraba.
 * Una silueta de jugador NEGRA PURA entre los árboles.
 *
 * Cuerpo (1.1): una silueta de BlockDisplays con brillo forzado a 0 (ver {@link Silhouette}):
 * sin textura, sin cara, sin ropa, sin sombreado. Con "body: mannequin" vuelve al cuerpo de 1.0.
 *
 * No ataca, no corre, no persigue. Aparece donde no se le ve, hace UNA cosa despacio y se
 * va cuando nadie mira. Si te acercas a menos de ~20 bloques: se queda quieto, te mira,
 * y se retira detrás de algo; si no hay nada detrás de lo que esconderse, se estrecha hasta
 * ser una línea y deja de estar. Variantes:
 *
 *  peek         se asoma desde detrás de un tronco, te mira unos segundos y vuelve a esconderse
 *  retreat      está junto a un árbol; cuando lo ves, camina detrás del tronco y ya no está
 *  distant      quieto entre árboles lejanos, casi indistinguible del bosque
 *  hill         quieto en lo alto de una colina, recortado contra el cielo
 *  crossing     cruza despacio un claro entre dos árboles
 *  recognition  de espaldas, quieto... se gira hacia ti
 *  behind       (rara) a tu espalda; si te giras, ya no está
 *  return       vuelve al sitio donde alguien ya lo vio (memoria de testigos)
 */
public final class Watcher extends Encounter {

    private static final List<String> VARIANTS =
            List.of("peek", "retreat", "distant", "hill", "crossing", "recognition", "behind", "return");

    public Watcher(Main plugin) {
        super(plugin, "watcher", Category.ENTITY);
    }

    @Override public String describe() { return "silueta negra tras los troncos: se asoma, se echa atrás si le miras, reaparece más lejos"; }
    @Override protected double defaultWeight() { return 1.4; }
    @Override protected long defaultCooldownSeconds() { return 1500; }
    @Override protected long defaultGlobalCooldownSeconds() { return 300; }
    @Override public boolean intense() { return true; }
    @Override public List<String> variants() { return VARIANTS; }

    @Override
    public boolean available(Player p, PlayerData d) {
        if (p.getWorld().getEnvironment() != World.Environment.NORMAL) return false;
        if (p.isFlying() || p.isGliding() || p.isInsideVehicle() || p.isSwimming()) return false;
        if (LocationUtils.isUnderground(p)) return false;
        if (bool("require-forest", true)) {
            if (Spots.treeDensity(p.getLocation(), 14) < integer("min-trees-nearby", 6)) return false;
            List<String> kw = list("biome-keywords");
            if (!kw.isEmpty() && !Spots.forestBiome(p.getLocation(), kw)) return false;
        }
        return true;
    }

    /** Marca de memoria cercana (otro avistamiento del Observador) o null. */
    private StoryStore.Mark rememberedNear(Player p) {
        List<StoryStore.Mark> marks = plugin.story().marksNear("watcher-sighting", p.getLocation(), num("memory.radius", 120));
        if (marks.isEmpty()) return null;
        return marks.get((int) (Math.random() * marks.size()));
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        if (p.getWorld().getEnvironment() != World.Environment.NORMAL) return Result.fail("solo en el mundo normal");
        if (!force && !available(p, d)) return Result.fail("no hay bosque alrededor (o el jugador vuela/nada/está bajo tierra)");
        String v = pickVariant(variant, VARIANTS, 4.5, 3.0, 1.2, 0.6, 2.2, 0.8, 0.35, 1.0);   // 1.4.3: casi siempre tras un tronco
        if (v == null) return Result.fail("variante desconocida: " + variant + " (usa " + String.join("|", VARIANTS) + ")");
        // Si ya lo vieron cerca de aquí, a veces vuelve a ese sitio.
        if (variant == null && !v.equals("behind") && rememberedNear(p) != null && chance() < num("memory.return-chance", 0.35)) v = "return";

        List<String> order = new ArrayList<>();
        order.add(v);
        if (variant == null || force) {
            for (String o : VARIANTS) if (!order.contains(o) && !o.equals("behind")) order.add(o);
        }

        StringBuilder why = new StringBuilder();
        for (String option : order) {
            String reason = tryVariant(p, option, force);
            if (reason == null) return Result.ok(option + (option.equals(v) ? "" : " (en lugar de " + v + ")"));
            why.append(option).append(": ").append(reason).append("; ");
            if (variant != null && !force) break;
        }
        return Result.fail(why.toString());
    }

    /** @return null si ha empezado, o el motivo del fallo. */
    private String tryVariant(Player p, String v, boolean force) {
        double min = num("min-distance", 22), max = num("max-distance", 42);
        if (force) {
            min = Math.min(min, 21);
            max = Math.max(max, 44);
        }
        switch (v) {
            case "peek", "retreat" -> {
                List<Spots.Trunk> trunks = Spots.trunks(p, min, max, 90, 10);
                if (trunks.isEmpty()) return "no hay troncos a " + (int) min + "-" + (int) max + " bloques";
                for (Spots.Trunk t : trunks) {
                    Location hidden = Spots.behind(p, t, num("behind-offset", 0.95));
                    if (hidden == null) continue;
                    Location peek = Spots.peek(p, t, hidden, num("peek.lateral", 0.6));
                    if (peek == null) continue;
                    if (v.equals("retreat") && !force && Sight.viewDot(p, peek.clone().add(0, 1, 0)) > Sight.OUT_OF_VIEW) continue;
                    Puppet body = spawn(p, v.equals("peek") ? hidden : peek);
                    if (body == null) return "no se pudo crear la entidad";
                    body.face(p.getEyeLocation());
                    plugin.sessions().add(v.equals("peek")
                            ? new PeekSession(p, body, hidden, peek)
                            : new RetreatSession(p, body, hidden));
                    return null;
                }
                return "ningún tronco tapa bien a la figura desde aquí";
            }
            case "distant", "recognition", "hill", "return" -> {
                double dmin = Math.max(min, num("distant.min-distance", 28));
                double dmax = Math.max(dmin + 4, num("distant.max-distance", 48));
                Location g = null;
                if (v.equals("hill")) {
                    g = Spots.highGround(p, dmin, dmax + 8, !force, 10);
                    if (g != null && g.getY() < p.getLocation().getY() + 3 && !force) return "no hay ninguna colina a la vista";
                } else if (v.equals("return")) {
                    StoryStore.Mark m = rememberedNear(p);
                    if (m == null) return "nadie lo ha visto antes por aquí";
                    g = Spots.groundNear(p, m.location(), 14, Math.min(dmin, 22), dmax + 20, true, !force, 60);
                    if (g == null) return "el sitio donde lo vieron no está a la vista";
                } else {
                    // 1.4.3: también de lejos, asomado tras un tronco si lo hay (medio cuerpo tapado)
                    for (Spots.Trunk t : Spots.trunks(p, dmin, dmax, 90, 8)) {
                        Location hid = Spots.behind(p, t, num("behind-offset", 0.95));
                        Location pk = hid == null ? null : Spots.peek(p, t, hid, num("peek.lateral", 0.6) * 0.8);
                        if (pk != null) { g = pk; break; }
                    }
                    for (int i = 0; i < 60 && g == null; i++) {
                        Location c = Spots.ground(p, dmin, dmax, true, !force, 1);
                        if (c != null && Spots.treeDensity(c, 4) >= (force ? 1 : 3)) g = c; // "entre árboles"
                    }
                }
                if (g == null) return "no hay hueco visible a " + (int) dmin + "-" + (int) dmax + " bloques";
                Puppet body = spawn(p, g);
                if (body == null) return "no se pudo crear la entidad";
                if (v.equals("recognition")) {
                    body.rotate(LocationUtils.yawTo(p.getLocation(), g), 10f); // de espaldas
                    plugin.sessions().add(new RecognitionSession(p, body));
                } else {
                    body.face(p.getEyeLocation());
                    plugin.sessions().add(new DistantSession(p, body, v));
                }
                return null;
            }
            case "crossing" -> {
                List<Location> hides = new ArrayList<>();
                for (Spots.Trunk t : Spots.trunks(p, Math.max(min, 22), Math.max(max, 36), 120, 14)) {
                    Location h = Spots.behind(p, t, 0.95);
                    if (h != null) hides.add(h);
                }
                for (int i = 0; i < hides.size(); i++) {
                    for (int j = 0; j < hides.size(); j++) {
                        if (i == j) continue;
                        Location a = hides.get(i), b = hides.get(j);
                        double gap = LocationUtils.flatDistance(a, b);
                        if (gap < 5 || gap > 12) continue;
                        if (Math.abs(a.getY() - b.getY()) > 2) continue;
                        if (!Spots.walkable(a, b)) continue;
                        Puppet body = spawn(p, a);
                        if (body == null) return "no se pudo crear la entidad";
                        plugin.sessions().add(new CrossingSession(p, body, b));
                        return null;
                    }
                }
                return "no hay dos árboles con un claro caminable entre ellos";
            }
            case "behind" -> {
                if (!BehindSighting.suitable(p) && !force) return "el jugador no está de pie en el suelo";
                Location g = BehindSighting.spot(p, num("behind.min-distance", 4.5), num("behind.max-distance", 8));
                if (g == null) return "no hay sitio a la espalda del jugador";
                Puppet body = spawn(p, g);
                if (body == null) return "no se pudo crear la entidad";
                body.face(p.getEyeLocation());
                plugin.sessions().add(new BehindSighting(plugin, p, body, "watcher:behind",
                        integer("behind.vanish-after-seen-ticks", 2), integer("behind.max-ticks", 200)));
                return null;
            }
            default -> {
                return "variante desconocida";
            }
        }
    }

    private Puppet spawn(Player p, Location at) {
        Puppet body;
        String mode = str("body", "silhouette").toLowerCase(Locale.ROOT);
        Location spawnAt = at.clone();
        spawnAt.setYaw(LocationUtils.yawTo(at, p.getLocation()));
        if (mode.equals("mannequin")) {
            body = plugin.puppets().spawnMannequin(spawnAt,
                    Skins.fromConfig(cfg().getConfigurationSection(path() + "skin"), "block/black_concrete", null), "watcher");
        } else {
            body = plugin.puppets().spawnSilhouette(spawnAt, Silhouette.Proportions.player(),
                    str("silhouette.block", "minecraft:black_concrete"), (float) num("silhouette.view-range", 1.5), "watcher");
        }
        if (body == null) return null;
        body.addViewer(p);
        if (bool("visible-to-nearby", false)) {
            for (Player o : p.getWorld().getPlayers()) {
                if (o != p && o.getLocation().distanceSquared(p.getLocation()) < 24 * 24) body.addViewer(o);
            }
        }
        plugin.dataOf(p).busyUntil = System.currentTimeMillis() + 5000;
        return body;
    }

    // ==================================================================
    //  Sesiones
    // ==================================================================

    private abstract class WatcherSession extends PuppetSession {
        final double approach = num("approach-distance", 20);
        final double walkSpeed = num("walk-speed", 0.075);
        /** Dónde esconderse si te acercas (detrás de un tronco). Null = buscar al retirarse. */
        Location cover;
        private int retreat;      // 0 nada, 1 te mira, 2 va a cubierto, 3 se estrecha
        private int retreatTimer;

        WatcherSession(Player p, Puppet body, String variant) {
            super(Watcher.this.plugin, p, "watcher:" + variant, body);
            this.maxLife = integer("max-lifetime-seconds", 75) * 20;
            this.leaveTimeout = integer("leave-timeout-seconds", 15) * 20;
        }

        @Override protected String memoryType() { return "watcher-sighting"; }

        boolean tooClose(Player p) {
            return LocationUtils.flatDistance(p.getLocation(), puppet.location()) < approach;
        }

        /**
         * Proximidad. Se queda quieto mirándote un instante, como si te hubiera notado.
         * Luego se retira detrás de algo; si no hay nada, se estrecha hasta ser una línea.
         * @return true si este tick lo ha gestionado la retirada.
         */
        boolean retreatTick(Player p) {
            if (retreat == 0) {
                if (!tooClose(p)) return false;
                retreat = 1;
                retreatTimer = LocationUtils.randomBetween(10, 22);
                if (cover == null) cover = Spots.coverNear(p, puppet.location(), 7);
            }
            switch (retreat) {
                case 1 -> {
                    puppet.turnTowards(p.getEyeLocation(), 14f, false);
                    if (--retreatTimer <= 0) {
                        retreat = cover != null && Spots.walkable(puppet.location(), cover) ? 2 : 3;
                        retreatTimer = 0;
                    }
                }
                case 2 -> {
                    retreatTimer++;
                    boolean hidden = Sight.occluded(p, puppet.location(), puppet.height());
                    if (hidden && retreatTimer > 5) {
                        endNow();
                    } else if (!puppet.step(cover, walkSpeed * 1.4, null) || retreatTimer > 120) {
                        retreat = 3;
                        retreatTimer = 0;
                    } else if (puppet.near(cover, 0.1)) {
                        leave();
                    }
                }
                default -> {
                    if (retreatTimer == 0) {
                        if (!puppet.thinOut(6)) {
                            leave(); // cuerpo de Mannequin: espera a que no mires
                            retreatTimer = -1000;
                        } else if (bool("vanish-silence", true)) {
                            p.stopAllSounds();
                        }
                    }
                    if (++retreatTimer > 7) endNow();
                }
            }
            return true;
        }

        /** Se aleja del jugador andando (sin correr) mientras espera a poder desaparecer. */
        void walkAway(Player p) {
            Location cur = puppet.location();
            Vector away = cur.toVector().subtract(p.getLocation().toVector()).setY(0);
            if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
            puppet.step(cur.clone().add(away.normalize().multiply(3)), walkSpeed, null);
        }
    }

    /** Se asoma desde detrás del tronco. */
    private final class PeekSession extends WatcherSession {
        private Location hidden, peek;
        private int phase; // 0 espera, 1 asomándose, 2 mirando, 3 volviendo, 4 escondido (¿otro árbol?)
        private int timer;
        private final int hold;
        private int stared;      // ticks que le estás mirando de frente
        private boolean flinched;
        private int relocations;

        PeekSession(Player p, Puppet body, Location hidden, Location peek) {
            super(p, body, "peek");
            this.hidden = hidden;
            this.peek = peek;
            this.cover = hidden;
            this.timer = LocationUtils.randomBetween(10, 40);
            this.hold = LocationUtils.randomBetween(integer("peek.min-hold-ticks", 70), integer("peek.max-hold-ticks", 170));
        }

        Puppet puppet() { return puppet; }

        private boolean relocate(Player p) {
            if (!relocateTo(p, this)) return false;
            relocations++;
            phase = 0;
            timer = LocationUtils.randomBetween(20, 60);
            flinched = false;
            stared = 0;
            return true;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (phase < 3 && tooClose(p)) phase = 3;
            switch (phase) {
                case 0 -> {
                    puppet.face(p.getEyeLocation());
                    if (--timer <= 0) phase = 1;
                }
                case 1 -> {
                    puppet.slide(peek, num("peek.reveal-speed", 0.03));
                    puppet.turnTowards(p.getEyeLocation(), 4f, false);
                    if (puppet.near(peek, 0.02)) {
                        phase = 2;
                        timer = 0;
                    }
                }
                case 2 -> {
                    puppet.turnTowards(p.getEyeLocation(), 3f, true);
                    timer++;
                    // Le miras de frente: se echa un poco hacia atrás (una vez), como pillado.
                    if (seen && Sight.viewDot(p, puppet.eyeLocation()) > 0.985) stared++;
                    else stared = Math.max(0, stared - 1);
                    if (!flinched && stared > integer("peek.flinch-after-ticks", 14)) {
                        flinched = true;
                        Location half = peek.clone().add(hidden.clone().subtract(peek).toVector().multiply(0.55));
                        for (int i = 0; i < 3; i++) puppet.slide(half, 0.2);
                    }
                    // Si nadie lo ve, espera más (hasta 25 s) a que alguien se dé cuenta.
                    boolean done = noticed ? timer > hold + Math.min(40, seenTicks) : timer > 500;
                    if (done) phase = 3;
                }
                case 3 -> {
                    puppet.slide(hidden, num("peek.hide-speed", 0.05));
                    if (puppet.near(hidden, 0.05)) {
                        phase = 4;
                        timer = 0;
                    }
                }
                default -> {
                    // Escondido. A veces vuelve a asomarse... desde OTRO árbol, más lejos.
                    timer++;
                    if (timer < 30) return true;
                    if (!noticed || tooClose(p) || relocations >= integer("peek.max-relocations", 2)
                            || chance() > num("peek.relocate-chance", 0.55) || !relocate(p)) leave();
                }
            }
            return true;
        }
    }

    /**
     * Busca otro tronco más lejos (y escondido de TODOS los que miran) y salta allí sin que se
     * vea el movimiento. @return false si no hay ninguno: entonces simplemente se va.
     */
    private boolean relocateTo(Player p, PeekSession s) {
        double cur = LocationUtils.flatDistance(p.getLocation(), s.hidden);
        List<Spots.Trunk> trunks = Spots.trunks(p, cur + num("peek.relocate-min-step", 5), cur + num("peek.relocate-max-step", 16), 60, 8);
        for (Spots.Trunk t : trunks) {
            Location hid = Spots.behind(p, t, num("behind-offset", 0.95));
            if (hid == null || !Sight.hiddenFrom(p, hid, s.puppet().height())) continue;
            Location pk = Spots.peek(p, t, hid, num("peek.lateral", 0.6));
            if (pk == null) continue;
            if (!s.puppet().hiddenFromAllViewers()) return false;
            hid.setYaw(LocationUtils.yawTo(hid, p.getLocation()));
            s.puppet().relocate(hid);
            s.hidden = hid;
            s.peek = pk;
            s.cover = hid;
            return true;
        }
        return false;
    }

    /** Junto al árbol; cuando lo ves, se mete detrás y se va. */
    private final class RetreatSession extends WatcherSession {
        private final Location hidden;
        private final Location beyond;
        private int phase; // 0 quieto, 1 caminando
        private int wait;

        RetreatSession(Player p, Puppet body, Location hidden) {
            super(p, body, "retreat");
            this.hidden = hidden;
            this.cover = hidden;
            Vector dir = hidden.toVector().subtract(p.getLocation().toVector()).setY(0).normalize();
            Location b = LocationUtils.groundExact(hidden.clone().add(dir.multiply(3)).add(0, 1, 0), 1, 3);
            this.beyond = b != null ? b : hidden;
            this.noticeTicks = 15;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (phase == 0) {
                puppet.turnTowards(p.getEyeLocation(), 3f, true);
                wait++;
                // Se queda lo suficiente como para que se le reconozca.
                boolean go = (noticed && seenTicks > LocationUtils.randomBetween(30, 55)) || wait > 600 || tooClose(p);
                if (go) phase = 1;
            } else {
                Location target = puppet.near(hidden, 0.3) ? beyond : hidden;
                if (!puppet.step(target, walkSpeed, null)) leave();
                if (puppet.near(beyond, 0.3) || Sight.occluded(p, puppet.location(), puppet.height())) leave();
            }
            return true;
        }
    }

    /** Quieto entre árboles lejanos, o en lo alto de una colina. */
    private final class DistantSession extends WatcherSession {
        private final me.josema.horror.puppet.Gaze gaze = bool("gaze.enabled", true)
                ? me.josema.horror.puppet.Gaze.of(cfg().getConfigurationSection("gaze"), cfg().getConfigurationSection(path() + "gaze"))
                : null;

        DistantSession(Player p, Puppet body, String variant) {
            super(p, body, variant);
            this.noticeTicks = 20;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (retreatTick(p)) return true;
            if (gaze != null) gaze.tick(puppet, p);
            // Quieto. Solo la cabeza, muy despacio.
            if (noticed && !seen && totalSeen > num("distant.min-seen-ticks", 60)) leave();
            return true;
        }
    }

    /** De espaldas; gira la cabeza (y luego el cuerpo) hacia ti cuando lo ves. */
    private final class RecognitionSession extends WatcherSession {
        private int phase; // 0 de espaldas, 1 girando cabeza, 2 girando cuerpo, 3 mirando
        private int timer;

        RecognitionSession(Player p, Puppet body) {
            super(p, body, "recognition");
            this.noticeTicks = 25;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (retreatTick(p)) return true;
            switch (phase) {
                case 0 -> {
                    if (noticed) phase = 1;
                    else if (age > 900) leave();
                }
                case 1 -> {
                    if (puppet.turnTowards(p.getEyeLocation(), (float) num("recognition.head-speed", 1.6), true) || ++timer > 80) {
                        phase = 2;
                        timer = 0;
                    }
                }
                case 2 -> {
                    if (puppet.turnTowards(p.getEyeLocation(), 1.2f, false) || ++timer > 160) {
                        phase = 3;
                        timer = 0;
                    }
                }
                default -> {
                    puppet.turnTowards(p.getEyeLocation(), 2f, false);
                    if (++timer > integer("recognition.stare-ticks", 120)) leave();
                }
            }
            return true;
        }
    }

    /** Cruza un claro entre dos árboles y desaparece detrás del segundo. */
    private final class CrossingSession extends WatcherSession {
        private final Location to;
        private int delay = LocationUtils.randomBetween(10, 50);

        CrossingSession(Player p, Puppet body, Location to) {
            super(p, body, "crossing");
            this.to = to;
            this.cover = to;
            body.rotate(LocationUtils.yawTo(body.location(), to), 0f);
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (retreatTick(p)) return true;
            if (delay-- > 0) return true;
            if (leaving()) return true;
            // A mitad de camino, si le estás mirando, gira la cabeza hacia ti sin dejar de andar.
            Location look = seen && noticed ? p.getEyeLocation() : null;
            if (!puppet.step(to, num("crossing.speed", 0.08), look)) leave();
            if (puppet.near(to, 0.2)) leave();
            return true;
        }
    }
}
