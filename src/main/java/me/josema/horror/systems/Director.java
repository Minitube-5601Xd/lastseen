package me.josema.horror.systems;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.utils.LocationUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/**
 * DIRECTOR DE AMBIENTE (1.3). A partir de la etapa {@code director.min-stage} (5) ya no se
 * tiran encuentros al azar: cada jugador tiene un RITMO.
 *
 *   CALMA      casi nada. Tiempo para respirar (y para que lo siguiente pille por sorpresa).
 *   INQUIETUD  cosas pequeñas: un sonido donde pasó algo, una figura lejana, un animal raro,
 *              un fragmento de texto sin remitente.
 *   HALLAZGO   lo conocido cambia: algo vuelve a donde alguien lo vio, él haciendo sus cosas,
 *              un cartel distinto, una casa ocupada, un rastro de un encuentro anterior.
 *   PELIGRO    rara vez, y solo tras mucha calma: algo hostil. Después, calma larga.
 *
 * Elige según el contexto: dónde está (bajo tierra, bosque, cerca de su casa, a cielo
 * abierto), si está solo, qué ha pasado antes allí (a él o a otros), qué ha descubierto,
 * cuánto hace del último susto y la presencia global. Así la etapa 5 no es "se acabó el
 * contenido", sino "ya conoces el fenómeno".
 */
public final class Director {

    public enum Mood { CALMA, INQUIETUD, HALLAZGO, PELIGRO }

    /** Estado de ritmo de un jugador (solo en memoria; tras reiniciar empieza en calma). */
    private static final class Pace {
        Mood mood = Mood.CALMA;
        long moodUntil;
        long nextBeat;
        int beatsLeft;
        long lastHostile;
        String last = "-";
    }

    /** Un "golpe": algo que puede pasar, cuándo encaja y con qué peso. */
    private record Beat(String id, Mood mood, double weight, Predicate<Ctx> when, String key, String variant) {}

    /** Lo que se sabe del jugador en este momento. */
    private record Ctx(Player p, PlayerData d, boolean underground, boolean forest, boolean nearHouse, boolean alone,
                       boolean night, StoryStore.Mark memory, boolean diaryRead, double presence) {}

    private final Main plugin;
    private final Map<UUID, Pace> paces = new HashMap<>();
    private final List<Beat> beats = new ArrayList<>();

