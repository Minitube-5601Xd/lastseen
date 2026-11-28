package me.josema.horror.lore;

import me.josema.horror.Main;
import me.josema.horror.data.StoryStore;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;

/**
 * LA HISTORIA CANÓNICA (1.4.2) — lo que muestra /lastseen story: «El último registro», la novela
 * completa ({@link Novel}), en varios tomos. Los libros, carteles y fotos del mundo son fragmentos;
 * AQUÍ se cuenta todo.
 *
 * Los nombres del reparto salen de config (lore.cast.*) para que el admin pueda cambiarlos.
 * Todo lo que se cuenta es ficción.
 */
public final class StoryWiki {

    /** Una sección: título y párrafos. */
    public record Section(String title, List<String> paragraphs) {}

    private final Main plugin;

    public StoryWiki(Main plugin) {
        this.plugin = plugin;
    }

    private FileConfiguration cfg() { return plugin.getConfig(); }

    public String cast(String role, String def) { return cfg().getString("lore.cast." + role, def); }

    /** Sustituye {proo}, {juanma}, {abel}, {dani}, {ale}, {admin}, {helper}, {joker}, {miner}. */
    String fill(String s) {
        return s.replace("{ABEL}", cast("missing", "Abel").toUpperCase(java.util.Locale.ROOT))
                .replace("{periodico}", "Canarias7")
                .replace("{proo}", plugin.lore().prooName())
                .replace("{juanma}", cast("proo-real-name", "Juan Manuel"))
                .replace("{abel}", cast("missing", "Abel"))
                .replace("{dani}", cast("owner1", "DaniRivSR"))
                .replace("{ale}", cast("owner2", "th2canary"))
                .replace("{admin}", cast("admin", "nicolarark"))
                .replace("{helper}", cast("helper", "Devercly"))
                .replace("{joker}", cast("joker", "Britowi"))
                .replace("{miner}", cast("miner", "leoramiiirezzz"))
                .replace("{builder}", cast("owner2", "th2canary"))
                .replace("{explorer}", cast("owner1", "DaniRivSR"));
    }

    private Section s(String title, String... paragraphs) {
        List<String> l = new ArrayList<>();
        for (String p : paragraphs) l.add(fill(p));
        return new Section(fill(title), l);
    }

    // ------------------------------------------------------------------
    //  1.4.2 — «El último registro» (la novela: lore/el-ultimo-registro.txt)
    // ------------------------------------------------------------------

    private Novel novel;

    /**
     * La novela canónica. Se lee del jar, o de plugins/LASTSEEN/lore/el-ultimo-registro.txt si el admin
     * ha puesto una copia allí (para corregir o ampliar sin recompilar). Se recarga con /lastseen reload.
     */
    public Novel novel() {
        if (novel != null) return novel;
        java.io.File custom = new java.io.File(plugin.getDataFolder(), "lore/el-ultimo-registro.txt");
        try (java.io.InputStream in = custom.isFile() ? new java.io.FileInputStream(custom)
                : plugin.getResource("lore/el-ultimo-registro.txt")) {
            if (in == null) throw new java.io.IOException("no está lore/el-ultimo-registro.txt en el jar");
            novel = Novel.load(in, this::fill);
        } catch (java.io.IOException | RuntimeException ex) {
            plugin.getLogger().warning("No se pudo leer la novela (" + ex.getMessage() + "): se usa un resumen.");
            novel = Novel.parse(List.of("@ LASTSEEN | EL ÚLTIMO REGISTRO", "# NOTA | Aviso",
                    "El texto de la historia no se ha podido cargar. Revisa lore/el-ultimo-registro.txt."), this::fill);
        }
        return novel;
    }

    /** Olvida la novela cargada (la próxima vez se vuelve a leer, con el reparto nuevo). */
    public void reload() { novel = null; }

