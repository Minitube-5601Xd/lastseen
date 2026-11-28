package me.josema.horror.commands;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Category;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Result;
import me.josema.horror.encounter.Session;
import me.josema.horror.lore.StoryWiki;
import me.josema.horror.systems.StageSystem;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.world.BuildGuard;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * /lastseen (alias /lseen). "story" e "info" son para todos; el resto pide lastseen.admin.
 */
public final class LastSeenCommand implements CommandExecutor, TabCompleter {

    private static final String P = "§8[§7LASTSEEN§8] §7";
    private static final String PERM = "lastseen.admin";

    /** Documentación de cada subcomando (para /lastseen info y la ayuda). */
    private record Doc(String name, String syntax, String desc, boolean admin, List<String> aliases, List<String> examples) {}

    private static final Map<String, Doc> DOCS = new LinkedHashMap<>();

    private static void doc(String name, String syntax, String desc, boolean admin, List<String> aliases, String... ex) {
        DOCS.put(name, new Doc(name, syntax, desc, admin, aliases, List.of(ex)));
    }

    static {
        // jugadores
        doc("story", "story [tomo | chat [capítulo] | todo]", "«El último registro»: la historia completa de LASTSEEN, "
                + "como un libro en varios tomos con índice pulsable; 'chat' la muestra en el chat por capítulos.", false,
                List.of("historia", "wiki"), "/lastseen story", "/lastseen story 2", "/lastseen story chat 12");
        doc("cuaderno", "cuaderno", "Tu cuaderno: los documentos que has ido encontrando (libros, cartas, fotos, carteles), "
                + "con índice. Lo que no has encontrado, no está.", false, List.of("notebook", "notas"), "/lastseen cuaderno");
        doc("info", "info [comando]", "Esta ayuda. Con un comando: su sintaxis, permiso y ejemplos.", false,
                List.of("help", "ayuda"), "/lastseen info", "/lastseen info test");
        // admin
        doc("status", "status", "Estado general: terror activo, presencia, casa, sesiones, etapas de los jugadores.", true, List.of());
        doc("debug", "debug [jugador|perf [reset]|memory]", "Sin nada: activa/desactiva el debug en consola. Con un jugador: etapa, "
                + "cooldowns, cadenas y estado EN VIVO de lo que le está pasando.", true, List.of(),
                "/lastseen debug Steve", "/lastseen debug perf");
        doc("list", "list", "Todos los encuentros, con su grupo, etapa mínima, peso y variantes.", true, List.of());
        doc("stage", "stage <jugador> [1-6|auto]", "Ver o forzar la etapa de un jugador.", true, List.of(),
                "/lastseen stage Steve 5", "/lastseen stage Steve auto");
        doc("presence", "presence [0-100]", "Ver o cambiar la presencia global de THEPROOFERIA.", true, List.of());
        doc("director", "director [jugador]", "El director de ambiente (etapa 5+): ritmo actual de cada jugador y qué toca.", true, List.of(),
                "/lastseen director Steve");
        doc("protect", "protect <add <radio> [nota]|list|remove <nº>|check>", "Zonas donde LASTSEEN NUNCA construye. "
                + "'check' dice si donde estás se podría construir y por qué no.", true, List.of(),
                "/lastseen protect add 64 base de Steve", "/lastseen protect check");
        doc("cleanup", "cleanup <entities|structures|all> [tipo]", "Quita figuras y/o estructuras. Restaura solo lo que sigue "
                + "como lo dejó LASTSEEN (lo que tocó un jugador, se queda).", true, List.of(),
                "/lastseen cleanup structures nerd-pole");
        doc("pack", "pack [enviar [jugador]]", "Estado del resource pack (quién lo tiene) o volver a enviarlo.", true, List.of(),
                "/lastseen pack", "/lastseen pack enviar Steve");
        doc("reload", "reload", "Recarga config.yml (y apaga el modo caos).", true, List.of());
        // pruebas
        doc("test", "test <grupo|atajo> [variante] [jugador]", "Lanza un encuentro ya, ignorando probabilidad y cooldowns. "
                + "Grupos: block, watcher, entity, anomaly, structure. Atajos: hunt, follow, routine, gaze, standin-hostile, "
                + "tibicena, tibicena-hostile, below-hostile, borrowed, borrowed-reveal, borrowed-hostile [cow|sheep|pig], "
                + "watcher-peek. Historia (1.4): vigil, tibicena-lore, clue [id], house (con la habitación de abajo), "
                + "statue, path (casa de Abel + camino), gallery, post (el puesto), shelter (refugio), photo [clave], camera. 1.5: poltergeist, blackout, corruption, homevisit, tibicena-solo, dungeon (la otra abertura; 'dungeon close' la cierra). Estructuras: añade 'check' para comprobar el sitio sin construir.", true, List.of(),
                "/lastseen test hunt", "/lastseen test clue", "/lastseen test gallery check");
        doc("chaos", "chaos [on|off]", "Modo caos para pruebas: muchos más eventos, sin esperas. Dura hasta off, reload o reinicio.", true,
                List.of(), "/lastseen chaos on", "/lastseen chaos off");
        doc("finale", "finale confirm", "EL FINAL (una vez por mundo): se apagan las antorchas del camino, se abre la puerta de Abel, "
                + "la placa de la galería hace clic y el mundo se guarda. Después la tibicena no vuelve. Sale solo en la etapa 6 de noche.", true,
                List.of("final"), "/lastseen finale confirm");
    }

