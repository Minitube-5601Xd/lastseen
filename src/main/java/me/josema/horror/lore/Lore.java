package me.josema.horror.lore;

import me.josema.horror.Main;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Textos de la historia. Casi todo es configurable (config.yml, sección "lore").
 * Aquí se imitan los formatos reales del juego: chat, entradas/salidas, logros, muertes.
 */
public final class Lore {

    private final Main plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public Lore(Main plugin) {
        this.plugin = plugin;
    }

    private FileConfiguration cfg() { return plugin.getConfig(); }

    public String prooName() { return cfg().getString("lore.prooferia-name", "THEPROOFERIA"); }
    public String prooAlias() { return cfg().getString("lore.prooferia-alias", "THE PROO GAMES"); }

    /** Nombres del servidor de clase (para chat fantasma, logros, muertes...). */
    public List<String> classNames() {
        List<String> l = cfg().getStringList("lore.class-names");
        return l.isEmpty() ? List.of("Britowi", "leoramiiirezzz", "nicolarark", "th2canary", "DaniRivSR", "Devercly") : l;
    }

    /** Nombres que "no deberían existir". */
    public List<String> strangeNames() {
        List<String> l = cfg().getStringList("lore.strange-names");
        return l.isEmpty() ? List.of("victim", "juan manuel", "Abel") : l;
    }

