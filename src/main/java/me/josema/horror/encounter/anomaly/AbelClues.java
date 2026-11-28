package me.josema.horror.encounter.anomaly;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.utils.LocationUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * LA INVESTIGACIÓN (1.4.2, «El último registro»). Pistas repartidas por las seis etapas, en el orden
 * de la novela: el mundo recuperado → la casa que no termina → el invitado → la voz → la recuperación
 * → lo que ya estaba allí.
 *
 * Cada jugador recibe las pistas EN ORDEN y una sola vez (se guardan en su registro), y solo las
 * de su etapa o anteriores: nadie se entera del final antes de tiempo. Cada pista necesita su
 * sitio (cerca de la casa, del camino, en el bosque, de noche...). Las entidades salen en todas
 * las etapas; la historia, no.
 *
 *  1  un chat de octubre que se repite ("por eso hice el camino XDD") · la norma 7 (cerca del spawn)
 *  2  {proo}: "me falta una cosa" · "no toques eso"                          (cerca de su casa)
 *  3  "algo alto en el borde" (bosque) · el nombre de la captura del 8-11     (de noche)
 *  4  su voz: "abel, ven" · "no era su voz" (noche) · "la entrada está debajo del suelo" (casa)
 *     · el teléfono: 20:07, once segundos sin respuesta
 *  5  "no existe registro de salida" · "Volvió conmigo." (camino/galería) · last_position se abre solo
 *  6  "ya estaba aqui… antes" (casa) · "status: unresolved" · su última posición: [incomplete]
 */
public final class AbelClues extends Encounter {

    private record Clue(String id, int stage, Predicate<Player> where, java.util.function.Consumer<Player> play) {}

    private final List<Clue> clues = new ArrayList<>();

