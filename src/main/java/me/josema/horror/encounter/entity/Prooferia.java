package me.josema.horror.encounter.entity;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.lore.Lore;
import me.josema.horror.puppet.Chaser;
import me.josema.horror.puppet.Gaze;
import me.josema.horror.puppet.GridPath;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Skins;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import net.kyori.adventure.text.Component;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Lidded;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * THEPROOFERIA.
 *
 * Fue un jugador normal. Tenía una casa, un corral, un huerto, cosas a medio hacer y gente
 * con la que jugaba. Le rompieron la casa. Perdió sus cosas al morir, una y otra vez. Pidió
 * tp. Pidió que le devolvieran lo suyo. Se hartó. Dijo que no volvería.
 * Algo con su nombre se quedó, y repite lo que recuerda haber hecho.
 *
 * Fases (según la etapa de cada jugador y la presencia global):
 *  distant   inmóvil, lejos. A veces gira la cabeza hacia ti; a veces aparta la vista.
 *  house     dentro de su casa (o de una estructura de LASTSEEN).
 *  routine   (1.2) hace cosas de jugador: mira un cofre, se queda junto a una cama, junto a
 *            la mesa de trabajo, "arregla" una pared. A veces solo está quieto, cansado.
 *  follow    te sigue; solo avanza cuando no miras. Rodea obstáculos (ruta propia).
 *  visit     estás dentro: él está fuera, junto a la puerta. Llama tres veces.
 *  ask       inofensivo: ve algo de lo que perdió en tu inventario y te lo pide.
 *  behind    a tu espalda; si te giras, no está.
 *  hunt      PELIGROSO. Te persigue andando por el mundo (ruta propia por waypoints, ver
 *            {@link Chaser}). No abre puertas. Se calma si le das algo de lo que perdió.
 *  gathering "La sesión perdida": aparece para todo el servidor.
 *
 * Si alguien rompe o se lleva cosas de su casa, se le queda grabado (rencor).
 */
public final class Prooferia extends Encounter {

    private static final List<String> VARIANTS =
            List.of("distant", "house", "routine", "vigil", "follow", "visit", "ask", "behind", "hunt", "gathering");

    public Prooferia(Main plugin) {
        super(plugin, "theprooferia", Category.ENTITY);
    }

    @Override public String describe() { return "THEPROOFERIA (Juan Manuel): vuelve a su casa, busca lo que le falta, vigila los sitios de Abel; caza si le tocan las cosas"; }
    @Override protected double defaultWeight() { return 1.3; }
    @Override protected long defaultCooldownSeconds() { return 2400; }
    @Override protected long defaultGlobalCooldownSeconds() { return 600; }
    @Override protected int defaultMinStage() { return 2; }
    @Override public boolean intense() { return true; }
    @Override public List<String> variants() { return VARIANTS; }

    private Lore lore() { return plugin.lore(); }

    private ResolvableProfile profile() {
        return Skins.fromConfig(cfg().getConfigurationSection(path() + "skin"), "entity/player/wide/steve", lore().prooName());
    }

    private Gaze gaze() {
        return Gaze.of(cfg().getConfigurationSection("gaze"), cfg().getConfigurationSection(path() + "gaze"));
    }

    /**
     * 1.4 — ¿Qué pasa si el THEPROOFERIA de verdad está jugando?
     *  others (por defecto): sale para todos MENOS para él (nunca se ve a sí mismo).
     *  never: no sale para nadie mientras esté conectado (lo de antes).
     *  always: sale para todos, también para él.
     */
    private boolean blockedByRealPlayer(Player p) {
        Player real = p.getServer().getPlayerExact(lore().prooName());
        if (real == null) return false;
        String mode = str("while-real-player-online", "others").toLowerCase(Locale.ROOT);
        return switch (mode) {
            case "never" -> true;
            case "always" -> false;
            default -> real.getUniqueId().equals(p.getUniqueId());
        };
    }

    @Override
    public boolean available(Player p, PlayerData d) {
        if (blockedByRealPlayer(p)) return false;
        return !p.isFlying() && !p.isInsideVehicle();
    }

    /** Pesos de cada fase según la etapa (variants-by-stage.N.fase en config). */
    private Map<String, Double> weightsFor(int stage) {
        Map<String, Double> w = new LinkedHashMap<>();
        ConfigurationSection s = cfg().getConfigurationSection(path() + "variants-by-stage." + stage);
        if (s != null) {
            for (String k : s.getKeys(false)) w.put(k, s.getDouble(k));
            return w;
        }
        switch (stage) {
            case 1, 2 -> { w.put("distant", 3.0); w.put("house", 1.0); w.put("routine", 0.8); w.put("vigil", 0.8); }
            case 3 -> { w.put("vigil", 1.5); w.put("distant", 2.0); w.put("house", 2.0); w.put("routine", 1.5); w.put("follow", 1.0); w.put("ask", 1.0); w.put("behind", 0.3); }
            case 4 -> { w.put("vigil", 1.5); w.put("distant", 1.0); w.put("house", 1.5); w.put("routine", 1.5); w.put("follow", 2.0); w.put("visit", 1.0); w.put("ask", 1.2); w.put("behind", 0.4); }
            case 5 -> { w.put("vigil", 1.0); w.put("house", 1.0); w.put("routine", 1.2); w.put("follow", 2.0); w.put("visit", 2.0); w.put("hunt", 1.5); w.put("ask", 1.0); w.put("behind", 0.4); }
            default -> { w.put("vigil", 0.8); w.put("routine", 1.0); w.put("follow", 1.0); w.put("visit", 1.0); w.put("hunt", 2.5); w.put("gathering", 0.6); w.put("ask", 0.8); w.put("behind", 0.4); }
        }
        return w;
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        if (blockedByRealPlayer(p) && !force) {
            return Result.fail(lore().prooName() + " está conectado de verdad (while-real-player-online)");
        }
        String v;
        if (variant != null) {
            v = variant.toLowerCase(Locale.ROOT);
            if (!VARIANTS.contains(v)) return Result.fail("variante desconocida: " + variant + " (usa " + String.join("|", VARIANTS) + ")");
        } else {
            Map<String, Double> w = weightsFor(plugin.events().effectiveStage(p));
            // 1.4: todas sus fases pueden salir en todas las etapas. Lo que falta en el reparto de
            // esta etapa entra con un peso pequeño (variants-floor); la caza, escalada por etapa.
            double floor = num("variants-floor", 0.15);
            for (String vv : VARIANTS) {
                if (w.containsKey(vv)) continue;
                double f = vv.equals("hunt") || vv.equals("gathering") ? stageChance(p, 5) : 1.0;
                w.put(vv, floor * f);
            }
            if (carriedLostItem(p) != null && w.containsKey("ask")) w.put("ask", w.get("ask") * num("ask.carry-boost", 3.0));
            // Rencor: si le rompiste o te llevaste algo, la cacería se vuelve más probable.
            if (plugin.story().hasFlag(p.getUniqueId(), "proo-grudge") && w.containsKey("hunt")) {
                w.put("hunt", w.get("hunt") * num("grudge.hunt-boost", 3.0));
            }
            v = rollWeighted(w);
        }
        String[] detail = {""};
        String why = run(p, d, v, force, detail);
        if (why == null) return Result.ok(v + detail[0]);
        if (variant == null && !v.equals("distant")) {
            // Si la fase elegida no encaja ahora mismo, al menos se deja ver de lejos (y se dice).
            if (run(p, d, "distant", force, detail) == null) return Result.ok("distant (en lugar de " + v + ": " + why + ")");
        }
        return Result.fail(v + ": " + why);
    }

