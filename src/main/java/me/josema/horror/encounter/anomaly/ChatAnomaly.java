package me.josema.horror.encounter.anomaly;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.encounter.Timeline;
import me.josema.horror.lore.Lore;
import me.josema.horror.utils.LocationUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Anomalías de chat y de "servidor". Por defecto solo las ve el jugador afectado: si se lo
 * cuenta a sus amigos, ellos no habrán visto nada.
 *
 * 1.3: se acabó el "chat de jugadores falsos". Lo normal ahora son FRAGMENTOS SIN REMITENTE
 * (false-message): avisos del servidor fuera de sitio, según dónde estés. El chat fantasma
 * es raro y, por defecto, aparece como una línea ANTIGUA de registro ("[19/11/2016 22:12]"),
 * no como alguien escribiendo ahora.
 */
public final class ChatAnomaly extends Encounter {

    public enum Kind {
        FALSE_MESSAGE("false-message", 1.2, 2400, 1),
        GHOST_CHAT("ghost-chat", 0.2, 7200, 3),
        SELF_MESSAGE("self-message", 0.1, 14400, 4),
        FAKE_JOIN("fake-join", 0.5, 4800, 2),
        FAKE_ADVANCEMENT("fake-advancement", 0.6, 5400, 3),
        FAKE_DEATH("fake-death", 0.6, 5400, 3),
        SERVER_LOG("server-log", 0.7, 4200, 3),
        FLICKER("flicker", 0.8, 3600, 2),
        CONSOLE_ECHO("console-echo", 0.5, 2400, 1);

        final String key;
        final double weight;
        final long cooldown;
        final int minStage;

        Kind(String key, double weight, long cooldown, int minStage) {
            this.key = key;
            this.weight = weight;
            this.cooldown = cooldown;
            this.minStage = minStage;
        }
    }

    private final Kind kind;

    public ChatAnomaly(Main plugin, Kind kind) {
        super(plugin, kind.key, Category.ANOMALY);
        this.kind = kind;
    }

    @Override public String group() { return kind == Kind.CONSOLE_ECHO ? "console" : "chat"; }
    @Override protected double defaultWeight() { return kind.weight; }
    @Override protected long defaultCooldownSeconds() { return kind.cooldown; }
    @Override protected int defaultMinStage() { return kind.minStage; }
    @Override public boolean intense() { return kind == Kind.SELF_MESSAGE || kind == Kind.FAKE_DEATH; }

    @Override
    public List<String> variants() {
        return switch (kind) {
            case FAKE_JOIN -> List.of("join", "leave", "both");
            case SERVER_LOG -> List.of("line", "calm");
            case GHOST_CHAT -> List.of("record", "prooferia", "class");
            default -> List.of();
        };
    }

    @Override
    public String describe() {
        return switch (kind) {
            case FALSE_MESSAGE -> "fragmento sin remitente según el sitio ('alguien sigue aquí', 'la puerta estaba abierta')";
            case GHOST_CHAT -> "(raro) una línea vieja del registro de 2016 que aparece en el chat";
            case SELF_MESSAGE -> "un mensaje de chat... con tu propio nombre";
            case FAKE_JOIN -> "aviso falso de entrada/salida de un jugador";
            case FAKE_ADVANCEMENT -> "logro conseguido por alguien que no existe";
            case FAKE_DEATH -> "mensaje de muerte de alguien que no está";
            case SERVER_LOG -> "línea de 'registro del servidor' corrupta ('todo en calma'...)";
            case FLICKER -> "un texto que aparece un instante encima de la barra y se va";
            case CONSOLE_ECHO -> "líneas falsas en la CONSOLA del servidor (solo para admins)";
        };
    }