    public Director(Main plugin) {
        this.plugin = plugin;
        // INQUIETUD
        // 1.5: menos texto suelto (fragmento pesa director.fragment-weight, 0.5) y más cosas que se VEN
        beat("fragmento", Mood.INQUIETUD, 2.0, c -> true, null, null);
        beat("eco", Mood.INQUIETUD, 2.0, c -> c.memory() != null, null, null);
        beat("observador-lejos", Mood.INQUIETUD, 1.5, c -> c.forest() && !c.underground(), "watcher", "distant");
        beat("tibicena-lejos", Mood.INQUIETUD, 1.0, c -> !c.underground() && !c.forest(), "tibicena", "distant");
        beat("animal-mirando", Mood.INQUIETUD, 0.6, c -> !c.underground(), "borrowed", "watch");
        beat("animal-sigue", Mood.INQUIETUD, 0.4, c -> !c.underground(), "borrowed", "follow");
        beat("pared", Mood.INQUIETUD, 2.0, Ctx::underground, "below-one", "wall");
        beat("pasos", Mood.INQUIETUD, 1.0, c -> true, "footsteps", null);
        beat("puerta", Mood.INQUIETUD, 0.8, c -> !c.underground(), "distant-door", null);
        beat("ausente", Mood.INQUIETUD, 0.8, c -> !c.underground(), "absent", null);
        beat("se-abre-sola", Mood.INQUIETUD, 1.6, c -> true, "poltergeist", null);
        beat("parpadeo", Mood.INQUIETUD, 0.7, c -> true, "blackout", null);
        // HALLAZGO
        beat("vuelve-donde-le-vieron", Mood.HALLAZGO, 2.0, c -> c.memory() != null && c.forest(), "watcher", "return");
        beat("el-haciendo-sus-cosas", Mood.HALLAZGO, 2.0, c -> !c.underground(), "theprooferia", "routine");
        beat("su-casa", Mood.HALLAZGO, 2.5, c -> c.nearHouse() || c.diaryRead(), "theprooferia", "house");
        beat("repeticion", Mood.HALLAZGO, 1.2, c -> !c.underground(), "absent", "rerun");
        beat("inquilino", Mood.HALLAZGO, 1.0, c -> !c.underground(), "last-resident", "tenant");
        beat("residente", Mood.HALLAZGO, 0.8, c -> !c.underground(), "last-resident", null);
        beat("cartel", Mood.HALLAZGO, 1.0, c -> true, "sign-shift", null);
        beat("corrupcion", Mood.HALLAZGO, 1.0, c -> true, "corruption", null);
        beat("rastro", Mood.HALLAZGO, 1.0, c -> c.memory() != null, "lone-torch", null);
        beat("animal-equivocado", Mood.HALLAZGO, 0.3, c -> !c.underground(), "borrowed", "wrong");
        beat("doble", Mood.HALLAZGO, 1.2, c -> !c.underground(), "stand-in", null);
        beat("reunion", Mood.HALLAZGO, 0.6, c -> !c.alone() && plugin.stages().stageOf(c.p()) >= 6, "theprooferia", "gathering");
        // PELIGRO (siempre solo, nunca con gente cerca)
        // 1.4: cualquier cosa del registro también puede salir en las etapas del director
        // (estructuras, anomalías, variantes que el director no conoce). El peso está en director.free-roll-weight.
        beat("libre", Mood.INQUIETUD, 2.0, c -> true, "*", null);
        beat("libre-hallazgo", Mood.HALLAZGO, 2.0, c -> true, "*", null);
        // 1.4: la investigación y los sitios de Abel
        beat("pista", Mood.INQUIETUD, 1.5, c -> true, "abel-clue", null);
        beat("distorsion", Mood.INQUIETUD, 0.9, c -> true, "distortion", null);
        beat("pista-hallazgo", Mood.HALLAZGO, 2.0, c -> true, "abel-clue", null);
        beat("el-vigilando", Mood.HALLAZGO, 1.8, c -> !c.underground(), "theprooferia", "vigil");
        beat("tibicena-mira-la-casa", Mood.INQUIETUD, 1.6, c -> !c.underground(), "tibicena", "lore");
        beat("caceria", Mood.PELIGRO, 2.0, c -> c.alone() && (c.night() || c.underground()) && c.presence() > 20, "theprooferia", "hunt");
        beat("tibicena-hostil", Mood.PELIGRO, 1.0, c -> c.alone() && !c.underground(), "tibicena", "hostile");
        beat("pared-hostil", Mood.PELIGRO, 1.5, c -> c.alone() && c.underground(), "below-one", "wall-hostile");
        beat("doble-hostil", Mood.PELIGRO, 0.8, c -> c.alone() && !c.underground(), "stand-in", "hostile");
        beat("animal-se-levanta", Mood.PELIGRO, 1.0, c -> c.alone() && !c.underground(), "borrowed", "reveal");
    }

    private void beat(String id, Mood m, double w, Predicate<Ctx> when, String key, String variant) {
        beats.add(new Beat(id, m, w, when, key, variant));
    }

    private ConfigurationSection cfg() { return plugin.getConfig().getConfigurationSection("director"); }

    public boolean enabled() { return cfg() == null || cfg().getBoolean("enabled", true); }
    public int minStage() { return cfg() == null ? 5 : cfg().getInt("min-stage", 5); }

    private long minutes(String key, double def) {
        double m = cfg() == null ? def : cfg().getDouble(key, def);
        double k = plugin.events().chaos() ? plugin.getConfig().getDouble("testing.chaos.director-time-multiplier", 0.02) : 1.0;
        return (long) (m * 60_000L * k);
    }

    private long range(String key, double min, double max) {
        double a = cfg() == null ? min : cfg().getDouble(key + ".min-minutes", min);
        double b = cfg() == null ? max : cfg().getDouble(key + ".max-minutes", max);
        double k = plugin.events().chaos() ? plugin.getConfig().getDouble("testing.chaos.director-time-multiplier", 0.02) : 1.0;
        return (long) (ThreadLocalRandom.current().nextDouble(Math.min(a, b), Math.max(a, b) + 0.001) * 60_000L * k);
    }

    private Pace pace(Player p) {
        return paces.computeIfAbsent(p.getUniqueId(), k -> {
            Pace x = new Pace();
            x.moodUntil = System.currentTimeMillis() + range("calm", 4, 8);
            return x;
        });
    }

    public void forget(Player p) { paces.remove(p.getUniqueId()); }

