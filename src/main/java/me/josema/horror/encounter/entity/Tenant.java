package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Skins;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import me.josema.horror.world.FakeBlocks;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * EL INQUILINO. Reconstrucción de la actividad de los jugadores dentro de las casas: abrir
 * puertas, quedarse de pie en una habitación, mirar por la ventana. El mundo recuerda que
 * las casas estaban habitadas y lo sigue reproduciendo, aunque ya no haya nadie.
 * Vive en casas que nadie usa: casas de aldea vacías, ruinas, y sobre todo
 * las casas que LASTSEEN deja por el mundo. Tiene la skin por defecto de Steve: alguien
 * que nunca se puso una skin, como en las primeras versiones.
 *
 *  stand    de pie dentro, de cara a la pared, cabeza gacha
 *  window   asomado a una ventana, mirándote; si te acercas, se aparta
 *  door     la puerta de la casa aparece abierta (solo para ti) y él está al fondo
 *  shift    cada vez que miras a otro lado, está en otro sitio de la casa
 *
 * NUNCA toca bloques reales (las puertas cambian solo en tu cliente) y nunca aparece en
 * bases de jugadores: solo en edificios con muy poco tiempo habitado o creados por LASTSEEN.
 */
public final class Tenant extends Encounter {

    private static final List<String> VARIANTS = List.of("stand", "window", "door", "shift");

    public Tenant(Main plugin) {
        super(plugin, "tenant", Category.ENTITY);
    }

    @Override public String describe() { return "alguien dentro de casas abandonadas (ventanas, puertas abiertas, cambia de sitio)"; }
    @Override protected double defaultWeight() { return 1.5; }
    @Override protected long defaultCooldownSeconds() { return 1500; }
    @Override protected long defaultGlobalCooldownSeconds() { return 400; }
    @Override protected int defaultMinStage() { return 2; }
    @Override public List<String> variants() { return VARIANTS; }

    /** Una casa candidata: su puerta y sus celdas interiores. */
    private record House(Block door, List<Block> cells) {}

    @Override
    public boolean available(Player p, PlayerData d) {
        return !LocationUtils.isIndoors(p) && !LocationUtils.isUnderground(p);
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        if (!force && !available(p, d)) return Result.fail("el jugador está bajo techo o bajo tierra");
        String v = pickVariant(variant, VARIANTS, 2.0, 1.5, 1.2, 1.0);
        if (v == null) return Result.fail("variante desconocida: " + variant);
        List<House> houses = findHouses(p, force);
        if (houses.isEmpty()) return Result.fail("no hay casas abandonadas a " + (int) num("min-distance", 14) + "-"
                + (int) num("max-distance", 40) + " bloques (las bases de jugadores se excluyen)");

        for (House h : houses) {
            String reason = tryHouse(p, h, v, force);
            if (reason == null) return Result.ok(v + " en la casa de " + LocationUtils.format(h.door().getLocation()));
        }
        // Si la variante elegida no encaja en ninguna casa, la más sencilla casi siempre sí.
        for (House h : houses) {
            if (tryHouse(p, h, "stand", true) == null) return Result.ok("stand (en lugar de " + v + ") en " + LocationUtils.format(h.door().getLocation()));
        }
        return Result.fail("hay casas pero ningún interior oculto desde aquí");
    }

    private List<House> findHouses(Player p, boolean force) {
        List<House> out = new ArrayList<>();
        double min = num("min-distance", 12), max = num("max-distance", 56);
        long maxInhabited = cfg().getLong(path() + "max-inhabited-ticks", 144_000L); // 2 h
        for (Block door : Spots.doors(p.getLocation(), (int) max, 6)) {
            double dist = door.getLocation().distance(p.getLocation());
            if (dist < min || dist > max) continue;
            boolean ours = plugin.structures().isInside(door.getLocation(), 3);
            if (!ours && door.getChunk().getInhabitedTime() > maxInhabited) continue; // base de alguien
            if (!ours && nearPlayerHome(door.getLocation())) continue;
            // 1.3: si un jugador ha tocado bloques en esa casa (desde que está el plugin), es suya.
            if (!ours && plugin.guard().touchedIn(door.getWorld().getName(), door.getX() - 6, door.getZ() - 6,
                    door.getX() + 6, door.getZ() + 6) != null) continue;
            List<Block> cells = Spots.roomCells(door);
            if (cells.isEmpty()) continue;
            out.add(new House(door, cells));
        }
        Collections.shuffle(out);
        return out;
    }

    private boolean nearPlayerHome(Location l) {
        for (Location bed : plugin.story().knownBeds(l.getWorld())) {
            if (bed.distanceSquared(l) < 32 * 32) return true;
        }
        for (Player o : l.getWorld().getPlayers()) {
            Location bed = o.getRespawnLocation();
            if (bed != null && bed.getWorld() == l.getWorld() && bed.distanceSquared(l) < 32 * 32) return true;
        }
        return false;
    }