    /** Un nombre del servidor que NO esté conectado ahora mismo. */
    public String offlineClassName() {
        List<String> pool = new ArrayList<>(classNames());
        pool.removeIf(n -> Bukkit.getPlayerExact(n) != null);
        if (pool.isEmpty()) return null;
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    // ------------------------------------------------------------------
    //  Fragmentos sin remitente (1.3): avisos del servidor fuera de sitio
    // ------------------------------------------------------------------

    private static final Map<String, List<String>> FRAGMENTS = Map.of(
            "generic", List.of("jugador conectado: Abel", "no existe registro de salida", "datos recuperados parcialmente",
                    "posición anterior encontrada", "no se pudo cerrar la sesión", "el mundo se ha guardado", "sesión continuada"),
            "night", List.of("última sesión: 19/11/2016", "18:41", "19:06", "el jugador sigue conectado", "guardando el mundo... guardando el mundo..."),
            "underground", List.of("había agua en el suelo", "la puerta estaba cerrada", "Entity moved to invalid location",
                    "aquí no había ningún túnel"),
            "house", List.of("la casa ya estaba vacía", "la puerta estaba abierta", "me falta una cosa",
                    "{proo} sigue conectado", "eso estaba en el cofre", "no lo dejé solo"),
            "forest", List.of("no era un perro", "alguien estuvo mirando desde aquí", "no estabas solo", "es muy alto"),
            "alone", List.of("no eres el primero", "jugadores conectados: {online+1}", "hay alguien más en la lista"),
            "memory", List.of("{witness} estuvo aquí", "no eres el primero en verlo", "esto ya había pasado"),
            "rare", List.of("no hay registro de esto", "{player}: última vez visto ahora", "Player data not found",
                    "NO FUE EL ÚLTIMO EN SALIR"));

    /**
     * Un fragmento según el sitio y el momento. Config: lore.fragments.<contexto> (si existe,
     * sustituye a los de serie). @param forced un contexto concreto, o null para elegirlo.
     */
    public String fragmentFor(Player p, String forced) {
        String ctx = forced;
        if (ctx == null) {
            ThreadLocalRandom r = ThreadLocalRandom.current();
            var house = plugin.story().prooHouse;
            List<String> opts = new ArrayList<>(List.of("generic", "generic"));
            if (house != null && house.getWorld() == p.getWorld() && house.distanceSquared(p.getLocation()) < 80 * 80) {
                opts.add("house");
                opts.add("house");
            }
            if (me.josema.horror.utils.LocationUtils.isUnderground(p)) opts.add("underground");
            if (plugin.worldEvents().isNight(p.getWorld())) opts.add("night");
            if (me.josema.horror.encounter.entity.Spots.treeDensity(p.getLocation(), 10) >= 5) opts.add("forest");
            if (me.josema.horror.utils.LocationUtils.isIsolated(p, 64)) opts.add("alone");
            ctx = r.nextDouble() < cfg().getDouble("lore.fragments-rare-chance", 0.05) ? "rare" : opts.get(r.nextInt(opts.size()));
        }
        List<String> l = cfg().getStringList("lore.fragments." + ctx);
        if (l.isEmpty()) l = FRAGMENTS.getOrDefault(ctx, FRAGMENTS.get("generic"));
        String s = any(l);
        if (s == null) return null;
        return s.replace("{proo}", prooName()).replace("{player}", p.getName())
                .replace("{online+1}", String.valueOf(Bukkit.getOnlinePlayers().size() + 1))
                .replace("{online}", String.valueOf(Bukkit.getOnlinePlayers().size()));
    }

    public static String any(List<String> list) {
        if (list == null || list.isEmpty()) return null;
        return list.get(ThreadLocalRandom.current().nextInt(list.size()));
    }

    // ------------------------------------------------------------------
    //  Formatos que imitan al juego
    // ------------------------------------------------------------------

    /** Línea de chat como si la escribiera {@code name}. Formato en lore.chat-format (MiniMessage). */
    public Component chat(String name, String message) {
        String format = cfg().getString("lore.chat-format", "\\<<name>> <message>");
        return mm.deserialize(format,
                Placeholder.unparsed("name", name),
                Placeholder.unparsed("message", message));
    }

    public Component join(String name) {
        return Component.translatable("multiplayer.player.joined", NamedTextColor.YELLOW, Component.text(name));
    }

    public Component leave(String name) {
        return Component.translatable("multiplayer.player.left", NamedTextColor.YELLOW, Component.text(name));
    }

    /** "X ha conseguido el logro [Título]" con su descripción al pasar el ratón, como el real. */
    public Component advancement(String name, String title, String description) {
        Component adv = Component.text("[" + title + "]", NamedTextColor.GREEN)
                .hoverEvent(HoverEvent.showText(Component.text(title, NamedTextColor.GREEN)
                        .append(Component.newline())
                        .append(Component.text(description, NamedTextColor.GRAY))));
        return Component.translatable("chat.type.advancement.task", Component.text(name), adv);
    }

    /** Mensaje de muerte con clave de traducción vanilla (sale en el idioma de cada jugador). */
    public Component vanillaDeath(String key, String name) {
        return Component.translatable(key, Component.text(name));
    }

    /** Texto libre con {name} y {online}. Admite MiniMessage. */
    public Component custom(String template, String name) {
        String t = template.replace("{name}", "<name>").replace("{online}", String.valueOf(Bukkit.getOnlinePlayers().size()));
        return mm.deserialize(t, Placeholder.unparsed("name", name == null ? "" : name));
    }

    public Component system(String text) {
        return mm.deserialize(text.replace("{online}", String.valueOf(Bukkit.getOnlinePlayers().size()))
                .replace("{online+1}", String.valueOf(Bukkit.getOnlinePlayers().size() + 1))
                .replace("{proo}", prooName()));
    }

    /** Elige una línea de una lista de config, sustituyendo {player} y {proo}. */
    public String line(String path, Player about, String fallback) {
        List<String> l = cfg().getStringList(path);
        String s = l.isEmpty() ? fallback : any(l);
        if (s == null) return fallback;
        return s.replace("{player}", about == null ? "" : about.getName()).replace("{proo}", prooName());
    }

    // ------------------------------------------------------------------
    //  Objetos que "él" perdió
    // ------------------------------------------------------------------

    public List<Material> lostItems() {
        List<Material> out = new ArrayList<>();
        for (String s : cfg().getStringList("entities.theprooferia.offerings.items")) {
            Material m = Material.matchMaterial(s.toUpperCase(Locale.ROOT));
            if (m != null) out.add(m);
        }
        if (out.isEmpty()) out.addAll(List.of(Material.EMERALD, Material.RED_BED, Material.IRON_PICKAXE, Material.BREAD));
        return out;
    }

    public boolean isLostItem(Material m) { return lostItems().contains(m); }

    // ------------------------------------------------------------------
    //  Libros y documentos (1.4: la desaparición de Abel)
    // ------------------------------------------------------------------

    /** Cuántos documentos "de la casa" hay (los que reparte {@link #book(int)}). */
    public static final int BOOKS = 5;

    private String abel() { return plugin.wiki().cast("missing", "Abel"); }
    private String juanma() { return plugin.wiki().cast("proo-real-name", "Juan Manuel"); }

    private ItemStack written(String title, String author, Component... pages) {
        return written(0, title, author, pages);
    }

    /** 1.5: los documentos van marcados con su número, para el cuaderno ({@link Notebook}). */
    private ItemStack written(int doc, String title, String author, Component... pages) {
        ItemStack item = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) item.getItemMeta();
        meta.setTitle(title.length() > 32 ? title.substring(0, 32) : title);
        meta.setAuthor(author);
        meta.addPages(pages);
        if (doc > 0) meta.getPersistentDataContainer().set(Notebook.docKey(plugin), org.bukkit.persistence.PersistentDataType.INTEGER, doc);
        item.setItemMeta(meta);
        return item;
    }

