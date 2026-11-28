package me.josema.horror.puppet;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.utils.Sight;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

/**
 * Persecución física para cualquier figura (Mannequin o silueta). Lo usan la cacería de
 * THEPROOFERIA, la Tibicena hostil y el Suplente hostil.
 *
 * Movimiento (config "method"):
 *  - waypoints (por defecto): ruta propia con {@link GridPath} (A* acotado), recalculada
 *    cada {@code recalc-ticks} o cuando el objetivo se aleja del final de la ruta. La figura
 *    camina de punto en punto pegada al suelo: nunca atraviesa bloques.
 *  - pathfinder: el zombi invisible de 1.0 (Pathfinder de Paper), ahora esperando a que pise
 *    el suelo antes de pedir ruta y con más rango de seguimiento.
 *
 * Si no hay ruta: se para y mira; si sigue sin haberla, o bien se retira, o (una vez, y solo si
 * NADIE lo está viendo) reaparece más adelante en un sitio con ruta, nunca a menos de 14 bloques.
 */
public final class Chaser {

    public enum State { WARMUP, CHASE, STARE, RETREAT, DONE }

    private final Main plugin;
    private final Puppet body;
    private final Player target;
    private final String kind;

    // config
    private final String method;
    private double speed;
    private final int recalc;
    private final int maxNodes;
    private final int maxDrop;
    private final boolean allowWater;
    private final double maxPursuit;
    private final double reach;
    private final double damage;
    private final int attackCooldown;
    private final int maxHits;
    private final int loseSightTicks;
    private final int stareTicks;
    private int repositionsLeft;
    private boolean passive;
    /** [1.3] Paciencia (ticks): sin ruta, en vez de irse espera escondido y vuelve a intentarlo. */
    private final int patience;
    private int waited;
    /** [1.3] Forma de andar: steady (constante) o lurch (zancadas: se lanza, se para, se lanza). */
    private final String gait;

    // estado
    private State state;
    private Mob driver;
    private List<int[]> path;
    private int idx;
    private int tick;
    private int noRoute;
    private int cooldown;
    private int hits;
    private int lostSight;
    private int stare;
    private Location goal;
    private String lastFailure = "";
    private String endReason = "";
    private int routesFound;

    public Chaser(Main plugin, Puppet body, Player target, String kind, ConfigurationSection c) {
        this.plugin = plugin;
        this.body = body;
        this.target = target;
        this.kind = kind;
        this.method = c == null ? "waypoints" : c.getString("method", "waypoints").toLowerCase(Locale.ROOT);
        this.speed = c == null ? 0.2 : c.getDouble("move-speed", 0.2);
        this.recalc = Math.max(5, c == null ? 20 : c.getInt("recalc-ticks", 20));
        this.maxNodes = Math.max(200, c == null ? 2500 : c.getInt("max-nodes", 2500));
        this.maxDrop = c == null ? 3 : c.getInt("max-drop", 3);
        this.allowWater = c != null && c.getBoolean("allow-water", false);
        this.maxPursuit = c == null ? 48 : c.getDouble("max-pursuit-distance", 48);
        this.reach = c == null ? 2.2 : c.getDouble("reach", 2.2);
        this.damage = c == null ? 3 : c.getDouble("damage", 3);
        this.attackCooldown = c == null ? 22 : c.getInt("attack-cooldown-ticks", 22);
        this.maxHits = c == null ? 3 : c.getInt("max-hits", 3);
        this.loseSightTicks = c == null ? 0 : c.getInt("lose-sight-ticks", 0);
        this.stareTicks = c == null ? 50 : c.getInt("stare-ticks", 50);
        this.repositionsLeft = c == null ? 1 : c.getInt("repositions", 1);
        this.patience = (c == null ? 0 : c.getInt("patience-seconds", 0)) * 20;
        this.gait = c == null ? "steady" : c.getString("gait", "steady").toLowerCase(Locale.ROOT);
        int turn = c == null ? 180 : c.getInt("body-turn-degrees", 180);
        body.setMaxBodyTurn(turn);
        this.state = method.equals("pathfinder") ? State.WARMUP : State.CHASE;
        if (state == State.WARMUP) {
            driver = plugin.puppets().spawnDriver(body.location(), c == null ? 0.27 : c.getDouble("pathfinder-speed", 0.27));
            if (driver == null || !driver.isValid()) {
                plugin.puppets().removeDriver(driver);
                driver = null;
                lastFailure = "el conductor (zombi) fue eliminado por el mundo; se usan waypoints";
                state = State.CHASE;
            }
        }
    }

    // ------------------------------------------------------------------
    //  Comprobación previa (para que /lastseen test no diga "ha empezado" si no se puede mover)
    // ------------------------------------------------------------------

