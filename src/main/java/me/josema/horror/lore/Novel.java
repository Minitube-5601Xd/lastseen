package me.josema.horror.lore;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * «EL ÚLTIMO REGISTRO» (1.4.2): la novela canónica de LASTSEEN, leída de
 * {@code lore/el-ultimo-registro.txt}. Ese archivo es la fuente única del libro del juego
 * (/lastseen story) y del PDF, así que los dos dicen siempre lo mismo.
 *
 * <p>Marcado (una línea = un párrafo):
 * <pre>
 *  @ TÍTULO | subtítulo        título de la obra
 *  # PARTE I | Septiembre      una parte (prólogo, partes, epílogo, archivo, apéndice…)
 *  ## Capítulo                 un capítulo (los de las PARTES se numeran solos)
 *  ~ texto                     subtítulo / procedencia de un documento
 *  > texto                     cita, cartel, registro (se respeta la línea)
 *  >chat [nombre] texto        chat DEL JUEGO
 *  >msg Nombre | texto         mensajes fuera del juego (móvil, ordenador)
 *  >tel QUIEN | texto          llamada de teléfono (sin QUIEN: acotación)
 *  ---                         cambio de escena
 *  [foto:clave]                una fotografía ({@link Photos})
 *  #! texto                    comentario (no se muestra)
 * </pre>
 * Sin dependencias de Bukkit: se prueba fuera del servidor.
 */
public final class Novel {

    /**
     * CHAT = chat DEL JUEGO ("[nombre] texto") · MSG = mensajes fuera del juego ("Nombre | texto")
     * · CALL = llamada de teléfono ("QUIEN | texto"; sin QUIEN, una acotación).
     */
    public enum Kind { PARA, QUOTE, SUB, BREAK, PHOTO, CHAT, MSG, CALL }

    /** Quién habla en un CHAT/MSG/CALL ("" si es una acotación). */
    public static String speaker(Block b) {
        String t = b.text();
        if (b.kind() == Kind.CHAT) {
            int e = t.indexOf(']');
            return t.startsWith("[") && e > 0 ? t.substring(1, e) : "";
        }
        int bar = t.indexOf('|');
        return bar < 0 ? "" : t.substring(0, bar).strip();
    }

    /** Lo que dice (sin el nombre). */
    public static String said(Block b) {
        String t = b.text();
        if (b.kind() == Kind.CHAT) {
            int e = t.indexOf(']');
            return t.startsWith("[") && e > 0 ? t.substring(e + 1).strip() : t;
        }
        int bar = t.indexOf('|');
        return bar < 0 ? t : t.substring(bar + 1).strip();
    }

    public record Block(Kind kind, String text) {}

    /** Un capítulo. {@code number} = 0 si no va numerado (prólogo, documentos, apéndice…). */
    public record Chapter(String part, String partSubtitle, boolean firstOfPart, int number, String title, List<Block> blocks) {
        public String heading() { return number > 0 ? number + ". " + title : title; }
    }

    private String title = "LASTSEEN", subtitle = "", tagline = "";
    private final List<Chapter> chapters = new ArrayList<>();

    public String title() { return title; }
    public String subtitle() { return subtitle; }
    public String tagline() { return tagline; }
    public List<Chapter> chapters() { return chapters; }

    public static Novel load(InputStream in, UnaryOperator<String> fill) throws IOException {
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) lines.add(l);
        }
        return parse(lines, fill);
    }

    public static Novel parse(List<String> lines, UnaryOperator<String> fill) {
        Novel n = new Novel();
        String part = "", partSub = "";
        boolean numbered = false;
        int num = 0, curNum = 0;
        String chTitle = null;
        List<Block> blocks = null;
        for (String raw : lines) {
            String l = raw.strip();
            if (l.isEmpty() || l.startsWith("#!")) continue;
            l = fill.apply(l);
            if (l.startsWith("@ ")) {
                String[] t = l.substring(2).split("\\|", 2);
                n.title = t[0].strip();
                n.subtitle = t.length > 1 ? t[1].strip() : "";
                continue;
            }
            if (l.startsWith("## ")) {
                n.flush(part, partSub, curNum, chTitle, blocks);
                curNum = numbered ? ++num : 0;
                chTitle = l.substring(3).strip();
                blocks = new ArrayList<>();
                continue;
            }
            if (l.startsWith("# ")) {
                n.flush(part, partSub, curNum, chTitle, blocks);
                String[] t = l.substring(2).split("\\|", 2);
                part = t[0].strip();
                partSub = t.length > 1 ? t[1].strip() : "";
                numbered = part.toUpperCase(java.util.Locale.ROOT).startsWith("PARTE");
                curNum = 0;
                chTitle = null;   // texto antes del primer capítulo: el de la propia parte (prólogo, epílogo…)
                blocks = new ArrayList<>();
                continue;
            }
            if (blocks == null) {   // antes de la primera parte: la frase de presentación
                n.tagline = n.tagline.isEmpty() ? l : n.tagline + " " + l;
                continue;
            }
            if (l.equals("---")) blocks.add(new Block(Kind.BREAK, ""));
            else if (l.startsWith(">chat ")) blocks.add(new Block(Kind.CHAT, l.substring(6).strip()));
            else if (l.startsWith(">msg ")) blocks.add(new Block(Kind.MSG, l.substring(5).strip()));
            else if (l.startsWith(">tel ")) blocks.add(new Block(Kind.CALL, l.substring(5).strip()));
            else if (l.startsWith("> ")) blocks.add(new Block(Kind.QUOTE, l.substring(2)));
            else if (l.equals(">")) blocks.add(new Block(Kind.QUOTE, ""));
            else if (l.startsWith("~ ")) blocks.add(new Block(Kind.SUB, l.substring(2)));
            else if (l.startsWith("[foto:") && l.endsWith("]")) blocks.add(new Block(Kind.PHOTO, l.substring(6, l.length() - 1)));
            else blocks.add(new Block(Kind.PARA, l));
        }
        n.flush(part, partSub, curNum, chTitle, blocks);
        return n;
    }

    /** Cierra el capítulo en curso (si tiene algo). */
    private void flush(String part, String partSub, int number, String chTitle, List<Block> blocks) {
        if (blocks == null || (chTitle == null && blocks.isEmpty())) return;
        boolean first = chapters.isEmpty() || !chapters.get(chapters.size() - 1).part().equals(part);
        chapters.add(new Chapter(part, partSub, first, number, chTitle == null ? partSub : chTitle, List.copyOf(blocks)));
    }

    /** Texto plano de todo (para contar, buscar o comparar con el PDF). */
    public String plain() {
        StringBuilder sb = new StringBuilder(title).append('\n').append(subtitle).append('\n');
        for (Chapter c : chapters) {
            if (c.firstOfPart()) sb.append(c.part()).append(" — ").append(c.partSubtitle()).append('\n');
            sb.append(c.heading()).append('\n');
            for (Block b : c.blocks()) sb.append(b.text()).append('\n');
        }
        return sb.toString();
    }
}
