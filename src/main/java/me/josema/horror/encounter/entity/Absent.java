package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.encounter.Timeline;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Skins;
import me.josema.horror.utils.LocationUtils;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * EL AUSENTE. Posiciones de jugadores que quedaron registradas en la copia corrupta del
 * 19/11/2016 sin una identidad completa: un cuerpo quieto donde alguien estuvo AFK.
 *
 * Un jugador del servidor que NO está conectado aparece de pie en algún sitio,
 * con su nombre encima, completamente quieto. Como alguien que se fue AFK y se dejó el
 * cuerpo aquí. Mirando a una pared, al suelo o al cielo. A veces, unos segundos antes,
 * el chat dice que ha entrado. Cuando te alejas o dejas de mirarlo, "abandona la partida".
 *
 * Si llegas hasta él, le interrumpes: gira la cabeza de golpe y se cierra (encoge).
 */
public final class Absent extends Encounter {

    private static final List<String> VARIANTS = List.of("wall", "ground", "sky", "you", "rerun");

    /** 1.4.3: la Repetición ya no es una presencia aparte: es otra forma de la posición vacía (tú). */
    private final Rerun rerun;

    public Absent(Main plugin) {
        super(plugin, "absent", Category.ENTITY);
        this.rerun = new Rerun(plugin);
    }

    @Override public String describe() { return "un jugador de clase desconectado, quieto como un cuerpo AFK, con su nombre"; }
    @Override protected double defaultWeight() { return 0.9; }
    @Override protected long defaultCooldownSeconds() { return 3600; }
    @Override protected long defaultGlobalCooldownSeconds() { return 900; }
    @Override protected int defaultMinStage() { return 2; }
    @Override public List<String> variants() { return VARIANTS; }

    @Override
    public boolean available(Player p, PlayerData d) {
        return (plugin.lore().offlineClassName() != null && !p.isFlying()) || rerun.available(p, d);
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        String v = pickVariant(variant, VARIANTS, 2.0, 1.0, 1.0, 1.0, num("rerun-weight", 1.6));
        if (v == null) return Result.fail("variante desconocida: " + variant);
        String name = plugin.lore().offlineClassName();
        if (v.equals("rerun") || name == null) {
            if (rerun.available(p, d) || force) {
                Result r = rerun.start(p, d, force, null);
                if (r.ok() || v.equals("rerun")) return r;
            }
            if (name == null) return Result.fail("todos los nombres de clase están conectados y no hay recorrido que repetir");
            v = "wall";
        }

        Location spot = Spots.ground(p, num("min-distance", 22), num("max-distance", 44), true, !force, 80);
        if (spot == null) return Result.fail("no hay sitio visible y fuera de la vista");

        Puppet body = plugin.puppets().spawnMannequin(spot, Skins.byName(name), "absent");
        if (body == null) return Result.fail("no se pudo crear la entidad");
        body.addViewer(p);
        body.showName(Component.text(name));

        switch (v) {
            case "wall" -> {
                BlockFace f = facingSolid(spot.getBlock());
                if (f != null) body.rotate(Spots.yawOf(f), 0f);
                else body.rotate((float) (Math.random() * 360 - 180), 0f);
            }
            case "ground" -> body.rotate((float) (Math.random() * 360 - 180), 80f);
            case "sky" -> body.rotate((float) (Math.random() * 360 - 180), -75f);
            default -> body.face(p.getEyeLocation()); // "you": te está mirando, sin más
        }

        boolean announce = chance() < num("announce-chance", 0.35);
        if (announce) p.sendMessage(plugin.lore().join(name));
        plugin.sessions().add(new AbsentSession(p, body, name, announce || chance() < num("leave-message-chance", 0.35)));
        return Result.ok(name + " (" + v + ") a " + (int) spot.distance(p.getLocation()) + " bloques");
    }

    private static BlockFace facingSolid(Block feet) {
        for (int dist = 1; dist <= 2; dist++) {
            for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                if (feet.getRelative(f, dist).getRelative(BlockFace.UP).getType().isSolid()) return f;
            }
        }
        return null;
    }

    private final class AbsentSession extends PuppetSession {
        private final String who;
        private final boolean leaveMessage;

        AbsentSession(Player p, Puppet body, String who, boolean leaveMessage) {
            super(Absent.this.plugin, p, "absent", body);
            this.who = who;
            this.leaveMessage = leaveMessage;
            this.maxLife = integer("max-lifetime-seconds", 150) * 20;
            this.noticeTicks = 20;
        }

        @Override protected String memoryType() { return "absent"; }

        private int caught = -1;

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            // 1.3: si llegas hasta él, le has interrumpido. Gira la cabeza de golpe hacia ti,
            // se queda así un instante y se "cierra": encoge hasta no estar. A propósito.
            if (caught < 0 && dist < num("interrupt-distance", 6)) {
                caught = 0;
                puppet.face(p.getEyeLocation());
                puppet.body().setRotation(puppet.body().getLocation().getYaw(), 0f);
                puppet.showName(null);
            }
            if (caught >= 0) {
                caught++;
                int hold = integer("interrupt-hold-ticks", 10);
                int fade = integer("interrupt-fade-ticks", 7);
                if (caught == hold) plugin.ambient().play(p, puppet.location(), "minecraft:block.wool.break", org.bukkit.SoundCategory.PLAYERS, 0.4, 0.5f);
                if (caught > hold) {
                    var sc = puppet.body().getAttribute(org.bukkit.attribute.Attribute.SCALE);
                    double k = 1.0 - (caught - hold) / (double) fade;
                    if (sc != null) sc.setBaseValue(Math.max(0.0625, k));
                    if (caught >= hold + fade) endNow();
                }
                return true;
            }
            if (dist < num("approach-distance", 18)) leave();
            if (noticed && totalSeen > 80 && !seen) leave();
            return true;
        }

        @Override
        protected void onEnd() {
            Player p = player();
            if (p == null || !leaveMessage) return;
            Timeline t = new Timeline("absent:leave", p);
            t.at(LocationUtils.randomBetween(10, 60), () -> p.sendMessage(plugin.lore().leave(who)));
            plugin.sessions().add(t);
        }
    }

}
