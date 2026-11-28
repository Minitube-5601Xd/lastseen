package me.josema.horror.puppet;

import me.josema.horror.utils.LocationUtils;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.concurrent.ThreadLocalRandom;

/**
 * La mirada. Generaliza lo que hacía la Repetición (mirar a cualquier parte y, al acercarte,
 * girar la cabeza despacio hacia ti), con imperfección:
 *
 *  IDLE   mira a puntos arbitrarios, cambia cada pocos segundos, despacio.
 *  TRACK  te sigue con la mirada CON RETRASO (mira donde estabas hace unos ticks) y con un
 *         pequeño error; a veces aparta la vista y vuelve.
 *  LOCK   te mira de frente, deliberado (persecuciones, "ya te estaba mirando").
 *
 * Solo gira la CABEZA (hasta ~70º respecto al cuerpo): el cuerpo y su dirección de marcha
 * no se tocan. Barato: un par de operaciones vectoriales por tick.
 */
public final class Gaze {

    public enum Mode { IDLE, TRACK, LOCK }

    private final double distance;
    private final float speed;
    private final int lag;
    private final double lookAwayChance;
    private final float error;
    private final ArrayDeque<Location> history = new ArrayDeque<>();
    private Mode mode = Mode.IDLE;
    private int timer;
    private float idleYawOffset;
    private float idlePitch;
    private Vector noise = new Vector();

    public Gaze(double distance, float speed, int lag, double lookAwayChance, float error) {
        this.distance = distance;
        this.speed = speed;
        this.lag = Math.max(0, lag);
        this.lookAwayChance = lookAwayChance;
        this.error = error;
    }

    /** Lee "gaze" de una sección de entidad, con los valores globales como respaldo. */
    public static Gaze of(ConfigurationSection global, ConfigurationSection entity) {
        return new Gaze(get(global, entity, "distance", 28), (float) get(global, entity, "speed", 2.2),
                (int) get(global, entity, "lag-ticks", 8), get(global, entity, "look-away-chance", 0.006),
                (float) get(global, entity, "error-degrees", 4));
    }

    private static double get(ConfigurationSection g, ConfigurationSection e, String k, double def) {
        if (e != null && e.contains(k)) return e.getDouble(k);
        if (g != null && g.contains(k)) return g.getDouble(k);
        return def;
    }

    public Mode mode() { return mode; }

    /** Fija el modo (p. ej. LOCK al empezar una persecución). */
    public void set(Mode m) {
        mode = m;
        timer = 0;
    }

    /** "Ya te estaba mirando": empieza en TRACK con la cabeza ya orientada. */
    public void startLookingAt(Puppet p, Player target) {
        p.turnTowards(target.getEyeLocation(), 180f, true);
        mode = Mode.TRACK;
    }

    public void tick(Puppet p, Player target) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        history.addLast(target.getEyeLocation());
        while (history.size() > lag + 1) history.removeFirst();
        double dist = target.getWorld() == p.world() ? LocationUtils.flatDistance(p.location(), target.getLocation()) : 1e9;
        timer++;

        switch (mode) {
            case LOCK -> p.turnTowards(target.getEyeLocation(), speed * 2.5f, true);
            case TRACK -> {
                if (timer % 15 == 0) noise = new Vector(r.nextDouble(-1, 1), r.nextDouble(-0.5, 0.5), r.nextDouble(-1, 1))
                        .multiply(Math.tan(Math.toRadians(error)) * Math.max(2, dist));
                Location aim = history.peekFirst().clone().add(noise);
                p.turnTowards(aim, speed, true);
                if (dist > distance * 1.3 || r.nextDouble() < lookAwayChance) {
                    pickIdle(p);
                    mode = Mode.IDLE;
                    timer = -r.nextInt(40, 120); // aparta la vista un rato
                }
            }
            default -> {
                if (timer > 0 && dist <= distance && r.nextDouble() < 0.04) {
                    mode = Mode.TRACK;
                    timer = 0;
                    return;
                }
                if (timer % 70 == 0) pickIdle(p);
                Location eye = p.eyeLocation();
                float yaw = bodyYawOf(p) + idleYawOffset;
                Vector dir = dirOf(yaw, idlePitch);
                p.turnTowards(eye.clone().add(dir.multiply(10)), speed * 0.5f, true);
            }
        }
    }

    private void pickIdle(Puppet p) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        idleYawOffset = (float) r.nextDouble(-65, 65);
        idlePitch = (float) r.nextDouble(-15, 35);
    }

    private static float bodyYawOf(Puppet p) {
        return p.isSilhouette() ? p.rig().bodyYaw() : p.body().getBodyYaw();
    }

    private static Vector dirOf(float yaw, float pitch) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        return new Vector(-Math.sin(ry) * Math.cos(rp), -Math.sin(rp), Math.cos(ry) * Math.cos(rp));
    }
}
