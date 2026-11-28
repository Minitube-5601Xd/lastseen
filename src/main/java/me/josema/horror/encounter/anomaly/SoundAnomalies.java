package me.josema.horror.encounter.anomaly;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.encounter.Timeline;
import me.josema.horror.utils.LocationUtils;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Anomalías de sonido. Todo suena SOLO para el jugador afectado. */
public final class SoundAnomalies {

    private SoundAnomalies() {}

    /** Pasos detrás de ti que paran si te das la vuelta (de la versión original). */
    public static final class Footsteps extends Encounter {
        public Footsteps(Main plugin) { super(plugin, "footsteps", Category.ANOMALY); }

        @Override public String group() { return "sound"; }
        @Override public String describe() { return "pasos detrás del jugador; paran si se gira"; }
        @Override protected double defaultWeight() { return 3.0; }
        @Override protected long defaultCooldownSeconds() { return 900; }

        @Override
        public boolean available(Player p, PlayerData d) {
            return !p.isFlying() && !p.isGliding() && !p.isSwimming()
                    && p.getLocation().subtract(0, 0.5, 0).getBlock().getType().isSolid();
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (!force && !available(p, d)) return Result.fail("el jugador no está de pie en suelo firme");
            double dist = num("distance", 4.0);
            int steps = LocationUtils.randomBetween(integer("min-steps", 3), integer("max-steps", 6));
            int interval = Math.max(4, integer("step-interval-ticks", 11));
            double volume = num("volume", 0.5);
            Timeline t = new Timeline("footsteps", p);
            final boolean[] stopped = {false};
            for (int i = 0; i < steps; i++) {
                t.at(20 + i * interval, () -> {
                    if (stopped[0]) return;
                    Location source = LocationUtils.behind(p, dist);
                    // Si el jugador se da la vuelta, los pasos se detienen: nunca hay nada que ver.
                    if (LocationUtils.isLooking(p, source, 0.6)) {
                        stopped[0] = true;
                        return;
                    }
                    Block under = p.getLocation().subtract(0, 0.5, 0).getBlock();
                    Sound s = under.getType().isAir() ? Sound.BLOCK_WOOD_STEP : under.getBlockData().getSoundGroup().getStepSound();
                    plugin.ambient().play(p, source, s, SoundCategory.PLAYERS, volume,
                            0.9f + ThreadLocalRandom.current().nextFloat() * 0.2f);
                    plugin.ambient().markSound(d);
                });
            }
            plugin.sessions().add(t);
            return Result.ok(steps + " pasos a " + dist + " bloques");
        }
    }

    /** Una puerta que se abre (y a veces se cierra) a lo lejos (de la versión original). */
    public static final class DistantDoor extends Encounter {
        public DistantDoor(Main plugin) { super(plugin, "distant-door", Category.ANOMALY); }