    /** Busca una ruta ya, sin moverse. */
    public static GridPath.Result probe(Location from, Location to, ConfigurationSection c) {
        if (from.getWorld() != to.getWorld()) return new GridPath.Result(null, 0, "mundos distintos");
        WorldCells cells = new WorldCells(from.getWorld(), c != null && c.getBoolean("allow-water", false));
        return GridPath.find(cells, from.getBlockX(), from.getBlockY(), from.getBlockZ(),
                to.getBlockX(), to.getBlockY(), to.getBlockZ(),
                c == null ? 2500 : c.getInt("max-nodes", 2500), c == null ? 3 : c.getInt("max-drop", 3), 1.5);
    }

    // ------------------------------------------------------------------

    public State state() { return state; }

    /** Cambia la velocidad (acercarse despacio / perseguir). */
    public void setSpeed(double s) { this.speed = s; }

    /** Desactiva el ataque (fase de acercamiento). */
    public void setPassive(boolean passive) { this.passive = passive; }
    public String endReason() { return endReason; }
    public int hits() { return hits; }
    public String method() { return driver != null ? "pathfinder" : "waypoints"; }

    /** Una línea para /lastseen debug <jugador>. */
    public String status() {
        double d = target.getWorld() == body.world() ? body.location().distance(target.getLocation()) : -1;
        return String.format(Locale.ROOT, "%s método=%s estado=%s dist=%.1f ruta=%s golpes=%d/%s%s%s",
                kind, method(), state, d, path == null ? "no" : (path.size() - idx) + " pasos", hits,
                maxHits <= 0 ? "∞" : String.valueOf(maxHits),
                waited > 0 ? " esperando=" + waited / 20 + "s" : "",
                lastFailure.isEmpty() ? "" : " último fallo: " + lastFailure);
    }

    private void end(State s, String why) {
        if (state == s) return;
        state = s;
        if (s == State.RETREAT || s == State.DONE) endReason = why;
        plugin.debug("persecución " + kind + " -> " + s + (why == null ? "" : " (" + why + ")"));
    }

    /** Llamar cada tick. */
    public State tick() {
        tick++;
        if (!target.isOnline() || target.isDead()) {
            end(State.DONE, "objetivo desconectado o muerto");
            return state;
        }
        if (target.getWorld() != body.world()) {
            end(State.DONE, "el objetivo cambió de mundo");
            return state;
        }
        if (target.getGameMode() == GameMode.SPECTATOR) end(State.RETREAT, "objetivo en espectador");
        double dist = body.location().distance(target.getLocation());
        if (state == State.CHASE && dist > maxPursuit) end(State.RETREAT, "demasiado lejos (" + (int) dist + " > " + (int) maxPursuit + ")");

        // 1.4.1: el zumbido distorsionado mientras te persigue de verdad
        if (state == State.CHASE && !passive) plugin.drone().chase(target, kind, dist);
        else plugin.drone().stop(target);
        switch (state) {
            case WARMUP -> warmup();
            case CHASE -> chase(dist);
            case STARE -> {
                body.turnTowards(target.getEyeLocation(), 6f, false);
                if (++stare > stareTicks) {
                    // última oportunidad: ¿hay ruta ahora?
                    GridPath.Result r = probe(body.location(), target.getLocation(), null);
                    if (r.found() && noRoute < recalc * 8) {
                        path = r.path();
                        idx = 1;
                        noRoute = 0;
                        stare = 0;
                        end(State.CHASE, null);
                    } else if (!tryReposition()) {
                        if (waited < patience) {
                            // Persistente: no se va. Espera mirando y lo vuelve a intentar cada 2 s.
                            waited += stare;
                            stare = Math.max(0, stareTicks - 40);
                            lastFailure = "esperando ruta (" + waited / 20 + "/" + patience / 20 + " s): " + lastFailure;
                        } else {
                            end(State.RETREAT, "sin ruta: " + lastFailure);
                        }
                    }
                }
            }
            default -> { }
        }
        return state;
    }

    private void warmup() {
        if (driver == null || !driver.isValid()) {
            driver = null;
            state = State.CHASE;
            return;
        }
        follow();
        // El bug de 1.0: Pathfinder#findPath devuelve null si el mob aún no pisa el suelo.
        if (driver.isOnGround() || tick > 40) {
            if (driver.getPathfinder().findPath(target) == null) {
                lastFailure = "el pathfinder de Paper no encuentra ruta; se usan waypoints";
                plugin.puppets().removeDriver(driver);
                driver = null;
            }
            state = State.CHASE;
        }
    }

    private void follow() {
        if (driver == null) return;
        Location dl = driver.getLocation();
        Location cur = body.location();
        dl.setYaw(cur.getYaw());
        dl.setPitch(cur.getPitch());
        body.place(dl);
    }