    @Override
    public Result start(Player p, PlayerData d, boolean force, String variant) {
        Lore lore = plugin.lore();
        String v = variant == null ? null : variant.toLowerCase(Locale.ROOT);
        return switch (kind) {
            case FALSE_MESSAGE -> falseMessage(p, d, force);
            case GHOST_CHAT -> ghostChat(p, force, v, lore);
            case SELF_MESSAGE -> {
                String msg = lore.line(path() + "lines", p, "no fui yo");
                p.sendMessage(lore.chat(p.getName(), msg));
                yield Result.ok("\"" + msg + "\" firmado por " + p.getName());
            }
            case FAKE_JOIN -> fakeJoin(p, v, lore);
            case FAKE_ADVANCEMENT -> {
                String name = pickName(p, lore, num("prooferia-chance", 0.4));
                List<String> titles = list("titles");
                String raw = titles.isEmpty() ? "No puedo salir|Sigues aquí." : Lore.any(titles);
                String[] parts = raw.split("\\|", 2);
                Component c = lore.advancement(name, parts[0], parts.length > 1 ? parts[1] : "");
                deliver(p, c);
                yield Result.ok(name + " -> [" + parts[0] + "]");
            }
            case FAKE_DEATH -> {
                String name = pickName(p, lore, num("prooferia-chance", 0.4));
                List<String> keys = list("vanilla-keys");
                List<String> custom = list("custom");
                Component c;
                if (!custom.isEmpty() && chance() < num("custom-chance", 0.35)) {
                    c = lore.custom(Lore.any(custom), name);
                } else {
                    String key = keys.isEmpty() ? "death.attack.outOfWorld" : Lore.any(keys);
                    c = lore.vanillaDeath(key, name);
                }
                deliver(p, c);
                yield Result.ok("muerte falsa de " + name);
            }
            case SERVER_LOG -> serverLog(p, v, lore);
            case FLICKER -> {
                String msg = lore.line(path() + "lines", p, "no puedo salir");
                p.sendActionBar(Component.text(msg, NamedTextColor.DARK_GRAY));
                Timeline t = new Timeline("flicker", p);
                t.at(Math.max(4, integer("visible-ticks", 14)), () -> p.sendActionBar(Component.empty()));
                plugin.sessions().add(t);
                yield Result.ok("\"" + msg + "\"");
            }
            case CONSOLE_ECHO -> {
                String line = lore.line(path() + "lines", p, "{proo} lost connection: Disconnected");
                Bukkit.getServer().getLogger().info(line);
                yield Result.ok("consola: " + line);
            }
        };
    }

    /** Envía al jugador, o a todos los del mundo con cierta probabilidad. */
    private void deliver(Player p, Component c) {
        Collection<? extends Player> to = chance() < num("broadcast-chance", 0.0) ? p.getWorld().getPlayers() : List.of(p);
        for (Player x : to) x.sendMessage(c);
    }

    private String pickName(Player p, Lore lore, double prooChance) {
        if (chance() < prooChance) return lore.prooName();
        if (chance() < num("strange-chance", 0.35)) return Lore.any(lore.strangeNames());
        String off = lore.offlineClassName();
        return off != null ? off : lore.prooName();
    }

    private Result falseMessage(Player p, PlayerData d, boolean force) {
        long gap = cfg().getLong(path() + "min-seconds-between-messages", 5400) * 1000L;
        if (!force && System.currentTimeMillis() - d.lastMessageMillis < gap) return Result.fail("mensaje reciente");
        // 1.3: fragmento según contexto (si no hay mensajes propios en config)
        List<String> messages = list("messages");
        String text = !messages.isEmpty() && chance() < num("config-messages-chance", 0.25) ? Lore.any(messages) : plugin.lore().fragmentFor(p, null);
        if (text == null) return Result.fail("sin fragmentos");
        p.sendMessage(Component.text(text, NamedTextColor.DARK_GRAY, net.kyori.adventure.text.format.TextDecoration.ITALIC));
        d.lastMessageMillis = System.currentTimeMillis();
        return Result.ok("\"" + text + "\"");
    }