    /** El título del documento {@code n} ("Documento 05 — Los Llanetes"), o null si no existe. */
    public String docTitle(int n) {
        Novel.Chapter c = docChapter(n);
        return c == null ? null : c.title();
    }

    /** La procedencia ("~ …") y las fotos del documento, para el cuaderno. */
    public List<Novel.Block> docExtras(int n) {
        Novel.Chapter c = docChapter(n);
        List<Novel.Block> out = new java.util.ArrayList<>();
        if (c != null) for (Novel.Block b : c.blocks()) if (b.kind() == Novel.Kind.SUB || b.kind() == Novel.Kind.PHOTO) out.add(b);
        return out;
    }


    /**
     * Documentos de la casa de {proo} (canon 1.4.2, «El último registro»):
     *  0 (sin título)       lo primero que encuentras: "Si encuentras esto, no cambies nada."
     *  1 cosas              lo suyo y lo de {abel}, separado; lo que le falta (las ofrendas)
     *  2 = Documento 13 (el cuaderno de {helper}) · 3 = Documento 09 (last_position) · 4 = Documento 17 (el recorte)
     *  (1.4.3: los documentos salen del Archivo de la novela: lo que lees en el juego es lo que dice el PDF)
     */
    public ItemStack book(int which) {
        String proo = prooName(), abel = abel();
        return switch (Math.floorMod(which, BOOKS)) {
            case 0 -> written("", proo,
                    page("Si encuentras esto,\nno cambies nada."),
                    page(""),
                    page("Ni los cofres.\nNi las antorchas.\nNi el camino.\n\nSobre todo\nel camino."));
            case 1 -> {
                StringBuilder sb = new StringBuilder("lo que me falta:\n");
                for (Material m : lostItems()) sb.append("- ").append(pretty(m)).append('\n');
                sb.append("\nsi lo encontráis\ndejadlo en el cofre");
                yield written("cosas", proo,
                        page(sb.toString()),
                        page("lo de " + abel + "\n(no tocar)\n\n- el pan que me dejó\n- 3 de hierro\n- la azada\n- las antorchas\n  del camino"),
                        page("las flores de\nsu terraza no se\npueden guardar\nen un cofre.\n\nlas riego.\nno hace falta.\nlas riego."),
                        page("falta una cosa.\n\nno se puede\nponer en un cofre."));
            }
            case 2 -> doc(13);
            case 3 -> doc(9);
            default -> doc(17);
        };
    }

    // ---- 1.4.3: los documentos de «El último registro», sacados del Archivo de la novela ------------

    /** Título y autor de cada documento que existe como libro en el mundo. */
    private String[] meta(int n) {
        var w = plugin.wiki();
        return switch (n) {
            case 1 -> new String[]{"normas del server", w.cast("owner2", "th2canary")};
            case 2 -> new String[]{"el camino", abel()};
            case 3 -> new String[]{"chat_2016-10.log", "server"};
            case 5 -> new String[]{"los llanetes", prooName()};
            case 6 -> new String[]{"la busqueda", w.cast("owner1", "DaniRivSR")};
            case 7 -> new String[]{"LO QUE RECUERDO", prooName()};
            case 9 -> new String[]{"last_position", "LASTSEEN"};
            case 11 -> new String[]{"tibicena", prooName()};
            case 12 -> new String[]{"PARA CUANDO VUELVAS", abel()};
            case 13 -> new String[]{"cuaderno D.", w.cast("helper", "Devercly")};
            case 16 -> new String[]{"llamada_112.txt", "carpeta old"};
            case 17 -> new String[]{"recorte 21-11-2016", "Canarias7"};
            case 18 -> new String[]{"diario de " + prooName(), prooName()};
            case 19 -> new String[]{"movil de " + abel(), abel()};
            default -> new String[]{"documento " + n, "LASTSEEN"};
        };
    }

    /** El capítulo "Documento NN — …" del Archivo (o null). */
    private Novel.Chapter docChapter(int n) {
        String pre = String.format(Locale.ROOT, "Documento %02d", n);
        for (Novel.Chapter c : plugin.wiki().novel().chapters()) if (c.title().startsWith(pre)) return c;
        return null;
    }