    private static String rollWeighted(Map<String, Double> w) {
        double total = 0;
        for (double x : w.values()) total += Math.max(0, x);
        double roll = Math.random() * total;
        for (Map.Entry<String, Double> e : w.entrySet()) {
            roll -= Math.max(0, e.getValue());
            if (roll <= 0) return e.getKey();
        }
        return "distant";
    }

    private String run(Player p, PlayerData d, String v, boolean force, String[] detail) {
        return switch (v) {
            case "distant" -> distant(p, force);
            case "house" -> house(p, force);
            case "routine" -> routine(p, force, detail);
            case "vigil" -> vigil(p, force, detail);
            case "follow" -> follow(p, force, detail);
            case "visit" -> visit(p, force);
            case "hunt" -> hunt(p, force, detail);
            case "ask" -> ask(p, force);
            case "behind" -> behind(p, force);
            case "gathering" -> gathering(p, force);
            default -> "variante desconocida";
        };
    }

    private Puppet spawn(Location at) {
        return plugin.puppets().spawnMannequin(at, profile(), "theprooferia");
    }

    /** Le "dice" algo al jugador por chat (con su nombre o su alias). Frases cortas, rotas. */
    void say(Player p, String linesKey, String fallback) {
        String name = chance() < num("alias-chance", 0.2) ? lore().prooAlias() : lore().prooName();
        p.sendMessage(lore().chat(name, lore().line(path() + "lines." + linesKey, p, fallback)));
    }

    private void sighted(Player p) {
        plugin.story().addPresence(num("presence-per-sighting", 1.5));
        plugin.story().record(p.getUniqueId()).attention += 1;
    }

    // ------------------------------------------------------------------
    //  distant
    // ------------------------------------------------------------------

    private String distant(Player p, boolean force) {
        // Ojo: los Mannequin se siguen solo hasta 64 bloques (spigot.yml entity-tracking-range.other).
        double min = num("distant.min-distance", 34), max = Math.min(60, num("distant.max-distance", 56));
        Location best = null;
        List<StoryStore.Mark> marks = plugin.story().marksNear("proo-sighting", p.getLocation(), 90);
        if (!marks.isEmpty() && chance() < num("memory.return-chance", 0.4)) {
            best = Spots.groundNear(p, marks.get((int) (Math.random() * marks.size())).location(), 10, min, max, true, !force, 50);
        }
        if (best == null) best = Spots.highGround(p, min, max, !force, 8);
        if (best == null) return "no hay sitio visible a " + (int) min + "-" + (int) max + " bloques";
        Puppet body = spawn(best);
        body.addViewer(p);
        StillSession s = new StillSession(p, body, "distant", num("distant.approach-distance", 28), 80);
        // A veces, cuando le ves, ya te estaba mirando. Otras, mira a otra parte.
        if (chance() < num("gaze.already-looking-chance", 0.3)) s.gaze.startLookingAt(body, p);
        else body.rotate((float) (Math.random() * 360 - 180), 5f);
        plugin.sessions().add(s);
        return null;
    }

    // ------------------------------------------------------------------
    //  vigil (1.4): donde pasó lo de Abel, mirando hacia el bosque
    // ------------------------------------------------------------------

    /**
     * Juan Manuel de pie en uno de los sitios de la historia: junto a la estatua, al final del
     * camino, en la puerta de su casa o a la entrada de la galería. No te mira: mira hacia el bosque
     * (o hacia la galería). Si te acercas, gira la cabeza despacio, dice algo y deja de estar.
     */
    private String vigil(Player p, boolean force, String[] detail) {
        StoryStore st = plugin.story();
        List<Location[]> spots = new ArrayList<>();   // {dónde, hacia dónde mira}
        Location away = st.gallery != null ? st.gallery : st.pathEnd;
        if (st.statue != null) spots.add(new Location[]{st.statue, st.statue});
        if (st.pathEnd != null) spots.add(new Location[]{st.pathEnd, st.gallery != null ? st.gallery : st.pathEnd});
        if (st.prooHouse != null) spots.add(new Location[]{st.prooHouse.clone().add(0, 0, -6), away != null ? away : st.prooHouse.clone().add(-30, 0, 0)});
        if (st.gallery != null) spots.add(new Location[]{st.gallery, st.gallery.clone().add(0, -1, 4)});
        spots.removeIf(a -> a[0].getWorld() != p.getWorld() || a[0].distance(p.getLocation()) > num("vigil.max-distance", 90));
        if (spots.isEmpty()) return "no hay ningún sitio de la historia cerca (su casa, la estatua, el camino o la galería)";
        Collections.shuffle(spots);
        for (Location[] sp : spots) {
            Location at = Spots.groundNear(p, sp[0], 4, num("vigil.min-distance", 12), num("vigil.max-distance", 90), true, !force, 40);
            if (at == null) continue;
            Puppet body = spawn(at);
            body.addViewer(p);
            float yaw = LocationUtils.yawTo(at, sp[1]);
            if (sp[1].distanceSquared(at) < 4) yaw = LocationUtils.yawTo(at, sp[0].clone().add(0, 2, 0));
            body.rotate(yaw, 12f);
            plugin.sessions().add(new VigilSession(p, body));
            detail[0] = " (en " + LocationUtils.format(at) + ")";
            return null;
        }
        return "ningún sitio de la historia está libre y fuera de tu vista ahora";
    }

