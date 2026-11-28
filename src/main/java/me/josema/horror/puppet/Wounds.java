package me.josema.horror.puppet;

import me.josema.horror.Main;
import me.josema.horror.utils.Fx;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;

import java.util.function.Consumer;

/**
 * HERIDAS (1.5). THEPROOFERIA, Los Prestados y Los de Abajo se pueden golpear cuando te atacan. Aguantan
 * mucho, se tambalean y retroceden con cada golpe, y al final se "rompen": desaparecen de golpe con un
 * sonido horrible. Nunca mueren de verdad (vuelven otro día, y con más ganas).
 *
 * <p>Si la figura tiene cuerpo de entidad (el maniquí de THEPROOFERIA) los golpes llegan por el evento
 * de daño, con el daño real del arma. Si es una silueta de bloques, se usa una caja de golpes invisible
 * ({@link Interaction}) que sigue a la figura y el daño sale del atributo de ataque del jugador.
 */
public final class Wounds {

    private final Main plugin;
    private final Puppet body;
    private final String kind;
    private final double max;
    private double hp;
    private Interaction box;
    private long lastAttack;
    private int iframes;
    private boolean broken;
    private final Consumer<Player> onHurt, onBreak;

    public Wounds(Main plugin, Puppet body, String kind, double hp, Consumer<Player> onHurt, Consumer<Player> onBreak) {
        this.plugin = plugin;
        this.body = body;
        this.kind = kind;
        this.max = Math.max(1, hp);
        this.hp = this.max;
        this.onHurt = onHurt;
        this.onBreak = onBreak;
        if (body.body() != null) {
            plugin.puppets().onHit(body.body(), pl -> hit(pl, plugin.puppets().lastDamage()));
        } else {
            box = plugin.puppets().spawnHitbox(body.location(), 1.2f, (float) Math.max(1.6, body.height()), kind);
            if (box != null) {
                for (java.util.UUID id : body.viewers()) {
                    Player v = plugin.getServer().getPlayer(id);
                    if (v != null) v.showEntity(plugin, box);
                }
                lastAttack = box.getLastAttack() == null ? 0 : box.getLastAttack().getTimestamp();
            }
        }
    }

    public boolean broken() { return broken; }
    public double health() { return hp; }
    public String status() { return (int) Math.ceil(hp) + "/" + (int) max + " vida"; }

    /** Cada tick: la caja sigue a la figura y se miran los golpes. */
    public void tick() {
        if (iframes > 0) iframes--;
        if (box == null || !box.isValid() || broken) return;
        box.teleport(body.location());
        var at = box.getLastAttack();
        if (at != null && at.getTimestamp() != lastAttack) {
            lastAttack = at.getTimestamp();
            Player p = at.getPlayer() == null ? null : at.getPlayer().getPlayer();
            if (p != null) hit(p, attackDamage(p));
        }
    }

    /** El daño de un golpe "a mano" (sin evento de daño): el atributo de ataque del jugador. */
    static double attackDamage(Player p) {
        try {
            var a = p.getAttribute(org.bukkit.attribute.Attribute.ATTACK_DAMAGE);
            return a == null ? 1.0 : Math.max(1.0, a.getValue());
        } catch (RuntimeException | LinkageError ex) {
            return 2.0;
        }
    }

    private void hit(Player p, double damage) {
        if (broken || iframes > 0 || p == null) return;
        iframes = 8;
        hp -= Math.max(0.5, damage);
        Location c = body.location().add(0, body.height() * 0.55, 0);
        Material dust = kind.equals("below-one") ? Material.STONE : Material.BLACK_CONCRETE;
        Fx.world(c.getWorld(), Particle.BLOCK, c, 14, 0.25, 0.4, 0.25, 0.05, Color.BLACK, dust);
        Fx.world(c.getWorld(), Particle.SMOKE, c, 6, 0.2, 0.3, 0.2, 0.01, Color.BLACK, null);
        for (java.util.UUID id : body.viewers()) {
            Player v = plugin.getServer().getPlayer(id);
            if (v == null) continue;
            plugin.pack().sound(v, c, "lastseen:hit." + kind, kind.equals("below-one") ? "minecraft:block.stone.break" : "minecraft:entity.player.hurt",
                    SoundCategory.HOSTILE, 1.0, kind.equals("below-one") ? 0.6f : 0.55f);
        }
        // retrocede un poco, apartándose del golpe
        Location from = p.getLocation();
        Location away = body.location().add(body.location().toVector().subtract(from.toVector()).setY(0).normalize().multiply(0.7));
        body.step(away, 0.7, p.getEyeLocation());
        if (onHurt != null) onHurt.accept(p);
        if (hp <= 0) {
            broken = true;
            for (java.util.UUID id : body.viewers()) {
                Player v = plugin.getServer().getPlayer(id);
                if (v != null) plugin.pack().sound(v, c, "lastseen:break." + kind, "minecraft:entity.warden.death", SoundCategory.HOSTILE, 1.0, 1.4f);
            }
            Fx.world(c.getWorld(), Particle.BLOCK, c, 40, 0.35, 0.8, 0.35, 0.1, Color.BLACK, dust);
            if (onBreak != null) onBreak.accept(p);
        }
    }

    public void cleanup() {
        if (body.body() != null) plugin.puppets().onHit(body.body(), null);
        if (box != null) plugin.puppets().removeHitbox(box);
        box = null;
    }
}