    private void chase(double dist) {
        if (cooldown > 0) cooldown--;
        Location eye = target.getEyeLocation();

        if (driver != null) {
            if (!driver.isValid()) {
                driver = null;
            } else {
                if (tick % recalc == 1) driver.getPathfinder().moveTo(target, 1.0);
                follow();
                body.turnTowards(eye, 10f, true);
                if (!driver.getPathfinder().hasPath() && driver.isOnGround() && dist > 3) noRoute++;
                else noRoute = 0;
                if (noRoute > recalc * 3) {
                    lastFailure = "el zombi no tiene ruta (¿puerta cerrada?)";
                    stare = 0;
                    end(State.STARE, null);
                }
            }
        }
        if (driver == null) {
            boolean goalMoved = goal == null || goal.getWorld() != target.getWorld() || goal.distanceSquared(target.getLocation()) > 6.25;
            if (path == null || tick % recalc == 0 || (goalMoved && tick % 5 == 0)) {
                // 1.4.2: el objetivo es el SUELO bajo el jugador. Antes era el bloque de sus pies, y
                // cuando saltaba (al correr se salta todo el rato) ese bloque estaba en el aire: la
                // búsqueda fallaba, se tiraba la ruta y la figura se quedaba quieta hasta el siguiente
                // cálculo. Ese era el parón en mitad de la persecución.
                WorldCells cells = new WorldCells(body.world(), allowWater);
                int gx = target.getLocation().getBlockX(), gz = target.getLocation().getBlockZ();
                int gy = groundY(cells, gx, target.getLocation().getBlockY(), gz);
                int sy = groundY(cells, body.location().getBlockX(), body.location().getBlockY(), body.location().getBlockZ());
                GridPath.Result r = GridPath.find(cells,
                        body.location().getBlockX(), sy, body.location().getBlockZ(),
                        gx, gy, gz, maxNodes, maxDrop, 1.5);
                goal = target.getLocation();
                if (r.found()) {
                    // 1.4.2: ruta acortada en línea recta, y se empieza por el punto que tiene DELANTE
                    // (antes empezaba por el centro del bloque donde ya estaba: medio paso atrás).
                    path = GridPath.smooth(new WorldCells(body.world(), allowWater), r.path(), 8);
                    idx = ahead(path);
                    noRoute = 0;
                    routesFound++;
                } else {
                    // un fallo suelto no para a nadie: se sigue la ruta que había mientras quede
                    lastFailure = r.reason();
                    noRoute += recalc;
                    if (path != null && idx >= path.size() - 1) path = null;
                }
            }
            boolean direct = dist < 4.5 && Math.abs(target.getLocation().getY() - body.location().getY()) < 1.2
                    && Sight.clearLine(body.eyeLocation(), eye, false);
            double sp = staggered > 0 ? 0.0 : speed * gaitFactor();
            if (staggered > 0) staggered--;
            if (direct && dist > 1.2) {
                // Último tramo: directo al jugador (la rejilla de bloques no hace falta y a veces
                // se queda a un paso por redondeo: losas, alfombras, bordes).
                if (!body.step(target.getLocation(), sp, eye)) path = null;
                else waited = 0;
            } else if (path != null && dist > 1.4) {
                if (idx >= path.size()) idx = path.size() - 1;
                // 1.4.2: si el punto está a menos de un paso, se pasa al siguiente ANTES de moverse
                // (antes ese tick solo avanzaba lo que faltaba hasta el punto: un frenazo por bloque).
                while (idx < path.size() - 1 && flatTo(path.get(idx)) < Math.max(0.35, sp)) idx++;
                int[] wp = path.get(idx);
                Location to = new Location(body.world(), wp[0] + 0.5, wp[1], wp[2] + 0.5);
                if (sp <= 0.001) {
                    body.turnTowards(eye, 4f, true);   // entre zancadas: quieto, mirando
                } else if (!body.step(to, sp, eye)) {
                    path = null; // bloqueado de repente (alguien puso un bloque): recalcular
                } else {
                    waited = 0;
                    if (body.near(to, Math.max(0.3, sp * 1.2)) && idx < path.size() - 1) idx++;
                }
            } else {
                body.turnTowards(eye, 8f, false);
            }
            if (path == null && noRoute > recalc * 3) {
                stare = 0;
                end(State.STARE, null);
            }
        }

        // ataque
        if (!passive && dist <= reach && cooldown == 0 && (maxHits <= 0 || hits < maxHits)
                && Sight.clearLine(body.eyeLocation(), eye, false)) {
            body.swing();
            PlayerData d = plugin.dataOf(target);
            d.lastHunterHit = System.currentTimeMillis();
            d.lastHunter = kind;
            LivingEntity src = body.body();
            if (src != null) target.damage(damage, src);
            else target.damage(damage);
            cooldown = attackCooldown;
            hits++;
            if (maxHits > 0 && hits >= maxHits) end(State.RETREAT, "ya ha golpeado " + hits + " veces (límite)");
        }

        // perder de vista
        if (loseSightTicks > 0) {
            if (!Sight.clearLine(body.eyeLocation(), eye, false)) lostSight++;
            else lostSight = 0;
            if (lostSight > loseSightTicks) end(State.RETREAT, "te perdió de vista");
        }
    }

