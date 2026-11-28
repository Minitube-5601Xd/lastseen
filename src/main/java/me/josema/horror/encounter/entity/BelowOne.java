package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.encounter.Timeline;
import me.josema.horror.puppet.Chaser;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Silhouette;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * LOS DE ABAJO (1.3). Reconstrucciones deformadas hechas con los datos del terreno
 * subterráneo: cuando el mundo se corrompió, intentó rellenar huecos de las minas con lo que
 * tenía... y lo que tenía era roca.
 *
 * Su identidad es el CAMUFLAJE: el cuerpo se construye con los bloques de la pared junto a la
 * que están (pizarra profunda, piedra, toba...) y se iluminan como la pared (sin brillo propio).
 * Encorvados contra la roca parecen un bulto más de la cueva. Señales de vida, sutiles:
 * la cabeza se gira un poco, una pieza "cambia" de material un instante, dos puntos blancos se
 * abren en la oscuridad y se cierran.
 *
 *  wall      pegado a una pared, encorvado. Si te acercas demasiado (o lo miras mucho rato),
 *            se despliega. Casi siempre se mete otra vez en la roca. A veces ataca.
 *  corridor  al fondo de un túnel largo. Cuando lo miras, se aparta.
 *  behind    detrás de ti. Se acerca solo cuando no miras. Nunca te toca.
 */
public final class BelowOne extends Encounter {

    private static final List<String> VARIANTS = List.of("wall", "corridor", "behind");

    public BelowOne(Main plugin) {
        super(plugin, "below-one", Category.ENTITY);
    }

    @Override public String describe() { return "figuras con forma de jugador hechas de la roca de la pared (la mina de Leo y la galería)"; }
    @Override protected double defaultWeight() { return 1.3; }
    @Override protected long defaultCooldownSeconds() { return 2400; }
    @Override protected int defaultMinStage() { return 2; }
    @Override public boolean intense() { return true; }
    @Override public List<String> variants() { return VARIANTS; }

    @Override
    public boolean available(Player p, PlayerData d) {
        return LocationUtils.isUnderground(p) && p.getLocation().getBlockY() <= integer("max-y", 40)
                && LocationUtils.isIsolated(p, 32);
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        if (!LocationUtils.isUnderground(p)) return Result.fail("hay que estar bajo tierra");
        if (!force && !available(p, d)) return Result.fail("no es suficientemente profundo (max-y) o hay alguien cerca");
        if ("wall-hostile".equalsIgnoreCase(variant)) {
            String why = wall(p, force, true);
            return why == null ? Result.ok("wall (hostil)") : Result.fail(why);
        }
        String v = pickVariant(variant, VARIANTS, 3.0, 1.5, 0.8);
        if (v == null) return Result.fail("variante desconocida: " + variant + " (usa " + String.join("|", VARIANTS) + ")");
        String why = run(p, v, force);
        if (why == null) return Result.ok(v);
        if (variant == null || force) {
            StringBuilder all = new StringBuilder(v).append(": ").append(why);
            for (String o : VARIANTS) {
                if (o.equals(v)) continue;
                String r = run(p, o, force);
                if (r == null) return Result.ok(o + " (en lugar de " + v + ")");
                all.append("; ").append(o).append(": ").append(r);
            }
            return Result.fail(all.toString());
        }
        return Result.fail(why);
    }

    private String run(Player p, String v, boolean force) {
        return switch (v) {
            case "wall" -> wall(p, force, false);
            case "corridor" -> corridor(p, force);
            default -> behind(p, force);
        };
    }

    // ------------------------------------------------------------------
    //  Cuerpo
    // ------------------------------------------------------------------

    private static boolean rocky(Material m) {
        return Tag.BASE_STONE_OVERWORLD.isTagged(m) || m == Material.COBBLED_DEEPSLATE || m == Material.COBBLESTONE
                || m == Material.GRAVEL || m == Material.DIRT || m == Material.CALCITE || m == Material.DRIPSTONE_BLOCK
                || m.name().endsWith("_ORE");
    }