    /** Las páginas del documento {@code n} tal y como están en el Archivo, hasta la etapa {@code stage}. */
    public List<Component> docPages(int n, int stage) {
        Archive.BookPager pg = new Archive.BookPager();
        Novel.Chapter c = docChapter(n);
        if (c == null) {
            pg.text("(falta el documento " + n + " en el texto de la historia)", NamedTextColor.DARK_GRAY);
            return pg.pages();
        }
        boolean started = false;
        for (Novel.Block b : c.blocks()) {
            switch (b.kind()) {
                case QUOTE -> {
                    String t = b.text();
                    if (t.startsWith("@")) {
                        try {
                            if (stage < Integer.parseInt(t.substring(1).strip())) return pg.pages();
                        } catch (NumberFormatException ignored) {
                            // marca rara: se ignora
                        }
                        continue;
                    }
                    if (t.equals("//")) {
                        pg.newPage();
                        continue;
                    }
                    if (t.isBlank()) pg.blank();
                    else pg.rich(t.replace(" / ", "\n"), NamedTextColor.BLACK);
                    started = true;
                }
                case CHAT -> {
                    pg.text("<" + Novel.speaker(b) + "> " + Novel.said(b), NamedTextColor.DARK_GREEN);
                    started = true;
                }
                case CALL -> {
                    String who = Novel.speaker(b);
                    if (who.isEmpty()) pg.text(Novel.said(b), NamedTextColor.GRAY);
                    else pg.text(who.toUpperCase(Locale.ROOT) + ": " + Novel.said(b), who.equalsIgnoreCase("OPERADORA") ? NamedTextColor.DARK_AQUA : NamedTextColor.DARK_RED);
                    started = true;
                }
                default -> { }   // procedencia, fotos y descripciones: solo en el PDF
            }
        }
        if (!started) pg.blank();
        return pg.pages();
    }

    /** El documento {@code n} como libro (todas sus páginas). */
    public ItemStack doc(int n) {
        String[] m = meta(n);
        return written(n, m[0], m[1], docPages(n, 99).toArray(new Component[0]));
    }

    /** Documento 01 — las normas del cartel del spawn (copiadas en el puesto). */
    public ItemStack rules() { return doc(1); }

    /** Documento 02 — "El camino", en la casa de {abel}. */
    public ItemStack path() { return doc(2); }

    /** Documento 12 — PARA CUANDO VUELVAS (la tercera página está vacía). */
    public ItemStack forWhenYouReturn() { return doc(12); }

    /** Documento 03 — un chat normal de octubre. */
    public ItemStack chatLog() { return doc(3); }

    /** Documento 05 — Los Llanetes (las coordenadas van tachadas: el juego nunca manda a nadie a la mina). */
    public ItemStack llanetesNote() { return doc(5); }

    /** Documento 06 — la reconstrucción (atril del puesto). */
    public ItemStack reconstruction() { return doc(6); }

    /** Documento 11 — la tibicena. */
    public ItemStack tibicenaNote() { return doc(11); }

    /** Documento 16 — la llamada (20:07) y la de las 20:31. */
    public ItemStack emergencyCall() { return doc(16); }

    /** Documento 07 — LO QUE RECUERDO (una sola versión). */
    public ItemStack remember() { return doc(7); }

    /** Documento 09 — last_position. */
    public ItemStack lastSeen() { return doc(9); }

    /** Lo que hay en el barril de la habitación de abajo. */
    public List<ItemStack> hiddenRoomBooks() {
        return List.of(remember(), tibicenaNote(), llanetesNote());
    }

    private static Component page(String text) {
        return Component.text(text, NamedTextColor.BLACK);
    }

    public static String pretty(Material m) {
        // Sin switch sobre Material: en versiones nuevas de Paper podría dejar de ser un enum.
        if (m == Material.EMERALD) return "las esmeraldas de los aldeanos";
        if (m == Material.RED_BED) return "la cama roja";
        if (m == Material.IRON_PICKAXE) return "el pico";
        if (m == Material.DIAMOND_PICKAXE) return "el pico de diamante";
        if (m == Material.BREAD) return "el pan";
        if (m == Material.WHEAT) return "el trigo";
        if (m == Material.FILLED_MAP || m == Material.MAP) return "el mapa";
        if (m == Material.NAME_TAG) return "la etiqueta";
        return m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