    private final class VigilSession extends PuppetSession {
        private final Gaze gaze = gaze();
        private boolean turned, spoke;

        VigilSession(Player p, Puppet body) {
            super(Prooferia.this.plugin, p, "theprooferia:vigil", body);
            this.maxLife = integer("vigil.max-seconds", 120) * 20;
            this.noticeTicks = 30;
        }

        @Override protected String memoryType() { return "proo-sighting"; }
        @Override public String status() { return turned ? "te mira" : "mira al bosque"; }

        @Override
        protected void onNoticed(Player p) {
            super.onNoticed(p);
            sighted(p);
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (!turned && seen && dist < num("vigil.notice-distance", 16)) {
                turned = true;
                gaze.startLookingAt(puppet, p);
            }
            if (turned) {
                gaze.tick(puppet, p);
                if (!spoke && seenTicks > 40) {
                    spoke = true;
                    say(p, "vigil", "no salgas");
                }
            }
            if (dist < num("vigil.approach-distance", 6) || (spoke && !seen)) leave();
            return true;
        }
    }

    // ------------------------------------------------------------------
    //  house
    // ------------------------------------------------------------------

    private String house(Player p, boolean force) {
        Location home = plugin.story().prooHouse;
        if (home == null || home.getWorld() != p.getWorld() || home.distance(p.getLocation()) > 160) {
            home = plugin.structures().nearest(p.getLocation(), 160);
        }
        if (home == null) return "su casa no existe aún (ni ninguna estructura de LASTSEEN cerca)";
        List<Block> cells = new ArrayList<>();
        for (Block door : Spots.doors(home, 8, 4)) cells.addAll(Spots.roomCells(door));
        Collections.shuffle(cells);
        for (Block c : cells) {
            Location feet = c.getLocation().add(0.5, 0, 0.5);
            if (!force && !Sight.hiddenFrom(p, feet)) continue;
            if (feet.distance(p.getLocation()) < 8) continue;
            Puppet body = spawn(feet);
            body.addViewer(p);
            BlockFace wall = Spots.nearestWall(c);
            if (chance() < 0.5 && wall != null) body.rotate(Spots.yawOf(wall), 25f);
            else body.face(p.getEyeLocation());
            plugin.sessions().add(new StillSession(p, body, "house", 5, 60));
            if (chance() < num("house.line-chance", 0.25)) say(p, "house", "mi casa no estaba asi");
            return null;
        }
        return "ningún interior de su casa queda oculto desde aquí";
    }

    // ------------------------------------------------------------------
    //  routine: lo que hacía un jugador normal
    // ------------------------------------------------------------------

    private record Spot(Block block, String activity) {}