        @Override public String group() { return "sound"; }
        @Override public String describe() { return "una puerta que se abre y se cierra a lo lejos"; }
        @Override protected double defaultWeight() { return 2.0; }
        @Override protected long defaultCooldownSeconds() { return 1200; }
        @Override public boolean available(Player p, PlayerData d) { return !p.isInWater(); }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            Location source = LocationUtils.around(p, num("min-distance", 8), num("max-distance", 16));
            double volume = num("volume", 0.6);
            ThreadLocalRandom r = ThreadLocalRandom.current();
            Timeline t = new Timeline("distant-door", p);
            t.at(0, () -> plugin.ambient().play(p, source, Sound.BLOCK_WOODEN_DOOR_OPEN, SoundCategory.BLOCKS, volume, 0.95f + r.nextFloat() * 0.1f));
            if (r.nextDouble() < num("close-chance", 0.6)) {
                t.at(LocationUtils.randomBetween(30, 90), () ->
                        plugin.ambient().play(p, source, Sound.BLOCK_WOODEN_DOOR_CLOSE, SoundCategory.BLOCKS, volume, 0.95f));
            }
            plugin.ambient().markSound(d);
            plugin.sessions().add(t);
            return Result.ok("puerta a " + (int) source.distance(p.getLocation()) + " bloques");
        }
    }

    /** Sonidos raros en cuevas o cuando la cordura está baja (de la versión original). */
    public static final class CaveWhisper extends Encounter {
        public CaveWhisper(Main plugin) { super(plugin, "cave-whisper", Category.ANOMALY); }

        @Override public String group() { return "sound"; }
        @Override public String describe() { return "sonidos extraños en cuevas (o con la cordura baja)"; }
        @Override protected double defaultWeight() { return 2.0; }
        @Override protected long defaultCooldownSeconds() { return 1500; }
        @Override public boolean intense() { return true; }

        @Override
        public boolean available(Player p, PlayerData d) {
            return LocationUtils.isIsolated(p, 48) && (LocationUtils.isUnderground(p)
                    || d.sanity < num("low-sanity-threshold", 60));
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (!force && !available(p, d)) return Result.fail("ni bajo tierra ni con cordura baja, o acompañado");
            if (!plugin.ambient().playWhisper(p, d, num("volume", 0.7), force)) return Result.fail("sonido en cooldown");
            d.busyUntil = System.currentTimeMillis() + 5000L;
            return Result.ok("susurro");
        }
    }

    /**
     * Alguien pica piedra en algún sitio. Ritmo de pico real: golpes, rotura, pausa.
     * Bajo tierra suena dentro de la roca; en superficie, muy lejos y bajo.
     */
    public static final class DistantMining extends Encounter {
        public DistantMining(Main plugin) { super(plugin, "distant-mining", Category.ANOMALY); }

        @Override public String group() { return "sound"; }
        @Override public String describe() { return "alguien picando piedra donde no hay nadie"; }
        @Override protected double defaultWeight() { return 1.6; }
        @Override protected long defaultCooldownSeconds() { return 1800; }
        @Override protected int defaultMinStage() { return 2; }

        @Override
        public boolean available(Player p, PlayerData d) {
            return LocationUtils.isUnderground(p) && LocationUtils.isIsolated(p, 40);
        }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (!force && !available(p, d)) return Result.fail("hay que estar bajo tierra y solo");
            Location src = rockSpot(p, num("min-distance", 12), num("max-distance", 22));
            if (src == null) return Result.fail("no hay roca alrededor");
            boolean deep = src.getBlockY() < 0;
            String hit = deep ? "minecraft:block.deepslate.hit" : "minecraft:block.stone.hit";
            String brk = deep ? "minecraft:block.deepslate.break" : "minecraft:block.stone.break";
            double vol = num("volume", 0.55);
            Timeline t = new Timeline("distant-mining", p);
            int at = 0;
            int blocks = LocationUtils.randomBetween(integer("min-blocks", 2), integer("max-blocks", 5));
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int b = 0; b < blocks; b++) {
                int hits = 3 + r.nextInt(3);
                for (int h = 0; h < hits; h++) {
                    t.at(at, () -> plugin.ambient().play(p, src, hit, SoundCategory.BLOCKS, vol * 0.6, 0.8f));
                    at += 5;
                }
                t.at(at, () -> plugin.ambient().play(p, src, brk, SoundCategory.BLOCKS, vol, 0.9f));
                at += 14 + r.nextInt(30);
                // A veces se calla un rato... y luego sigue más cerca.
                if (r.nextDouble() < 0.25) at += 60 + r.nextInt(80);
            }
            plugin.ambient().markSound(d);
            plugin.sessions().add(t);
            d.busyUntil = System.currentTimeMillis() + at * 50L;
            return Result.ok(blocks + " bloques picados a " + (int) src.distance(p.getLocation()) + " bloques");
        }

        static Location rockSpot(Player p, double min, double max) {
            World w = p.getWorld();
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (int i = 0; i < 24; i++) {
                double ang = r.nextDouble() * Math.PI * 2;
                double dist = LocationUtils.randomBetween(min, max);
                Location l = p.getLocation().add(Math.cos(ang) * dist, r.nextInt(-4, 5), Math.sin(ang) * dist);
                if (!w.isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) continue;
                if (l.getBlock().getType().isSolid()) return l;
            }
            return null;
        }
    }

    /**
     * Silencio. Se cortan todos los sonidos del jugador (música incluida). Unos segundos
     * después, una única respiración muy cerca. Nada más.
     */
    public static final class Silence extends Encounter {
        public Silence(Main plugin) { super(plugin, "silence", Category.ANOMALY); }

        @Override public String group() { return "sound"; }
        @Override public String describe() { return "todo se calla de golpe; luego, una respiración"; }
        @Override protected double defaultWeight() { return 0.8; }
        @Override protected long defaultCooldownSeconds() { return 3600; }
        @Override protected int defaultMinStage() { return 3; }
        @Override public boolean intense() { return true; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            int wait = LocationUtils.randomBetween(integer("min-silence-ticks", 120), integer("max-silence-ticks", 220));
            boolean breath = chance() < num("breath-chance", 0.6) || force;
            Timeline t = new Timeline("silence", p);
            t.at(0, p::stopAllSounds);
            t.at(wait / 2, p::stopAllSounds);
            if (breath) {
                t.at(wait, () -> plugin.ambient().play(p, LocationUtils.behind(p, 1.6),
                        Sound.ENTITY_PLAYER_BREATH, SoundCategory.PLAYERS, num("volume", 0.5), 0.85f));
            }
            plugin.sessions().add(t);
            d.busyUntil = System.currentTimeMillis() + wait * 50L + 2000;
            return Result.ok("silencio de " + wait + " ticks" + (breath ? " + respiración" : ""));
        }
    }

    /** Sonidos de jugador en sitios vacíos: comer, ponerse armadura, abrir un cofre... */
    public static final class PlayerNoises extends Encounter {
        public PlayerNoises(Main plugin) { super(plugin, "player-noises", Category.ANOMALY); }

        @Override public String group() { return "sound"; }
        @Override public String describe() { return "ruidos de alguien jugando (comer, cofres, armadura) donde no hay nadie"; }
        @Override protected double defaultWeight() { return 1.2; }
        @Override protected long defaultCooldownSeconds() { return 2400; }
        @Override protected int defaultMinStage() { return 2; }
        @Override public boolean available(Player p, PlayerData d) { return LocationUtils.isIsolated(p, 32); }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            if (!force && !available(p, d)) return Result.fail("hay otros jugadores cerca (no tendría gracia)");
            Location src = LocationUtils.around(p, num("min-distance", 7), num("max-distance", 14));
            double vol = num("volume", 0.5);
            ThreadLocalRandom r = ThreadLocalRandom.current();
            Timeline t = new Timeline("player-noises", p);
            String what;
            switch (r.nextInt(4)) {
                case 0 -> {
                    what = "comer";
                    for (int i = 0; i < 6; i++) t.at(i * 4, () -> plugin.ambient().play(p, src, "minecraft:entity.generic.eat", SoundCategory.PLAYERS, vol, 0.95f + r.nextFloat() * 0.1f));
                    t.at(28, () -> plugin.ambient().play(p, src, "minecraft:entity.player.burp", SoundCategory.PLAYERS, vol * 0.8, 1f));
                }
                case 1 -> {
                    what = "cofre";
                    t.at(0, () -> plugin.ambient().play(p, src, "minecraft:block.chest.open", SoundCategory.BLOCKS, vol, 1f));
                    t.at(50, () -> plugin.ambient().play(p, src, "minecraft:block.chest.close", SoundCategory.BLOCKS, vol, 1f));
                }
                case 2 -> {
                    what = "armadura";
                    t.at(0, () -> plugin.ambient().play(p, src, "minecraft:item.armor.equip_iron", SoundCategory.PLAYERS, vol, 1f));
                    t.at(12, () -> plugin.ambient().play(p, src, "minecraft:item.armor.equip_iron", SoundCategory.PLAYERS, vol, 1f));
                }
                default -> {
                    what = "golpe";
                    t.at(0, () -> plugin.ambient().play(p, src, "minecraft:entity.player.attack.weak", SoundCategory.PLAYERS, vol, 1f));
                    t.at(9, () -> plugin.ambient().play(p, src, "minecraft:entity.player.hurt", SoundCategory.PLAYERS, vol * 0.7, 1f));
                }
            }
            plugin.ambient().markSound(d);
            plugin.sessions().add(t);
            return Result.ok(what + " a " + (int) src.distance(p.getLocation()) + " bloques");
        }
    }

    /**
     * 1.4.1 — DISTORSIÓN: una ráfaga corta de sonido roto, sin nada que lo cause. Un zumbido que
     * sube y se corta, una voz que no se entiende, o estática de radio. Solo lo oye el jugador.
     */
    public static final class Distortion extends Encounter {
        private static final List<String> KINDS = List.of("drone", "voice", "static");

        public Distortion(Main plugin) { super(plugin, "distortion", Category.ANOMALY); }

        @Override public String group() { return "sound"; }
        @Override public String describe() { return "una ráfaga de sonido distorsionado: zumbido, voz rota o estática"; }
        @Override protected double defaultWeight() { return 1.2; }
        @Override protected long defaultCooldownSeconds() { return 1200; }
        @Override protected int defaultMinStage() { return 2; }
        @Override public List<String> variants() { return KINDS; }

        @Override
        public Result start(Player p, PlayerData d, boolean force, String variant) {
            String k = variant == null ? KINDS.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(KINDS.size()))
                    : variant.toLowerCase(java.util.Locale.ROOT);
            if (!KINDS.contains(k)) return Result.fail("variante desconocida: " + variant + " (usa drone|voice|static)");
            int ticks = LocationUtils.randomBetween(integer("min-ticks", 30), integer("max-ticks", 70));
            int len = plugin.drone().burst(p, k, ticks);
            d.lastSoundMillis = System.currentTimeMillis();
            return Result.ok(k + " (" + len + " ticks)");
        }
    }
}