    /** Los capítulos como secciones (para leerlos en el chat). */
    public List<Section> sections() {
        List<Section> out = new ArrayList<>();
        for (Novel.Chapter c : novel().chapters()) {
            List<String> pars = new ArrayList<>();
            for (Novel.Block b : c.blocks()) {
                if (b.kind() == Novel.Kind.QUOTE && (b.text().startsWith("@") || b.text().equals("//"))) continue;
                switch (b.kind()) {
                    case BREAK -> pars.add("· · ·");
                    case PHOTO -> {
                        PhotoArt.Info i = PhotoArt.info(b.text());
                        pars.add("[fotografía: " + (i == null ? b.text() : fill(i.caption())) + "]");
                    }
                    case QUOTE -> pars.add("  " + b.text().replace("~~", ""));
                    case CHAT -> pars.add("  <" + Novel.speaker(b) + "> " + Novel.said(b));
                    case MSG -> pars.add("  ✉ " + Novel.speaker(b) + ": " + Novel.said(b));
                    case CALL -> pars.add(Novel.speaker(b).isEmpty() ? "  ☎ " + Novel.said(b)
                            : "  ☎ " + Novel.speaker(b).toUpperCase(java.util.Locale.ROOT) + ": " + Novel.said(b));
                    default -> pars.add(b.text());
                }
            }
            String t = c.firstOfPart() && !c.heading().equals(c.partSubtitle()) ? c.part() + " · " + c.heading()
                    : c.firstOfPart() ? c.part() + " · " + c.partSubtitle() : c.heading();
            out.add(new Section(t, pars));
        }
        return out;
    }

    /** Líneas de "registro de este servidor" que crecen con lo que ha pasado aquí de verdad. */
    public List<String> serverRecord() {
        StoryStore st = plugin.story();
        String proo = plugin.lore().prooName();
        List<String> out = new ArrayList<>();
        if (st.prooHouse != null) out.add("La casa de " + proo + " ha aparecido en este mundo.");
        if (st.statue != null) out.add("La estatua de la colina está en pie (a medias).");
        if (st.pathEnd != null) out.add("El camino de tierra une su casa con la de " + cast("missing", "Abel") + ".");
        if (st.gallery != null) out.add("La galería de memoria está en este mundo.");
        if (st.storyFlags.contains("investigation")) out.add("El puesto de la recuperación sigue montado.");
        if (st.storyFlags.contains("hidden-room")) out.add("Alguien ha bajado a la habitación de abajo.");
        if (st.storyFlags.contains("victim")) out.add("\"victim\" ha aparecido en la lista.");
        int sightings = 0;
        java.util.Set<String> witnesses = new java.util.LinkedHashSet<>();
        for (StoryStore.Mark m : st.marks) {
            if (m.type.startsWith("proo-") && !m.type.equals("proo-house")) {
                sightings += m.count;
                if (!m.witnessName.isEmpty()) witnesses.add(m.witnessName);
            }
        }
        if (sightings > 0) out.add(proo + " ha sido visto " + sightings + (sightings == 1 ? " vez" : " veces")
                + " por " + witnesses.size() + (witnesses.size() == 1 ? " persona." : " personas."));
        if (!st.diaryReaders.isEmpty()) out.add("Su diario lo han leído " + st.diaryReaders.size() + " jugadores.");
        if (st.storyFlags.contains("grudge")) out.add("Alguien ha tocado sus cosas. Él se ha dado cuenta.");
        if (st.storyFlags.contains("standin-turned")) out.add("Un Doble ha dejado de imitar delante de alguien.");
        if (st.storyFlags.contains("guest-chased")) out.add("La Tibicena ha perseguido a alguien.");
        if (st.storyFlags.contains("borrowed-seen")) out.add("Alguien ha visto levantarse a un animal.");
        if (st.offeringsAccepted > 0) out.add("Le han devuelto " + st.offeringsAccepted + " cosas.");
        if (st.lastLostSession > 0) out.add("Una noche, todo el servidor le vio a la vez.");
        return out;
    }

    /** Aviso final: es ficción (protege a la gente real cuyos nombres se usan). */
    public String disclaimer() {
        return cfg().getString("lore.fiction-notice",
                "LASTSEEN es ficción. Abel, la desaparición, la «otra abertura» de la mina de Los Llanetes, las llamadas, "
                        + "el recorte y todos los documentos son inventados; Canarias7 nunca publicó esa noticia. Los lugares de Valsequillo son reales; lo que pasa en "
                        + "ellos, no. Las minas de agua son privadas y peligrosas: no entréis. La criatura toma prestado el nombre "
                        + "de las tibicenas del imaginario canario, pero es una invención. Los nombres de usuario forman parte "
                        + "del reparto, con el consentimiento de sus dueños. Nada de esto ocurrió.");
    }
}
