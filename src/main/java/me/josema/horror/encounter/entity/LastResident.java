package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Bell;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * EL ÚLTIMO RESIDENTE. Reconstrucción incompleta de los habitantes de las aldeas: el mundo
 * guardó que en las casas había alguien, pero no QUÉ hacía. Se queda en una casa de aldea
 * (vacía o no) o en lo que queda de la base de aldeanos de THEPROOFERIA. No comercia, no se mueve, no hace ruido.
 * Está de cara a la pared. Es un poco más alto de lo que debería.
 * Si te acercas y lo miras, se da la vuelta. Muy despacio.
 */
public final class LastResident extends Encounter {

    /** 1.4.3: el Inquilino ya no es una presencia aparte: es "lo que sigue viviendo en las casas". */
    private final Tenant tenant;

    public LastResident(Main plugin) {
        super(plugin, "last-resident", Category.ENTITY);
        this.tenant = new Tenant(plugin);
    }

    private static final List<String> VARIANTS = List.of("village", "tenant");

    @Override public List<String> variants() { return VARIANTS; }

    @Override public String describe() { return "los que se quedaron: aldeano de cara a la pared, o alguien dentro de una casa abandonada (el antiguo Inquilino)"; }

    @Override
    public boolean available(Player p, PlayerData d) {
        return super.available(p, d) || tenant.available(p, d);
    }
    @Override protected double defaultWeight() { return 1.0; }
    @Override protected long defaultCooldownSeconds() { return 3600; }
    @Override protected int defaultMinStage() { return 2; }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        boolean wantTenant = "tenant".equals(variant)
                || variant == null && (chance() < num("tenant-share", 0.5) || abandonedVillages(p).isEmpty()) && tenant.available(p, d);
        if (wantTenant) {
            Result r = tenant.start(p, d, force, null);
            if (r.ok() || "tenant".equals(variant)) return r;
        }
        List<Location> centers = abandonedVillages(p);
        if (centers.isEmpty()) return Result.fail("no hay aldeas vacías (campana sin aldeanos) ni base de aldeanos de "
                + plugin.lore().prooName() + " cerca");
        for (Location center : centers) {
            Block cell = interiorNear(p, center, force);
            if (cell == null) continue;
            Location feet = cell.getLocation().add(0.5, 0, 0.5);
            Puppet body = plugin.puppets().spawnVillager(feet, "last-resident", num("scale", 1.12));
            if (body == null) return Result.fail("no se pudo crear la entidad");
            body.addViewer(p);
            BlockFace wall = Spots.nearestWall(cell);
            body.rotate(wall != null ? Spots.yawOf(wall) : LocationUtils.yawTo(p.getLocation(), feet), 20f);
            plugin.sessions().add(new ResidentSession(p, body));
            return Result.ok("aldeano en " + LocationUtils.format(feet));
        }
        return Result.fail("hay aldea vacía pero ningún sitio oculto desde aquí");
    }

    /** Centros de aldeas sin aldeanos (por campanas, que son block entities: barato de buscar). */
    private List<Location> abandonedVillages(Player p) {
        List<Location> out = new ArrayList<>();
        Location pen = plugin.story().prooPen;
        if (pen != null && pen.getWorld() == p.getWorld() && pen.distance(p.getLocation()) < 80) out.add(pen);
        World w = p.getWorld();
        int r = Math.max(1, integer("search-chunks", 6));
        int cx = p.getLocation().getBlockX() >> 4, cz = p.getLocation().getBlockZ() >> 4;
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                if (!w.isChunkLoaded(x, z)) continue;
                Chunk c = w.getChunkAt(x, z);
                for (BlockState st : c.getTileEntities()) {
                    if (!(st instanceof Bell)) continue;
                    Location bell = st.getLocation();
                    boolean villagers = !w.getNearbyEntitiesByType(Villager.class, bell, 48, 24, 48,
                            v -> !plugin.puppets().isOurs(v)).isEmpty();
                    // 1.3: también en aldeas con gente (escondido en una casa vacía, entre ellos).
                    if (!villagers || bool("allow-populated-villages", true)) out.add(bell);
                }
            }
        }
        Collections.shuffle(out);
        return out;
    }

    private Block interiorNear(Player p, Location center, boolean force) {
        double min = num("min-distance", 8), max = num("max-distance", 40);
        List<Block> cells = new ArrayList<>();
        for (Block door : Spots.doors(center, 20, 5)) cells.addAll(Spots.roomCells(door));
        Collections.shuffle(cells);
        // Si no hay casas (la base de aldeanos es un corral), vale estar junto al centro.
        if (cells.isEmpty()) {
            Location g = LocationUtils.ground(center.getWorld(), center.getBlockX() + 1, center.getBlockZ(), center.getBlockY(), 3, 3);
            if (g != null) cells.add(g.getBlock());
        }
        for (Block c : cells) {
            Location feet = c.getLocation().add(0.5, 0, 0.5);
            double dist = feet.distance(p.getLocation());
            if (dist < min || dist > max) continue;
            if (!force && !Sight.hiddenFrom(p, feet)) continue;
            if (c.getType() == Material.WATER) continue;
            // nunca dentro de una casa con un aldeano real (sería "uno más")
            if (!center.getWorld().getNearbyEntitiesByType(Villager.class, feet, 3, 2, 3, v -> !plugin.puppets().isOurs(v)).isEmpty()) continue;
            return c;
        }
        return null;
    }

    private final class ResidentSession extends PuppetSession {
        private int phase; // 0 de cara a la pared, 1 girando, 2 mirando
        private int timer;

        ResidentSession(Player p, Puppet body) {
            super(LastResident.this.plugin, p, "last-resident", body);
            this.maxLife = integer("max-lifetime-seconds", 150) * 20;
            this.noticeTicks = 20;
        }

        @Override
        protected boolean behave(Player p, boolean seen) {
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            switch (phase) {
                case 0 -> {
                    if (noticed && dist < num("turn-distance", 8)) {
                        phase = 1;
                        plugin.ambient().play(p, puppet.location(), "minecraft:entity.villager.ambient", SoundCategory.NEUTRAL, 0.35, 0.5f);
                    }
                }
                case 1 -> {
                    if (puppet.turnTowards(p.getEyeLocation(), (float) num("turn-speed", 1.2), false)) {
                        phase = 2;
                        timer = 0;
                    }
                }
                default -> {
                    puppet.turnTowards(p.getEyeLocation(), 1.5f, false);
                    if (++timer > integer("stare-ticks", 120) || dist < 2.5) leave();
                }
            }
            return true;
        }
    }
}