    /**
     * Lo llama el cerebro en cada revisión para jugadores en etapa {@link #minStage()}+.
     * @return true si ha pasado algo.
     */
    public boolean tick(Player p, PlayerData d, long now) {
        Pace pc = pace(p);
        if (now >= pc.moodUntil) advance(pc, p, now);
        if (pc.mood == Mood.CALMA) {
            // en calma solo, muy de vez en cuando, un fragmento o un eco
            double c = cfg() == null ? 0.12 : cfg().getDouble("calm.whisper-chance", 0.12);
            if (now >= pc.nextBeat && ThreadLocalRandom.current().nextDouble() < c) {
                pc.nextBeat = now + minutes("calm.whisper-gap-minutes", 6);
                return play(p, d, pc, ThreadLocalRandom.current().nextDouble() < 0.3 ? "fragmento" : "eco", now);
            }
            return false;
        }
        if (now < pc.nextBeat || pc.beatsLeft <= 0) return false;
        Ctx c = context(p, d, pc, now);
        List<Beat> pool = new ArrayList<>();
        double total = 0;
        for (Beat b : beats) {
            if (b.mood() != pc.mood || !b.when().test(c)) continue;
            if (b.key() != null && !b.key().equals("*") && !ready(b.key(), p, d, now)) continue;
            double w = b.key() != null && b.key().equals("*")
                    ? (cfg() == null ? 2.0 : cfg().getDouble("free-roll-weight", 2.0))
                    : b.id().equals("fragmento") ? (cfg() == null ? 0.5 : cfg().getDouble("fragment-weight", 0.5)) : b.weight();
            pool.add(new Beat(b.id(), b.mood(), w, b.when(), b.key(), b.variant()));
            total += w;
        }
        if (pool.isEmpty()) {
            pc.nextBeat = now + (plugin.events().chaos() ? 3_000L : 30_000L);
            return false;
        }
        // varios intentos: si uno no encaja en el terreno, el siguiente
        for (int i = 0; i < 4 && !pool.isEmpty(); i++) {
            double r = ThreadLocalRandom.current().nextDouble() * total;
            Beat pick = pool.get(pool.size() - 1);
            for (Beat b : pool) {
                r -= b.weight();
                if (r <= 0) {
                    pick = b;
                    break;
                }
            }
            if (run(p, d, pc, pick, c, now)) {
                pc.beatsLeft--;
                pc.nextBeat = now + range(pc.mood == Mood.INQUIETUD ? "unease.gap" : "discovery.gap", 3, 7);
                if (pc.mood == Mood.PELIGRO) {
                    pc.lastHostile = now;
                    pc.beatsLeft = 0;
                    pc.moodUntil = now;  // tras el susto: calma larga
                }
                return true;
            }
            pool.remove(pick);
            total -= pick.weight();
        }
        pc.nextBeat = now + (plugin.events().chaos() ? 3_000L : 25_000L);
        return false;
    }