    /** @return null si ha empezado. */
    private String tryHouse(Player p, House h, String v, boolean force) {
        List<Block> cells = new ArrayList<>(h.cells());
        Collections.shuffle(cells);
        switch (v) {
            case "window" -> {
                for (Block c : cells) {
                    BlockFace win = windowSide(c);
                    if (win == null) continue;
                    Location feet = c.getLocation().add(0.5, 0, 0.5);
                    if (!Sight.seesFigureThroughGlass(p, feet, 64) && !force) continue; // se tiene que poder ver por la ventana...
                    if (Sight.viewDot(p, feet.clone().add(0, 1.6, 0)) > Sight.OUT_OF_VIEW && !force) continue; // ...pero no aparecer a la vista
                    Puppet body = spawn(p, feet);
                    body.face(p.getEyeLocation());
                    plugin.sessions().add(new TenantSession(p, body, h, "window"));
                    return null;
                }
                return "ninguna ventana da hacia el jugador";
            }
            case "door" -> {
                for (Block c : cells) {
                    Location feet = c.getLocation().add(0.5, 0, 0.5);
                    if (!Sight.hiddenFrom(p, feet) && !force) continue;
                    BlockData lower = h.door().getBlockData().clone();
                    BlockData upper = h.door().getRelative(BlockFace.UP).getBlockData().clone();
                    if (!(lower instanceof Openable lo) || !(upper instanceof Openable up)) return "puerta rara";
                    if (lo.isOpen()) return "la puerta ya estaba abierta";
                    if (Sight.sees(p, h.door().getLocation().add(0.5, 1, 0.5)) && !force) return "la puerta está a la vista";
                    lo.setOpen(true);
                    up.setOpen(true);
                    int ticks = integer("door.duration-ticks", 900);
                    FakeBlocks fb = new FakeBlocks("tenant:door", p, ticks, 3.0)
                            .put(h.door().getLocation(), lower)
                            .put(h.door().getRelative(BlockFace.UP).getLocation(), upper)
                            .restoreOnlyWhenUnseen();
                    plugin.sessions().add(fb.apply());
                    Puppet body = spawn(p, feet);
                    body.face(h.door().getLocation().add(0.5, 1.5, 0.5));
                    plugin.sessions().add(new TenantSession(p, body, h, "door"));
                    return null;
                }
                return "no hay interior oculto";
            }
            default -> {
                for (Block c : cells) {
                    Location feet = c.getLocation().add(0.5, 0, 0.5);
                    if (!Sight.hiddenFrom(p, feet) && !force) continue;
                    Puppet body = spawn(p, feet);
                    faceWall(body, c);
                    plugin.sessions().add(new TenantSession(p, body, h, v));
                    return null;
                }
                return "no hay interior oculto";
            }
        }
    }

    private Puppet spawn(Player p, Location feet) {
        Puppet body = plugin.puppets().spawnMannequin(feet,
                Skins.fromConfig(cfg().getConfigurationSection(path() + "skin"), "entity/player/wide/steve", null), "tenant");
        body.addViewer(p);
        return body;
    }

    private static void faceWall(Puppet body, Block cell) {
        BlockFace wall = Spots.nearestWall(cell);
        body.rotate(wall == null ? (float) (Math.random() * 360 - 180) : Spots.yawOf(wall), 35f);
    }

    /** ¿Hay cristal junto a esta celda, a la altura de la cara? */
    private static BlockFace windowSide(Block cell) {
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Material m = cell.getRelative(f).getRelative(BlockFace.UP).getType();
            if (Sight.isGlass(m) && !Tag.FENCES.isTagged(m)) return f;
        }
        return null;
    }

    private final class TenantSession extends PuppetSession {
        private final House house;
        private final String variant;
        private int moves;
        private final int maxMoves = LocationUtils.randomBetween(2, 4);
        private boolean wasHidden;

        TenantSession(Player p, Puppet body, House house, String variant) {
            super(Tenant.this.plugin, p, "tenant:" + variant, body);
            this.house = house;
            this.variant = variant;
            this.maxLife = integer("max-lifetime-seconds", 120) * 20;
            this.noticeTicks = 15;
        }

        @Override
        protected boolean canVanish(Player p) {
            // Dentro de una casa también vale "tapado por las paredes".
            return Sight.hiddenFrom(p, puppet.location()) && !Sight.seesFigureThroughGlass(p, puppet.location(), 96);
        }

        @Override
        protected boolean behave(Player p, boolean seenDirect) {
            boolean seen = seenDirect || Sight.seesFigureThroughGlass(p, puppet.location(), 96);
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            switch (variant) {
                case "window" -> {
                    puppet.turnTowards(p.getEyeLocation(), 3f, true);
                    if (dist < num("window.retreat-distance", 12) || (noticed && totalSeen > 70)) {
                        // Se aparta de la ventana hacia dentro.
                        Block back = puppet.location().getBlock().getRelative(
                                LocationUtils.flatDirection(puppet.location()).getX() > 0 ? BlockFace.WEST : BlockFace.EAST);
                        if (Spots.interior(back)) puppet.step(back.getLocation().add(0.5, 0, 0.5), 0.06, null);
                        leave();
                    }
                }
                case "shift" -> {
                    boolean hidden = Sight.hiddenFrom(p, puppet.location()) && !seen;
                    // Cuando ya lo has visto y dejas de mirar, cambia de sitio dentro de la casa.
                    if (hidden && wasHidden && noticed && moves < maxMoves) {
                        List<Block> cells = new ArrayList<>(house.cells());
                        Collections.shuffle(cells);
                        for (Block c : cells) {
                            Location feet = c.getLocation().add(0.5, 0, 0.5);
                            if (feet.distance(puppet.location()) < 1.5) continue;
                            if (!Sight.hiddenFrom(p, feet)) continue;
                            // ...y no hacia un sitio que no ve AHORA, sino que verá al volver a mirar.
                            puppet.place(feet);
                            if (chance() < 0.5) puppet.face(p.getEyeLocation());
                            else faceWall(puppet, c);
                            moves++;
                            noticed = false;
                            seenTicks = 0;
                            break;
                        }
                    }
                    if (moves >= maxMoves && noticed && !seen) leave();
                    wasHidden = hidden;
                }
                default -> {
                    // stand / door: quieto. Si te acercas, al apartar la vista ya no está.
                    if (dist < num("approach-distance", 10)) leave();
                    if (noticed && totalSeen > 80 && !seen) leave();
                }
            }
            return true;
        }
    }
}