    /** Cofres, camas, mesas de trabajo... en sus estructuras, o en casas casi sin habitar. */
    private List<Spot> routineSpots(Player p) {
        List<Spot> out = new ArrayList<>();
        Location center = plugin.structures().nearest(p.getLocation(), num("routine.search-radius", 90));
        if (center == null) center = p.getLocation();
        World w = center.getWorld();
        long maxInhabited = cfg().getLong(path() + "routine.max-inhabited-ticks", 72_000L);
        int r = 12;
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                int bx = center.getBlockX() + x, bz = center.getBlockZ() + z;
                if (!w.isChunkLoaded(bx >> 4, bz >> 4)) continue;
                for (int y = -4; y <= 4; y++) {
                    Block b = w.getBlockAt(bx, center.getBlockY() + y, bz);
                    Material m = b.getType();
                    String act = m == Material.CHEST || m == Material.BARREL ? "chest"
                            : Tag.BEDS.isTagged(m) ? "bed"
                            : m == Material.CRAFTING_TABLE ? "craft"
                            : m == Material.FURNACE ? "craft" : null;
                    if (act == null) continue;
                    boolean ours = plugin.structures().isInside(b.getLocation(), 2);
                    if (!ours && b.getChunk().getInhabitedTime() > maxInhabited) continue; // base de alguien: no
                    out.add(new Spot(b, act));
                }
            }
        }
        Collections.shuffle(out);
        return out;
    }

    private String routine(Player p, boolean force, String[] detail) {
        // Una de cada pocas veces, solo está quieto. Mucho rato. Cansado.
        boolean still = chance() < num("routine.still-chance", 0.25);
        List<Spot> spots = still ? List.of() : routineSpots(p);
        for (Spot s : spots) {
            Block stand = null;
            for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block c = s.block().getRelative(f);
                if (LocationUtils.isBodySpace(c) && LocationUtils.isBodySpace(c.getRelative(BlockFace.UP))
                        && LocationUtils.isFloor(c.getRelative(BlockFace.DOWN))) {
                    stand = c;
                    break;
                }
            }
            if (stand == null) continue;
            Location feet = stand.getLocation().add(0.5, 0, 0.5);
            double dist = feet.distance(p.getLocation());
            if (dist < num("routine.min-distance", 10) || dist > num("routine.max-distance", 56)) continue;
            if (!force && !Sight.hiddenFrom(p, feet)) continue;
            Puppet body = spawn(feet);
            body.addViewer(p);
            body.face(s.block().getLocation().add(0.5, 0.5, 0.5));
            plugin.sessions().add(new RoutineSession(p, body, s));
            detail[0] = " (" + s.activity() + " en " + LocationUtils.format(s.block().getLocation()) + ")";
            return null;
        }
        // Quieto: de pie en algún sitio, con la cabeza gacha.
        Location g = Spots.ground(p, 24, 50, true, !force, 60);
        if (g == null) return "no hay sitio";
        Puppet body = spawn(g);
        body.addViewer(p);
        body.rotate((float) (Math.random() * 360 - 180), 45f);
        plugin.sessions().add(new RoutineSession(p, body, null));
        detail[0] = " (quieto)";
        return null;
    }

    // ------------------------------------------------------------------
    //  follow
    // ------------------------------------------------------------------

    private String follow(Player p, boolean force, String[] detail) {
        Location g = null;
        String lastWhy = "no hay sitio detrás del jugador";
        for (int i = 0; i < 30 && g == null; i++) {
            Location c = Spots.behindPlayer(p, num("follow.spawn-min", 20), num("follow.spawn-max", 30), 1);
            if (c == null) continue;
            GridPath.Result r = Chaser.probe(c, p.getLocation(), movementCfg());
            if (r.found()) {
                g = c;
                detail[0] = " (ruta " + r.path().size() + " pasos, waypoints)";
            } else {
                lastWhy = "sin ruta desde detrás: " + r.reason();
            }
        }
        if (g == null) return lastWhy;
        Puppet body = spawn(g);
        body.addViewer(p);
        body.face(p.getEyeLocation());
        plugin.sessions().add(new FollowSession(p, body));
        return null;
    }

    // ------------------------------------------------------------------
    //  visit
    // ------------------------------------------------------------------

    private String visit(Player p, boolean force) {
        if (!LocationUtils.isIndoors(p)) return "el jugador no está dentro de una casa";
        for (Block door : Spots.doors(p.getLocation(), 10, 3)) {
            for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block out1 = door.getRelative(f);
                if (Spots.interior(out1) || !LocationUtils.isBodySpace(out1)) continue; // ese lado es dentro
                Block out2 = door.getRelative(f, 2);
                Location g = LocationUtils.ground(out2.getWorld(), out2.getX(), out2.getZ(), out2.getY(), 1, 2);
                if (g == null) continue;
                if (!Sight.hiddenFrom(p, g) && !force) continue;
                Puppet body = spawn(g);
                body.addViewer(p);
                body.face(door.getLocation().add(0.5, 1.6, 0.5));
                plugin.sessions().add(new VisitSession(p, body, door));
                return null;
            }
        }
        return "no hay ninguna puerta de madera cerca que dé al exterior";
    }

    // ------------------------------------------------------------------
    //  hunt
    // ------------------------------------------------------------------

    ConfigurationSection movementCfg() {
        ConfigurationSection s = cfg().getConfigurationSection(path() + "hunt");
        return s;
    }

    private String hunt(Player p, boolean force, String[] detail) {
        if (!bool("hunt.enabled", true)) return "las cacerías están desactivadas (hunt.enabled)";
        if (p.getGameMode() == GameMode.SPECTATOR) return "el jugador está en espectador";
        if (p.getGameMode() == GameMode.CREATIVE && !force) return "el jugador está en creativo";
        if (p.getWorld().getDifficulty() == Difficulty.PEACEFUL) return "el mundo está en pacífico";
        StoryStore.PlayerRecord rec = plugin.story().record(p.getUniqueId());
        long gap = integer("hunt.min-minutes-between", 60) * 60_000L;
        if (!force && System.currentTimeMillis() - rec.lastHunt < gap) return "cacería reciente para este jugador";
        if (!force && plugin.story().presence < num("hunt.min-presence", 40)) return "aún no está lo bastante presente";
        boolean night = plugin.worldEvents().isNight(p.getWorld());
        boolean provoked = plugin.story().hasFlag(p.getUniqueId(), "proo-grudge");
        if (!force && bool("hunt.require-night-or-underground", true) && !night && !LocationUtils.isUnderground(p)
                && !(provoked && bool("hunt.day-if-provoked", true))) {
            return "solo de noche o bajo tierra (o de día si le has provocado)";
        }
        if (plugin.sessions().hasNamed("theprooferia:hunt")) return "ya hay una cacería en curso";
        double solo = num("hunt.solo-radius", 16);
        List<Player> others = new ArrayList<>();
        for (Player o : p.getWorld().getPlayers()) {
            if (o != p && o.getGameMode() != GameMode.SPECTATOR && o.getLocation().distanceSquared(p.getLocation()) < solo * solo) others.add(o);
        }
        if (!others.isEmpty() && !force) {
            String r = distant(p, false);
            if (r == null) {
                for (Puppet pp : plugin.puppets().all()) {
                    if (pp.kind().equals("theprooferia") && pp.viewers().contains(p.getUniqueId())) for (Player o : others) pp.addViewer(o);
                }
                detail[0] = " (había gente cerca: solo se dejó ver)";
                return null;
            }
            return "no caza con gente cerca";
        }

        // Sitio oculto CON RUTA comprobada hasta el jugador. Si no hay ruta, no se dice que empezó.
        Location g = null;
        GridPath.Result route = null;
        String lastWhy = "no hay sitio oculto para aparecer a " + (int) num("hunt.spawn-min", 24) + "-" + (int) num("hunt.spawn-max", 34) + " bloques";
        int tried = 0;
        for (int i = 0; i < 40 && g == null; i++) {
            Location c = Spots.ground(p, num("hunt.spawn-min", 24), num("hunt.spawn-max", 34), false, true, 1);
            if (c == null || !Sight.hiddenFrom(p, c)) continue;
            if (tried++ > 10) break; // cada sonda cuesta: como mucho 10
            GridPath.Result r = Chaser.probe(c, p.getLocation(), movementCfg());
            if (r.found()) {
                g = c;
                route = r;
            } else {
                lastWhy = "sin ruta hasta el jugador: " + r.reason();
            }
        }
        if (g == null) return lastWhy;
        Puppet body = spawn(g);
        if (body == null) return "no se pudo crear la entidad";
        rec.lastHunt = System.currentTimeMillis();
        HuntSession hs = new HuntSession(p, body);
        plugin.sessions().add(hs);
        detail[0] = " (método " + str("hunt.method", "waypoints") + ", ruta " + route.path().size() + " pasos, "
                + route.explored() + " nodos, desde " + (int) g.distance(p.getLocation()) + " bloques)";
        return null;
    }

    // ------------------------------------------------------------------
    //  ask: "eso es mío"
    // ------------------------------------------------------------------

    /** Un objeto de los que perdió que el jugador lleva encima (o null). */
    Material carriedLostItem(Player p) {
        for (Material m : lore().lostItems()) if (p.getInventory().contains(m)) return m;
        return null;
    }

    private String ask(Player p, boolean force) {
        Material wanted = carriedLostItem(p);
        if (wanted == null && !force) return "el jugador no lleva nada de lo que perdió";
        if (wanted == null) wanted = lore().lostItems().get(0);
        Location g = null;
        for (int i = 0; i < 40 && g == null; i++) {
            Location c = Spots.ground(p, num("ask.min-distance", 9), num("ask.max-distance", 14), true, !force, 1);
            if (c != null) g = c;
        }
        if (g == null) return "no hay sitio a la vista";
        Puppet body = spawn(g);
        if (body == null) return "no se pudo crear la entidad";
        body.addViewer(p);
        for (Player o : p.getWorld().getPlayers()) {
            if (o != p && o.getLocation().distanceSquared(p.getLocation()) < 20 * 20) body.addViewer(o);
        }
        body.face(p.getEyeLocation());
        plugin.sessions().add(new AskSession(p, body, wanted));
        return null;
    }

    private String behind(Player p, boolean force) {
        if (!BehindSighting.suitable(p) && !force) return "el jugador no está de pie en el suelo";
        Location g = BehindSighting.spot(p, 4.5, 7.5);
        if (g == null) return "no hay sitio a la espalda del jugador";
        Puppet body = spawn(g);
        if (body == null) return "no se pudo crear la entidad";
        body.addViewer(p);
        body.face(p.getEyeLocation());
        plugin.sessions().add(new BehindSighting(plugin, p, body, "theprooferia:behind", 2, 200));
        return null;
    }

    /** La nota que deja caer: unas coordenadas (su casa, o un sitio donde alguien le vio). */
    org.bukkit.inventory.ItemStack note(Player p) {
        org.bukkit.inventory.ItemStack paper = new org.bukkit.inventory.ItemStack(Material.PAPER);
        org.bukkit.inventory.meta.ItemMeta meta = paper.getItemMeta();
        meta.displayName(Component.text("nota").decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        Location target = plugin.story().prooHouse;
        List<Component> loreLines = new ArrayList<>();
        if (target != null && target.getWorld() == p.getWorld()) {
            loreLines.add(Component.text(target.getBlockX() + " " + target.getBlockZ(), net.kyori.adventure.text.format.NamedTextColor.GRAY));
            loreLines.add(Component.text("aqui estaba", net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY));
        } else {
            List<StoryStore.Mark> others = plugin.story().marksByOthers(p.getUniqueId(), p.getWorld().getName());
            if (!others.isEmpty()) {
                StoryStore.Mark m = others.get((int) (Math.random() * others.size()));
                loreLines.add(Component.text(m.x + " " + m.z, net.kyori.adventure.text.format.NamedTextColor.GRAY));
                loreLines.add(Component.text(m.witnessName + " tambien", net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY));
            } else {
                loreLines.add(Component.text("eso estaba en mi cofre", net.kyori.adventure.text.format.NamedTextColor.GRAY));
            }
        }
        meta.lore(loreLines);
        paper.setItemMeta(meta);
        return paper;
    }

    // ------------------------------------------------------------------
    //  gathering ("La sesión perdida")
    // ------------------------------------------------------------------

    private String gathering(Player p, boolean force) {
        StoryStore s = plugin.story();
        long gap = integer("gathering.min-hours-between", 20) * 3_600_000L;
        if (!force && System.currentTimeMillis() - s.lastLostSession < gap) return "la sesión perdida ya ocurrió hace poco";
        Location at = null;
        if (s.prooHouse != null && s.prooHouse.getWorld() == p.getWorld()) {
            at = LocationUtils.ground(p.getWorld(), s.prooHouse.getBlockX(), s.prooHouse.getBlockZ() - 3, s.prooHouse.getBlockY(), 4, 4);
        }
        if (at == null) at = Spots.ground(p, 30, 45, true, !force, 60);
        if (at == null) return "no hay sitio";
        Puppet body = spawn(at);
        for (Player o : p.getWorld().getPlayers()) body.addViewer(o);
        body.showName(Component.text(lore().prooName()));
        body.face(p.getEyeLocation());
        s.lastLostSession = System.currentTimeMillis();
        s.markDirty();
        plugin.sessions().add(new GatheringSession(p, body));
        return null;
    }

    // ==================================================================
    //  Sesiones
    // ==================================================================

    /** Quieto (distant / house). La mirada va y viene. */
    private final class StillSession extends PuppetSession {
        private final double approach;
        private final int seenNeeded;
        final Gaze gaze = gaze();

        StillSession(Player p, Puppet body, String v, double approach, int seenNeeded) {
            super(Prooferia.this.plugin, p, "theprooferia:" + v, body);
            this.approach = approach;
            this.seenNeeded = seenNeeded;
            this.maxLife = integer("max-lifetime-seconds", 90) * 20;
            this.noticeTicks = 25;
        }

        @Override
        protected void onNoticed(Player p) {
            super.onNoticed(p);
            sighted(p);
        }

        @Override protected String memoryType() { return "proo-sighting"; }

        @Override
        public String status() { return "mirada=" + gaze.mode(); }

        @Override
        protected boolean behave(Player p, boolean seen) {
            gaze.tick(puppet, p);
            if (LocationUtils.flatDistance(p.getLocation(), puppet.location()) < approach) leave();
            if (noticed && totalSeen > seenNeeded && !seen) leave();
            return true;
        }
    }

    /** Lo que hacía antes: un cofre, una cama, la mesa de trabajo... o nada. */
    private final class RoutineSession extends PuppetSession {
        private final Spot spot;
        private final Gaze gaze = gaze();
        private boolean spoke;
        private boolean lidOpen;
        private final int duration;

        RoutineSession(Player p, Puppet body, Spot spot) {
            super(Prooferia.this.plugin, p, "theprooferia:routine", body);
            this.spot = spot;
            this.duration = LocationUtils.randomBetween(integer("routine.min-ticks", 300), integer("routine.max-ticks", 900))
                    * (spot == null ? 2 : 1);
            this.maxLife = duration + 400;
            this.noticeTicks = 20;
        }

        @Override protected String memoryType() { return "proo-sighting"; }

        @Override
        protected void onNoticed(Player p) {
            super.onNoticed(p);
            sighted(p);
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (dist < num("routine.approach-distance", 7)) {
                // Te has acercado demasiado: se da la vuelta despacio y te mira. Luego se irá.
                puppet.turnTowards(p.getEyeLocation(), 2f, false);
                if (!spoke && noticed) {
                    spoke = true;
                    say(p, "noticed", "quien ha entrado");
                }
                leave();
                closeLid();
                return true;
            }
            if (spot == null) {
                // Quieto, cabeza gacha. A veces levanta la vista. Agotado.
                if (age % 200 == 0 && chance() < 0.3) gaze.set(Gaze.Mode.TRACK);
                if (gaze.mode() == Gaze.Mode.TRACK) gaze.tick(puppet, p);
                if (noticed && !spoke && chance() < 0.004) {
                    spoke = true;
                    say(p, "tired", "estoy harto");
                }
            } else {
                Location at = spot.block().getLocation().add(0.5, 0.5, 0.5);
                switch (spot.activity()) {
                    case "chest" -> {
                        puppet.turnTowards(at, 4f, false);
                        if (age % 120 == 20) openLid();
                        if (age % 120 == 80) closeLid();
                        if (age % 120 == 20) plugin.ambient().play(p, at, "minecraft:block.chest.open", SoundCategory.BLOCKS, 0.5, 0.9f);
                        if (age % 120 == 80) plugin.ambient().play(p, at, "minecraft:block.chest.close", SoundCategory.BLOCKS, 0.5, 0.9f);
                        if (noticed && !spoke && age > 160) {
                            spoke = true;
                            say(p, "chest", "donde esta");
                        }
                    }
                    case "bed" -> {
                        puppet.turnTowards(at.clone().subtract(0, 0.6, 0), 2f, false);
                        if (noticed && !spoke && age > 200) {
                            spoke = true;
                            say(p, "bed", "no era aqui");
                        }
                    }
                    default -> {
                        puppet.turnTowards(at, 4f, false);
                        if (age % 25 == 0) puppet.swing();
                        if (age % 25 == 0) plugin.ambient().play(p, at, "minecraft:block.wood.hit", SoundCategory.BLOCKS, 0.3, 1.1f);
                        if (noticed && !spoke && age > 200) {
                            spoke = true;
                            say(p, "craft", "ya casi");
                        }
                    }
                }
            }
            if (age > duration) {
                closeLid();
                leave();
            }
            if (noticed && totalSeen > 200 && !seen) {
                closeLid();
                leave();
            }
            return true;
        }

        /** El cofre se abre de verdad (todos lo ven): solo en cofres de sus estructuras. */
        private void openLid() {
            if (spot == null || !plugin.structures().isInside(spot.block().getLocation(), 1)) return;
            if (spot.block().getState() instanceof Lidded l) {
                l.open();
                lidOpen = true;
            }
        }

        private void closeLid() {
            if (!lidOpen || spot == null) return;
            if (spot.block().getState() instanceof Lidded l) l.close();
            lidOpen = false;
        }

        @Override
        protected void onEnd() { closeLid(); }
    }

    /** Te sigue; solo avanza cuando no le miras. Rodea obstáculos con ruta propia. */
    private final class FollowSession extends PuppetSession {
        private boolean spoke;
        private List<int[]> route;
        private int idx;
        private final Gaze gaze = gaze();

        FollowSession(Player p, Puppet body) {
            super(Prooferia.this.plugin, p, "theprooferia:follow", body);
            this.maxLife = integer("follow.max-lifetime-seconds", 80) * 20;
            this.noticeTicks = 15;
        }

        @Override
        protected void onNoticed(Player p) {
            super.onNoticed(p);
            sighted(p);
        }

        @Override protected String memoryType() { return "proo-sighting"; }

        @Override
        public String status() { return "ruta=" + (route == null ? "no" : (route.size() - idx) + " pasos"); }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (leaving()) return true;
            if (seen || !Sight.hiddenFrom(p, puppet.location())) {
                gaze.tick(puppet, p); // te mira, con retraso; a veces aparta la vista
            } else if (dist > num("follow.keep-distance", 14)) {
                if (route == null || age % integer("hunt.recalc-ticks", 20) == 0) {
                    GridPath.Result r = Chaser.probe(puppet.location(), p.getLocation(), movementCfg());
                    route = r.found() ? r.path() : null;
                    idx = 1;
                }
                if (route != null && idx < route.size()) {
                    int[] wp = route.get(idx);
                    Location to = new Location(world, wp[0] + 0.5, wp[1], wp[2] + 0.5);
                    if (!puppet.step(to, num("follow.speed", 0.11), p.getEyeLocation())) route = null;
                    else if (puppet.near(to, 0.3)) idx++;
                }
            }
            if (!spoke && noticed && age > 200 && chance() < 0.004) {
                spoke = true;
                say(p, "follow", "no toques la casa");
            }
            if (totalSeen > integer("follow.max-seen-ticks", 100)) leave();
            return true;
        }
    }

    /** Fuera, junto a la puerta. Llama. Espera. */
    private final class VisitSession extends PuppetSession {
        private final Block door;

        VisitSession(Player p, Puppet body, Block door) {
            super(Prooferia.this.plugin, p, "theprooferia:visit", body);
            this.door = door;
            this.maxLife = integer("visit.max-lifetime-seconds", 50) * 20;
            this.noticeTicks = 10;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            Location knock = door.getLocation().add(0.5, 1, 0.5);
            if (age == 40 || age == 52 || age == 64) {
                plugin.ambient().play(p, knock, str("visit.knock-sound", "minecraft:block.wood.hit"), SoundCategory.BLOCKS, num("visit.knock-volume", 0.9), 0.8f);
            }
            if (age == 41) plugin.story().remember("proo-visit", door.getLocation(), p);
            if (age == 400 && chance() < 0.5) say(p, "visit", "abre");
            if (noticed) sighted(p);
            if (noticed && seenTicks > 30) leave();
            if (p.getLocation().distance(puppet.location()) < 3) leave();
            return true;
        }
    }

    /** "Eso es mío." Inofensivo. Espera a que se lo tires. */
    private final class AskSession extends PuppetSession {
        private final Material wanted;
        private int asked;
        private boolean got;
        private int after;

        AskSession(Player p, Puppet body, Material wanted) {
            super(Prooferia.this.plugin, p, "theprooferia:ask", body);
            this.wanted = wanted;
            this.maxLife = integer("ask.max-lifetime-seconds", 70) * 20;
            this.noticeTicks = 15;
        }

        @Override protected String memoryType() { return "proo-sighting"; }

        @Override
        protected void onNoticed(Player p) {
            super.onNoticed(p);
            sighted(p);
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (got) {
                if (++after == 30) {
                    say(p, "thanks", "...");
                    puppet.world().dropItem(puppet.location().add(0, 0.5, 0), note(p));
                    plugin.story().remember("proo-returned", puppet.location(), p);
                    plugin.encounters().fire(p, "proo-returned");
                }
                if (after > 60) {
                    Vector away = puppet.location().toVector().subtract(p.getLocation().toVector()).setY(0);
                    if (away.lengthSquared() > 0.01) puppet.step(puppet.location().add(away.normalize().multiply(2)), 0.08, null);
                    leave();
                }
                return true;
            }
            puppet.turnTowards(p.getEyeLocation(), 5f, false);
            if (noticed && asked == 0) {
                asked = 1;
                say(p, "ask", "eso es mio");
            } else if (noticed && asked == 1 && totalSeen > 300) {
                asked = 2;
                say(p, "ask", "eso es mio");
            }
            if ((age & 3) == 0) {
                for (Item it : world.getNearbyEntitiesByType(Item.class, puppet.location(), 3, 2, 3)) {
                    if (it.getItemStack().getType() != wanted && !lore().isLostItem(it.getItemStack().getType())) continue;
                    it.remove();
                    plugin.ambient().play(p, puppet.location(), "minecraft:entity.item.pickup", SoundCategory.PLAYERS, 0.8, 0.8f);
                    got = true;
                    plugin.story().addPresence(-num("offerings.presence-per-item", 10));
                    break;
                }
            }
            if (LocationUtils.flatDistance(p.getLocation(), puppet.location()) < 2.5) {
                Vector away = puppet.location().toVector().subtract(p.getLocation().toVector()).setY(0);
                if (away.lengthSquared() > 0.01) puppet.step(puppet.location().add(away.normalize()), 0.1, p.getEyeLocation());
            }
            if (asked == 2 && totalSeen > 500 && !seen) leave();
            return true;
        }
    }

    /** La sesión perdida: aparece para todos. */
    private final class GatheringSession extends PuppetSession {
        private final List<String> script;
        private int line;

        GatheringSession(Player p, Puppet body) {
            super(Prooferia.this.plugin, p, "theprooferia:gathering", body);
            this.maxLife = integer("gathering.duration-seconds", 150) * 20;
            this.leaveTimeout = 20 * 20;
            List<String> l = list("gathering.script");
            this.script = l.isEmpty() ? List.of("otra vez no", "no era asi", "esto no se guarda", "no puedo salir") : l;
            for (Player o : world.getPlayers()) {
                o.stopAllSounds();
                o.sendMessage(lore().join(lore().prooName()));
                if (plugin.story().prooHouse != null && plugin.story().prooHouse.getWorld() == world) {
                    o.setCompassTarget(plugin.story().prooHouse);
                    plugin.dataOf(o).compassResetAt = System.currentTimeMillis() + 15 * 60_000L;
                }
            }
        }

        @Override
        protected boolean canVanish(Player p) { return true; }

        @Override
        protected boolean behave(Player p, boolean seen) {
            int every = Math.max(1, maxLife / (script.size() + 1));
            if (age % every == 0 && line < script.size()) {
                Component c = lore().chat(lore().prooName(), script.get(line++));
                for (Player o : world.getPlayers()) o.sendMessage(c);
            }
            Player nearest = null;
            double best = Double.MAX_VALUE;
            for (Player o : world.getPlayers()) {
                double dd = o.getLocation().distanceSquared(puppet.location());
                if (dd < best) {
                    best = dd;
                    nearest = o;
                }
            }
            if (nearest != null) puppet.turnTowards(nearest.getEyeLocation(), 2f, false);
            return true;
        }

        @Override
        protected void onEnd() {
            for (Player o : world.getPlayers()) o.sendMessage(lore().leave(lore().prooName()));
        }
    }

    /**
     * La cacería. Silencio, "se ha unido a la partida", y aparece (donde nadie mira) con una
     * ruta ya comprobada. Te persigue ANDANDO. No abre puertas: si no hay ruta, se para y te
     * mira, y luego o se va o reaparece (una vez, sin que nadie lo vea) más adelante.
     */
    private final class HuntSession extends PuppetSession {
        private final Chaser chaser;
        private final int duration;
        private final int reveal;
        private int phase;       // 0 preparación, 1 caza, 2 mirada final, 3 se va
        private int timer;
        private int lines;
        private boolean calmed;
        private final int hardLimit;
        private int lastHits;
        private me.josema.horror.puppet.Wounds wounds;
        private boolean broken;

        HuntSession(Player p, Puppet body) {
            super(Prooferia.this.plugin, p, "theprooferia:hunt", body);
            this.chaser = new Chaser(plugin, body, p, "theprooferia", movementCfg());
            // 1.5: vuelve con más ganas cada vez que le "rompieron"
            int times = plugin.story().record(p.getUniqueId()).seen.getOrDefault("proo-broken", 0);
            if (times > 0) chaser.setSpeed(num("hunt.move-speed", 0.2) * Math.min(1.4, 1 + 0.08 * times));
            this.duration = LocationUtils.randomBetween(integer("hunt.min-seconds", 90), integer("hunt.max-seconds", 150)) * 20;
            this.hardLimit = integer("hunt.max-total-seconds", 300) * 20;
            this.reveal = bool("hunt.start-cue", true) ? 70 : 1;
            this.maxLife = hardLimit + reveal + 600;
            this.leaveTimeout = 20 * 10;
            this.maxDistance = 96;
            this.noticeTicks = 5;
        }

        @Override
        public String status() { return chaser.status() + " fase=" + phase + (wounds == null ? "" : " · " + wounds.status()); }

        @Override
        protected boolean behave(Player p, boolean seen) {
            if (broken) return false;
            if (wounds != null) wounds.tick();
            switch (phase) {
                case 0 -> prepare(p);
                case 1 -> chase(p);
                case 2 -> {
                    puppet.turnTowards(p.getEyeLocation(), 6f, false);
                    if (++timer > 50) {
                        phase = 3;
                        if (calmed) say(p, "calm", "esto era mio");
                    }
                }
                default -> {
                    chaser.walkAway();
                    leave();
                }
            }
            return true;
        }

        private void prepare(Player p) {
            timer++;
            if (timer == 1 && reveal > 1) p.stopAllSounds();
            if (timer == 25 && reveal > 1) {
                for (Player o : viewersAround(p)) o.sendMessage(lore().join(lore().prooName()));
            }
            // Nunca aparece delante: si en ese momento le estás mirando, espera (hasta 5 s más).
            if (timer >= reveal && (Sight.hiddenFrom(p, puppet.location()) || timer > reveal + 100)) {
                for (Player o : viewersAround(p)) puppet.addViewer(o);
                // 1.4.2: su skin de siempre, pero la cara borrada (negra, sin ojos ni boca)
                if (bool("hunt.blank-face", true)) puppet.faceMask(true);
                if (bool("hunt.nametag", true)) puppet.showName(Component.text(lore().prooName()));
                // 1.5: se le puede pegar. Aguanta mucho; al final se "rompe" (y vuelve otro día).
                if (bool("hunt.can-be-hurt", true)) {
                    wounds = new me.josema.horror.puppet.Wounds(plugin, puppet, "theprooferia", num("hunt.health", 60),
                            hitter -> {
                                chaser.stagger(integer("hunt.stagger-ticks", 8));
                                if (chance() < 0.12) say(hitter, "hurt", "no");
                            },
                            hitter -> {
                                broken = true;
                                plugin.story().record(hitter.getUniqueId()).seen.merge("proo-broken", 1, Integer::sum);
                                plugin.story().addPresence(num("hunt.broken-presence", 8));
                                plugin.story().markDirty();
                                plugin.debug("cacería: " + hitter.getName() + " ha roto a " + lore().prooName());
                            });
                }
                phase = 1;
                timer = 0;
            }
        }

        private List<Player> viewersAround(Player p) {
            List<Player> out = new ArrayList<>();
            out.add(p);
            if (bool("hunt.visible-to-nearby", true)) {
                for (Player o : world.getPlayers()) {
                    if (o != p && o.getLocation().distanceSquared(p.getLocation()) < 64 * 64) out.add(o);
                }
            }
            return out;
        }

        private void chase(Player p) {
            timer++;
            Chaser.State st = chaser.tick();
            if (timer % 200 == 100 && lines < 3 && chance() < 0.5) {
                lines++;
                say(p, "hunt", "no voy a dejar que lo hagais otra vez");
            }
            if (chaser.hits() > lastHits) {
                lastHits = chaser.hits();
                if (chance() < 0.3) say(p, "hit", "os dije que no entrarais");
            }
            if ((timer & 3) == 0) checkOffering(p);
            // 1.5: ya no se va porque sea de día (antes, una caza de prueba de día "huía" al instante)
            boolean day = bool("hunt.end-at-dawn", false) && !plugin.worldEvents().isNight(world) && !LocationUtils.isUnderground(p);
            if (st == Chaser.State.STARE && timer % 40 == 0 && lines < 3) {
                lines++;
                say(p, "locked-out", "abre");
            }
            // Persistente: mientras siga cerca y con ruta, no se cansa (hasta hunt.max-total-seconds).
            boolean close = st == Chaser.State.CHASE && puppet.location().distanceSquared(p.getLocation()) < 24 * 24;
            boolean overtime = timer > duration && !(close && bool("hunt.extend-while-close", true) && timer < hardLimit);
            if (overtime || timer > hardLimit || calmed || day || p.isSleeping()
                    || st == Chaser.State.RETREAT || st == Chaser.State.DONE) {
                plugin.debug("cacería termina: " + (calmed ? "calmado" : timer > duration ? "tiempo (" + timer / 20 + " s)" : day ? "de día"
                        : p.isSleeping() ? "duerme" : chaser.endReason()));
                phase = 2;
                timer = 0;
            }
        }

        /** Si le tiras algo de lo que perdió, lo coge y se calma. */
        private void checkOffering(Player p) {
            for (Item it : world.getNearbyEntitiesByType(Item.class, puppet.location(), 2.5, 2, 2.5)) {
                Material m = it.getItemStack().getType();
                if (!lore().isLostItem(m)) continue;
                it.remove();
                plugin.ambient().play(p, puppet.location(), "minecraft:entity.item.pickup", SoundCategory.PLAYERS, 0.8, 0.8f);
                calmed = true;
                plugin.story().addPresence(-num("offerings.presence-per-item", 10));
                return;
            }
        }

        @Override
        protected boolean canVanish(Player p) { return broken || super.canVanish(p); }

        @Override
        protected void onEnd() {
            chaser.cleanup();
            if (wounds != null) wounds.cleanup();
        }
    }
}
