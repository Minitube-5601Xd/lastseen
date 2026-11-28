package me.josema.horror.systems;

import me.josema.horror.Main;
import org.bukkit.configuration.file.FileConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Migraciones de config.yml. Reglas:
 *  1. Antes de tocar nada se guarda una copia (config-v<N>-backup.yml).
 *  2. Un valor solo se cambia si sigue siendo EL VALOR POR DEFECTO ANTIGUO: si lo habías
 *     personalizado, se respeta.
 *  3. Las secciones nuevas se añaden con sus valores por defecto; nada se borra.
 */
public final class ConfigMigrator {

    public static final int CURRENT = 14;

    private record Change(String path, Object oldDefault, Object newDefault) {}

    /** Qué se cambió y qué se respetó (valores personalizados). */
    public record Outcome(List<String> changed, List<String> kept) {}

    /** v2 (LASTSEEN 1.0) -> v3 (1.1): proximidad ~20 bloques y distancias seguras para el rango de seguimiento. */
    private static final List<Change> V3 = List.of(
            new Change("entities.watcher.approach-distance", 11, 20),
            new Change("entities.watcher.min-distance", 14, 22),
            new Change("entities.watcher.max-distance", 34, 42),
            new Change("entities.watcher.distant.min-distance", 24, 28),
            new Change("entities.watcher.distant.max-distance", 42, 48),
            new Change("entities.watcher.peek.min-hold-ticks", 60, 70),
            new Change("entities.watcher.peek.max-hold-ticks", 160, 170),
            new Change("entities.watcher.distant.min-seen-ticks", 50, 60),
            new Change("entities.stand-in.approach-distance", 10, 20),
            new Change("entities.stand-in.min-distance", 22, 26),
            new Change("entities.stand-in.max-distance", 48, 50),
            new Change("entities.absent.approach-distance", 6, 18),
            new Change("entities.absent.min-distance", 16, 22),
            new Change("entities.absent.max-distance", 36, 44),
            new Change("entities.below-one.approach-distance", 10, 14),
            new Change("entities.tenant.approach-distance", 6, 10),
            new Change("entities.tenant.min-distance", 10, 14),
            new Change("entities.tenant.window.retreat-distance", 9, 12),
            new Change("entities.theprooferia.distant.min-distance", 40, 34),
            new Change("entities.theprooferia.distant.max-distance", 70, 56)
    );

    /** v14 (1.5): {ruta, valor de serie en 1.4.4, valor nuevo}. */
    static final Object[][] V14 = {
            {"categories.sound.weight-multiplier", 1.0, 0.8},
            {"categories.chat.weight-multiplier", 1.0, 0.5},
            {"categories.console.weight-multiplier", 1.0, 0.5},
            {"categories.world.weight-multiplier", 1.0, 1.2},
            {"categories.entity.weight-multiplier", 1.0, 1.4},
            {"categories.structure.weight-multiplier", 1.0, 1.3},
            {"anomalies.false-message.weight", 1.2, 0.5},
            {"anomalies.ghost-chat.weight", 0.2, 0.1},
            {"anomalies.self-message.weight", 0.1, 0.05},
            {"anomalies.fake-join.weight", 0.5, 0.2},
            {"anomalies.fake-advancement.weight", 0.6, 0.25},
            {"anomalies.fake-death.weight", 0.6, 0.25},
            {"anomalies.server-log.weight", 0.7, 0.3},
            {"anomalies.console-echo.weight", 0.5, 0.25},
            {"director.calm.whisper-chance", 0.3, 0.12},
    };

    private ConfigMigrator() {}