    /**
     * Sin ruta: si NADIE lo ve, reaparece una vez más adelante (en un sitio oculto, con ruta,
     * a 14-22 bloques del objetivo). Nunca delante de nadie, nunca pegado al jugador.
     */
    private boolean tryReposition() {
        if (repositionsLeft <= 0 || !body.hiddenFromAllViewers()) return false;
        for (int i = 0; i < 25; i++) {
            Location g = me.josema.horror.encounter.entity.Spots.ground(target, 14, 22, false, true, 1);
            if (g == null || !Sight.hiddenFrom(target, g, body.height())) continue;
            GridPath.Result r = probe(g, target.getLocation(), null);
            if (!r.found()) continue;
            repositionsLeft--;
            body.place(g);
            if (driver != null) driver.teleport(g);
            path = r.path();
            idx = 1;
            noRoute = 0;
            stare = 0;
            lastFailure = "reapareció más adelante (sin ruta desde el sitio anterior)";
            end(State.CHASE, null);
            return true;
        }
        return false;
    }

    /** Alejarse andando (para "perder el interés"). */
    public void walkAway() {
        Location cur = body.location();
        org.bukkit.util.Vector away = cur.toVector().subtract(target.getLocation().toVector()).setY(0);
        if (away.lengthSquared() < 0.01) return;
        body.step(cur.clone().add(away.normalize().multiply(2)), speed * 0.5, null);
    }

    public int routesFound() { return routesFound; }

    /**
     * Multiplicador de velocidad según la forma de andar.
     * lurch: 14 ticks lanzándose (x1.5), 6 parado. Media ~x1.05, pero se siente antinatural.
     */
    private double gaitFactor() {
        switch (gait) {
            case "stride" -> {
                // 1.4.2: zancada larga y fluida (la Tibicena): acelera y afloja, nunca se para.
                return 1.0 + 0.28 * Math.sin(tick * 0.26);
            }
            case "lurch" -> {
                int t = tick % 20;
                if (t < 14) return 1.5 - 0.5 * Math.abs(t - 7) / 7.0;   // acelera y frena dentro de la zancada
                return 0.0;
            }
            case "gallop" -> {
                // La Res: 30 ticks acechando despacio, 4 parada en seco, 26 a galope. Media ~x1.1
                int t = tick % 60;
                if (t < 30) return 0.55;
                if (t < 34) return 0.0;
                return 1.9;
            }
            case "skitter" -> {
                // El Vellón: 7 ticks disparado, 11 congelado. Media ~x0.9, pero imposible de leer.
                return tick % 18 < 7 ? 2.3 : 0.0;
            }
            case "crawl" -> {
                // El Cebado: constante, con un temblor que no deja de estar.
                return 1.0 + 0.25 * Math.sin(tick * 0.6);
            }
            default -> {
                return 1.0;
            }
        }
    }

    /** Pausa el avance unos ticks (retroceso al recibir un golpe). */
    public void stagger(int ticks) { staggered = Math.max(staggered, ticks); }
    private int staggered;

    /** La altura del suelo pisable en esa columna: la de {@code y} o hasta 4 por debajo (saltos, caídas). */
    private static int groundY(GridPath.Cells c, int x, int y, int z) {
        for (int dy = 0; dy <= 4; dy++) if (c.walkable(x, y - dy, z)) return y - dy;
        if (c.walkable(x, y + 1, z)) return y + 1;   // losas, nieve, alfombras
        return y;
    }

    /** Índice del primer punto de la ruta que queda por delante (el más cercano + 1). */
    private int ahead(java.util.List<int[]> p) {
        if (p.size() <= 1) return 0;
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < Math.min(p.size(), 6); i++) {
            double d = flatTo(p.get(i));
            if (d < bd) { bd = d; best = i; }
        }
        return Math.min(best + 1, p.size() - 1);
    }

    private double flatTo(int[] wp) {
        Location l = body.location();
        double dx = wp[0] + 0.5 - l.getX(), dz = wp[2] + 0.5 - l.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    public void cleanup() {
        plugin.drone().stop(target);
        plugin.puppets().removeDriver(driver);
        driver = null;
    }

}
