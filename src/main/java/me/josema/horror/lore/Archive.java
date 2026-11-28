package me.josema.horror.lore;

import me.josema.horror.Main;
import me.josema.horror.data.StoryStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * EL ARCHIVO: registros que se leen, no objetos que se reparten.
 *
 *  - El DIARIO del atril de su casa: el diario de Juan Manuel (20/10 - 26/11/2016).
 *    Cada lector recuerda más páginas según su etapa, y a veces hay páginas escritas DESPUÉS.
 *    Se abre con Player#openBook: no se entrega ningún objeto.
 *  - La HISTORIA (/lastseen story [tomo]) es la novela «El último registro» ({@link Novel}), en tomos.
 */
public final class Archive {

    private final Main plugin;

    public Archive(Main plugin) {
        this.plugin = plugin;
    }

    private static Component page(String text) {
        return Component.text(text, NamedTextColor.BLACK);
    }

    // ------------------------------------------------------------------
    //  El diario
    // ------------------------------------------------------------------

    /** El diario tal como lo lee ESTE jugador ahora. Registra la lectura. */
    public ItemStack diaryFor(Player reader) {
        StoryStore st = plugin.story();
        StoryStore.PlayerRecord rec = st.record(reader.getUniqueId());
        int reads = rec.seen.merge("diary", 1, Integer::sum);
        int stage = plugin.stages().stageOf(reader);
        String proo = plugin.lore().prooName();
        String name = reader.getName();
        StoryWiki w = plugin.wiki();

        List<String> before = new ArrayList<>(st.diaryReaders);
        before.remove(name);
        if (!st.diaryReaders.contains(name)) {
            st.diaryReaders.add(name);
            while (st.diaryReaders.size() > 20) st.diaryReaders.remove(0);
        }
        st.storyFlags.add("diary");
        st.markDirty();
        if (plugin.notebook() != null) plugin.notebook().found(reader, 18);

        // El diario de Juan Manuel: el Documento 18 del Archivo, hasta la etapa del lector (1.4.3: sale
        // de la novela, así que el atril y el PDF dicen lo mismo).
        List<Component> pages = new ArrayList<>(plugin.lore().docPages(18, stage));
        // Lo que se ha escrito DESPUÉS (no es su letra de entonces).
        if (stage >= 3) pages.add(page("hoy ha venido\n" + name + ".\n\nno me ha visto.\n\nyo sí."));
        List<StoryStore.Mark> others = st.marksByOthers(reader.getUniqueId(), reader.getWorld().getName());
        int shown = 0;
        StringBuilder ev = new StringBuilder();
        for (int i = others.size() - 1; i >= 0 && shown < 3; i--) {
            StoryStore.Mark m = others.get(i);
            if (m.type.equals("archive") || m.type.equals("proo-house")) continue;
            ev.append(m.witnessName).append(" pasó\ncerca de ").append(m.x).append(" ").append(m.z).append("\n\n");
            shown++;
        }
        if (shown > 0 && stage >= 3) pages.add(page(ev.toString().trim()));
        if (!before.isEmpty()) {
            String prev = before.get(before.size() - 1);
            pages.add(page(prev + " leyó esto\nantes que tú.\n\nno tocó nada.\nbien."));
        }
        if (reads >= 2) pages.add(page("esta página\nno estaba antes."));
        if (reads >= 4) pages.add(page("deja de leer\nmis cosas."));
        if (st.offeringsAccepted > 0) pages.add(page("me han devuelto\nalgo.\n\nno era eso.\npero gracias."));

        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle("diario de " + proo);
        meta.setAuthor(proo);
        meta.addPages(pages.toArray(new Component[0]));
        book.setItemMeta(meta);
        return book;
    }

    // ------------------------------------------------------------------
    //  /lastseen story (como libro: la misma wiki, paginada)
    // ------------------------------------------------------------------

    public ItemStack storyBook(Player reader) { return storyBook(reader, 1); }

    /** Máximo de páginas por tomo (Minecraft corta los libros a 100). */
    static final int MAX_PAGES = 96;

