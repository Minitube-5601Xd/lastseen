package me.josema.horror.lore;

import java.io.FileInputStream;
import java.util.List;

public class NovelTest {
    static int fails = 0;
    static void check(String n, boolean ok) { System.out.println((ok ? "ok   " : "FAIL ") + n); if (!ok) fails++; }
    public static void main(String[] a) throws Exception {
        Novel n = Novel.load(new FileInputStream("/home/claude/lastseen/src/main/resources/lore/el-ultimo-registro.txt"),
                s -> s.replace("{proo}", "THEPROOFERIA").replace("{juanma}", "Juan Manuel").replace("{abel}", "Abel")
                        .replace("{dani}", "DaniRivSR").replace("{helper}", "Devercly").replace("{joker}", "Britowi")
                        .replace("{ABEL}", "ABEL").replace("{periodico}", "Canarias7"));
        check("título", n.title().equals("LASTSEEN") && n.subtitle().equals("EL ÚLTIMO REGISTRO"));
        check("frase de presentación", n.tagline().startsWith("Una historia sobre la memoria"));
        String plain = n.plain();
        check("sin marcadores sin sustituir", !plain.contains("{"));
        check("sin comentarios", !plain.contains("#!"));
        int numbered = 0, maxNum = 0;
        for (Novel.Chapter c : n.chapters()) if (c.number() > 0) { numbered++; maxNum = Math.max(maxNum, c.number()); }
        check("capítulos numerados seguidos (" + numbered + ")", numbered == maxNum && numbered >= 34);
        check("empieza por el prólogo", n.chapters().get(0).part().equals("PRÓLOGO") && n.chapters().get(0).firstOfPart());
        check("termina en la nota", n.chapters().get(n.chapters().size() - 1).part().equals("NOTA"));
        // todas las frases clave del ODT están
        for (String k : List.of("Si encuentras esto, no cambies nada.", "Era su voz.", "Juan Manuel regresó sin Abel.",
                "NO LO DEJÉ PORQUE QUISIERA", "Volvió conmigo.", "[LASTSEEN] World saved successfully.",
                "(la 7 la escribió MarranoRajoy)", "ABEL NO SALIÓ", "de fondo, agua corriendo", "Ya estaba aquí.", "Lo que no pudo guardar fue a las personas.",
                "Si es un perro, no es un perro.", "PARA CUANDO VUELVAS", "Ale pulsó F2."))
            check("contiene: " + k, plain.contains(k));
        // 1.4.3: documentos 01..18 seguidos, sin repetir; los que van en libros no tienen "//" al principio
        int expect = 1;
        for (Novel.Chapter c : n.chapters()) {
            if (!c.title().startsWith("Documento ")) continue;
            check("documento " + expect + " en orden", c.title().startsWith(String.format("Documento %02d", expect)));
            expect++;
        }
        check("18 documentos", expect == 19);
        check("sin documentos repetidos (segunda copia / notas)", !plain.contains("Notas de la recuperación") && !plain.contains("Documento 19"));
        check("sin Rerun ni Tenant en el apéndice", !plain.contains("RERUN —") && !plain.contains("TENANT —"));
        check("el prólogo empieza en octubre", plain.contains("4 de octubre de 2026"));
        // fotos conocidas
        for (Novel.Chapter c : n.chapters()) for (Novel.Block b : c.blocks())
            if (b.kind() == Novel.Kind.PHOTO) check("foto existe: " + b.text(), PhotoArt.info(b.text()) != null);
        // tomos de menos de 100 páginas
        List<int[]> vs = Archive.volumes(n, null);
        int total = 0;
        for (int[] v : vs) {
            Archive.BookPager pg = new Archive.BookPager();
            for (int i = v[0]; i <= v[1]; i++) { pg.newPage(); Archive.chapter(pg, n.chapters().get(i), null); }
            int p = pg.pages().size();
            total += p;
            System.out.println("  tomo: capítulos " + (v[0] + 1) + "-" + (v[1] + 1) + " → ~" + p + " páginas de texto");
            check("tomo < 100 páginas", p + 6 < 100);
        }
        check("todo repartido", vs.get(0)[0] == 0 && vs.get(vs.size() - 1)[1] == n.chapters().size() - 2);   // la NOTA va en la última página
        for (int i = 1; i < vs.size(); i++) check("tomos seguidos", vs.get(i)[0] == vs.get(i - 1)[1] + 1);
        System.out.println(vs.size() + " tomos, " + total + " páginas, " + plain.length() + " caracteres");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