    /** Un bloque "parecido" para el parpadeo de material (piedra -> guijarro, etc.). */
    private static BlockData variantOf(BlockData b) {
        Material m = b.getMaterial();
        Material alt = switch (m) {
            case DEEPSLATE -> Material.COBBLED_DEEPSLATE;
            case COBBLED_DEEPSLATE -> Material.DEEPSLATE;
            case STONE -> Material.COBBLESTONE;
            case TUFF -> Material.DEEPSLATE;
            case ANDESITE -> Material.STONE;
            default -> Material.STONE;
        };
        return alt.createBlockData();
    }

    /** Postura de reposo: de pie si tiene forma de jugador, encogido si es la forma de 1.3. */
    private float restCrouch() {
        return "hunched".equalsIgnoreCase(str("shape", "player")) ? 1f : (float) num("crouch", 0.0);
    }

    /** Silueta hecha con la roca de alrededor. Ojos blancos (cerrados) y luz natural. */
    private Puppet spawn(Player p, Location at, BlockData wall, BlockData floor) {
        BlockData eye = me.josema.horror.puppet.PuppetManager.block(str("eye-block", "minecraft:white_concrete"), "minecraft:white_concrete");
        // 1.4: de vuelta a como era: la forma EXACTA de un jugador, toda hecha del bloque de la pared
        // (shape: player). La forma ancha y encorvada de 1.3 sigue en shape: hunched.
        boolean playerShape = !"hunched".equalsIgnoreCase(str("shape", "player"));
        BlockData legs = playerShape ? wall : floor;
        Silhouette.Style style = new Silhouette.Style(new BlockData[]{wall, wall, wall, wall, legs, legs},
                null, true, eye);
        Puppet body = plugin.puppets().spawnSilhouette(at,
                playerShape ? Silhouette.Proportions.player() : Silhouette.Proportions.belowOne(), style,
                (float) num("view-range", 1.0), "below-one");
        if (body == null) return null;
        body.eyes(false);
        body.crouch(playerShape ? (float) num("crouch", 0.0) : 1f, 1);
        body.addViewer(p);
        return body;
    }

    /** Hueco junto a una pared de roca, oscuro, a 6-16 bloques. */
    private record WallSpot(Location at, BlockFace wallSide, BlockData wall, BlockData floor) {}

