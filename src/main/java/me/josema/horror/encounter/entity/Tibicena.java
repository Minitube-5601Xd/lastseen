package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.puppet.Silhouette;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * EL INVITADO LARGO.
 *
 * A lo lejos parece un jugador. Alguien de pie en una colina, al borde del bosque, junto a
 * una casa vacía. Solo si lo miras un rato te das cuenta: mide casi cuatro bloques, tiene
 * las piernas y los brazos demasiado largos y finos, y la cabeza demasiado pequeña.
 *
 * Técnica: una {@link Silhouette} de BlockDisplays con proporciones propias (las displays
 * aceptan cualquier transformación). Negro puro, sin hitbox, sin colisión, se sigue hasta
 * 128 bloques. Casi nunca es un monstruo: casi nunca ataca, casi nunca hace ruido.
 * Lore: una reconstrucción humana fallida del 19/11/2016 (ver LORE.md).
 *
 *  distant    de pie, muy lejos, mirando hacia ti
 *  walk       cruza el paisaje muy despacio, sin mirar a nadie
 *  structure  junto a una estructura de LASTSEEN (su casa, una copia, el poste)
 *  behind     (rarísima) a tu espalda; si te giras, no está
 *  hostile    (rarísima de verdad) deja de mirarte... gira el cuerpo entero... se le abren
 *             los ojos... y viene a zancadas, más rápido que tú. Puede matarte.
 *             No abre puertas, te pierde si rompes la línea de visión, a veces se cansa.
 *
 * Extremadamente raro por defecto.
 */
public final class Tibicena extends Encounter {

    private static final List<String> VARIANTS = List.of("distant", "walk", "structure", "behind", "hostile", "lore",
            "friendly", "waiting", "visit", "company", "solo");

    public Tibicena(Main plugin) {
        super(plugin, "tibicena", Category.ENTITY);
    }

    @Override public String describe() { return "la figura del barranco: casi cuatro bloques, hocico y cuernos; mira la casa de Juan Manuel; muy rara vez, viene"; }
    @Override protected double defaultWeight() { return 0.4; }
    @Override protected long defaultCooldownSeconds() { return 10800; }
    @Override protected long defaultGlobalCooldownSeconds() { return 3600; }
    @Override protected int defaultMinStage() { return 3; }
    @Override public boolean intense() { return true; }
    @Override public List<String> variants() { return VARIANTS; }

