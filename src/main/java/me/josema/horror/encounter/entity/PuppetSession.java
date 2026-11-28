package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.encounter.Session;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.utils.Sight;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * Base para cualquier encuentro con una figura. Lleva la cuenta de cuánto tiempo la ha
 * visto el jugador y aplica la regla de oro:
 *
 *   NUNCA desaparece delante de los ojos. Cuando quiere irse ({@link #leave()}),
 *   espera a que el jugador mire a otro lado o algo la tape. Solo si eso tarda
 *   demasiado (configurable) se va igualmente.
 */
public abstract class PuppetSession implements Session {

    protected final Main plugin;
    protected final UUID owner;
    protected final String name;
    protected final World world;
    protected Puppet puppet;

    protected int age;
    /** Ticks seguidos que el jugador lleva viéndola. */
    protected int seenTicks;
    /** Ticks totales vista. */
    protected int totalSeen;
    /** Ya la ha "registrado" (la ha visto al menos {@link #noticeTicks} seguidos). */
    protected boolean noticed;
    protected int noticeTicks = 12;

    protected int maxLife = 20 * 60;
    protected int leaveTimeout = 20 * 12;
    protected double maxDistance = 140;

    private boolean leaving;
    private int leavingFor;
    private boolean gone;

    protected PuppetSession(Main plugin, Player owner, String name, Puppet puppet) {
        this.plugin = plugin;
        this.owner = owner.getUniqueId();
        this.name = name;
        this.world = owner.getWorld();
        this.puppet = puppet;
    }

    @Override public UUID owner() { return owner; }
    @Override public String name() { return name; }

    protected Player player() { return Bukkit.getPlayer(owner); }

    /** Pide irse en cuanto nadie mire. */
    protected void leave() { leaving = true; }
    protected boolean leaving() { return leaving; }
    /** Cancela una salida pedida (p. ej. un Prestado al que le pegan justo cuando se iba). */
    protected void stay() {
        leaving = false;
        leavingFor = 0;
    }

    /** Termina en este mismo tick, aunque se la esté mirando (desapariciones deliberadas). */
    protected void endNow() { gone = true; }

    /**
     * 1.4.2 — Entrega la figura a otra sesión (p. ej. la Tibicena pasa de mirarte a hablar
     * contigo): esta sesión termina sin borrarla. Nunca hay dos figuras.
     */
    public Puppet release() {
        Puppet p = puppet;
        puppet = null;
        gone = true;
        return p;
    }

    /**
     * 1.4.2 — ¿Se le puede "calmar" ahora (la visita agradable de la Tibicena)? Por defecto no;
     * las sesiones de la Tibicena lo permiten mientras miran, giran o esperan, nunca persiguiendo.
     */
    public boolean calmable() { return false; }

    /** Ticks que lleva viva. */
    public int age() { return age; }

    /** La figura (solo lectura, para comprobaciones de fuera). */
    public Puppet figure() { return puppet; }

    @Override
    public final boolean tick() {
        Player p = player();
        if (p == null || !p.isOnline() || p.isDead() || p.getWorld() != world) return false;
        if (p.getGameMode() == GameMode.SPECTATOR) return false;
        if (puppet == null || !puppet.valid() || gone) return false;
        if (p.getLocation().distanceSquared(puppet.location()) > maxDistance * maxDistance) return false;
        age++;

        boolean seen = Sight.seesFigure(p, puppet.location(), maxDistance, puppet.height());
        if (seen) {
            seenTicks++;
            totalSeen++;
            if (!noticed && seenTicks >= noticeTicks) {
                noticed = true;
                onNoticed(p);
            }
        } else {
            seenTicks = 0;
        }

        if (age >= maxLife) leaving = true;
        if (leaving) {
            leavingFor++;
            if (canVanish(p)) return false;
            if (leavingFor >= leaveTimeout) return false;
        }
        boolean alive = behave(p, seen);
        // 1.4.1: si este tick nadie la movió, la silueta se asienta (no se queda a mitad de paso)
        if (alive && !gone && puppet != null && puppet.rig() != null) puppet.rig().settle();
        if (alive && !gone && puppet != null && puppet.masked()) puppet.updateMask();
        return alive && !gone;
    }

    /** Por defecto: puede desaparecer si está fuera de la vista o tapada para todos sus espectadores. */
    protected boolean canVanish(Player p) {
        return Sight.hiddenFrom(p, puppet.location(), puppet.height()) && puppet.hiddenFromAllViewers();
    }

    /** Lógica de cada encuentro. @return false para terminar ya (solo si es seguro). */
    protected abstract boolean behave(Player p, boolean seen);

    /** El jugador la ha visto de verdad (una vez por sesión). */
    protected void onNoticed(Player p) {
        String base = name.split(":")[0];
        plugin.story().countSeen(p.getUniqueId(), base + "-noticed");
        plugin.encounters().fire(p, base + "-noticed");
        String mem = memoryType();
        if (mem != null) plugin.story().remember(mem, puppet.location(), p);
    }

    /** Tipo de marca de memoria al ser vista (null = no se recuerda). */
    protected String memoryType() { return null; }

    @Override
    public void end() {
        if (puppet != null) puppet.remove();
        onEnd();
    }

    protected void onEnd() { }
}