    public AbelClues(Main plugin) {
        super(plugin, "abel-clue", Category.ANOMALY);
        String proo = plugin.lore().prooName();
        // 1 — el mundo recuperado: sesiones viejas que se repiten
        add("old-chat", 1, p -> true, p -> {
            String[][] l = {{abel(), "quien tiene madera"}, {proo, "yo"}, {abel(), "me das"}, {proo, "ven"},
                    {abel(), "estoy en mi casa"}, {proo, "pues camina"}, {abel(), "por eso hice el camino XDD"}};
            for (int i = 0; i < l.length; i++) {
                String[] m = l[i];
                later(p, i * 26, () -> p.sendMessage(plugin.lore().chat(m[0], m[1])));
            }
        });
        add("rules", 1, p -> near(p, p.getWorld().getSpawnLocation(), 80), p -> fragment(p, "7. No llorar si te matan."));
        // 2 — la casa que no termina
        add("missing", 2, this::nearHouse, p -> proo(p, 0, "me falta una cosa"));
        add("dont-touch", 2, this::nearHouse, p -> proo(p, 0, "no toques eso"));
        // 3 — el invitado
        add("tall", 3, p -> me.josema.horror.encounter.entity.Spots.treeDensity(p.getLocation(), 10) >= 5,
                p -> fragment(p, "algo alto en el borde"));
        add("1841", 3, p -> plugin.worldEvents().isNight(p.getWorld()) && !LocationUtils.isUnderground(p), p -> {
            plugin.ambient().play(p, p.getLocation(), "minecraft:ui.toast.in", SoundCategory.MASTER, 0.6, 0.6f);
            later(p, 30, () -> fragment(p, "2016-11-08_18.41.22.png"));
        });
        // 4 — Los Llanetes: la voz
        add("voice", 4, p -> plugin.worldEvents().isNight(p.getWorld()) && !LocationUtils.isUnderground(p), p -> {
            p.sendMessage(plugin.lore().chat(proo, abel().toLowerCase(java.util.Locale.ROOT) + ", ven"));
            later(p, 80, () -> fragment(p, "no era su voz"));
        });
        add("floor", 4, this::nearHouse, p -> fragment(p, "la entrada está debajo del suelo"));
        add("call", 4, p -> true, p -> {   // la llamada de las 20:07: tono de teléfono, silencio
            plugin.ambient().play(p, p.getLocation(), "minecraft:block.note_block.bit", SoundCategory.MASTER, 0.5, 0.7f);
            later(p, 12, () -> plugin.ambient().play(p, p.getLocation(), "minecraft:block.note_block.bit", SoundCategory.MASTER, 0.5, 0.7f));
            later(p, 40, () -> fragment(p, "20:07 · (once segundos sin respuesta)"));
        });
        // 5 — la recuperación
        add("no-exit", 5, p -> true, p -> server(p, "no existe registro de salida"));
        add("volvio", 5, p -> near(p, plugin.story().pathEnd, 40) || near(p, plugin.story().gallery, 40), p -> fragment(p, "Volvió conmigo."));
        add("last-seen", 5, p -> true, p -> p.openBook(plugin.lore().lastSeen()));
        // 6 — lo que ya estaba allí
        add("before", 6, this::nearHouse, p -> {
            proo(p, 0, "ya estaba aqui");
            later(p, 70, () -> proo(p, 0, "antes"));
        });
        add("unresolved", 6, p -> true, p -> server(p, "status: unresolved"));
        add("position", 6, p -> true, p -> fragment(p, abel() + " — ÚLTIMA POSICIÓN REGISTRADA: [incomplete] · "
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm"))));
    }

    private void add(String id, int stage, Predicate<Player> where, java.util.function.Consumer<Player> play) {
        clues.add(new Clue(id, stage, where, play));
    }

    @Override public String describe() { return "pistas de la desaparición de Abel, en orden y según la etapa (una vez por jugador)"; }
    @Override protected double defaultWeight() { return 1.4; }
    @Override protected long defaultCooldownSeconds() { return 1500; }
    @Override protected long defaultGlobalCooldownSeconds() { return 120; }
    @Override protected int defaultMinStage() { return 1; }

    @Override public List<String> variants() {
        List<String> l = new ArrayList<>();
        for (Clue c : clues) l.add(c.id());
        return l;
    }

    private String abel() { return plugin.wiki().cast("missing", "Abel"); }

    private boolean near(Player p, Location l, double r) {
        return l != null && l.getWorld() == p.getWorld() && l.distanceSquared(p.getLocation()) < r * r;
    }

    private boolean nearHouse(Player p) { return near(p, plugin.story().prooHouse, num("house-radius", 70)); }

    /** Lo que el jugador ya ha recibido (clave "clue:<id>" en su registro). */
    private boolean had(Player p, Clue c) {
        return plugin.story().record(p.getUniqueId()).seen.getOrDefault("clue:" + c.id(), 0) > 0;
    }

    /** La siguiente pista que le toca: la de etapa más baja que no tenga y que encaje aquí. */
    private Clue next(Player p) {
        int stage = plugin.stages().stageOf(p);
        if (plugin.events().chaos()) stage = Math.max(stage, plugin.events().effectiveStage(p));
        for (Clue c : clues) {
            if (c.stage() > stage || had(p, c)) continue;
            if (c.where().test(p)) return c;
        }
        return null;
    }

    @Override
    public boolean available(Player p, PlayerData d) {
        return next(p) != null;
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        Clue c = null;
        if (variant != null) {
            for (Clue x : clues) if (x.id().equalsIgnoreCase(variant)) c = x;
            if (c == null) return Result.fail("pista desconocida: " + variant + " (" + String.join("|", variants()) + ")");
        } else {
            c = next(p);
        }
        if (c == null) {
            int stage = plugin.stages().stageOf(p);
            int left = 0;
            for (Clue x : clues) if (x.stage() <= stage && !had(p, x)) left++;
            return Result.fail(left == 0 ? "ya tiene todas las pistas de su etapa (" + stage + ")"
                    : "le quedan " + left + " pistas, pero ninguna encaja donde está (casa, camino, bosque, noche)");
        }
        boolean isProo = p.getName().equalsIgnoreCase(plugin.lore().prooName());
        if (isProo && (c.id().equals("missing") || c.id().equals("chest") || c.id().equals("ya-las-tienes"))) {
            return Result.fail("esa pista son mensajes de " + plugin.lore().prooName() + ": a él no");
        }
        c.play().accept(p);
        if (!force) {
            StoryStore.PlayerRecord rec = plugin.story().record(p.getUniqueId());
            rec.seen.merge("clue:" + c.id(), 1, Integer::sum);
            plugin.story().markDirty();
        }
        return Result.ok("pista " + c.id() + " (etapa " + c.stage() + ")");
    }

    // ------------------------------------------------------------------

    /** Una línea "del servidor", sin remitente: [Server] texto. */
    private void server(Player p, String text) {
        p.sendMessage(Component.text("[Server] " + text, NamedTextColor.GRAY));
    }

    /** Un fragmento suelto, en gris oscuro y cursiva (el estilo de los fragmentos del director). */
    private void fragment(Player p, String text) {
        p.sendMessage(Component.text(text, NamedTextColor.DARK_GRAY, TextDecoration.ITALIC));
    }

    private void proo(Player p, int delay, String text) {
        if (p.getName().equalsIgnoreCase(plugin.lore().prooName())) return;
        later(p, delay, () -> p.sendMessage(plugin.lore().chat(plugin.lore().prooName(), text)));
    }

    private void later(Player p, int ticks, Runnable r) {
        if (ticks <= 0) {
            r.run();
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) r.run();
        }, ticks);
    }
}
