package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Skins;
import me.josema.horror.systems.Breadcrumbs;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * LA REPETICIÓN (idea original de LASTSEEN).
 *
 * A lo lejos, alguien camina. Lleva tu skin. Lleva tu nombre. Recorre EXACTAMENTE el camino
 * que tú hiciste hace 20, 40, 60 minutos, al mismo ritmo, parándose donde tú te paraste.
 * Una sesión anterior que se sigue reproduciendo.
 *
 * Si te acercas demasiado deja de andar... y gira la cabeza hacia ti.
 * El rastro solo existe en memoria (1 muestra por segundo, ~2 h) y nunca se guarda.
 */
public final class Rerun extends Encounter {

    public Rerun(Main plugin) {
        super(plugin, "rerun", Category.ENTITY);
    }

    @Override public String describe() { return "movimientos grabados: tú mismo, a lo lejos, repitiendo tu camino (y a veces te mira)"; }
    @Override protected double defaultWeight() { return 0.9; }
    @Override protected long defaultCooldownSeconds() { return 5400; }
    @Override protected int defaultMinStage() { return 3; }
    @Override public boolean intense() { return true; }

    @Override
    public boolean available(Player p, PlayerData d) {
        Breadcrumbs.Trail t = plugin.breadcrumbs().trail(p.getUniqueId());
        return t != null && t.size() > 60 * integer("min-age-minutes", 12) && !p.isFlying() && !p.isInsideVehicle();
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        Breadcrumbs.Trail trail = plugin.breadcrumbs().trail(p.getUniqueId());
        if (trail == null || trail.size() < 60) return Result.fail("todavía no hay rastro suficiente (hace falta jugar unos minutos)");
        long now = System.currentTimeMillis();
        long minAge = (force ? 1 : integer("min-age-minutes", 12)) * 60_000L;
        long maxAge = integer("max-age-minutes", 90) * 60_000L;
        double near = num("min-distance", 14), far = num("max-distance", 48);
        int minLen = force ? 12 : integer("min-path-seconds", 25);
        int maxLen = integer("max-path-seconds", 60);
        ThreadLocalRandom r = ThreadLocalRandom.current();

        for (int attempt = 0; attempt < 60; attempt++) {
            int start = r.nextInt(trail.size());
            Breadcrumbs.Crumb first = trail.get(start);
            long age = now - first.time();
            if (age < minAge || age > maxAge) continue;
            List<Location> path = new ArrayList<>();
            Location prev = null;
            for (int i = start; i < trail.size() && path.size() < maxLen; i++) {
                Breadcrumbs.Crumb c = trail.get(i);
                if (!c.valid() || now - c.time() < minAge) break;
                Location l = c.toLocation();
                if (l == null || l.getWorld() != p.getWorld()) break;
                if (prev != null && prev.distanceSquared(l) > 36) break; // teletransporte / caída
                double dist = l.distance(p.getLocation());
                if (dist < near || dist > far) break;
                path.add(l);
                prev = l;
            }
            if (path.size() < minLen) continue;
            Location begin = path.get(0);
            if (!force && !Sight.hiddenFrom(p, begin)) continue; // empieza donde no lo ves
            Puppet body = plugin.puppets().spawnMannequin(begin, Skins.copyOf(p), "rerun");
            if (body == null) return Result.fail("no se pudo crear la entidad");
            body.addViewer(p);
            if (bool("copy-equipment", true)) StandIn.copyEquipment(p, body);
            if (bool("nametag", true)) body.showName(Component.text(p.getName()));
            body.rotate(begin.getYaw(), 0f);
            plugin.sessions().add(new RerunSession(p, body, path));
            return Result.ok("repitiendo " + path.size() + " s de camino de hace " + (age / 60_000L) + " min");
        }
        return Result.fail("ningún tramo del rastro reciente pasa a " + (int) near + "-" + (int) far + " bloques de aquí");
    }

    private final class RerunSession extends PuppetSession {
        private final List<Location> path;
        private int index;
        private int sub;
        private boolean stopped;
        private int stare;

        RerunSession(Player p, Puppet body, List<Location> path) {
            super(Rerun.this.plugin, p, "rerun", body);
            this.path = path;
            this.maxLife = (path.size() + 30) * 20;
            this.noticeTicks = 20;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (leaving()) return true;
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (!stopped && dist < num("stop-distance", 8)) stopped = true;
            if (stopped) {
                // Se para. Y te mira.
                puppet.turnTowards(p.getEyeLocation(), 2.5f, true);
                if (++stare > 50) leave();
                return true;
            }
            if (index >= path.size() - 1) {
                leave();
                return true;
            }
            // Interpola entre dos muestras (1 s = 20 ticks): mismo ritmo exacto que tuviste tú.
            Location a = path.get(index), b = path.get(index + 1);
            double t = (sub + 1) / 20.0;
            Location at = a.clone().add(b.toVector().subtract(a.toVector()).multiply(t));
            float yaw = a.distanceSquared(b) > 0.01 ? LocationUtils.yawTo(a, b) : a.getYaw();
            at.setYaw(yaw);
            at.setPitch(0f);
            puppet.place(at);
            puppet.body().setBodyYaw(yaw);
            if (++sub >= 20) {
                sub = 0;
                index++;
            }
            return true;
        }
    }
}
