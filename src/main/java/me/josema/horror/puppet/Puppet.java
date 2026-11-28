package me.josema.horror.puppet;

import me.josema.horror.Main;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Una figura controlada por LASTSEEN. Dos "cuerpos" posibles con la misma API:
 *  - un Mannequin (skin real de jugador: THEPROOFERIA, el Suplente, la Repetición...), o
 *  - una {@link Silhouette} de BlockDisplays (negro puro y proporciones libres:
 *    el Observador y la Tibicena).
 *
 *  - Invisible por defecto: solo la ven los jugadores añadidos con {@link #addViewer}.
 *  - Sin IA: se mueve SOLO cuando el encuentro lo pide, paso a paso y pegada al suelo.
 *  - Invulnerable / sin hitbox, no persistente: nunca se guarda en el mundo.
 */
public final class Puppet {

    private final Main plugin;
    private final LivingEntity body;   // null si es una silueta
    private final Silhouette rig;      // null si es un cuerpo vivo
    private final String kind;
    private final Set<UUID> viewers = new HashSet<>();
    private boolean removed;

    Puppet(Main plugin, LivingEntity body, String kind) {
        this.plugin = plugin;
        this.body = body;
        this.rig = null;
        this.kind = kind;
    }

    Puppet(Main plugin, Silhouette rig, String kind) {
        this.plugin = plugin;
        this.body = null;
        this.rig = rig;
        this.kind = kind;
    }

    /** El cuerpo vivo (Mannequin/aldeano). Null en las siluetas. */
    public LivingEntity body() { return body; }
    public Silhouette rig() { return rig; }
    public boolean isSilhouette() { return rig != null; }
    public UUID id() { return rig != null ? rig.id() : body.getUniqueId(); }
    public String kind() { return kind; }
    public boolean valid() { return !removed && (rig != null ? rig.valid() : body.isValid()); }
    public Location location() { return rig != null ? rig.location() : body.getLocation(); }
    public Location eyeLocation() { return rig != null ? rig.eyeLocation() : body.getEyeLocation(); }
    public World world() { return location().getWorld(); }
    public Set<UUID> viewers() { return viewers; }
    public double height() { return rig != null ? rig.height() : body.getHeight(); }

    public void addViewer(Player p) {
        // El THEPROOFERIA de verdad nunca ve su propia figura (salvo while-real-player-online: always).
        if ("theprooferia".equals(kind) && p.getName().equalsIgnoreCase(plugin.lore().prooName())
                && !"always".equalsIgnoreCase(plugin.getConfig().getString("entities.theprooferia.while-real-player-online", "others")))
            return;
        if (!viewers.add(p.getUniqueId())) return;
        if (rig != null) rig.show(plugin, p);
        else p.showEntity(plugin, body);
        if (mask != null && mask.isValid()) p.showEntity(plugin, mask);
    }

    public void removeViewer(Player p) {
        if (!viewers.remove(p.getUniqueId())) return;
        if (rig != null) rig.hide(plugin, p);
        else p.hideEntity(plugin, body);
        if (mask != null && mask.isValid()) p.hideEntity(plugin, mask);
    }

    // ------------------------------------------------------------------
    //  1.4.2 — La cara borrada (THEPROOFERIA hostil)
    // ------------------------------------------------------------------

    private org.bukkit.entity.BlockDisplay mask;

    /**
     * La parte de delante de la cabeza, completamente negra: sin ojos, sin boca, sin rasgos. Es una
     * placa de bloque negro (brillo 0) pegada a la cara de la skin que sigue la cabeza cada tick.
     * Sin texturas nuevas ni paquetes: una BlockDisplay más, que solo ven los espectadores.
     */
    public void faceMask(boolean on) {
        if (body == null) return;   // las siluetas ya son negras
        if (!on) {
            if (mask != null && mask.isValid()) mask.remove();
            mask = null;
            return;
        }
        if (mask != null && mask.isValid()) return;
        mask = plugin.puppets().spawnMask(neck());
        if (mask == null) return;
        for (UUID id : viewers) {
            Player v = plugin.getServer().getPlayer(id);
            if (v != null) v.showEntity(plugin, mask);
        }
        updateMask();
    }

    public boolean masked() { return mask != null && mask.isValid(); }

    /** El cuello (donde gira la cabeza de un jugador): 1,5 bloques sobre los pies (menos agachado). */
    private Location neck() {
        Location l = body.getLocation();
        double h = body.getPose() == Pose.SNEAKING ? 1.2 : 1.5;
        Location n = l.clone().add(0, h * (body.getHeight() / 1.8), 0);
        n.setYaw(0f);
        n.setPitch(0f);
        return n;
    }

    /** La placa sigue a la cabeza (lo llama la sesión cada tick). */
    public void updateMask() {
        if (mask == null || !mask.isValid() || body == null || !body.isValid()) return;
        Location n = neck();
        if (mask.getLocation().distanceSquared(n) > 1.0E-4) mask.teleport(n);
        org.joml.Quaternionf q = new org.joml.Quaternionf().rotateY((float) Math.toRadians(-yaw())).rotateX((float) Math.toRadians(pitch()));
        float sc = (float) (body.getHeight() / 1.8);
        org.joml.Vector3f off = new org.joml.Vector3f(-0.255f * sc, 0f, 0.258f * sc).rotate(q);
        mask.setInterpolationDelay(0);
        mask.setInterpolationDuration(2);
        mask.setTransformation(new org.bukkit.util.Transformation(off, q, new org.joml.Vector3f(0.51f * sc, 0.51f * sc, 0.012f), new org.joml.Quaternionf()));
    }

    // ---- rotación (común a los dos cuerpos) ----

    public float yaw() { return rig != null ? rig.headYaw() : body.getLocation().getYaw(); }
    private float pitch() { return rig != null ? rig.pitch() : body.getLocation().getPitch(); }
    private float bodyYaw() { return rig != null ? rig.bodyYaw() : body.getBodyYaw(); }

    private void setRot(float yaw, float pitch, float bodyYaw) {
        if (rig != null) {
            rig.setRotation(yaw, pitch, bodyYaw);
        } else {
            body.setRotation(yaw, pitch);
            body.setBodyYaw(bodyYaw);
        }
    }

    // ------------------------------------------------------------------
    //  Mirada
    // ------------------------------------------------------------------

    /** Gira cabeza y cuerpo de golpe hacia un punto. */
    public void face(Location target) {
        Location eyes = eyeLocation();
        float yaw = LocationUtils.yawTo(eyes, target);
        setRot(yaw, LocationUtils.pitchTo(eyes, target), yaw);
    }

    /** Rotación absoluta. */
    public void rotate(float yaw, float pitch) {
        setRot(yaw, pitch, yaw);
    }

    /**
     * Gira poco a poco hacia un punto (máx. {@code maxDegrees} por llamada).
     * Con {@code headOnly} el cuerpo se queda quieto: solo se mueve la cabeza (hasta ~70º).
     * @return true cuando ya mira al objetivo.
     */
    public boolean turnTowards(Location target, float maxDegrees, boolean headOnly) {
        Location eyes = eyeLocation();
        float wantYaw = LocationUtils.yawTo(eyes, target);
        float wantPitch = LocationUtils.pitchTo(eyes, target);
        float curYaw = yaw(), curPitch = pitch(), by = bodyYaw();
        float dy = LocationUtils.wrap(wantYaw - curYaw);
        float newYaw = curYaw + Math.max(-maxDegrees, Math.min(maxDegrees, dy));
        if (headOnly) {
            float rel = LocationUtils.wrap(newYaw - by);
            if (Math.abs(rel) > headLimit) newYaw = by + Math.signum(rel) * headLimit;
        }
        float dp = wantPitch - curPitch;
        float newPitch = curPitch + Math.max(-maxDegrees, Math.min(maxDegrees, dp));
        setRot(newYaw, newPitch, headOnly ? by : newYaw);
        return Math.abs(dy) <= maxDegrees && Math.abs(dp) <= maxDegrees;
    }

    // ------------------------------------------------------------------
    //  Movimiento
    // ------------------------------------------------------------------

    /** Coloca la figura exactamente aquí (solo cuando nadie la está viendo, o en pasos cortos). */
    public void place(Location at) {
        if (rig != null) {
            double moved = LocationUtils.flatDistance(rig.location(), at);
            if (!Float.isNaN(at.getYaw()) && Math.abs(LocationUtils.wrap(at.getYaw() - rig.bodyYaw())) > 0.5f) {
                rig.setRotation(clampHead(rig.headYaw(), at.getYaw()), rig.pitch(), at.getYaw());
            }
            rig.teleport(at);
            rig.walk(moved);
        } else {
            body.teleport(at);
        }
    }

    /**
     * Da un paso hacia {@code dest} pegado al suelo (sube 1 bloque, baja hasta 3).
     * @param lookAt si no es null, la cabeza mira ahí mientras camina.
     * @return false si el camino está bloqueado.
     */
    public boolean step(Location dest, double speed, Location lookAt) {
        Location cur = location();
        if (dest.getWorld() != cur.getWorld()) return false;
        Vector delta = new Vector(dest.getX() - cur.getX(), 0, dest.getZ() - cur.getZ());
        double dist = delta.length();
        if (dist < 1.0E-3) {
            if (rig != null) rig.walk(0);
            return true;
        }
        Location next = dist <= speed ? dest.clone() : cur.clone().add(delta.multiply(speed / dist));
        Location g = LocationUtils.groundExact(next, 1, 3);
        if (g == null) return false;
        if (g.getY() - cur.getY() > 1.05) return false;
        float walkYaw = turnBody(bodyYaw(), LocationUtils.yawTo(cur, dest), maxBodyTurn);
        // Sin objetivo para la mirada, la cabeza CONSERVA su dirección (dentro de ±70º del cuerpo):
        // así la mirada lenta (Gaze) no se pelea con el movimiento.
        float headYaw = clampHead(yaw(), walkYaw), headPitch = pitch();
        if (lookAt != null) {
            Location eyes = eyeLocation();
            headYaw = LocationUtils.yawTo(eyes, lookAt);
            float rel = LocationUtils.wrap(headYaw - walkYaw);
            if (Math.abs(rel) > headLimit) headYaw = walkYaw + Math.signum(rel) * headLimit;
            headPitch = LocationUtils.pitchTo(eyes, lookAt);
        }
        if (rig != null) {
            rig.setRotation(headYaw, headPitch, walkYaw);
            rig.teleport(g);
            rig.walk(LocationUtils.flatDistance(cur, g));
        } else {
            g.setYaw(walkYaw);
            g.setPitch(0f);
            body.teleport(g);
            body.setRotation(headYaw, headPitch);
            body.setBodyYaw(walkYaw);
        }
        return true;
    }

    /** Cuánto puede girar el cuerpo por paso (grados). 180 = sin límite. */
    private float maxBodyTurn = 180f;

    public void setMaxBodyTurn(float deg) { maxBodyTurn = Math.max(1f, deg); }

    private static float turnBody(float cur, float want, float max) {
        float d = LocationUtils.wrap(want - cur);
        return cur + Math.max(-max, Math.min(max, d));
    }

    private float clampHead(float head, float body) {
        float rel = LocationUtils.wrap(head - body);
        return Math.abs(rel) > headLimit ? body + Math.signum(rel) * headLimit : head;
    }

    /** Cuánto puede girar la cabeza respecto al cuerpo (70 = humano; Los Prestados llegan a 180). */
    private float headLimit = 70f;

    public void setHeadLimit(float deg) { headLimit = Math.max(10f, Math.min(180f, deg)); }

    /** Gira solo el cuerpo hacia un punto (la cabeza se queda donde estaba si cabe). */
    public boolean turnBodyTowards(Location target, float maxDegrees) {
        float want = LocationUtils.yawTo(location(), target);
        float by = bodyYaw();
        float nb = turnBody(by, want, maxDegrees);
        setRot(clampHead(yaw(), nb), pitch(), nb);
        return Math.abs(LocationUtils.wrap(want - nb)) < 1f;
    }

    // ---- aspecto (solo siluetas) ----

    public void crouch(float amount, int ticks) { if (rig != null) rig.setCrouch(amount, ticks); }
    public void eyes(boolean open) { if (rig != null && rig.hasEyes()) rig.setEyesOpen(open); }
    public void material(org.bukkit.block.data.BlockData b) { if (rig != null) rig.setBlock(b); }
    /** Desplegarse (formas de Los Prestados): 0 = plegado, 1 = forma completa. */
    public void unfold(float amount, int ticks) { if (rig != null) rig.setUnfold(amount, ticks); }
    public void eyeLight(int level) { if (rig != null) rig.setEyeLight(level); }
    /** Un tick quieto: deja que la forma respire/tiemble y que el golpe termine. */
    public void idle() { if (rig != null) rig.idle(); }

    /**
     * Salto instantáneo a otro sitio (sin la interpolación de 3 ticks, que se vería cruzar).
     * Se oculta a sus espectadores, se mueve y vuelve a mostrarse al tick siguiente.
     * Úsalo solo cuando NADIE lo esté viendo.
     */
    public void relocate(Location to) {
        java.util.List<Player> was = new java.util.ArrayList<>();
        for (UUID id : new java.util.ArrayList<>(viewers)) {
            Player p = plugin.getServer().getPlayer(id);
            if (p == null) continue;
            was.add(p);
            removeViewer(p);
        }
        Location l = to.clone();
        if (rig != null) {
            rig.teleport(l);
            rig.setRotation(l.getYaw(), 0f, l.getYaw());
        } else {
            body.teleport(l);
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!valid()) return;
            for (Player p : was) if (p.isOnline() && p.getWorld() == world()) addViewer(p);
        }, 2L);
    }

    /** Desliza sin re-calcular suelo (asomarse 0.5 bloques detrás de un tronco). */
    public void slide(Location dest, double speed) {
        Location cur = location();
        Vector delta = dest.toVector().subtract(cur.toVector());
        double dist = delta.length();
        if (dist < 1.0E-3) return;
        Location next = dist <= speed ? dest.clone() : cur.clone().add(delta.multiply(speed / dist));
        if (rig != null) {
            rig.teleport(next);
            return;
        }
        float by = body.getBodyYaw();
        next.setYaw(cur.getYaw());
        next.setPitch(cur.getPitch());
        body.teleport(next);
        body.setBodyYaw(by);
    }

    public boolean near(Location dest, double eps) {
        return LocationUtils.flatDistance(location(), dest) <= eps;
    }

    // ------------------------------------------------------------------
    //  Detalles
    // ------------------------------------------------------------------

    public void sneak(boolean on) {
        if (body == null) return;
        try {
            body.setPose(on ? Pose.SNEAKING : Pose.STANDING);
        } catch (Exception ignored) {
            // Algunas entidades no admiten la pose: se ignora.
        }
    }

    public void showName(Component name) {
        if (body == null) return; // las siluetas no tienen nombre
        body.customName(name);
        body.setCustomNameVisible(name != null);
    }

    public void swing() {
        if (rig != null) rig.raiseArm();
        else body.swingMainHand();
    }

    /** Desaparición "a propósito": la silueta se estrecha hasta ser una línea. */
    public boolean thinOut(int ticks) {
        if (rig == null) return false;
        rig.thinOut(ticks);
        return true;
    }

    /** ¿Algún espectador la ve ahora mismo? */
    public boolean seenByAnyViewer(double maxDistance) {
        for (UUID id : viewers) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.isOnline() && Sight.seesFigure(p, location(), maxDistance, height())) return true;
        }
        return false;
    }

    public boolean hiddenFromAllViewers() {
        for (UUID id : viewers) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null && p.isOnline() && p.getWorld() == world()
                    && !Sight.hiddenFrom(p, location(), height())) return false;
        }
        return true;
    }

    public void remove() {
        if (removed) return;
        removed = true;
        plugin.puppets().forget(this);
        if (rig != null) rig.remove();
        else if (body.isValid()) body.remove();
        if (mask != null && mask.isValid()) mask.remove();
    }
}
