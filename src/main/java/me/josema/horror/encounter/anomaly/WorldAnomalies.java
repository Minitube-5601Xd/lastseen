package me.josema.horror.encounter.anomaly;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.encounter.Timeline;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import me.josema.horror.world.FakeBlocks;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Anomalías del entorno que NO modifican el mundo real. */
public final class WorldAnomalies {

    private WorldAnomalies() {}

    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    /**
     * Una antorcha solitaria en una cueva que nadie ha explorado. Aparece fuera de tu vista,
     * a lo lejos, en la pared. Si vas hacia ella, cuando llegas ya no está.
     * (Solo existe en tu cliente: tus amigos no la verán.)
     */
    public static final class LoneTorch extends Encounter {
        public LoneTorch(Main plugin) { super(plugin, "lone-torch", Category.ANOMALY); }

        @Override public String describe() { return "una antorcha lejana en una cueva oscura que no está cuando llegas"; }
        @Override protected double defaultWeight() { return 1.0; }
        @Override protected long defaultCooldownSeconds() { return 3600; }
        @Override protected int defaultMinStage() { return 2; }
        @Override public boolean available(Player p, PlayerData d) { return LocationUtils.isUnderground(p); }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (!force && !available(p, d)) return Result.fail("hay que estar bajo tierra");
            World w = p.getWorld();
            ThreadLocalRandom r = ThreadLocalRandom.current();
            double min = num("min-distance", 12), max = num("max-distance", 26);
            for (int i = 0; i < 160; i++) {
                double ang = r.nextDouble() * Math.PI * 2;
                double dist = LocationUtils.randomBetween(min, max);
                Location l = p.getLocation().add(Math.cos(ang) * dist, r.nextInt(-4, 6), Math.sin(ang) * dist);
                if (!w.isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) continue;
                Block air = l.getBlock();
                if (!air.getType().isAir()) continue;
                if (air.getLightLevel() > integer("max-light", 4)) continue;
                if (air.getLightFromSky() > 0) continue;
                BlockFace wall = null;
                for (BlockFace f : SIDES) {
                    if (air.getRelative(f).getType().isOccluding()) {
                        wall = f;
                        break;
                    }
                }
                if (wall == null) continue;
                Location c = air.getLocation().add(0.5, 0.5, 0.5);
                if (!Sight.clearLine(p, c)) continue;           // tiene que poder verse desde aquí...
                if (!force && Sight.viewDot(p, c) > 0.3) continue; // ...pero aparecer fuera de pantalla
                String data = "minecraft:wall_torch[facing=" + wall.getOppositeFace().name().toLowerCase() + "]";
                int ticks = LocationUtils.randomBetween(integer("min-duration-ticks", 1200), integer("max-duration-ticks", 2400));
                FakeBlocks fb = new FakeBlocks("lone-torch", p, ticks, num("vanish-distance", 7))
                        .put(air.getLocation(), Bukkit.createBlockData(data))
                        .restoreOnlyWhenUnseen();
                plugin.sessions().add(fb.apply());
                return Result.ok("antorcha a " + (int) c.distance(p.getEyeLocation()) + " bloques en " + LocationUtils.format(c));
            }
            return Result.fail("no hay pared oscura visible a " + (int) min + "-" + (int) max + " bloques");
        }
    }

    /**
     * Se te hace de noche. Solo a ti, unos segundos. O llueve solo para ti.
     * (Player#setPlayerTime / setPlayerWeather: API estándar, se resetea siempre.)
     */
    public static final class LostTime extends Encounter {
        public LostTime(Main plugin) { super(plugin, "lost-time", Category.ANOMALY); }

        @Override public String describe() { return "anochece (o llueve) solo para ti, un momento"; }
        @Override protected double defaultWeight() { return 0.7; }
        @Override protected long defaultCooldownSeconds() { return 5400; }
        @Override protected int defaultMinStage() { return 3; }
        @Override public boolean intense() { return true; }
        @Override public List<String> variants() { return List.of("night", "rain"); }

        @Override
        public boolean available(Player p, PlayerData d) {
            return p.getWorld().getEnvironment() == World.Environment.NORMAL
                    && p.getEyeLocation().getBlock().getLightFromSky() >= 12;
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (!force && !available(p, d)) return Result.fail("hay que estar al aire libre en el mundo normal");
            String v = pickVariant(variant, variants(), 1.0, 1.0);
            if (v == null) return Result.fail("variante desconocida: " + variant);
            boolean day = !plugin.worldEvents().isNight(p.getWorld());
            Timeline t = new Timeline("lost-time", p);
            if (v.equals("night")) {
                if (!force && !day) return Result.fail("ya es de noche");
                int ticks = LocationUtils.randomBetween(integer("night.min-ticks", 40), integer("night.max-ticks", 100));
                t.at(0, () -> {
                    p.setPlayerTime(18000L, false);
                    d.playerTimeAltered = true;
                });
                t.at(ticks, () -> { });
                t.onEnd(() -> {
                    p.resetPlayerTime();
                    d.playerTimeAltered = false;
                });
                plugin.sessions().add(t);
                return Result.ok("noche durante " + ticks + " ticks");
            }
            if (!force && p.getWorld().hasStorm()) return Result.fail("ya está lloviendo de verdad");
            int ticks = LocationUtils.randomBetween(integer("rain.min-ticks", 300), integer("rain.max-ticks", 900));
            t.at(0, () -> {
                p.setPlayerWeather(WeatherType.DOWNFALL);
                d.playerWeatherAltered = true;
            });
            t.at(ticks, () -> { });
            t.onEnd(() -> {
                p.resetPlayerWeather();
                d.playerWeatherAltered = false;
            });
            plugin.sessions().add(t);
            return Result.ok("lluvia privada durante " + ticks + " ticks");
        }
    }

    /**
     * La brújula deja de apuntar al spawn. Apunta a otra parte durante un rato.
     * Si la casa de THEPROOFERIA existe, apunta allí.
     */
    public static final class CompassDrift extends Encounter {
        public CompassDrift(Main plugin) { super(plugin, "compass-drift", Category.ANOMALY); }

        @Override public String describe() { return "tu brújula apunta a otro sitio un rato (a su casa, si existe)"; }
        @Override protected double defaultWeight() { return 0.8; }
        @Override protected long defaultCooldownSeconds() { return 7200; }
        @Override protected int defaultMinStage() { return 3; }

        @Override
        public boolean available(Player p, PlayerData d) {
            return p.getInventory().contains(Material.COMPASS) && d.compassResetAt == 0;
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (!force && !available(p, d)) return Result.fail("no lleva brújula (o ya está desviada)");
            Location target = plugin.story().prooHouse;
            String where = "su casa";
            if (target == null || target.getWorld() != p.getWorld()) {
                target = LocationUtils.around(p, 300, 600);
                where = "un punto al azar";
            }
            p.setCompassTarget(target);
            int minutes = LocationUtils.randomBetween(integer("min-minutes", 10), integer("max-minutes", 25));
            d.compassResetAt = System.currentTimeMillis() + minutes * 60_000L;
            return Result.ok("brújula hacia " + where + " durante " + minutes + " min");
        }
    }

    /**
     * EL CARTEL QUE CAMBIA. Un cartel que dejó LASTSEEN (su casa, el poste, el archivo) dice
     * otra cosa... solo para ti, y solo mientras no te alejes. Player#sendSignChange: el cartel
     * real no cambia; tus amigos leerán lo de siempre.
     */
    public static final class SignShift extends Encounter {
        public SignShift(Main plugin) { super(plugin, "sign-shift", Category.ANOMALY); }

        @Override public String describe() { return "un cartel que ya habías leído dice otra cosa (solo para ti)"; }
        @Override public String group() { return "archive"; }
        @Override protected double defaultWeight() { return 1.2; }
        @Override protected long defaultCooldownSeconds() { return 3600; }
        @Override protected int defaultMinStage() { return 3; }

        private Location nearbySign(Player p, boolean force) {
            double r = num("radius", 24);
            for (Location l : plugin.structures().signs(p.getWorld())) {
                if (!p.getWorld().isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) continue;
                Location c = l.clone().add(0.5, 0.5, 0.5);
                if (c.distanceSquared(p.getLocation()) > r * r) continue;
                if (!(l.getBlock().getState() instanceof org.bukkit.block.Sign)) continue;
                if (!force && Sight.viewDot(p, c) > 0.3) continue; // cambia mientras no lo miras
                return l;
            }
            return null;
        }

        @Override
        public boolean available(Player p, PlayerData d) { return nearbySign(p, false) != null; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            Location l = nearbySign(p, force);
            if (l == null) return Result.fail("no hay ningún cartel de LASTSEEN cerca (o lo estás mirando)");
            List<String> texts = list("texts");
            String raw = texts.isEmpty() ? "|ya no vive|aqui|" : texts.get(ThreadLocalRandom.current().nextInt(texts.size()));
            raw = raw.replace("{player}", p.getName()).replace("{proo}", plugin.lore().prooName());
            String[] parts = (raw + "|||").split("\\|", -1);
            // Copia del estado del cartel, modificada y enviada solo a este cliente (sin update()).
            if (!(l.getBlock().getState() instanceof org.bukkit.block.Sign snapshot)) return Result.fail("ya no es un cartel");
            for (int i = 0; i < 4; i++) snapshot.getSide(org.bukkit.block.sign.Side.FRONT).line(i, net.kyori.adventure.text.Component.text(parts[i]));
            p.sendBlockUpdate(l, snapshot);
            int ticks = integer("duration-ticks", 6000);
            plugin.sessions().add(new Restore(p, l, ticks, num("restore-distance", 40)));
            return Result.ok("cartel en " + LocationUtils.format(l) + " -> " + String.join(" / ", parts[0], parts[1], parts[2], parts[3]));
        }

        /** Devuelve el texto real al cliente al alejarse, al acabar el tiempo o al salir. */
        private static final class Restore implements me.josema.horror.encounter.Session {
            private final java.util.UUID owner;
            private final Location sign;
            private final int ticks;
            private final double dist2;
            private int age;

            Restore(Player p, Location sign, int ticks, double dist) {
                this.owner = p.getUniqueId();
                this.sign = sign;
                this.ticks = ticks;
                this.dist2 = dist * dist;
            }

            @Override public java.util.UUID owner() { return owner; }
            @Override public String name() { return "sign-shift"; }

            @Override
            public boolean tick() {
                Player p = Bukkit.getPlayer(owner);
                if (p == null || p.getWorld() != sign.getWorld()) return false;
                if (++age > ticks) return false;
                return (age % 20 != 0) || p.getLocation().distanceSquared(sign) < dist2;
            }

            @Override
            public void end() {
                Player p = Bukkit.getPlayer(owner);
                if (p == null || p.getWorld() != sign.getWorld()) return; // al volver, el cliente recibe el real
                if (sign.getBlock().getState() instanceof org.bukkit.block.Sign real) p.sendBlockUpdate(sign, real);
            }
        }
    }
}