    @Override
    public boolean available(Player p, PlayerData d) {
        if (plugin.story().storyFlags.contains("finale-done")) return false;   // 1.4.3: después del final, ya no
        return p.getWorld().getEnvironment() == World.Environment.NORMAL && !LocationUtils.isUnderground(p)
                && !LocationUtils.isIndoors(p) && !p.isFlying() && !p.isGliding();
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        // 1.4.2: de noche, si le has caído bien, a veces te espera junto a un árbol o viene a tu casa
        // (la visita es precisamente cuando estás dentro: no pide estar al aire libre)
        if (!force && plugin.story().storyFlags.contains("finale-done")) return Result.fail("después del final ya no aparece");
        if (variant == null && p.getWorld().getEnvironment() == World.Environment.NORMAL) variant = plugin.tibicenaFriend().specialVariant(p);
        boolean special = "visit".equals(variant) || "waiting".equals(variant) || "company".equals(variant);
        if (!force && !special && !available(p, d)) return Result.fail("hay que estar al aire libre, en el mundo normal");
        String v = pickVariant(variant, VARIANTS, 3.0, 1.5, 1.5, 0.3, 0.0, num("lore.weight", 2.5), 0.0, 0.0, 0.0, 0.0, 0.0);
        // 1.5: SOLO UNO LO VE. Si vas con alguien y miráis hacia el mismo sitio, a veces aparece donde los
        // dos podríais verla… pero solo te la enseña a ti. "¿Tú lo has visto?"
        if (variant == null && companion(p) != null && chance() < num("solo-sighting.chance", 0.45)) v = "solo";
        if (v == null) return Result.fail("variante desconocida: " + variant + " (usa " + String.join("|", VARIANTS) + ")");
        // La variante hostil no sale por peso: tiene su propia probabilidad, etapa y cooldown.
        if (variant == null && bool("hostile.enabled", true) && !d.onCooldown("tibicena-hostile", System.currentTimeMillis())
                && chance() < num("hostile.chance", 0.10) * stageChance(p, integer("hostile.min-stage", 3)) * plugin.events().rareScale()) {
            v = "hostile";
        }
        if (v.equals("hostile")) {
            if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR) return Result.fail("el jugador está en espectador");
            String why = hostile(p, force);
            if (why == null) {
                d.cooldowns.put("tibicena-hostile", System.currentTimeMillis() + (long) (cfg().getLong(path() + "hostile.cooldown-seconds", 21600) * 1000L * plugin.events().cooldownScale()));
                return Result.ok("hostile");
            }
            if (variant != null) return Result.fail("hostile: " + why);
            v = "distant";
        }
        String why = run(p, v, force);
        if (why == null) return Result.ok(v);
        if ((variant == null || force) && !v.equals("distant")) {
            String other = run(p, "distant", force);
            if (other == null) return Result.ok("distant (en lugar de " + v + ": " + why + ")");
            return Result.fail(v + ": " + why + "; distant: " + other);
        }
        return Result.fail(why);
    }

    private float height() { return (float) Math.max(2.6, Math.min(5.0, num("height", 3.9))); }

    /** 1.5: pasos pesados y lentos al moverse, y una respiración cuando estás cerca (con el pack, sus sonidos). */
    private final java.util.Map<PuppetSession, Location> lastPos = new java.util.WeakHashMap<>();

    void sounds(PuppetSession s, Player p) {
        Puppet f = s.figure();
        if (f == null || !f.valid()) return;
        Location now = f.location();
        Location before = lastPos.put(s, now);
        int age = s.age();
        if (before != null && before.getWorld() == now.getWorld() && before.distanceSquared(now) > 0.0025 && age % 13 == 0) {
            for (java.util.UUID id : f.viewers()) {
                Player v = plugin.getServer().getPlayer(id);
                if (v != null && v.getLocation().distanceSquared(now) < 40 * 40)
                    plugin.pack().sound(v, now, "lastseen:tibicena.step", "minecraft:block.deepslate.step", SoundCategory.HOSTILE, 0.9, 0.55f);
            }
        }
        if (age % 90 == 45 && p.getLocation().distanceSquared(now) < 14 * 14)
            plugin.pack().sound(p, f.eyeLocation(), "lastseen:tibicena.breath", null, SoundCategory.HOSTILE, 0.8, 1f);
    }

    /** Alguien a menos de 24 bloques que mira más o menos hacia donde miras tú. */
    private Player companion(Player p) {
        for (Player o : p.getWorld().getPlayers()) {
            if (o == p || o.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            if (o.getLocation().distanceSquared(p.getLocation()) > 24 * 24) continue;
            if (o.getLocation().getDirection().setY(0).normalize().dot(p.getLocation().getDirection().setY(0).normalize()) > 0.6) return o;
        }
        return null;
    }

    /** 1.5: la figura para escenas de fuera (la otra abertura). Se crea mirando al jugador; solo él la ve. */
    public Puppet figure(Player p, Location at) { return spawn(p, at); }

    Puppet spawn(Player p, Location at) {
        Location l = at.clone();
        l.setYaw(LocationUtils.yawTo(at, p.getLocation()));
        // 1.4: cuerpo de pelo negro (lana), hocico y cuernos; todo con brillo 0 = negro puro de lejos.
        org.bukkit.block.data.BlockData b = me.josema.horror.puppet.PuppetManager.block(str("block", "minecraft:black_wool"), "minecraft:black_wool");
        org.bukkit.block.data.BlockData horn = me.josema.horror.puppet.PuppetManager.block(str("horn-block", "minecraft:blackstone"), "minecraft:blackstone");
        org.bukkit.block.data.BlockData snout = me.josema.horror.puppet.PuppetManager.block(str("snout-block", "minecraft:black_concrete"), "minecraft:black_concrete");
        org.bukkit.block.data.BlockData[] blocks = new org.bukkit.block.data.BlockData[me.josema.horror.puppet.Forms.TIBICENA_PARTS];
        java.util.Arrays.fill(blocks, b);
        blocks[7] = snout;
        blocks[8] = blocks[9] = blocks[10] = blocks[11] = horn;   // [12] = cola (pelo)
        Silhouette.Style style = new Silhouette.Style(blocks, new org.bukkit.entity.Display.Brightness(0, 0), true,
                me.josema.horror.puppet.PuppetManager.block(str("eye-block", "minecraft:red_terracotta"), "minecraft:red_terracotta"));
        // 1.5: con el resource pack, cada pieza es un modelo (pelo, orejas, garras, cola con mechón);
        // sin el pack, el mismo bloque de siempre. Lo decide el juego de cada jugador, no el servidor.
        if (bool("models.enabled", true)) {
            String[] m = new String[me.josema.horror.puppet.Forms.TIBICENA_PARTS];
            m[0] = "lastseen:tib_head";
            m[1] = "lastseen:tib_torso";
            m[2] = m[3] = "lastseen:tib_arm";
            m[4] = m[5] = "lastseen:tib_leg";
            m[6] = "lastseen:tib_neck";
            m[7] = "lastseen:tib_snout";
            m[8] = m[10] = "lastseen:tib_horn";
            m[9] = m[11] = "lastseen:tib_horn_tip";
            m[12] = "lastseen:tib_tail";
            int lvl = Math.max(0, Math.min(15, integer("models.brightness", 3)));
            style = style.withModels(m, new org.bukkit.entity.Display.Brightness(lvl, 0));
        }
        Puppet body = plugin.puppets().spawnCreature(l, me.josema.horror.puppet.Forms.tibicena(Silhouette.Proportions.tibicena(height())),
                style, (float) num("view-range", 2.5), "tibicena");
        if (body != null) {
            body.eyeLight(integer("eye-light", 4));   // rojizos, pero no brillan
            // a veces no tiene ojos visibles
            body.eyes(bool("eyes-always-open", false) || chance() < num("eyes-visible-chance", 0.5));
        }
        if (body != null) body.addViewer(p);
        return body;
    }

    /** Sitio abierto (cielo encima: nada de ramas atravesándole la cabeza). */
    private Location openGround(Player p, double min, double max, boolean outOfView, boolean high) {
        Location best = null;
        for (int i = 0; i < (high ? 12 : 4); i++) {
            Location g = Spots.ground(p, min, max, true, outOfView, 15);
            if (g == null || g.getBlock().getLightFromSky() < 14) continue;
            if (!Sight.clearLine(p, g.clone().add(0, height() * 0.9, 0))) continue;
            if (best == null || g.getY() > best.getY()) best = g;
            if (!high) break;
        }
        return best;
    }

    private String run(Player p, String v, boolean force) {
        double min = num("min-distance", 60), max = num("max-distance", 110);
        switch (v) {
            case "solo" -> {
                Player other = companion(p);
                if (other == null) return "no hay nadie cerca mirando hacia el mismo sitio";
                Location g = null;
                for (int i = 0; i < 8 && g == null; i++) {
                    Location c = openGround(p, num("solo-sighting.min-distance", 28), num("solo-sighting.max-distance", 60), false, true);
                    if (c != null && Sight.viewDot(p, c.clone().add(0, 2, 0)) > 0.7 && Sight.viewDot(other, c.clone().add(0, 2, 0)) > 0.55
                            && Sight.clearLine(other, c.clone().add(0, 2, 0))) g = c;
                }
                if (g == null) return "no hay sitio que los dos estéis mirando";
                Puppet body = spawn(p, g);                 // spawn() solo se la enseña a p
                if (body == null) return "no se pudo crear la entidad";
                body.face(p.getEyeLocation());
                plugin.sessions().add(new GuestSession(p, body, "solo", null));
                plugin.debug("tibicena: solo la ve " + p.getName() + " (" + other.getName() + " mira al mismo sitio y no ve nada)");
                return null;
            }
            case "distant" -> {
                Location g = openGround(p, min, max, !force, true);
                if (g == null) return "no hay sitio abierto y visible a " + (int) min + "-" + (int) max + " bloques";
                Puppet body = spawn(p, g);
                if (body == null) return "no se pudo crear la entidad";
                body.face(p.getEyeLocation());
                plugin.sessions().add(new GuestSession(p, body, "distant", null));
                return null;
            }
            case "walk" -> {
                Location g = openGround(p, min, max, !force, false);
                if (g == null) return "no hay sitio abierto y visible";
                // Camina en perpendicular a la línea de visión: cruza el paisaje.
                Vector toFig = g.toVector().subtract(p.getLocation().toVector()).setY(0).normalize();
                Vector dir = new Vector(-toFig.getZ(), 0, toFig.getX()).multiply(Math.random() < 0.5 ? 1 : -1);
                Puppet body = spawn(p, g);
                if (body == null) return "no se pudo crear la entidad";
                body.rotate(LocationUtils.yawTo(g, g.clone().add(dir)), 0f);
                plugin.sessions().add(new GuestSession(p, body, "walk", dir));
                return null;
            }
            case "structure" -> {
                Location c = plugin.story().prooHouse;
                if (c == null || c.getWorld() != p.getWorld() || c.distance(p.getLocation()) > max + 30) {
                    c = plugin.structures().nearest(p.getLocation(), max + 30);
                }
                if (c == null) {
                    StoryStore.Mark m = nearestMark(p, max + 30);
                    if (m != null) c = m.location();
                }
                if (c == null) return "no hay ninguna estructura ni lugar recordado cerca";
                Location g = Spots.groundNear(p, c, 10, Math.min(min, 40), max + 20, true, !force, 60);
                if (g == null) return "la estructura no está a la vista";
                Puppet body = spawn(p, g);
                if (body == null) return "no se pudo crear la entidad";
                body.face(p.getEyeLocation());
                plugin.sessions().add(new GuestSession(p, body, "structure", null));
                return null;
            }
            case "lore" -> {
                return lore(p, force);
            }
            // 1.4.2 — "una visita agradable" (secreto; ver TibicenaFriend)
            case "friendly" -> {
                return plugin.tibicenaFriend().startFriendly(p, this);
            }
            case "waiting" -> {
                return plugin.tibicenaFriend().startWaiting(p, this, force);
            }
            case "visit" -> {
                return plugin.tibicenaFriend().startVisit(p, this, force);
            }
            case "company" -> {
                return plugin.tibicenaFriend().startCompany(p, this, force);
            }
            case "behind" -> {
                if (!BehindSighting.suitable(p) && !force) return "el jugador no está de pie en el suelo";
                Location g = BehindSighting.spot(p, num("behind.min-distance", 6), num("behind.max-distance", 9));
                if (g == null) return "no hay sitio a la espalda del jugador";
                if (g.getBlock().getLightFromSky() < 12 && !force) return "no hay altura libre a la espalda";
                Puppet body = spawn(p, g);
                if (body == null) return "no se pudo crear la entidad";
                body.face(p.getEyeLocation());
                plugin.sessions().add(new BehindSighting(plugin, p, body, "tibicena:behind",
                        integer("behind.vanish-after-seen-ticks", 2), 160));
                return null;
            }
            default -> {
                return "variante desconocida";
            }
        }
    }

    private String hostile(Player p, boolean force) {
        double min = num("hostile.min-distance", 40), max = num("hostile.max-distance", 56);
        for (int i = 0; i < 12; i++) {
            Location g = openGround(p, min, max, !force, false);
            if (g == null) continue;
            me.josema.horror.puppet.GridPath.Result r = me.josema.horror.puppet.Chaser.probe(g, p.getLocation(),
                    cfg().getConfigurationSection(path() + "hostile"));
            if (!r.found()) continue; // sin ruta no hay amenaza real: no se finge
            Puppet body = spawn(p, g);
            if (body == null) return "no se pudo crear la entidad";
            body.rotate(LocationUtils.yawTo(p.getLocation(), g), 0f); // mira hacia otro lado
            plugin.sessions().add(new HostileSession(p, body));
            return null;
        }
        return "no hay sitio abierto con ruta hasta el jugador a " + (int) min + "-" + (int) max + " bloques";
    }

    /**
     * 1.4.2 — LA VOZ. Lo más inquietante de la Tibicena: puede usar voces conocidas. Muy de vez en cuando,
     * cuando te das cuenta de que está ahí, alguien a quien conoces te llama por tu nombre desde el chat
     * (un compañero conectado, o él, o Abel). Nunca se confirma si imita o si oyes lo que esperas oír.
     */
    void voice(Player p) {
        if (chance() >= num("voice.chance", 0.18) * plugin.events().rareScale()) return;
        if (!plugin.worldEvents().isNight(p.getWorld()) && chance() > 0.3) return;
        // 1.4.3: nunca con el nombre de alguien que está jugando (el chat falso de un compañero conectado
        // acaba en "¡yo no he escrito eso!"). Gente de la clase desconectada, él, o Abel.
        List<String> names = new ArrayList<>();
        String off = plugin.lore().offlineClassName();
        if (off != null) names.add(off);
        if (!bool("voice.only-offline", true)) for (Player o : p.getServer().getOnlinePlayers()) if (o != p) names.add(o.getName());
        if (p.getServer().getPlayerExact(plugin.lore().prooName()) == null) names.add(plugin.lore().prooName());
        names.add(plugin.wiki().cast("missing", "Abel"));
        String who = names.get((int) (chance() * names.size()));
        String me = p.getName().toLowerCase(java.util.Locale.ROOT);
        List<String> lines = List.of(me, me + ", ven", "ven", me + " ven aqui", "estoy aqui");
        String line = lines.get((int) (chance() * lines.size()));
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) p.sendMessage(plugin.lore().chat(who, line));
        }, 20L + (long) (chance() * 60));
        plugin.debug("tibicena: la voz (" + who + ": " + line + ") a " + p.getName());
    }

    private StoryStore.Mark nearestMark(Player p, double radius) {
        StoryStore.Mark best = null;
        double bd = Double.MAX_VALUE;
        for (StoryStore.Mark m : plugin.story().marksNear(null, p.getLocation(), radius)) {
            Location l = m.location();
            if (l == null) continue;
            double d = l.distanceSquared(p.getLocation());
            if (d < bd && d > 40 * 40) {
                bd = d;
                best = m;
            }
        }
        return best;
    }

    /**
     * 1.4 — Donde la historia dice que está: en el borde del bosque mirando la casa de Juan Manuel,
     * al final del camino mirando hacia la casa, o encima de la cámara de la galería mirando hacia
     * ABAJO. No busca al jugador. Si apartas la vista puede dejar de estar... o estar más cerca.
     */
    private String lore(Player p, boolean force) {
        StoryStore st = plugin.story();
        List<Location[]> spots = new ArrayList<>();   // {cerca de dónde, hacia dónde mira, abajo?}
        if (st.prooHouse != null) spots.add(new Location[]{st.prooHouse, st.prooHouse});
        if (st.pathEnd != null) spots.add(new Location[]{st.pathEnd, st.prooHouse != null ? st.prooHouse : st.pathEnd});
        if (st.galleryChamber != null) spots.add(new Location[]{st.galleryChamber, null});
        spots.removeIf(a -> a[0].getWorld() != p.getWorld() || a[0].distance(p.getLocation()) > num("lore.max-distance", 120));
        if (spots.isEmpty()) return "no hay sitios de la historia cerca (la casa, el camino o la galería)";
        java.util.Collections.shuffle(spots);
        for (Location[] sp : spots) {
            boolean down = sp[1] == null;
            // la casa se mira desde el borde del bosque (a 20-30 bloques); lo demás, desde encima
            double r = down ? 3 : sp[0] == st.prooHouse ? 26 : 6;
            Location g = Spots.groundNear(p, sp[0], r, num("lore.min-distance", 30), num("lore.max-distance", 120), true, !force, 60);
            if (g == null) continue;
            Puppet body = spawn(p, g);
            if (body == null) return "no se pudo crear la entidad";
            if (down) body.rotate((float) (Math.random() * 360 - 180), 70f);
            else body.rotate(LocationUtils.yawTo(g, sp[1]), 8f);
            plugin.sessions().add(new LoreSession(p, body, sp[0], down));
            return null;
        }
        return "ningún sitio de la historia queda a la vista y libre ahora";
    }

    /** Mirando la casa (o hacia abajo). No te hace caso. Si dejas de mirarle, a veces se acerca. */
    private final class LoreSession extends PuppetSession {
        private boolean voiced;
        private final Location anchor;
        private final boolean down;
        private int moves;
        private int frozen = -1;

        LoreSession(Player p, Puppet body, Location anchor, boolean down) {
            super(Tibicena.this.plugin, p, "tibicena:lore", body);
            this.anchor = anchor;
            this.down = down;
            this.maxLife = integer("lore.max-seconds", 120) * 20;
            this.noticeTicks = 30;
            this.maxDistance = 160;
        }

        @Override protected String memoryType() { return "tibicena"; }
        @Override public String status() { return (down ? "mira hacia abajo" : "mira la casa") + " · se ha acercado " + moves + " veces"; }

        @Override
        protected boolean behave(Player p, boolean seen) {
            sounds(this, p);
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (frozen < 0 && dist < num("approach-distance", 32)) frozen = 0;
            if (frozen >= 0) {   // demasiado cerca: se estrecha hasta no estar, sin mirarte
                if (++frozen == 14) puppet.thinOut(8);
                if (frozen > 23) endNow();
                return true;
            }
            if (noticed && !voiced) {
                voiced = true;
                voice(p);
            }
            if (noticed && !seen && totalSeen > integer("min-seen-ticks", 60)) {
                // apartaste la vista: o deja de estar, o está más cerca
                if (moves < integer("lore.max-closer", 2) && chance() < num("lore.closer-chance", 0.35)) {
                    Location now = puppet.location();
                    Location to = Spots.groundNear(p, now.clone().add(p.getLocation().toVector().subtract(now.toVector()).multiply(0.35)),
                            6, Math.max(18, num("approach-distance", 32) + 4), dist, true, true, 30);
                    if (to != null && Sight.hiddenFrom(p, to, puppet.height())) {
                        puppet.place(to);
                        if (down) puppet.rotate(LocationUtils.yawTo(to, anchor), 70f);
                        else puppet.face(anchor);
                        moves++;
                        totalSeen = 0;
                        return true;
                    }
                }
                leave();
            }
            return true;
        }
    }

    private final class GuestSession extends PuppetSession {
        private boolean voiced;
        private final Vector walkDir;
        private int frozen = -1;
        private final me.josema.horror.puppet.Gaze gaze = me.josema.horror.puppet.Gaze.of(
                cfg().getConfigurationSection("gaze"), cfg().getConfigurationSection(path() + "gaze"));

        GuestSession(Player p, Puppet body, String variant, Vector walkDir) {
            super(Tibicena.this.plugin, p, "tibicena:" + variant, body);
            this.walkDir = walkDir;
            this.maxLife = integer("max-lifetime-seconds", 90) * 20;
            this.noticeTicks = 30;
            this.maxDistance = 140;
        }

        @Override protected String memoryType() { return "tibicena"; }

        @Override
        protected boolean behave(Player p, boolean seen) {
            sounds(this, p);
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            // Demasiado cerca: se queda quieto, te mira, y se estrecha hasta no estar.
            if (frozen < 0 && dist < num("approach-distance", 32)) frozen = 0;
            if (frozen >= 0) {
                puppet.turnTowards(p.getEyeLocation(), 8f, false);
                if (++frozen == 18) {
                    puppet.thinOut(8);
                    if (bool("vanish-silence", true)) p.stopAllSounds();
                }
                if (frozen > 27) endNow();
                return true;
            }
            if (noticed && !voiced) {
                voiced = true;
                voice(p);
            }
            if (walkDir == null) gaze.tick(puppet, p); // quieto: la cabeza (pequeña) se gira despacio
            if (walkDir != null && !leaving()) {
                Location dest = puppet.location().add(walkDir.clone().multiply(2));
                if (!puppet.step(dest, num("walk-speed", 0.045), null)) leave();
            }
            if (noticed && !seen && totalSeen > integer("min-seen-ticks", 60)) leave();
            return true;
        }
    }

    /**
     * La Tibicena deja de mirar (1.3):
     *  0 te observa como siempre (la cabeza te sigue, despacio)
     *  1 deja de mirarte: la cabeza se aparta hacia la nada
     *  2 gira el cuerpo ENTERO hacia ti, muy despacio
     *  3 quieto. se le abren los ojos (blancos, se ven en la oscuridad)
     *  4 viene. a zancadas: se lanza, se para, se lanza. Más rápido de lo que debería.
     *  5 se para, te mira, y deja de estar.
     * Contramedidas: puertas cerradas (no sabe abrirlas), romper la línea de visión
     * ({@code hostile.lose-sight-ticks}), alejarse más de {@code hostile.max-pursuit-distance},
     * o simplemente que se canse.
     */
    private final class HostileSession extends PuppetSession {
        private final me.josema.horror.puppet.Chaser chaser;
        private final me.josema.horror.puppet.Gaze gaze = me.josema.horror.puppet.Gaze.of(
                cfg().getConfigurationSection("gaze"), cfg().getConfigurationSection(path() + "gaze"));
        private int phase;
        private int timer;
        private final int stillFor = LocationUtils.randomBetween(integer("hostile.still-min-ticks", 50), integer("hostile.still-max-ticks", 110));
        private final float awayYaw = (float) (Math.random() * 360.0);

        HostileSession(Player p, Puppet body) {
            super(Tibicena.this.plugin, p, "tibicena:hostile", body);
            this.chaser = new me.josema.horror.puppet.Chaser(plugin, body, p, "tibicena", cfg().getConfigurationSection(path() + "hostile"));
            this.chaser.setPassive(true);
            this.maxLife = integer("hostile.max-lifetime-seconds", 150) * 20;
            this.maxDistance = 140;
            this.noticeTicks = 25;
            this.leaveTimeout = 100;
            body.eyes(false);
        }

        @Override protected String memoryType() { return "tibicena"; }

        @Override
        public String status() { return "fase=" + phase + " " + chaser.status() + (phase == 0 ? " · espera a " + (int) turnDistance() + " bloques" : ""); }

        /**
         * 1.4.3: solo MIENTRAS SE DA LA VUELTA (deja de mirarte y gira el cuerpo) se le puede saludar:
         * tres agachadas mirándole o "hola" en el chat → la tibicena curiosa. Cuando ya está de cara, tarde.
         */
        @Override public boolean calmable() {
            // 1.4.3 (rev.): mientras deja de mirarte y se da la vuelta, y un instante después, antes de
            // abrir los ojos ("justo antes de terminar de girarse"). Con los ojos abiertos, ya es tarde.
            return phase == 1 || phase == 2 || (phase == 3 && timer < 12);
        }

        private double turnDistance() { return num("hostile.turn-distance", 30); }

        private int creeps, unseen;

        @Override
        protected boolean behave(Player p, boolean seen) {
            sounds(this, p);
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            timer++;
            switch (phase) {
                case 0 -> { // como siempre: lejos, la cabeza te sigue. Solo empieza si estás cerca (≈30 bloques).
                    gaze.tick(puppet, p);
                    if (noticed && timer > 40 && dist <= turnDistance()) {
                        next(1);
                        return true;
                    }
                    // si no te acercas: cuando apartas la vista, está un poco más cerca (pocas veces)
                    unseen = seen ? 0 : unseen + 1;
                    if (noticed && unseen > 60 && creeps < integer("hostile.max-creeps", 3)) {
                        unseen = 0;
                        Location now = puppet.location();
                        double want = Math.max(turnDistance() - 4, dist * 0.65);
                        Location to = Spots.groundNear(p, now.clone().add(p.getLocation().toVector().subtract(now.toVector()).multiply(0.35)),
                                6, Math.max(12, want - 4), want + 4, true, true, 30);
                        if (to != null && Sight.hiddenFrom(p, to, puppet.height())) {
                            puppet.place(to);
                            puppet.face(p.getEyeLocation());
                            creeps++;
                        }
                    }
                    if (timer > integer("hostile.wait-max-ticks", 1800)) leave();
                }
                case 1 -> { // deja de mirarte
                    Location away = puppet.location().add(new Vector(-Math.sin(Math.toRadians(awayYaw)), 0, Math.cos(Math.toRadians(awayYaw))).multiply(10));
                    away.setY(puppet.eyeLocation().getY());
                    if (puppet.turnTowards(away, 1.2f, true) && timer > 30 || timer > 110) next(2);
                }
                case 2 -> { // gira el cuerpo entero
                    if (puppet.turnBodyTowards(p.getLocation(), (float) num("hostile.body-turn-speed", 1.6))) {
                        puppet.turnTowards(p.getEyeLocation(), 2f, true);
                        if (timer > 20) next(3);
                    }
                    if (timer > 200) next(3);
                }
                case 3 -> { // quieto. los ojos. (si estás demasiado cerca o sacas un arma, no espera)
                    puppet.turnTowards(p.getEyeLocation(), 1f, true);
                    if (timer == 12) puppet.eyes(true);
                    boolean provoked = timer > 12 && (dist < num("hostile.too-close", 10) || TibicenaFriend.weapon(p.getInventory().getItemInMainHand()));
                    if (timer > stillFor || provoked) {
                        if (dist > num("hostile.detection-distance", 64)) {
                            thin(p);
                            return true;
                        }
                        chaser.setPassive(false);
                        chaser.setSpeed(num("hostile.move-speed", 0.32));
                        if (plugin.story().storyFlags.add("guest-chased")) plugin.story().markDirty();
                        next(4);
                    }
                }
                case 4 -> { // viene
                    me.josema.horror.puppet.Chaser.State st = chaser.tick();
                    boolean tired = timer > integer("hostile.pursuit-seconds", 30) * 20;
                    boolean whim = timer > 200 && chance() < num("hostile.give-up-chance-per-tick", 0.0015);
                    if (tired || whim || st == me.josema.horror.puppet.Chaser.State.RETREAT || st == me.josema.horror.puppet.Chaser.State.DONE) {
                        plugin.debug("tibicena hostil termina: " + (tired ? "cansado" : whim ? "sin motivo" : chaser.endReason()));
                        next(5);
                    }
                }
                case 5 -> { // se para. te mira. y deja de estar.
                    puppet.turnTowards(p.getEyeLocation(), 3f, true);
                    if (timer == 15) puppet.eyes(false);
                    if (timer > 30) thin(p);
                }
                default -> {
                    if (timer > 9) endNow();
                }
            }
            return true;
        }

        private void thin(Player p) {
            if (phase == 6) return;
            puppet.thinOut(8);
            if (bool("vanish-silence", true)) p.stopAllSounds();
            next(6);
        }

        private void next(int ph) {
            phase = ph;
            timer = 0;
        }

        @Override
        protected void onEnd() { chaser.cleanup(); }
    }
}