    private WallSpot findWall(Player p, boolean force) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location base = p.getLocation();
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
        int maxLight = integer("wall.max-light", 7);
        for (int i = 0; i < 80; i++) {
            double ang = r.nextDouble(Math.PI * 2), d = r.nextDouble(num("wall.min-distance", 7), num("wall.max-distance", 16));
            int x = (int) Math.floor(base.getX() + Math.cos(ang) * d), z = (int) Math.floor(base.getZ() + Math.sin(ang) * d);
            for (int dy = -3; dy <= 3; dy++) {
                Block feet = p.getWorld().getBlockAt(x, base.getBlockY() + dy, z);
                if (!feet.getType().isAir() || !feet.getRelative(0, 1, 0).getType().isAir()) continue;
                Block under = feet.getRelative(0, -1, 0);
                if (!under.getType().isSolid() || !rocky(under.getType())) continue;
                if (feet.getLightLevel() > maxLight && !force) continue;
                for (BlockFace f : faces) {
                    Block w1 = feet.getRelative(f), w2 = w1.getRelative(0, 1, 0);
                    if (!rocky(w1.getType()) || !rocky(w2.getType())) continue;
                    Location at = feet.getLocation().add(0.5, 0, 0.5).add(f.getDirection().multiply(0.22));
                    if (!force && Sight.viewDot(p, at.clone().add(0, 0.8, 0)) > Sight.OUT_OF_VIEW
                            && !Sight.hiddenFrom(p, at, 1.4)) continue;
                    at.setYaw(LocationUtils.yawTo(at, at.clone().subtract(f.getDirection())));
                    return new WallSpot(at, f, w2.getBlockData(), under.getBlockData());
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    //  Variantes
    // ------------------------------------------------------------------

    private String wall(Player p, boolean force, boolean forceHostile) {
        WallSpot s = findWall(p, force);
        if (s == null) return "no hay ninguna pared de roca oscura a 7-16 bloques";
        Puppet body = spawn(p, s.at(), s.wall(), s.floor());
        if (body == null) return "no se pudo crear la entidad";
        boolean hostile = forceHostile || bool("hostile.enabled", true)
                && chance() < num("hostile.chance", 0.3) * stageChance(p, integer("hostile.min-stage", 3)) * plugin.events().rareScale();
        plugin.sessions().add(new WallSession(p, body, s, hostile));
        return null;
    }

    private String corridor(Player p, boolean force) {
        int minLen = integer("corridor.min-length", 18);
        Location feet = p.getLocation();
        int best = 0;
        Vector bestDir = null;
        for (int i = 0; i < 16; i++) {
            Vector dir = new Vector(Math.cos(i * Math.PI / 8), 0, Math.sin(i * Math.PI / 8));
            int len = Spots.tunnelLength(feet, dir, 40);
            if (len > best) {
                best = len;
                bestDir = dir;
            }
        }
        if (bestDir == null || best < minLen) return "no hay ningún túnel recto de " + minLen + "+ bloques";
        int dist = Math.min(best - 1, LocationUtils.randomBetween(16, 30));
        Location end = feet.clone().add(bestDir.clone().multiply(dist));
        Location g = LocationUtils.groundExact(end.add(0, 1, 0), 2, 3);
        if (g == null) return "el fondo del túnel no tiene suelo";
        if (g.getBlock().getLightLevel() > integer("corridor.max-light", 5)) return "el fondo del túnel está iluminado";
        if (!force && Sight.viewDot(p, g.clone().add(0, 1, 0)) > Sight.OUT_OF_VIEW) return "el túnel está a la vista";
        Block wallB = g.getBlock().getRelative(0, 1, 0);
        BlockData mat = Material.DEEPSLATE.createBlockData();
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            if (rocky(wallB.getRelative(f).getType())) {
                mat = wallB.getRelative(f).getBlockData();
                break;
            }
        }
        BlockData floor = g.getBlock().getRelative(0, -1, 0).getBlockData();
        Puppet body = spawn(p, g, mat, rocky(floor.getMaterial()) ? floor : mat);
        if (body == null) return "no se pudo crear la entidad";
        body.crouch(0.6f, 1);
        body.face(p.getEyeLocation());
        plugin.sessions().add(new CorridorSession(p, body, bestDir));
        Timeline t = new Timeline("below-one:steps", p);
        for (int i = 0; i < 4; i++) {
            t.at(i * 12, () -> plugin.ambient().play(p, g, "minecraft:block.deepslate.step", SoundCategory.HOSTILE, 0.35, 0.7f));
        }
        plugin.sessions().add(t);
        return null;
    }

    private String behind(Player p, boolean force) {
        for (int i = 0; i < 30; i++) {
            Location g = Spots.behindPlayer(p, 5, 8, 1);
            if (g == null) continue;
            if (g.getBlock().getLightLevel() > integer("behind.max-light", 4) && !force) continue;
            BlockData floor = g.getBlock().getRelative(0, -1, 0).getBlockData();
            BlockData mat = rocky(floor.getMaterial()) ? floor : Material.DEEPSLATE.createBlockData();
            Puppet body = spawn(p, g, mat, mat);
            if (body == null) return "no se pudo crear la entidad";
            body.crouch(0.8f, 1);
            body.face(p.getEyeLocation());
            plugin.sessions().add(new BehindSession(p, body));
            plugin.ambient().play(p, g, "minecraft:entity.player.breath", SoundCategory.HOSTILE, 0.25, 0.6f);
            return null;
        }
        return "no hay un rincón oscuro detrás del jugador";
    }

    // ------------------------------------------------------------------
    //  Sesiones
    // ------------------------------------------------------------------

    /** Pegado a la pared. 0 dormido · 1 se despliega · 2 ataca · 3 vuelve a la roca. */
    private final class WallSession extends PuppetSession {
        private final WallSpot spot;
        private final boolean hostile;
        private final Chaser chaser;
        private int phase;
        private int timer;
        private int nextSign = LocationUtils.randomBetween(60, 160);
        private int signTimer;
        private int sign;      // 0 nada, 1 parpadeo, 2 material, 3 cabeza
        private int stareTicks;
        private me.josema.horror.puppet.Wounds wounds;

        WallSession(Player p, Puppet body, WallSpot spot, boolean hostile) {
            super(BelowOne.this.plugin, p, "below-one:wall" + (hostile ? "+hostil" : ""), body);
            this.spot = spot;
            this.hostile = hostile;
            this.maxLife = integer("max-lifetime-seconds", 120) * 20;
            this.noticeTicks = 25;
            this.leaveTimeout = 200;
            this.chaser = hostile ? new Chaser(plugin, body, p, "below-one", cfg().getConfigurationSection(path() + "hostile")) : null;
        }

        @Override protected String memoryType() { return "below-one"; }

        @Override
        public String status() { return "fase=" + phase + (hostile ? " hostil " + chaser.status() : " pasivo"); }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = puppet.location().distance(p.getLocation());
            timer++;
            switch (phase) {
                case 0 -> {
                    subtleSign(p, dist);
                    if (seen && dist < 11) stareTicks++;
                    else stareTicks = Math.max(0, stareTicks - 2);
                    if (dist < num("wall.wake-distance", 4.5) || stareTicks > integer("wall.stare-wake-ticks", 90)) {
                        restoreSign();
                        puppet.crouch(0.15f, 12);
                        puppet.eyes(true);
                        plugin.ambient().play(p, puppet.location(), "minecraft:block.deepslate.break", SoundCategory.HOSTILE, 0.6, 0.5f);
                        next(1);
                    }
                }
                case 1 -> { // se despliega: te mira
                    puppet.turnTowards(p.getEyeLocation(), 10f, true);
                    if (timer > 16) {
                        if (hostile) {
                            chaser.setPassive(false);
                            chaser.setSpeed(num("hostile.move-speed", 0.26));
                            // 1.5: se defiende uno: piedra que se desconcha con cada golpe; al final se deshace
                            if (bool("hostile.can-be-hurt", true)) wounds = new me.josema.horror.puppet.Wounds(plugin, puppet, "below-one",
                                    num("hostile.health", 30), hitter -> chaser.stagger(10), hitter -> next(9));
                            plugin.ambient().play(p, puppet.location(), "minecraft:entity.warden.nearby_close", SoundCategory.HOSTILE, 0.5, 1.6f);
                            next(2);
                        } else {
                            next(3);
                        }
                    }
                }
                case 2 -> { // ataca: corto y rápido, en la oscuridad
                    if (wounds != null) wounds.tick();
                    Chaser.State st = chaser.tick();
                    if (timer > integer("hostile.pursuit-seconds", 14) * 20 || st == Chaser.State.RETREAT || st == Chaser.State.DONE) {
                        next(3);
                    }
                }
                case 9 -> { // roto: se deshace en piedra
                    puppet.thinOut(4);
                    if (timer > 5) endNow();
                }
                default -> { // vuelve a la roca: se encoge, se mete en la pared, deja de estar
                    if (timer == 1) {
                        puppet.eyes(false);
                        puppet.crouch(restCrouch(), 10);
                    }
                    Location in = puppet.location().add(spot.wallSide().getDirection().multiply(0.9));
                    if (phase == 3 && timer > 6) puppet.slide(in, 0.05);
                    if (timer == 26) puppet.thinOut(8);
                    if (timer > 36) endNow();
                }
            }
            return true;
        }

        private void subtleSign(Player p, double dist) {
            if (sign != 0) {
                if (--signTimer <= 0) restoreSign();
                return;
            }
            if (--nextSign > 0) return;
            nextSign = LocationUtils.randomBetween(integer("wall.sign-min-ticks", 60), integer("wall.sign-max-ticks", 180));
            int roll = ThreadLocalRandom.current().nextInt(3);
            if (roll == 0 && dist < 14) {
                sign = 1;                         // dos puntos blancos que se abren... y se cierran
                signTimer = 5;
                puppet.eyes(true);
            } else if (roll == 1) {
                sign = 2;                         // una pieza que no es exactamente la pared
                signTimer = 20;
                puppet.rig().setBlock(ThreadLocalRandom.current().nextInt(4), variantOf(spot.wall()));
            } else {
                sign = 3;                         // la cabeza, un poco hacia ti
                signTimer = 1;
                puppet.turnTowards(p.getEyeLocation(), 4f, true);
            }
        }

        private void restoreSign() {
            if (sign == 1) puppet.eyes(false);
            if (sign == 2) for (int i = 0; i < 4; i++) puppet.rig().setBlock(i, spot.wall());
            sign = 0;
        }

        private void next(int ph) {
            phase = ph;
            timer = 0;
        }

        @Override
        protected void onEnd() {
            if (chaser != null) chaser.cleanup();
            if (wounds != null) wounds.cleanup();
        }
    }

    private final class CorridorSession extends PuppetSession {
        private final Vector dir;
        private boolean stepping;

        CorridorSession(Player p, Puppet body, Vector dir) {
            super(BelowOne.this.plugin, p, "below-one:corridor", body);
            this.dir = dir;
            this.maxLife = integer("max-lifetime-seconds", 60) * 20;
            this.noticeTicks = 20;
        }

        @Override protected String memoryType() { return "below-one"; }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (!stepping && (dist < num("approach-distance", 14) || (noticed && seenTicks > LocationUtils.randomBetween(40, 70)))) {
                stepping = true;
                puppet.eyes(true);
                Bukkit.getScheduler().runTaskLater(plugin, () -> { if (puppet.valid()) puppet.eyes(false); }, 8L);
            }
            if (stepping) {
                Vector side = new Vector(-dir.getZ(), 0, dir.getX());
                Location dest = puppet.location().add(side.multiply(2));
                if (!puppet.step(dest, 0.07, null)) puppet.step(puppet.location().add(dir.clone().multiply(2)), 0.07, null);
                leave();
            }
            return true;
        }
    }

    private final class BehindSession extends PuppetSession {
        private int frozen;
        private boolean retreat;

        BehindSession(Player p, Puppet body) {
            super(BelowOne.this.plugin, p, "below-one:behind", body);
            this.maxLife = integer("max-lifetime-seconds", 60) * 20;
            this.noticeTicks = 6;
            this.leaveTimeout = 120;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = puppet.location().distance(p.getLocation());
            if (retreat) {
                Vector away = puppet.location().toVector().subtract(p.getLocation().toVector()).setY(0);
                if (away.lengthSquared() > 0.01) puppet.step(puppet.location().add(away.normalize().multiply(2)), 0.12, p.getEyeLocation());
                leave();
                return true;
            }
            if (seen) {
                if (frozen == 0) puppet.eyes(true);
                if (++frozen > 30) {
                    puppet.eyes(false);
                    retreat = true;
                }
                return true;
            }
            if (noticed) {
                retreat = true;
                return true;
            }
            if (dist > 2.5) puppet.step(p.getLocation(), num("behind.creep-speed", 0.04), p.getEyeLocation());
            else puppet.face(p.getEyeLocation());
            return true;
        }
    }
}