    private static final Map<String, String> ALIASES = Map.of("help", "info", "ayuda", "info", "historia", "story", "wiki", "story",
            "notebook", "cuaderno", "notas", "cuaderno");

    private static final List<String> TEST_GROUPS = List.of("block", "watcher", "entity", "anomaly", "structure",
            "hunt", "follow", "routine", "gaze", "standin-hostile", "tibicena", "tibicena-hostile",
            "below-hostile", "borrowed", "borrowed-reveal", "borrowed-hostile", "watcher-peek",
            "vigil", "tibicena-lore", "clue", "house", "hidden-room", "statue", "path", "gallery", "post", "shelter", "photo", "camera", "distortion", "friendly", "waiting", "visit", "company",
            "poltergeist", "blackout", "corruption", "homevisit", "tibicena-solo", "dungeon");

    /** Atajos de prueba: alias → {clave del encuentro, variante}. */
    private static final Map<String, String[]> SHORTCUTS = Map.ofEntries(
            Map.entry("hunt", new String[]{"theprooferia", "hunt"}),
            Map.entry("follow", new String[]{"theprooferia", "follow"}),
            Map.entry("routine", new String[]{"theprooferia", "routine"}),
            Map.entry("gaze", new String[]{"stand-in", "gaze"}),
            Map.entry("standin-hostile", new String[]{"stand-in", "hostile"}),
            Map.entry("tibicena", new String[]{"tibicena", "distant"}),
            Map.entry("tibicena-hostile", new String[]{"tibicena", "hostile"}),
            // los nombres viejos siguen funcionando (no salen al tabular)
            Map.entry("longguest", new String[]{"tibicena", "distant"}),
            Map.entry("longguest-hostile", new String[]{"tibicena", "hostile"}),
            Map.entry("tibicena-lore", new String[]{"tibicena", "lore"}),
            Map.entry("below-hostile", new String[]{"below-one", "wall-hostile"}),
            Map.entry("borrowed", new String[]{"borrowed", null}),
            Map.entry("borrowed-reveal", new String[]{"borrowed", "reveal"}),
            Map.entry("borrowed-hostile", new String[]{"borrowed", "reveal-hostile"}),
            Map.entry("watcher-peek", new String[]{"watcher", "peek"}),
            // 1.4: la historia de Abel
            Map.entry("vigil", new String[]{"theprooferia", "vigil"}),
            Map.entry("longguest-lore", new String[]{"tibicena", "lore"}),
            Map.entry("clue", new String[]{"abel-clue", null}),
            Map.entry("house", new String[]{"prooferia-house", null}),
            Map.entry("hidden-room", new String[]{"prooferia-house", null}),
            Map.entry("statue", new String[]{"abel-statue", null}),
            Map.entry("path", new String[]{"abel-path", null}),
            Map.entry("gallery", new String[]{"abel-gallery", null}),
            Map.entry("post", new String[]{"investigation", null}),
            Map.entry("shelter", new String[]{"devercly-shelter", null}),
            Map.entry("distortion", new String[]{"distortion", null}),
            Map.entry("friendly", new String[]{"tibicena", "friendly"}),
            Map.entry("waiting", new String[]{"tibicena", "waiting"}),
            Map.entry("visit", new String[]{"tibicena", "visit"}),
            Map.entry("company", new String[]{"tibicena", "company"}),
            Map.entry("homevisit", new String[]{"home-visit", null}),
            Map.entry("tibicena-solo", new String[]{"tibicena", "solo"}));

    private final Main plugin;