    /** Los tomos: índices {primer capítulo, último capítulo} (se calculan una vez por novela). */
    private List<int[]> volumes;
    private Novel volumesOf;

    public List<int[]> volumes() {
        Novel n = plugin.wiki().novel();
        if (volumes == null || volumesOf != n) {
            volumes = volumes(n, plugin.wiki());
            volumesOf = n;
        }
        return volumes;
    }

    /** Reparte los capítulos en tomos de menos de {@link #MAX_PAGES} páginas (sin partir capítulos). */
    static List<int[]> volumes(Novel n, StoryWiki w) {
        List<int[]> out = new ArrayList<>();
        List<Novel.Chapter> ch = new ArrayList<>(n.chapters());
        // la NOTA final es el aviso de ficción, que ya va en la última página del último tomo
        while (!ch.isEmpty() && ch.get(ch.size() - 1).part().equals("NOTA")) ch.remove(ch.size() - 1);
        int start = 0, pages = 0, tocLines = 4;
        for (int i = 0; i < ch.size(); i++) {
            BookPager one = new BookPager();
            chapter(one, ch.get(i), w);
            int p = one.pages().size();
            int toc = (tocLines + tocLines(ch.get(i)) + BookPager.LINES - 1) / BookPager.LINES;
            if (i > start && pages + p + toc + 3 > MAX_PAGES) {
                out.add(new int[]{start, i - 1});
                start = i;
                pages = 0;
                tocLines = 4;
            }
            pages += p;
            tocLines += tocLines(ch.get(i));
        }
        if (start < ch.size()) out.add(new int[]{start, ch.size() - 1});
        return out;
    }

    private static int tocLines(Novel.Chapter c) {
        int l = BookPager.wrap(c.heading()).size();
        if (c.firstOfPart() && !c.heading().equals(c.partSubtitle())) l += BookPager.wrap(c.part()).size();
        return l;
    }

    private static String roman(int n) {
        String[] r = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII"};
        return n >= 1 && n <= r.length ? r[n - 1] : String.valueOf(n);
    }

    /** El tomo {@code vol} (desde 1) de «El último registro», con su índice pulsable. */
    public ItemStack storyBook(Player reader, int vol) {
        List<int[]> vs = volumes();
        vol = Math.max(1, Math.min(vs.size(), vol));
        StoryWiki w = plugin.wiki();
        Novel n = w.novel();
        int[] range = vs.get(vol - 1);
        int count = range[1] - range[0] + 1;
        // Dos pasadas: la primera averigua en qué página empieza cada capítulo; la segunda escribe
        // el índice con enlaces a esas páginas (el índice ocupa lo mismo en las dos).
        int[] starts = new int[count];
        build(n, w, range, vol, vs.size(), null, starts);
        BookPager pg = build(n, w, range, vol, vs.size(), starts.clone(), starts);
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle("LASTSEEN · Tomo " + roman(vol));
        meta.setAuthor(n.subtitle().isEmpty() ? "LASTSEEN" : "El último registro");
        for (Component c : pg.pages()) meta.addPages(c);
        book.setItemMeta(meta);
        return book;
    }