    public static void migrate(Main plugin) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.isFile()) return; // instalación nueva: config por defecto
        FileConfiguration c = plugin.getConfig();
        int version = c.getInt("config-version", 1);
        if (version >= CURRENT) return;

        File backup = new File(plugin.getDataFolder(), "config-v" + version + "-backup.yml");
        try {
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo copiar config.yml antes de migrar; NO se migra: " + ex.getMessage());
            return;
        }

        org.bukkit.configuration.Configuration old12 = null;
        try (var in = plugin.getResource("defaults-1.2.yml")) {
            if (in != null) old12 = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudieron leer los valores por defecto de 1.2: " + ex.getMessage());
        }
        org.bukkit.configuration.Configuration old13 = null;
        try (var in = plugin.getResource("defaults-1.3.yml")) {
            if (in != null) old13 = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudieron leer los valores por defecto de 1.3: " + ex.getMessage());
        }
        org.bukkit.configuration.Configuration old14 = null;
        try (var in = plugin.getResource("defaults-1.4.yml")) {
            if (in != null) old14 = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudieron leer los valores por defecto de 1.4: " + ex.getMessage());
        }
        Outcome res = apply(c, version, old12, old13, old14, c.getDefaults());
        List<String> changed = res.changed(), kept = res.kept();
        plugin.saveConfig();
        plugin.getLogger().info("config.yml migrada de v" + version + " a v" + CURRENT + " (copia en " + backup.getName() + "). "
                + changed.size() + " valores actualizados" + (kept.isEmpty() ? "" : ", " + kept.size() + " personalizados respetados")
                + ".");
        for (String k : kept) plugin.debug("migración: se respeta tu valor en " + k);
    }

    /**
     * Aplica la migración sobre una configuración (sin tocar disco). Público para poder
     * probarla sin servidor.
     */
    public static Outcome apply(FileConfiguration c) {
        return apply(c, 1, null, c.getDefaults());
    }

    /**
     * @param fromVersion versión de la config antes de migrar
     * @param old12       valores por defecto de LASTSEEN 1.2 (defaults-1.2.yml), o null
     * @param now         valores por defecto actuales (los de config.yml del jar), o null
     */
    public static Outcome apply(FileConfiguration c, int fromVersion,
                                org.bukkit.configuration.Configuration old12, org.bukkit.configuration.Configuration now) {
        return apply(c, fromVersion, old12, null, now);
    }

    /** @param old13 los valores de serie de 1.3.x (defaults-1.3.yml), para pasar a la historia de 1.4. */
    public static Outcome apply(FileConfiguration c, int fromVersion, org.bukkit.configuration.Configuration old12,
                                org.bukkit.configuration.Configuration old13, org.bukkit.configuration.Configuration now) {
        return apply(c, fromVersion, old12, old13, null, now);
    }

    /** @param old14 los valores de serie de 1.4.0 (defaults-1.4.yml): el ritmo lento de antes. */
    public static Outcome apply(FileConfiguration c, int fromVersion, org.bukkit.configuration.Configuration old12,
                                org.bukkit.configuration.Configuration old13, org.bukkit.configuration.Configuration old14,
                                org.bukkit.configuration.Configuration now) {
        List<String> changed = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        for (Change ch : V3) {
            if (fromVersion >= 3) break;       // ya estaba hecho
            if (!c.isSet(ch.path())) continue; // ya cogerá el nuevo valor por defecto
            Object cur = c.get(ch.path());
            if (sameNumber(cur, ch.oldDefault())) {
                c.set(ch.path(), ch.newDefault());
                changed.add(ch.path());
            } else {
                kept.add(ch.path());
            }
        }
        // Devercly entra en la historia del servidor.
        List<String> names = new ArrayList<>(c.getStringList("lore.class-names"));
        if (!names.isEmpty() && names.stream().noneMatch(n -> n.equalsIgnoreCase("Devercly"))) {
            names.add("Devercly");
            c.set("lore.class-names", names);
            changed.add("lore.class-names (+Devercly)");
        }
        List<String> log = new ArrayList<>(c.getStringList("anomalies.server-log.lines"));
        if (fromVersion < 3 && !log.isEmpty() && log.stream().noneMatch(l -> l.contains("Devercly"))) {
            log.add("Sesión de Devercly: 19:57 - 19:58 (?)");
            log.add("Devercly y {proo} comparten sesión (1).");
            c.set("anomalies.server-log.lines", log);
            changed.add("anomalies.server-log.lines (+Devercly)");
        }

        // v4 (1.2): la rutina de THEPROOFERIA y la mirada del doble entran en los repartos existentes
        // (solo se AÑADE la clave si falta; los pesos que ya tengas no se tocan).
        double[] routine = {0, 0, 1.5, 2.0, 1.5, 1.0, 0.6};
        for (int st = 2; st <= 6; st++) {
            String base = "entities.theprooferia.variants-by-stage." + st;
            if (c.isConfigurationSection(base) && !c.isSet(base + ".routine")) {
                c.set(base + ".routine", routine[st]);
                changed.add(base + ".routine");
            }
        }
        if (c.isConfigurationSection("entities.stand-in.variants") && !c.isSet("entities.stand-in.variants.gaze")) {
            c.set("entities.stand-in.variants.gaze", 1.2);
            changed.add("entities.stand-in.variants.gaze");
        }
        // El antiguo hunt.speed (velocidad del zombi conductor) ya no se usa con method: waypoints;
        // se deja tal cual por si vuelves a method: pathfinder.

        // v5 (1.3): TODO valor que siga siendo el de serie de 1.2 pasa al de serie de 1.3
        // (textos de la nueva historia, pesos, velocidades...). Lo personalizado no se toca.
        if (fromVersion < 5 && old12 != null && now != null) {
            for (String key : old12.getKeys(true)) {
                if (old12.isConfigurationSection(key) || key.equals("config-version")) continue;
                if (!c.isSet(key)) continue;
                Object cur = c.get(key), od = old12.get(key), nd = now.get(nowKey(key));
                if (nd == null) {
                    // ya no existe en 1.3 (el Refugio, frases retiradas...): si sigue como venía, fuera
                    if (same(cur, od)) {
                        c.set(key, null);
                        changed.add(key + " (retirado)");
                    }
                    continue;
                }
                if (same(od, nd)) continue;
                if (same(cur, od)) {
                    c.set(key, nd);
                    changed.add(key);
                } else {
                    kept.add(key);
                }
            }
            if (c.isConfigurationSection("structures.reconnect-room")
                    && c.getConfigurationSection("structures.reconnect-room").getKeys(true).isEmpty()) {
                c.set("structures.reconnect-room", null);
            }
        }

        // v6 (1.3.1): la persecución de Los Prestados pasa de reveal.hostile.* a forms.<especie>.*
        // (cada especie caza distinto). Lo que seguía de serie se retira; un daño personalizado se
        // copia a las tres formas para que no se pierda.
        if (fromVersion < 6) {
            String r = "entities.borrowed.reveal.";
            Object[][] old = {{"height", 3.2}, {"unfold-ticks", 14}, {"hostile.move-speed", 0.27},
                    {"hostile.pursuit-seconds", 18}, {"hostile.reach", 2.4}, {"hostile.attack-cooldown-ticks", 26},
                    {"hostile.max-hits", 3}, {"hostile.lose-sight-ticks", 80}, {"hostile.max-pursuit-distance", 36},
                    {"hostile.recalc-ticks", 15}, {"hostile.max-nodes", 2000}, {"hostile.max-drop", 3},
                    {"hostile.allow-water", false}, {"hostile.repositions", 0}, {"hostile.damage", 4.0}};
            for (Object[] o : old) {
                String key = r + o[0];
                if (!c.isSet(key)) continue;
                Object cur = c.get(key);
                if (same(cur, o[1])) {
                    c.set(key, null);
                    changed.add(key + " (retirado: ahora en forms.*)");
                } else if (o[0].equals("hostile.damage") && cur instanceof Number n) {
                    for (String sp : List.of("cow", "sheep", "pig")) {
                        String fk = "entities.borrowed.forms." + sp + ".damage";
                        if (!c.isSet(fk)) c.set(fk, n.doubleValue());
                    }
                    kept.add(key + " (copiado a forms.*.damage)");
                } else {
                    kept.add(key + " (ya no se usa: mira forms.*)");
                }
            }
        }

        // v7 (1.4): la historia nueva (Abel). Todo valor que siga siendo el de serie de 1.3.x pasa
        // al de 1.4 (textos, materiales de la Tibicena, repartos...). Lo personalizado se respeta.
        if (fromVersion < 7 && old13 != null && now != null) {
            int n = 0;
            for (String key : old13.getKeys(true)) {
                if (old13.isConfigurationSection(key) || key.equals("config-version")) continue;
                if (!c.isSet(key) || !now.isSet(nowKey(key))) continue;
                Object cur = c.get(key), was = old13.get(key), want = now.get(nowKey(key));
                if (same(cur, was) && !same(want, was)) {
                    c.set(key, want);
                    n++;
                }
            }
            if (n > 0) changed.add(n + " valores de serie de 1.3 -> 1.4 (la historia de Abel)");
            // la nueva fase "vigil" entra en los repartos que ya tengas (sin tocar tus pesos)
            double[] vigil = {0, 0.8, 1.0, 1.5, 1.5, 1.0, 0.8};
            for (int st = 1; st <= 6; st++) {
                String base = "entities.theprooferia.variants-by-stage." + st;
                if (c.isConfigurationSection(base) && !c.isSet(base + ".vigil")) {
                    c.set(base + ".vigil", vigil[st]);
                    changed.add(base + ".vigil");
                }
            }
            if (c.isSet("structures.prooferia-house.trap-sign-lines")) {
                c.set("structures.prooferia-house.trap-sign-lines", null);   // la trampa ya no existe
                changed.add("structures.prooferia-house.trap-sign-lines (retirado)");
            }
        }

        // v8 (1.4.1): pasa más cosas, y los hostiles se quedan más. Lo que siga siendo el valor de
        // serie de 1.4.0 pasa al de 1.4.1; lo que hayas ajustado se respeta.
        if (fromVersion < 8 && old14 != null && now != null) {
            int n = 0;
            for (String key : old14.getKeys(true)) {
                if (old14.isConfigurationSection(key) || key.equals("config-version")) continue;
                if (!c.isSet(key) || !now.isSet(nowKey(key))) continue;
                Object cur = c.get(key), was = old14.get(key), want = now.get(nowKey(key));
                if (same(cur, was) && !same(want, was)) {
                    c.set(key, want);
                    n++;
                }
            }
            if (n > 0) changed.add(n + " valores de serie de 1.4.0 -> 1.4.1 (más ritmo, hostiles más tenaces)");
        }

        // v9 (1.4.2): la Tibicena ya no se para a mitad de la persecución (parecía lag)
        if (fromVersion < 9 && "lurch".equals(c.getString("entities.long-guest.hostile.gait"))) {
            c.set("entities.long-guest.hostile.gait", "stride");
            changed.add("entities.long-guest.hostile.gait: lurch -> stride");
        }

        // v10 (1.4.2, «El último registro»): textos y sitios del canon nuevo. Solo si siguen como venían.
        if (fromVersion < 10) {
            String oldNotice = "LASTSEEN es ficción. Abel, el barranco, la galería, el recorte de prensa y las comunicaciones "
                    + "de emergencias y de la Guardia Civil son inventados. Los nombres de usuario forman parte del reparto, "
                    + "con el consentimiento de sus dueños. Nada de esto ocurrió.";
            if (oldNotice.equals(c.getString("lore.fiction-notice"))) {
                c.set("lore.fiction-notice", null);   // vuelve el de serie (copyDefaults)
                changed.add("lore.fiction-notice: aviso de ficción de «El último registro»");
            }
            if (sameNumber(c.get("structures.abel-statue.weight"), 1.2)) {
                c.set("structures.abel-statue.weight", 0.0);
                changed.add("structures.abel-statue.weight: 1.2 -> 0 (la figura está ahora en la habitación de abajo)");
            }
            if (c.isSet("structures.abel-path.length")) {
                c.set("structures.abel-path.length", null);
                changed.add("structures.abel-path.length (retirado: ahora el camino va de casa a casa)");
            }
            if (sameNumber(c.get("structures.abel-path.weight"), 1.2)) c.set("structures.abel-path.weight", 1.4);
            if (List.of("la salida", "no estaba", "donde", "entramos").equals(c.getStringList("structures.abel-gallery.exit-sign-lines"))) {
                c.set("structures.abel-gallery.exit-sign-lines", null);
                changed.add("structures.abel-gallery.exit-sign-lines: 'la otra abertura estaba aquí'");
            }
        }

        // v11 (1.4.3): la tibicena curiosa, las casas más frecuentes, menos presencias. Solo valores de serie.
        if (fromVersion < 11) {
            String lg = "entities.long-guest.";
            swap(c, changed, lg + "hostile.min-stage", 5, 3);
            swap(c, changed, lg + "hostile.chance", 0.04, 0.10);
            swap(c, changed, lg + "hostile.cooldown-seconds", 21600, 14400);
            swap(c, changed, lg + "hostile.body-turn-speed", 1.6, 1.2);
            for (String gone : List.of("friendly.cooldown-seconds", "friendly.min-distance", "friendly.calm-max-distance", "friendly.double-sneak-millis")) {
                if (c.isSet(lg + gone)) {
                    c.set(lg + gone, null);
                    changed.add(lg + gone + " (retirado: ahora son 3 agachadas mientras se gira)");
                }
            }
            swap(c, changed, "entities.borrowed.weight", 1.1, 0.5);
            swap(c, changed, "structures.abel-statue.weight", 0.0, 1.0);
            swap(c, changed, "structures.prooferia-house.weight", 2.0, 3.5);
            swap(c, changed, "structures.prooferia-house.min-stage", 3, 2);
            swap(c, changed, "structures.prooferia-house.global-cooldown-seconds", 3600, 1800);
            swap(c, changed, "structures.abel-path.weight", 1.4, 3.0);
            swap(c, changed, "structures.abel-path.min-stage", 3, 2);
            // la historia se muda a Valsequillo (La Barrera, el Barranco de San Miguel, la mina de Los Llanetes)
            String notice = c.getString("lore.fiction-notice", "");
            if (notice.startsWith("LASTSEEN es ficción.") && notice.contains("Crespo")) {
                c.set("lore.fiction-notice", null);
                changed.add("lore.fiction-notice: aviso nuevo (Valsequillo)");
            }
            if (List.of("CRESPO", "de memoria", "", "no es la real").equals(c.getStringList("structures.abel-gallery.entrance-sign-lines"))) {
                c.set("structures.abel-gallery.entrance-sign-lines", null);
                changed.add("structures.abel-gallery.entrance-sign-lines: LOS LLANETES / de memoria");
            }
        }

        // v12 (1.4.3, revisión): el recorte es de Canarias7 (fijo; ya no hay periódico configurable) y el
        // aviso de ficción lo dice. Solo se cambia el aviso si seguía siendo el de serie.
        if (fromVersion < 12) {
            if (c.isSet("lore.newspaper-name")) {
                c.set("lore.newspaper-name", null);
                changed.add("lore.newspaper-name (retirado: el recorte es de Canarias7)");
            }
            String notice = c.getString("lore.fiction-notice", "");
            if (notice.startsWith("LASTSEEN es ficción.") && !notice.contains("Canarias7")
                    && (notice.contains("Valsequillo") || notice.contains("Crespo") || notice.contains("barranco"))) {
                c.set("lore.fiction-notice", null);
                changed.add("lore.fiction-notice: aviso nuevo (el recorte de Canarias7 es inventado)");
            }
        }

        // v13 (1.4.4): el Invitado Largo se llama por su nombre, la Tibicena. Se MUEVE su sección
        // (entities.long-guest -> entities.tibicena) con todo lo que tenga, tocado o no, y se cambian
        // las referencias sueltas (lista de peligrosos, zumbido, cadenas).
        if (fromVersion < 13) {
            org.bukkit.configuration.ConfigurationSection old = c.getConfigurationSection("entities.long-guest");
            if (old != null) {
                for (java.util.Map.Entry<String, Object> e : old.getValues(true).entrySet()) {
                    if (e.getValue() instanceof org.bukkit.configuration.ConfigurationSection) continue;
                    c.set("entities.tibicena." + e.getKey(), e.getValue());
                }
                c.set("entities.long-guest", null);
                changed.add("entities.long-guest -> entities.tibicena (todo lo que tenías se conserva)");
            }
            java.util.List<String> danger = c.getStringList("stage-scaling.dangerous");
            if (danger.contains("long-guest")) {
                java.util.List<String> nd = new java.util.ArrayList<>();
                for (String d : danger) nd.add(d.equals("long-guest") ? "tibicena" : d);
                c.set("stage-scaling.dangerous", nd);
                changed.add("stage-scaling.dangerous: long-guest -> tibicena");
            }
            if (c.isSet("chase-drone.entities.long-guest")) {
                c.set("chase-drone.entities.tibicena", c.get("chase-drone.entities.long-guest"));
                c.set("chase-drone.entities.long-guest", null);
                changed.add("chase-drone.entities.long-guest -> tibicena");
            }
            for (String chainsPath : List.of("chains.links")) {
                List<java.util.Map<?, ?>> chains = c.getMapList(chainsPath);
                if (chains.isEmpty()) continue;
                List<java.util.Map<String, Object>> nc = new java.util.ArrayList<>();
                boolean touched = false;
                for (java.util.Map<?, ?> m : chains) {
                    java.util.Map<String, Object> copy = new java.util.LinkedHashMap<>();
                    for (java.util.Map.Entry<?, ?> e : m.entrySet()) {
                        Object v = e.getValue();
                        if (v instanceof String str && str.startsWith("long-guest")) {
                            v = "tibicena" + str.substring("long-guest".length());
                            touched = true;
                        }
                        copy.put(String.valueOf(e.getKey()), v);
                    }
                    nc.add(copy);
                }
                if (touched) {
                    c.set(chainsPath, nc);
                    changed.add(chainsPath + ": long-guest -> tibicena");
                }
            }
        }

        // v14 (1.5): fuera las opciones que ya no hacían nada, y el nuevo equilibrio (más cosas que se
        // ven, menos mensajes falsos). Solo se cambia lo que siga con el valor de serie de 1.4.4.
        if (fromVersion < 14) {
            for (String dead : List.of("anomalies.abel-clue.victim-name", "entities.theprooferia.hunt.path-speed-multiplier")) {
                if (c.isSet(dead)) {
                    c.set(dead, null);
                    changed.add(dead + " (retirada: no hacía nada)");
                }
            }
            for (Object[] w : V14) swap(c, changed, (String) w[0], (Number) w[1], (Number) w[2]);
        }

        c.set("config-version", CURRENT);
        c.options().copyDefaults(true); // añade las secciones nuevas (long-guest, archive, chains...)
        return new Outcome(changed, kept);
    }

    /**
     * 1.4.4: la Tibicena se llamaba long-guest en la config. Los pasos viejos comparan con los valores
     * de serie de AHORA, que ya están en entities.tibicena: aquí se traduce la ruta (luego v13 la mueve).
     */
    static String nowKey(String key) {
        return key.startsWith("entities.long-guest.") ? "entities.tibicena." + key.substring("entities.long-guest.".length()) : key;
    }

    private static boolean same(Object a, Object b) {
        if (a instanceof Number || b instanceof Number) return sameNumber(a, b);
        if (a instanceof List<?> x && b instanceof List<?> y) return x.equals(y);
        return a != null && a.equals(b);
    }

    /** Cambia {@code path} de {@code from} a {@code to} solo si sigue con el valor de serie antiguo. */
    private static void swap(org.bukkit.configuration.file.FileConfiguration c, List<String> changed, String path, Number from, Number to) {
        if (c.isSet(path) && sameNumber(c.get(path), from)) {
            c.set(path, to);
            changed.add(path + ": " + from + " -> " + to);
        }
    }

    private static boolean sameNumber(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) return Math.abs(x.doubleValue() - y.doubleValue()) < 1.0E-9;
        return a != null && a.equals(b);
    }
}