    public LastSeenCommand(Main plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        try {
            return dispatch(sender, label, args);
        } catch (RuntimeException | LinkageError ex) {
            // Nunca "An internal error occurred": se dice qué ha fallado y la traza va a la consola.
            sender.sendMessage(P + "§cError interno en /" + label + " " + String.join(" ", args) + ": §f"
                    + ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : " — " + ex.getMessage()));
            sender.sendMessage(P + "§7La traza completa está en la consola. Si es un NoSuchMethodError/NoClassDefFoundError,"
                    + " el jar no coincide con esta versión de Paper.");
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "/" + label + " " + String.join(" ", args), ex);
            return true;
        }
    }

    private boolean dispatch(CommandSender sender, String label, String[] args) {
        String sub = args.length == 0 ? "info" : args[0].toLowerCase(Locale.ROOT);
        sub = ALIASES.getOrDefault(sub, sub);
        if (sub.equals("story")) {
            story(sender, args);
            return true;
        }
        // las opciones pulsables de la conversación secreta (no sale en ningún menú)
        if (sub.equals("talk")) {
            if (sender instanceof Player pl && args.length >= 3) plugin.tibicenaFriend().choose(pl, args[1], args[2]);
            return true;
        }
        if (sub.equals("info")) {
            info(sender, label, args);
            return true;
        }
        if (sub.equals("cuaderno")) {
            if (!(sender instanceof Player pl)) sender.sendMessage(P + "El cuaderno solo se abre dentro del juego.");
            else if (!sender.hasPermission("lastseen.story")) sender.sendMessage(P + "No tienes acceso (permiso lastseen.story).");
            else pl.openBook(plugin.notebook().book(pl));
            return true;
        }
        Doc d = DOCS.get(sub);
        if (d == null) {
            sender.sendMessage(P + "No existe '/" + label + " " + args[0] + "'. Mira /" + label + " info");
            return true;
        }
        if (!sender.hasPermission(PERM)) {
            sender.sendMessage(P + "Necesitas el permiso " + PERM + " para '" + sub + "'. Para todos: /" + label + " story · /" + label + " info");
            return true;
        }
        switch (sub) {
            case "reload" -> {
                plugin.reloadSystems();
                sender.sendMessage(P + "Configuración recargada.");
            }
            case "status" -> status(sender);
            case "debug" -> debug(sender, args);
            case "list" -> list(sender);
            case "test" -> test(sender, args);
            case "stage" -> stage(sender, args);
            case "presence" -> presence(sender, args);
            case "cleanup" -> cleanup(sender, args);
            case "chaos" -> chaos(sender, args);
            case "finale", "final" -> finale(sender, args);
            case "protect" -> protect(sender, args);
            case "director" -> director(sender, args);
            case "pack" -> pack(sender, args);
            default -> info(sender, label, new String[]{"info"});
        }
        return true;
    }

    // ------------------------------------------------------------------
    //  info / ayuda
    // ------------------------------------------------------------------

    private void info(CommandSender s, String label, String[] args) {
        boolean admin = s.hasPermission(PERM);
        if (args.length >= 2) {
            String key = ALIASES.getOrDefault(args[1].toLowerCase(Locale.ROOT), args[1].toLowerCase(Locale.ROOT));
            Doc d = DOCS.get(key);
            if (d == null) {
                s.sendMessage(P + "No hay ningún comando '" + args[1] + "'. Lista: /" + label + " info");
                return;
            }
            s.sendMessage("§8— §f/" + label + " " + d.syntax());
            s.sendMessage("§7" + d.desc());
            s.sendMessage("§8Permiso: §7" + (d.admin() ? PERM : "ninguno (todos)")
                    + (d.aliases().isEmpty() ? "" : " §8· Alias: §7" + String.join(", ", d.aliases())));
            for (String ex : d.examples()) s.sendMessage("§8  ej. §f" + ex);
            return;
        }
        s.sendMessage("§8— §7LASTSEEN " + plugin.getPluginMeta().getVersion() + " §8· §7/" + label + " info <comando> §8para detalles");
        section(s, label, "Para todos", false);
        if (admin) {
            section(s, label, "Administración", true, "status", "debug", "list", "stage", "presence", "director", "protect", "cleanup", "reload");
            section(s, label, "Pruebas", true, "test", "chaos", "finale");
            s.sendMessage("§8Config: plugins/LASTSEEN/config.yml (y /" + label + " reload). Alias del comando: /lseen");
        }
    }

    private void section(CommandSender s, String label, String title, boolean admin, String... only) {
        s.sendMessage("§f" + title);
        List<String> keys = only.length > 0 ? List.of(only) : new ArrayList<>();
        if (only.length == 0) for (Doc d : DOCS.values()) if (!d.admin()) keys.add(d.name());
        for (String k : keys) {
            Doc d = DOCS.get(k);
            if (d == null || d.admin() != admin) continue;
            String shortDesc = d.desc().contains(". ") ? d.desc().substring(0, d.desc().indexOf(". ") + 1) : d.desc();
            Component line = Component.text(" /" + label + " " + d.syntax(), NamedTextColor.GRAY)
                    .append(Component.text(" — " + shortDesc, NamedTextColor.DARK_GRAY))
                    .clickEvent(ClickEvent.suggestCommand("/" + label + " " + d.name() + " "))
                    .hoverEvent(HoverEvent.showText(Component.text("/" + label + " info " + d.name(), NamedTextColor.GRAY)));
            s.sendMessage(line);
        }
    }

    // ------------------------------------------------------------------
    //  story (wiki)
    // ------------------------------------------------------------------

    private void story(CommandSender s, String[] args) {
        if (!s.hasPermission("lastseen.story")) {
            s.sendMessage(P + "No tienes acceso a la historia (permiso lastseen.story).");
            return;
        }
        StoryWiki w = plugin.wiki();
        List<StoryWiki.Section> secs = w.sections();
        int vols = plugin.archive().volumes().size();
        String a = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        // 1.4.2: por defecto, el LIBRO: «El último registro» en tomos (/lastseen story <tomo>).
        // En la consola, o con "chat", los capítulos en el chat (/lastseen story chat <capítulo>).
        if (s instanceof Player p && (a.isEmpty() || a.equals("libro") || a.equals("book") || a.matches("\\d+") || a.startsWith("tomo"))) {
            int vol = 1;
            String num = a.startsWith("tomo") ? (args.length >= 3 ? args[2] : a.substring(4)) : a;
            if (num.matches("\\d+")) vol = Integer.parseInt(num);
            if (vol < 1 || vol > vols) {
                s.sendMessage(P + "Hay " + vols + " tomos: /lastseen story <1-" + vols + ">");
                return;
            }
            p.openBook(plugin.archive().storyBook(p, vol));
            Component bar = Component.text("El último registro · tomos: ", NamedTextColor.DARK_GRAY);
            for (int i = 1; i <= vols; i++) {
                bar = bar.append(Component.text("[" + i + "]", i == vol ? NamedTextColor.WHITE : NamedTextColor.GRAY)
                        .clickEvent(ClickEvent.runCommand("/lastseen story " + i))
                        .hoverEvent(HoverEvent.showText(Component.text("Abrir el tomo " + i))))
                        .append(Component.text(" "));
            }
            bar = bar.append(Component.text(" · en el chat", NamedTextColor.DARK_GRAY).clickEvent(ClickEvent.runCommand("/lastseen story chat")));
            s.sendMessage(bar);
            return;
        }
        if (a.equals("libro") || a.equals("book") || a.startsWith("tomo")) {
            s.sendMessage(P + "El libro solo se puede abrir dentro del juego. Usa /lastseen story chat");
            return;
        }
        if (a.equals("chat")) a = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "";
        if (a.equals("todo") || a.equals("all")) {
            for (int i = 0; i < secs.size(); i++) printSection(s, secs, i, false);
            record(s, w);
            return;
        }
        if (!a.isEmpty()) {
            try {
                int n = Integer.parseInt(a);
                if (n < 1 || n > secs.size()) throw new NumberFormatException();
                printSection(s, secs, n - 1, true);
                if (n == secs.size()) record(s, w);
            } catch (NumberFormatException ex) {
                s.sendMessage(P + "Capítulo no válido. Hay " + secs.size() + ": /lastseen story chat <1-" + secs.size() + ">");
            }
            return;
        }
        // índice
        s.sendMessage(Component.text("LASTSEEN", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text("  El último registro", NamedTextColor.GRAY)));
        for (int i = 0; i < secs.size(); i++) {
            s.sendMessage(Component.text(" " + (i + 1) + ". ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(secs.get(i).title(), NamedTextColor.GRAY))
                    .clickEvent(ClickEvent.runCommand("/lastseen story chat " + (i + 1)))
                    .hoverEvent(HoverEvent.showText(Component.text("Leer " + (i + 1)))));
        }
        s.sendMessage(Component.text(" [empezar a leer]", NamedTextColor.WHITE).clickEvent(ClickEvent.runCommand("/lastseen story chat 1"))
                .append(Component.text("  [abrir el libro]", NamedTextColor.GRAY).clickEvent(ClickEvent.runCommand("/lastseen story 1"))));
    }

    private void printSection(CommandSender s, List<StoryWiki.Section> secs, int i, boolean nav) {
        StoryWiki.Section sec = secs.get(i);
        s.sendMessage(Component.text((i + 1) + ". " + sec.title(), NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text("  (" + (i + 1) + "/" + secs.size() + ")", NamedTextColor.DARK_GRAY)));
        for (String par : sec.paragraphs()) s.sendMessage(Component.text(par, NamedTextColor.GRAY));
        if (!nav) return;
        Component n = Component.empty();
        if (i > 0) n = n.append(Component.text("« anterior  ", NamedTextColor.WHITE).clickEvent(ClickEvent.runCommand("/lastseen story chat " + i)));
        n = n.append(Component.text("índice", NamedTextColor.DARK_GRAY).clickEvent(ClickEvent.runCommand("/lastseen story chat")));
        if (i < secs.size() - 1) n = n.append(Component.text("  siguiente »", NamedTextColor.WHITE).clickEvent(ClickEvent.runCommand("/lastseen story chat " + (i + 2))));
        s.sendMessage(n);
    }

    private void record(CommandSender s, StoryWiki w) {
        List<String> rec = w.serverRecord();
        if (!rec.isEmpty()) {
            s.sendMessage(Component.text("Registro de este servidor", NamedTextColor.DARK_RED));
            for (String r : rec) s.sendMessage(Component.text(" · " + r, NamedTextColor.GRAY));
        }
        s.sendMessage(Component.text(w.disclaimer(), NamedTextColor.DARK_GRAY, TextDecoration.ITALIC));
    }

    // ------------------------------------------------------------------
    //  status / debug / list
    // ------------------------------------------------------------------

    private void pack(CommandSender s, String[] args) {
        s.sendMessage(P + "Resource pack: " + plugin.pack().status());
        if (args.length >= 2 && (args[1].equalsIgnoreCase("enviar") || args[1].equalsIgnoreCase("send"))) {
            if (!plugin.pack().enabled()) {
                s.sendMessage(P + "§ePrimero: resource-pack.enabled: true y la url de la GitHub Release en config.yml, y /lastseen reload.");
                return;
            }
            List<Player> to = new ArrayList<>();
            if (args.length >= 3) {
                Player t = Bukkit.getPlayerExact(args[2]);
                if (t == null) { s.sendMessage(P + "No está conectado: " + args[2]); return; }
                to.add(t);
            } else to.addAll(Bukkit.getOnlinePlayers());
            int n = 0;
            for (Player t : to) if (plugin.pack().send(t)) n++;
            s.sendMessage(P + "Enviado a " + n + " jugador(es).");
            return;
        }
        for (Player t : Bukkit.getOnlinePlayers()) s.sendMessage("§8 · §7" + t.getName() + ": " + (plugin.pack().has(t) ? "§alo tiene" : "§8no"));
    }

    private void status(CommandSender s) {
        StoryStore st = plugin.story();
        s.sendMessage("§8— §7LASTSEEN " + plugin.getPluginMeta().getVersion() + " · estado");
        s.sendMessage(P + "Terror: " + (plugin.events().isEnabled() ? "§aactivo" : "§cdesactivado")
                + "§7 · mundos: " + (plugin.events().worlds().isEmpty() ? "todos" : plugin.events().worlds())
                + " · revisión cada " + plugin.events().intervalSeconds() + " s (prob. " + plugin.events().baseChance() + ")"
                + (plugin.events().chaos() ? " §c§lCAOS ON" : ""));
        s.sendMessage(P + "Presencia de " + plugin.lore().prooName() + ": §f" + String.format(Locale.ROOT, "%.1f", st.presence)
                + "§7/100 · ofrendas: " + st.offeringsAccepted + " · casa: " + LocationUtils.format(st.prooHouse));
        s.sendMessage(P + "Sesiones: " + plugin.sessions().active().size() + " · figuras: " + plugin.puppets().count()
                + " · entidades: " + plugin.puppets().entityCount() + " · estructuras: " + plugin.structures().count());
        s.sendMessage(P + "Ritmo: " + plugin.events().preset() + " · pack: " + plugin.pack().status()
                + " §7· la otra abertura: " + plugin.dungeon().status());
        s.sendMessage(P + "Seguridad: " + plugin.guard().summary() + " · lugares recordados: " + st.marks.size()
                + " · debug: " + (plugin.isDebug() ? "sí" : "no"));
        for (Player p : Bukkit.getOnlinePlayers()) {
            int stage = plugin.stages().stageOf(p);
            s.sendMessage("§8 · §7" + p.getName() + ": etapa §f" + stage + " §8(" + StageSystem.name(stage) + ")"
                    + (stage >= 5 ? " §8· director: §7" + plugin.director().mood(p) : ""));
        }
    }

    private void debug(CommandSender s, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("perf")) {
            s.sendMessage("§8— §7rendimiento (hilo principal)");
            List<String> rep = me.josema.horror.systems.Perf.report();
            if (rep.isEmpty()) s.sendMessage(P + "sin datos todavía");
            for (String line : rep) s.sendMessage("§8 · §7" + line);
            if (args.length >= 3 && args[2].equalsIgnoreCase("reset")) me.josema.horror.systems.Perf.reset();
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("memory")) {
            s.sendMessage("§8— §7memoria de testigos (" + plugin.story().marks.size() + ")");
            for (StoryStore.Mark m : plugin.story().marks) {
                s.sendMessage("§8 · §7" + m.type + " §8x" + m.count + "§7 en " + m.world + " " + m.x + " " + m.y + " " + m.z
                        + (m.witnessName.isEmpty() ? "" : " §8(" + m.witnessName + ")"));
            }
            return;
        }
        if (args.length >= 2) {
            Player t = Bukkit.getPlayerExact(args[1]);
            if (t == null) {
                s.sendMessage(P + "'" + args[1] + "' no está conectado. Uso: /lastseen debug [jugador|perf|memory]");
                return;
            }
            PlayerData d = plugin.dataOf(t);
            StoryStore.PlayerRecord r = plugin.story().record(t.getUniqueId());
            long now = System.currentTimeMillis();
            int stage = plugin.stages().stageOf(t);
            s.sendMessage("§8— §7" + t.getName());
            s.sendMessage(P + "Etapa " + stage + " (" + StageSystem.name(stage) + ")" + (r.forcedStage > 0 ? " §e[forzada]" : "")
                    + (stage >= 5 ? " §8· director: §7" + plugin.director().mood(t) : ""));
            s.sendMessage(String.format(Locale.ROOT, "%sexposición %.1f min · presenciadas %d · cordura %.1f · AFK %.0f s · ocupado %s",
                    P, r.exposureMinutes, r.witnessed, d.sanity, d.idleSeconds, d.isBusy(now) ? "sí" : "no"));
            StringBuilder cds = new StringBuilder();
            for (Map.Entry<String, Long> e : d.cooldowns.entrySet()) {
                if (e.getValue() > now) cds.append(e.getKey()).append(" ").append((e.getValue() - now) / 1000).append("s, ");
            }
            s.sendMessage(P + "Cooldowns: " + (cds.length() == 0 ? "ninguno" : cds));
            for (Session ses : plugin.sessions().active()) {
                if (t.getUniqueId().equals(ses.owner())) {
                    String st = ses.status();
                    s.sendMessage("§8 · §7sesión: " + ses.name() + (st == null || st.isEmpty() ? "" : " §8→ §f" + st));
                }
            }
            StringBuilder fl = new StringBuilder();
            for (Map.Entry<String, Long> f : r.flags.entrySet()) {
                if (f.getValue() > now) fl.append(f.getKey()).append(" ").append((f.getValue() - now) / 60000).append("min, ");
            }
            if (fl.length() > 0) s.sendMessage(P + "Cadenas activas: " + fl);
            s.sendMessage(P + "Últimos encuentros:");
            for (String h : r.history) {
                String[] parts = h.split("\\|", 3);
                if (parts.length == 3) s.sendMessage("§8 · §7" + parts[0] + " §f" + parts[1] + "§8 " + parts[2]);
            }
            return;
        }
        plugin.setDebug(!plugin.isDebug());
        s.sendMessage(P + "Debug en consola: " + (plugin.isDebug() ? "activado" : "desactivado") + " (hasta recargar).");
    }

    private void list(CommandSender s) {
        for (Category c : Category.values()) {
            s.sendMessage("§f" + c.section());
            for (Encounter e : plugin.encounters().of(c)) {
                String vars = e.variants().isEmpty() ? "" : " §8[" + String.join("|", e.variants()) + "]";
                boolean on = e.enabled() && plugin.encounters().groupEnabled(e);
                s.sendMessage((on ? " §a" : " §c") + e.key() + " §8(etapa " + e.minStage() + "+, peso " + e.weight() + ") §7"
                        + e.describe() + vars);
            }
        }
    }

    // ------------------------------------------------------------------
    //  test
    // ------------------------------------------------------------------

    private void test(CommandSender s, String[] args) {
        if (args.length < 2) {
            s.sendMessage(P + "Uso: /lastseen test <grupo|atajo> [variante] [jugador]. Detalles: /lastseen info test");
            return;
        }
        List<String> rest = new ArrayList<>(Arrays.asList(args).subList(1, args.length));
        String group = rest.remove(0).toLowerCase(Locale.ROOT);
        Player target = null;
        if (!rest.isEmpty()) {
            Player maybe = Bukkit.getPlayerExact(rest.get(rest.size() - 1));
            if (maybe != null) {
                target = maybe;
                rest.remove(rest.size() - 1);
            }
        }
        if (target == null && s instanceof Player p) target = p;
        if (target == null) {
            s.sendMessage(P + "Desde la consola hay que indicar el jugador al final: /lastseen test ... <jugador>");
            return;
        }
        // 1.5: /lastseen test dungeon [close] — la otra abertura, desde la placa de la galería
        if (group.equals("dungeon") || group.equals("abertura")) {
            if (!rest.isEmpty() && rest.get(0).equalsIgnoreCase("close")) {
                plugin.dungeon().shutdown();
                s.sendMessage(P + "La otra abertura, cerrada (restaurada).");
                return;
            }
            String r = plugin.dungeon().test(target);
            s.sendMessage(P + (r == null ? "Abriendo la otra abertura bajo la placa de la galería..." : "§e" + r));
            return;
        }
        // 1.4.3: /lastseen test camera — la cámara compacta
        if (group.equals("camera") || group.equals("camara")) {
            target.getInventory().addItem(plugin.camera().item());
            s.sendMessage(P + "Cámara compacta dada a " + target.getName() + " (clic derecho para hacer una foto).");
            return;
        }
        // 1.4.2: /lastseen test photo [clave] — da una de las fotos (mapa) para ver cómo queda
        if (group.equals("photo")) {
            String k = rest.isEmpty() ? "captura-0811" : rest.get(0);
            if (me.josema.horror.lore.PhotoArt.info(k) == null) {
                List<String> keys = new ArrayList<>();
                for (var i : me.josema.horror.lore.PhotoArt.ALL) keys.add(i.key());
                s.sendMessage(P + "Fotos: " + String.join(", ", keys));
                return;
            }
            target.getInventory().addItem(plugin.photos().photo(target.getWorld(), k));
            s.sendMessage(P + "Foto " + k + " dada a " + target.getName() + ".");
            return;
        }
        String key;
        Category expected = null;
        String[] shortcut = SHORTCUTS.get(group);
        if (shortcut != null) {
            group = shortcut[0];
            if (shortcut[1] != null) rest.add(0, shortcut[1]);
        }
        switch (group) {
            case "block" -> key = "block-anomaly";
            case "watcher" -> key = "watcher";
            case "entity", "anomaly", "structure" -> {
                Category c = group.equals("entity") ? Category.ENTITY : group.equals("anomaly") ? Category.ANOMALY : Category.STRUCTURE;
                if (rest.isEmpty()) {
                    s.sendMessage(P + "Falta el nombre. Opciones: " + String.join(", ", keysOf(c)));
                    return;
                }
                key = rest.remove(0).toLowerCase(Locale.ROOT);
                expected = c;
            }
            default -> key = group;
        }
        Encounter e = plugin.encounters().get(key);
        if (e == null) {
            s.sendMessage(P + "No existe el encuentro '" + key + "'. Mira /lastseen list");
            return;
        }
        if (expected != null && e.category() != expected) {
            s.sendMessage(P + "§e'" + key + "' es de tipo " + e.category().section() + "; se ejecuta igualmente.");
        }
        String variant = rest.isEmpty() ? null : rest.get(0);
        // /lastseen test borrowed-hostile sheep  →  variante "reveal-hostile:sheep"
        if (e.key().equals("borrowed") && variant != null && rest.size() >= 2
                && List.of("cow", "sheep", "pig").contains(rest.get(1).toLowerCase(Locale.ROOT))) {
            variant = variant + ":" + rest.get(1).toLowerCase(Locale.ROOT);
        }
        if (!e.enabled()) s.sendMessage(P + "§e(Aviso: '" + key + "' está desactivado en config.yml; la prueba se fuerza.)");
        Result r = plugin.encounters().trigger(e, target, plugin.dataOf(target), true, variant);
        if (r.ok()) {
            s.sendMessage(P + "§aHecho: §f" + e.key() + (variant == null ? "" : "/" + variant) + "§7 sobre " + target.getName() + " — " + r.message());
            s.sendMessage(P + "§8Estado en vivo: /lastseen debug " + target.getName());
        } else {
            s.sendMessage(P + "§cNo se pudo: §f" + e.key() + (variant == null ? "" : "/" + variant) + "§c — §7" + r.message());
        }
    }

    // ------------------------------------------------------------------

    /** /lastseen chaos [on|off] — sin argumento, alterna. Los multiplicadores están en testing.chaos.* */
    private void finale(CommandSender s, String[] args) {
        if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
            s.sendMessage(P + "EL FINAL solo ocurre una vez por mundo y no se deshace (la tibicena deja de aparecer). "
                    + "Para lanzarlo: /lastseen finale confirm" + (plugin.story().storyFlags.contains("finale-done") ? " (ya ocurrió: se repetiría)" : ""));
            return;
        }
        String why = plugin.keeper().finale(s.getName());
        s.sendMessage(P + (why == null ? "Empieza el final. Que alguien esté cerca del camino." : "No: " + why));
    }

    private void chaos(CommandSender s, String[] args) {
        var ev = plugin.events();
        boolean on = !ev.chaos();
        if (args.length >= 2) {
            String a = args[1].toLowerCase(Locale.ROOT);
            if (a.equals("on")) on = true;
            else if (a.equals("off")) on = false;
            else {
                s.sendMessage(P + "Uso: /lastseen chaos [on|off]");
                return;
            }
        }
        ev.setChaos(on, -1);
        s.sendMessage(P + (on ? "§c§lCAOS ON §7— muchos más eventos para todos. /lastseen chaos off para pararlo."
                : "Caos off."));
    }

    private void protect(CommandSender s, String[] args) {
        BuildGuard g = plugin.guard();
        String a = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (a) {
            case "add" -> {
                if (!(s instanceof Player p)) {
                    s.sendMessage(P + "Hay que estar en el juego (se protege alrededor de donde estás).");
                    return;
                }
                int r;
                try {
                    r = args.length >= 3 ? Integer.parseInt(args[2]) : 48;
                    if (r < 4 || r > 2000) throw new NumberFormatException();
                } catch (NumberFormatException ex) {
                    s.sendMessage(P + "El radio tiene que ser un número entre 4 y 2000. Ej: /lastseen protect add 64 mi base");
                    return;
                }
                String note = args.length >= 4 ? String.join(" ", Arrays.asList(args).subList(3, args.length)) : "";
                BuildGuard.Area ar = g.protect(p.getLocation(), r, note);
                s.sendMessage(P + "§aZona protegida: §7" + ar.world() + " " + ar.x1() + "," + ar.z1() + " → " + ar.x2() + "," + ar.z2()
                        + (note.isEmpty() ? "" : " (" + note + ")"));
            }
            case "remove" -> {
                try {
                    int n = Integer.parseInt(args[2]);
                    s.sendMessage(g.unprotect(n - 1) ? P + "Zona " + n + " eliminada." : P + "No hay zona " + n + ". Mira /lastseen protect list");
                } catch (RuntimeException ex) {
                    s.sendMessage(P + "Uso: /lastseen protect remove <nº> (el nº sale en /lastseen protect list)");
                }
            }
            case "check" -> {
                if (!(s instanceof Player p)) {
                    s.sendMessage(P + "Hay que estar en el juego.");
                    return;
                }
                var l = p.getLocation();
                String why = g.checkArea(p.getWorld(), l.getBlockX() - 4, l.getBlockY() - 1, l.getBlockZ() - 4,
                        l.getBlockX() + 4, l.getBlockY() + 6, l.getBlockZ() + 4);
                s.sendMessage(why == null ? P + "§aAquí se podría construir (nada de jugadores cerca)."
                        : P + "§cAquí NO se construiría: §7" + why);
            }
            default -> {
                s.sendMessage(P + g.summary() + ". Las columnas tocadas se apuntan solas.");
                int i = 1;
                for (BuildGuard.Area ar : g.areas()) {
                    s.sendMessage("§8 " + i++ + ". §7" + ar.world() + " " + ar.x1() + "," + ar.z1() + " → " + ar.x2() + "," + ar.z2()
                            + (ar.note().isEmpty() ? "" : " §8(" + ar.note() + ")"));
                }
                s.sendMessage("§8Uso: /lastseen protect <add <radio> [nota]|remove <nº>|check>");
            }
        }
    }

    private void director(CommandSender s, String[] args) {
        List<Player> who = new ArrayList<>();
        if (args.length >= 2) {
            Player t = Bukkit.getPlayerExact(args[1]);
            if (t == null) {
                s.sendMessage(P + "'" + args[1] + "' no está conectado.");
                return;
            }
            who.add(t);
        } else {
            who.addAll(Bukkit.getOnlinePlayers());
        }
        s.sendMessage("§8— §7director de ambiente (etapa " + plugin.director().minStage() + "+)");
        for (Player p : who) s.sendMessage("§8 · §7" + p.getName() + ": " + plugin.director().describe(p));
    }

    private void stage(CommandSender s, String[] args) {
        if (args.length < 2) {
            s.sendMessage(P + "Uso: /lastseen stage <jugador> [1-6|auto]");
            return;
        }
        Player t = Bukkit.getPlayerExact(args[1]);
        if (t == null) {
            s.sendMessage(P + "'" + args[1] + "' no está conectado.");
            return;
        }
        StoryStore.PlayerRecord r = plugin.story().record(t.getUniqueId());
        if (args.length >= 3) {
            if (args[2].equalsIgnoreCase("auto")) {
                r.forcedStage = -1;
            } else {
                try {
                    int v = Integer.parseInt(args[2]);
                    if (v < 1 || v > 6) throw new NumberFormatException();
                    r.forcedStage = v;
                } catch (NumberFormatException ex) {
                    s.sendMessage(P + "La etapa tiene que ser un número del 1 al 6, o 'auto'.");
                    return;
                }
            }
            plugin.story().markDirty();
        }
        int st = plugin.stages().stageOf(t);
        s.sendMessage(P + t.getName() + ": etapa " + st + " (" + StageSystem.name(st) + ")" + (r.forcedStage > 0 ? " [forzada]" : " [automática]"));
    }

    private void presence(CommandSender s, String[] args) {
        if (args.length >= 2) {
            try {
                double v = Double.parseDouble(args[1]);
                plugin.story().presence = Math.max(0, Math.min(100, v));
                plugin.story().markDirty();
            } catch (NumberFormatException ex) {
                s.sendMessage(P + "'" + args[1] + "' no es un número. Uso: /lastseen presence [0-100]");
                return;
            }
        }
        s.sendMessage(P + "Presencia de " + plugin.lore().prooName() + ": " + String.format(Locale.ROOT, "%.1f", plugin.story().presence) + "/100");
    }

    private void cleanup(CommandSender s, String[] args) {
        String what = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        String kind = args.length >= 3 ? args[2] : null;
        switch (what) {
            case "entities" -> {
                plugin.sessions().cancelAll();
                plugin.puppets().removeAll();
                int swept = plugin.puppets().sweep();
                s.sendMessage(P + "Sesiones terminadas y figuras eliminadas (+" + swept + " huérfanas).");
            }
            case "structures" -> report(s, plugin.structures().cleanup(kind));
            case "all" -> {
                plugin.sessions().cancelAll();
                plugin.puppets().removeAll();
                report(s, plugin.structures().cleanup(null));
            }
            default -> {
                s.sendMessage(P + "Uso: /lastseen cleanup <entities|structures|all> [tipo]");
                for (String line : plugin.structures().summary()) s.sendMessage("§8 · §7" + line);
            }
        }
    }

    private void report(CommandSender s, me.josema.horror.world.StructureSystem.Cleanup c) {
        s.sendMessage(P + c.structures() + " estructuras retiradas: " + c.restored() + " bloques restaurados.");
        if (c.keptChanged() > 0) s.sendMessage(P + "§e" + c.keptChanged() + " bloques NO se tocaron porque alguien los había cambiado.");
        if (c.keptChests() > 0) s.sendMessage(P + "§e" + c.keptChests() + " cofres se quedan: tienen cosas de jugadores.");
    }

    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        boolean admin = sender.hasPermission(PERM);
        List<String> source = new ArrayList<>();
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (args.length == 1) {
            for (Doc d : DOCS.values()) if (admin || !d.admin()) source.add(d.name());
        } else if (sub.equals("story")) {
            if (args.length == 2) {
                source.add("chat");
                source.add("todo");
                for (int i = 1; i <= plugin.archive().volumes().size(); i++) source.add(String.valueOf(i));
            } else if (args.length == 3 && args[1].equalsIgnoreCase("chat")) {
                for (int i = 1; i <= plugin.wiki().sections().size(); i++) source.add(String.valueOf(i));
            }
        } else if (sub.equals("info") && args.length == 2) {
            for (Doc d : DOCS.values()) if (admin || !d.admin()) source.add(d.name());
        } else if (!admin) {
            return out;
        } else if (sub.equals("test")) {
            if (args.length == 2) {
                source = new ArrayList<>(TEST_GROUPS);
            } else {
                String g = args[1].toLowerCase(Locale.ROOT);
                if (args.length == 3) {
                    switch (g) {
                        case "block" -> source = variantsOf("block-anomaly");
                        case "watcher" -> source = variantsOf("watcher");
                        case "entity" -> source = keysOf(Category.ENTITY);
                        case "anomaly" -> source = keysOf(Category.ANOMALY);
                        case "structure" -> source = keysOf(Category.STRUCTURE);
                        case "borrowed-hostile", "borrowed-reveal" -> source = new ArrayList<>(List.of("cow", "sheep", "pig"));
                        case "clue" -> source = new ArrayList<>(plugin.encounters().get("abel-clue").variants());
                        case "house", "statue", "path", "gallery", "post", "shelter" -> source = new ArrayList<>(List.of("check"));
                        case "distortion" -> source = new ArrayList<>(List.of("drone", "voice", "static"));
                        default -> { }
                    }
                } else if (args.length == 4 && (g.equals("entity") || g.equals("anomaly"))) {
                    source = variantsOf(args[2]);
                } else if (args.length == 4 && g.equals("structure")) {
                    source = new ArrayList<>(List.of("check"));
                }
                if (source.isEmpty() || args.length >= 4) {
                    List<String> names = new ArrayList<>(source);
                    for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
                    source = names;
                }
            }
        } else if (sub.equals("chaos") && args.length == 2) {
            source = List.of("on", "off");
        } else if (sub.equals("protect") && args.length == 2) {
            source = List.of("add", "list", "remove", "check");
        } else if (sub.equals("cleanup") && args.length == 2) {
            source = List.of("entities", "structures", "all");
        } else if (sub.equals("cleanup") && args.length == 3) {
            source = plugin.structures().kinds();
        } else if ((sub.equals("stage") || sub.equals("debug") || sub.equals("director")) && args.length == 2) {
            if (sub.equals("debug")) source.addAll(List.of("perf", "memory"));
            for (Player p : Bukkit.getOnlinePlayers()) source.add(p.getName());
        } else if (sub.equals("stage") && args.length == 3) {
            source = List.of("1", "2", "3", "4", "5", "6", "auto");
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        for (String s : source) if (s.toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(s);
        return out;
    }

    private List<String> keysOf(Category c) {
        List<String> l = new ArrayList<>();
        for (Encounter e : plugin.encounters().of(c)) l.add(e.key());
        return l;
    }

    private List<String> variantsOf(String key) {
        Encounter e = plugin.encounters().get(key);
        return e == null ? new ArrayList<>() : new ArrayList<>(e.variants());
    }
}