    private BookPager build(Novel n, StoryWiki w, int[] range, int vol, int total, int[] links, int[] startsOut) {
        BookPager pg = new BookPager();
        pg.line(n.title(), NamedTextColor.DARK_RED);
        pg.line(n.subtitle().isEmpty() ? "" : capital(n.subtitle()), NamedTextColor.DARK_GRAY);
        pg.line("Tomo " + roman(vol) + " de " + roman(total), NamedTextColor.GRAY);
        pg.blank();
        for (int i = range[0]; i <= range[1]; i++) {
            Novel.Chapter c = n.chapters().get(i);
            if (c.firstOfPart() && !c.heading().equals(c.partSubtitle())) pg.text(c.part(), NamedTextColor.DARK_GRAY);
            String entry = c.firstOfPart() && c.heading().equals(c.partSubtitle()) ? c.part() : c.heading();
            if (links == null) pg.text(entry, NamedTextColor.BLACK);
            else pg.link(entry, NamedTextColor.DARK_BLUE, links[i - range[0]]);
        }
        for (int i = range[0]; i <= range[1]; i++) {
            pg.newPage();
            startsOut[i - range[0]] = pg.currentPage();
            chapter(pg, n.chapters().get(i), w);
        }
        pg.newPage();
        if (vol < total) {
            pg.text("Sigue en el tomo " + roman(vol + 1) + ".", NamedTextColor.DARK_GRAY);
            pg.blank();
            pg.command("» /lastseen story " + (vol + 1), NamedTextColor.DARK_BLUE, "/lastseen story " + (vol + 1));
        } else {
            List<String> rec = w.serverRecord();
            if (!rec.isEmpty()) {
                pg.text("Registro de este servidor", NamedTextColor.DARK_RED);
                for (String r : rec) {
                    pg.blank();
                    pg.text(r, NamedTextColor.BLACK);
                }
                pg.newPage();
            }
            pg.text(w.disclaimer(), NamedTextColor.DARK_GRAY);
        }
        return pg;
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : s.charAt(0) + s.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** Escribe un capítulo (empieza en página nueva; la parte, si es la primera, en su propia cabecera). */
    static void chapter(BookPager pg, Novel.Chapter c, StoryWiki w) {
        if (c.firstOfPart()) {
            pg.text(c.part(), NamedTextColor.DARK_RED);
            if (!c.partSubtitle().isEmpty()) pg.text(c.partSubtitle(), NamedTextColor.DARK_GRAY);
            pg.blank();
            if (!c.heading().equals(c.partSubtitle())) pg.text(c.heading(), NamedTextColor.DARK_RED);
        } else {
            pg.text(c.heading(), NamedTextColor.DARK_RED);
        }
        Novel.Kind prev = null;
        for (Novel.Block b : c.blocks()) {
            switch (b.kind()) {
                case PARA -> {
                    if (prev != Novel.Kind.PARA) pg.blank();
                    pg.text(b.text(), NamedTextColor.BLACK);
                }
                case QUOTE -> {
                    String t = b.text();
                    if (t.startsWith("@")) continue;                 // marca de etapa (diario): no se lee
                    if (prev != Novel.Kind.QUOTE) pg.blank();
                    if (t.equals("//")) pg.text("   ·", NamedTextColor.GRAY);   // cambio de página del documento
                    else pg.rich(t.isEmpty() ? " " : t, NamedTextColor.DARK_BLUE);
                }
                case CHAT -> {   // el chat del juego, como en la pantalla: <nombre> texto
                    if (prev != Novel.Kind.CHAT) { pg.blank(); pg.text("[ chat del servidor ]", NamedTextColor.GRAY); }
                    pg.text("<" + Novel.speaker(b) + "> " + Novel.said(b), NamedTextColor.DARK_GREEN);
                }
                case MSG -> {    // mensajes de fuera del juego
                    if (prev != Novel.Kind.MSG) { pg.blank(); pg.text("[ mensajes ]", NamedTextColor.GRAY); }
                    pg.text(Novel.speaker(b) + ": " + Novel.said(b), NamedTextColor.DARK_PURPLE);
                }
                case CALL -> {   // la llamada: transcripción
                    if (prev != Novel.Kind.CALL) { pg.blank(); pg.text("[ llamada ]", NamedTextColor.GRAY); }
                    String who = Novel.speaker(b);
                    pg.text(who.isEmpty() ? Novel.said(b) : "— " + who.toUpperCase(java.util.Locale.ROOT) + ": " + Novel.said(b),
                            who.isEmpty() ? NamedTextColor.GRAY : NamedTextColor.DARK_AQUA);
                }
                case SUB -> pg.text(b.text(), NamedTextColor.GRAY);
                case BREAK -> {
                    pg.blank();
                    pg.text("      · · ·", NamedTextColor.GRAY);
                }
                case PHOTO -> {
                    pg.blank();
                    PhotoArt.Info i = PhotoArt.info(b.text());
                    pg.text("[fotografía] " + (i == null ? b.text() : w == null ? i.caption() : w.fill(i.caption())), NamedTextColor.DARK_GRAY);
                }
            }
            prev = b.kind();
        }
    }

    /**
     * Pagina texto para un libro sin que se salga de la página: un libro de Minecraft muestra
     * 14 líneas de unos 114 px. Se estima el ancho con la fuente por defecto (5 px + 1 la mayoría
     * de letras, menos para i l . , etc.) y se dejan 13 líneas por página para ir sobrados.
     */
    public static final class BookPager {
        static final int WIDTH = 110, LINES = 13;
        private final List<Component> pages = new ArrayList<>();
        private Component cur = Component.empty();
        private int lines = 0;

        public void newPage() {
            if (lines > 0) pages.add(cur);
            cur = Component.empty();
            lines = 0;
        }

        public void blank() {
            if (lines == 0) return; // sin líneas vacías al principio de página
            if (lines + 1 >= LINES) { newPage(); return; }
            cur = cur.append(Component.newline());
            lines++;
        }

        public void line(String text, net.kyori.adventure.text.format.TextColor color) { text(text, color); }

        public void text(String text, net.kyori.adventure.text.format.TextColor color) {
            for (String l : wrap(text)) {
                if (lines >= LINES) newPage();
                if (lines > 0) cur = cur.append(Component.newline());
                cur = cur.append(Component.text(l, color));
                lines++;
            }
        }

        /** Número (desde 1) de la página en la que se está escribiendo. */
        public int currentPage() { return pages.size() + 1; }

        /** Texto que, al pulsarlo, salta a la página {@code page} (índice del libro). */
        public void link(String text, net.kyori.adventure.text.format.TextColor color, int page) {
            for (String l : wrap(text)) {
                if (lines >= LINES) newPage();
                if (lines > 0) cur = cur.append(Component.newline());
                cur = cur.append(Component.text(l, color)
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.changePage(page)));
                lines++;
            }
        }

        /** 1.4.3: una línea con partes ~~tachadas~~ (los libros de {proo}). */
        public void rich(String text, net.kyori.adventure.text.format.TextColor color) {
            if (!text.contains("~~")) {
                text(text, color);
                return;
            }
            for (String l : wrap(text.replace("~~", "\u0001"))) {
                if (lines >= LINES) newPage();
                if (lines > 0) cur = cur.append(Component.newline());
                String[] parts = l.split("\u0001", -1);
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].isEmpty()) continue;
                    Component c = Component.text(parts[i], i % 2 == 1 ? NamedTextColor.DARK_GRAY : color);
                    if (i % 2 == 1) c = c.decorate(net.kyori.adventure.text.format.TextDecoration.STRIKETHROUGH);
                    cur = cur.append(c);
                }
                lines++;
            }
        }

        /** Texto que, al pulsarlo, ejecuta un comando (p. ej. abrir el tomo siguiente). */
        public void command(String text, net.kyori.adventure.text.format.TextColor color, String cmd) {
            for (String l : wrap(text)) {
                if (lines >= LINES) newPage();
                if (lines > 0) cur = cur.append(Component.newline());
                cur = cur.append(Component.text(l, color)
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand(cmd)));
                lines++;
            }
        }

        /** 1.5: una página ya hecha (p. ej. de un documento), tal cual, en su propia página. */
        public void component(Component page) {
            if (lines > 0) newPage();
            cur = page;
            lines = LINES;
        }

        public List<Component> pages() {
            if (lines > 0) { pages.add(cur); cur = Component.empty(); lines = 0; }
            return pages;
        }

        static int width(char c) {
            if ("il!.,:;|'".indexOf(c) >= 0) return 2;
            if ("tI[]".indexOf(c) >= 0) return 4;
            if ("f k<>\"()*{}".indexOf(c) >= 0) return 5;
            if (c == '@' || c == '~') return 7;
            return 6;
        }

        static int width(String s) {
            int w = 0;
            for (int i = 0; i < s.length(); i++) w += width(s.charAt(i));
            return w;
        }

        /** Corta en líneas que caben en el ancho de la página, sin partir palabras (salvo si no caben). */
        public static List<String> wrap(String text) {
            List<String> out = new ArrayList<>();
            for (String para : text.split("\n", -1)) {
                StringBuilder line = new StringBuilder();
                for (String word : para.split(" ")) {
                    while (width(word) > WIDTH) { // palabra larguísima: se parte
                        int cut = 1;
                        while (cut < word.length() && width(word.substring(0, cut + 1)) <= WIDTH) cut++;
                        if (line.length() > 0) { out.add(line.toString()); line.setLength(0); }
                        out.add(word.substring(0, cut));
                        word = word.substring(cut);
                    }
                    String cand = line.length() == 0 ? word : line + " " + word;
                    if (width(cand) > WIDTH && line.length() > 0) {
                        out.add(line.toString());
                        line.setLength(0);
                        line.append(word);
                    } else {
                        line.setLength(0);
                        line.append(cand);
                    }
                }
                out.add(line.toString());
            }
            return out;
        }
    }

    /** Parte un texto en trozos de hasta {@code max} caracteres sin cortar palabras. */
    public static List<String> split(String text, int max) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : text.split(" ")) {
            if (cur.length() + word.length() + 1 > max && cur.length() > 0) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            }
            cur.append(word).append(' ');
        }
        if (cur.length() > 0) out.add(cur.toString().trim());
        return out;
    }

    // ---- 1.4.2: atriles con documento (casa de Abel, el puesto) ---------------------------------

    /**
     * Pone el documento {@code doc} en el atril y lo apunta. Se abre con el mismo evento que el diario
     * (PassiveEvents.onLectern → {@link #lecternBook}): así funciona aunque el atril se quede sin libro
     * (antes se metía el libro en una copia del atril y, al actualizarlo, se quedaba vacío: no abría).
     */
    public void placeLectern(org.bukkit.block.Block b, String doc) {
        if (b.getType() != Material.LECTERN) return;
        if (b.getState(false) instanceof org.bukkit.block.Lectern lc) lc.getInventory().setItem(0, docBook(doc));
        plugin.story().storyFlags.add(lecternKey(b.getLocation()) + doc);
        plugin.story().markDirty();
    }

    private static String lecternKey(Location l) {
        return "lectern:" + l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ() + ":";
    }

    /** El libro del atril de {@code block}, o null si no es uno de los nuestros. */
    public ItemStack lecternBook(Location block) {
        if (block.getBlock().getType() != Material.LECTERN) return null;
        String key = lecternKey(block);
        for (String f : plugin.story().storyFlags) if (f.startsWith(key)) return docBook(f.substring(key.length()));
        // construidos con la versión anterior (sin apuntar): se reconocen por la estructura
        var st = plugin.structures();
        if (st == null) return null;
        if (st.isInsideKind(block, 0, "investigation")) return docBook("reconstruccion");
        if (st.isInsideKind(block, 0, "abel-path")) return docBook("para-cuando-vuelvas");
        return null;
    }

    private ItemStack docBook(String doc) {
        return switch (doc) {
            case "para-cuando-vuelvas" -> plugin.lore().forWhenYouReturn();
            case "reconstruccion" -> plugin.lore().reconstruction();
            case "llamada" -> plugin.lore().emergencyCall();
            default -> plugin.lore().book(0);
        };
    }

    /** ¿Es este bloque el atril del diario? (las casas de 1.0 lo tenían en el corral) */
    public boolean isDiary(Location block) {
        StoryStore st = plugin.story();
        if (block.getBlock().getType() != Material.LECTERN) return false;
        return same(block, st.prooLectern) || (st.prooLectern == null && same(block, st.prooPen));
    }

    private static boolean same(Location a, Location b) {
        return b != null && a.getWorld() == b.getWorld() && a.getBlockX() == b.getBlockX()
                && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ();
    }

}