    /** Cambio de estado: calma → inquietud → hallazgo → (peligro raro) → calma. */
    private void advance(Pace pc, Player p, long now) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (pc.mood) {
            case CALMA -> set(pc, Mood.INQUIETUD, now, range("unease.length", 8, 14), r.nextInt(2, 4));
            case INQUIETUD -> {
                if (r.nextDouble() < (cfg() == null ? 0.7 : cfg().getDouble("discovery-chance", 0.7))) {
                    set(pc, Mood.HALLAZGO, now, range("discovery.length", 8, 14), r.nextInt(1, 3));
                } else {
                    set(pc, Mood.CALMA, now, range("calm", 6, 12), 0);
                }
            }
            case HALLAZGO -> {
                boolean longCalm = now - pc.lastHostile > minutes("danger.min-minutes-between", 45);
                double ch = cfg() == null ? 0.3 : cfg().getDouble("danger.chance", 0.3);
                if (longCalm && r.nextDouble() < ch * plugin.events().rareScale()) {
                    set(pc, Mood.PELIGRO, now, range("danger.window", 6, 10), 1);
                } else {
                    set(pc, Mood.CALMA, now, range("calm", 6, 12), 0);
                }
            }
            default -> set(pc, Mood.CALMA, now, range("calm-after-danger", 15, 25), 0);
        }
    }

    private void set(Pace pc, Mood m, long now, long length, int beats) {
        pc.mood = m;
        pc.moodUntil = now + length;
        pc.beatsLeft = beats;
        pc.nextBeat = now + Math.min(length / 3, 90_000L);
    }

    private boolean ready(String key, Player p, PlayerData d, long now) {
        Encounter e = plugin.encounters().get(key);
        if (e == null || !e.enabled() || !plugin.encounters().groupEnabled(e)) return false;
        return d.cooldowns.getOrDefault(key, 0L) <= now;
    }

    private Ctx context(Player p, PlayerData d, Pace pc, long now) {
        StoryStore st = plugin.story();
        Location l = p.getLocation();
        boolean nearHouse = st.prooHouse != null && st.prooHouse.getWorld() == l.getWorld() && st.prooHouse.distanceSquared(l) < 80 * 80;
        boolean alone = LocationUtils.isIsolated(p, 48);
        boolean forest = me.josema.horror.encounter.entity.Spots.treeDensity(l, 12) >= 5;
        StoryStore.Mark mem = memory(p);
        boolean diary = st.record(p.getUniqueId()).seen.getOrDefault("diary", 0) > 0;
        return new Ctx(p, d, LocationUtils.isUnderground(p), forest, nearHouse, alone,
                plugin.worldEvents().isNight(p.getWorld()), mem, diary, st.presence);
    }

    /** Un sitio cercano donde pasó algo (a este jugador o, mejor aún, a otro). */
    private StoryStore.Mark memory(Player p) {
        List<StoryStore.Mark> near = new ArrayList<>();
        for (StoryStore.Mark m : plugin.story().marks) {
            if (!m.world.equals(p.getWorld().getName()) || m.type.equals("archive")) continue;
            double dx = m.x - p.getLocation().getX(), dz = m.z - p.getLocation().getZ();
            double d2 = dx * dx + dz * dz;
            if (d2 > 16 * 16 && d2 < 72 * 72) near.add(m);
        }
        return near.isEmpty() ? null : near.get(ThreadLocalRandom.current().nextInt(near.size()));
    }

    private boolean run(Player p, PlayerData d, Pace pc, Beat b, Ctx c, long now) {
        if (b.key() == null) return play(p, d, pc, b.id(), now);
        if (b.key().equals("*")) {
            Result r = plugin.encounters().roll(p, d, plugin.events().effectiveStage(p));
            plugin.debug("director " + p.getName() + " [" + pc.mood + "] libre -> " + (r.ok() ? "ok " : "no ") + r.message());
            if (r.ok()) pc.last = "libre";
            return r.ok();
        }
        Encounter e = plugin.encounters().get(b.key());
        if (e == null) return false;
        Result r = plugin.encounters().trigger(e, p, d, false, b.variant());
        plugin.debug("director " + p.getName() + " [" + pc.mood + "] " + b.id() + " -> " + (r.ok() ? "ok " : "no ") + r.message());
        if (r.ok()) pc.last = b.id();
        return r.ok();
    }

    /** Golpes propios del director: fragmentos de texto y ecos. */
    private boolean play(Player p, PlayerData d, Pace pc, String id, long now) {
        if (id.equals("eco")) {
            StoryStore.Mark m = memory(p);
            if (m == null) return false;
            Location at = new Location(p.getWorld(), m.x + 0.5, m.y + 1, m.z + 0.5);
            String sound = switch (m.type) {
                case "watcher-sighting" -> "minecraft:block.azalea_leaves.break";
                case "tibicena" -> "minecraft:block.deepslate.step";
                case "below-one" -> "minecraft:block.deepslate.break";
                case "borrowed" -> "minecraft:entity.cow.step";
                case "absent" -> "minecraft:entity.player.breath";
                default -> m.type.startsWith("proo") ? "minecraft:block.wooden_door.close" : "minecraft:block.chest.close";
            };
            plugin.ambient().play(p, at, sound, SoundCategory.AMBIENT, 0.8, 0.85f);
            d.lastEventMillis = now;
            pc.last = "eco (" + m.type + (m.witnessName.isEmpty() ? "" : ", visto por " + m.witnessName) + ")";
            if (!m.witnessName.isEmpty() && !m.witnessName.equals(p.getName()) && ThreadLocalRandom.current().nextDouble() < 0.25) {
                p.sendMessage(Component.text(plugin.lore().fragmentFor(p, "memory").replace("{witness}", m.witnessName),
                        NamedTextColor.DARK_GRAY, TextDecoration.ITALIC));
            }
            plugin.debug("director " + p.getName() + " eco en " + m.x + " " + m.z + " (" + m.type + ")");
            return true;
        }
        String text = plugin.lore().fragmentFor(p, null);
        if (text == null) return false;
        p.sendMessage(Component.text(text, NamedTextColor.DARK_GRAY, TextDecoration.ITALIC));
        d.lastEventMillis = now;
        d.lastMessageMillis = now;
        pc.last = "fragmento: " + text;
        return true;
    }

    /** Para /lastseen status. */
    public String mood(Player p) {
        Pace pc = pace(p);
        return pc.mood.name().toLowerCase(Locale.ROOT);
    }

    /** Para /lastseen director. */
    public String describe(Player p) {
        Pace pc = pace(p);
        long now = System.currentTimeMillis();
        int stage = plugin.stages().stageOf(p);
        if (stage < minStage() && !plugin.events().chaos()) return "etapa " + stage + " (el director empieza en la " + minStage() + ")";
        return pc.mood.name().toLowerCase(Locale.ROOT) + " · cambia en " + Math.max(0, (pc.moodUntil - now) / 1000) + " s · "
                + pc.beatsLeft + " golpes · siguiente en " + Math.max(0, (pc.nextBeat - now) / 1000) + " s · último: " + pc.last;
    }
}