    private Result ghostChat(Player p, boolean force, String v, Lore lore) {
        int stage = plugin.stages().stageOf(p);
        String speakerType = v;
        if (speakerType == null) {
            // por defecto, casi siempre una línea del registro de 2016 (no "alguien escribiendo ahora")
            double rec = num("record-weight", 3.0);
            double proo = num("prooferia-weight", 1.0) * (stage >= 4 ? 1.0 : 0.0);
            double cls = num("class-weight", 0.0);
            double roll = chance() * (rec + proo + cls);
            speakerType = roll < rec ? "record" : roll < rec + proo ? "prooferia" : "class";
        }
        if (speakerType.equals("record")) {
            List<String> recs = list("lines.record");
            String line = recs.isEmpty() ? null : Lore.any(recs);
            if (line == null) return Result.fail("sin lines.record en config");
            String txt = fillCast(line);
            p.sendMessage(plugin.lore().system("<dark_gray><italic>" + escape(txt)));
            return Result.ok("registro: " + txt);
        }
        String name;
        String msg;
        switch (speakerType) {
            case "prooferia" -> {
                name = chance() < num("alias-chance", 0.3) ? lore.prooAlias() : lore.prooName();
                if (Bukkit.getPlayerExact(lore.prooName()) != null) return Result.fail(lore.prooName() + " está conectado de verdad");
                msg = lore.line(path() + "lines.prooferia", p, "no puedo salir");
            }
            case "class" -> {
                name = lore.offlineClassName();
                if (name == null) return Result.fail("todos los nombres de clase están conectados");
                msg = lore.line(path() + "lines.class", p, "hay alguien?");
            }
            case "strange" -> {
                name = Lore.any(lore.strangeNames());
                msg = lore.line(path() + "lines.strange", p, "hola?");
            }
            default -> {
                return Result.fail("variante desconocida: " + v);
            }
        }
        Component c = lore.chat(name, msg);
        deliver(p, c);
        if (speakerType.equals("prooferia")) plugin.story().addPresence(0.3);
        return Result.ok(name + ": " + msg);
    }

    private String fillCast(String s) {
        var w = plugin.wiki();
        return s.replace("{proo}", plugin.lore().prooName()).replace("{admin}", w.cast("admin", "nicolarark"))
                .replace("{helper}", w.cast("helper", "Devercly")).replace("{joker}", w.cast("joker", "Britowi"))
                .replace("{miner}", w.cast("miner", "leoramiiirezzz")).replace("{builder}", w.cast("builder", "th2canary"))
                .replace("{explorer}", w.cast("explorer", "DaniRivSR"));
    }

    private static String escape(String s) { return s.replace("<", "\\<"); }

    private Result fakeJoin(Player p, String v, Lore lore) {
        String mode = v != null ? v : (chance() < 0.5 ? "both" : chance() < 0.5 ? "join" : "leave");
        String name = pickName(p, lore, num("prooferia-chance", 0.35));
        if (Bukkit.getPlayerExact(name) != null) return Result.fail(name + " está conectado de verdad");
        Timeline t = new Timeline("fake-join", p);
        switch (mode) {
            case "join" -> t.at(0, () -> deliver(p, lore.join(name)));
            case "leave" -> t.at(0, () -> deliver(p, lore.leave(name)));
            case "both" -> {
                t.at(0, () -> deliver(p, lore.join(name)));
                t.at(LocationUtils.randomBetween(integer("min-stay-ticks", 40), integer("max-stay-ticks", 400)),
                        () -> deliver(p, lore.leave(name)));
            }
            default -> {
                return Result.fail("variante desconocida: " + v);
            }
        }
        plugin.sessions().add(t);
        return Result.ok(mode + " de " + name);
    }

    private Result serverLog(Player p, String v, Lore lore) {
        boolean calm = "calm".equals(v) || (v == null && chance() < num("calm-chance", 0.35));
        String prefix = str("prefix", "<gray>[Servidor] ");
        if (calm) {
            String line = str("calm-line", "Todo está tranquilo.");
            p.sendMessage(lore.system(prefix + line));
            // ...y justo después, algo que no tiene explicación.
            int delay = LocationUtils.randomBetween(integer("calm-followup-min-ticks", 300), integer("calm-followup-max-ticks", 800));
            Timeline t = new Timeline("server-log-calm", p);
            t.at(delay, () -> {
                List<String> keys = new ArrayList<>(List.of("distant-door", "footsteps", "ghost-chat", "player-noises"));
                String k = keys.get(ThreadLocalRandom.current().nextInt(keys.size()));
                Encounter e = plugin.encounters().get(k);
                if (e != null && e.enabled()) plugin.encounters().trigger(e, p, plugin.dataOf(p), true, null);
            });
            plugin.sessions().add(t);
            return Result.ok("'" + line + "' + algo a los " + delay + " ticks");
        }
        String line = lore.line(path() + "lines", p, "Guardando el mundo...");
        p.sendMessage(lore.system(prefix + line));
        return Result.ok(line);
    }
}
