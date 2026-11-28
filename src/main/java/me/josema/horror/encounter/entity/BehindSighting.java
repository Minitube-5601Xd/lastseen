package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/**
 * "Detrás de ti". Una figura se materializa a pocos bloques a la espalda del jugador,
 * SIEMPRE fuera de su pantalla. Si se da la vuelta, desaparece en el acto (tras 2 ticks
 * vista: un parpadeo, lo justo para dudar). Si no se gira, se va sola sin que la vea.
 *
 * Reglas para que no se note el truco:
 *  - nunca aparece dentro del campo de visión (producto escalar < -0.3: detrás de verdad),
 *  - a 4.5-8 bloques (no "dentro de la cámara"), sobre suelo firme,
 *  - no con el jugador volando, nadando, en vehículo, en combate o con otro encuentro.
 */
public final class BehindSighting extends PuppetSession {

    private final int vanishAfter;
    private final double maxDrift;
    private final Location start;

    public BehindSighting(Main plugin, Player p, Puppet body, String name, int vanishAfterTicks, int maxLifeTicks) {
        super(plugin, p, name, body);
        this.vanishAfter = Math.max(1, vanishAfterTicks);
        this.maxLife = maxLifeTicks;
        this.leaveTimeout = 40;
        this.maxDrift = 14;
        this.noticeTicks = 1;
        this.start = p.getLocation();
    }

    /** ¿Es buen momento para una aparición a la espalda? */
    public static boolean suitable(Player p) {
        return !p.isFlying() && !p.isGliding() && !p.isSwimming() && !p.isInsideVehicle() && !p.isSleeping()
                && p.getGameMode() != GameMode.SPECTATOR
                && p.getLocation().subtract(0, 0.2, 0).getBlock().getType().isSolid();
    }

    /** Sitio a la espalda del jugador, fuera de su vista. */
    public static Location spot(Player p, double min, double max) {
        for (int i = 0; i < 30; i++) {
            Location g = Spots.behindPlayer(p, min, max, 1);
            if (g == null) continue;
            if (Sight.viewDot(p, g.clone().add(0, 1, 0)) > -0.3) continue;
            if (Math.abs(g.getY() - p.getLocation().getY()) > 2) continue;
            return g;
        }
        return null;
    }

    @Override
    protected boolean behave(Player p, boolean seen) {
        if (age == 1) {
            plugin.ambient().play(p, puppet.location(), "minecraft:block.grass.step", SoundCategory.PLAYERS, 0.25, 0.8f);
        }
        if (seenTicks >= vanishAfter) {
            // Te has girado. Ya no está.
            plugin.story().countSeen(p.getUniqueId(), name.split(":")[0] + "-behind");
            endNow();
            return true;
        }
        if (!seen) puppet.face(p.getEyeLocation());
        if (LocationUtils.flatDistance(start, p.getLocation()) > maxDrift) leave();
        return true;
    }
}
