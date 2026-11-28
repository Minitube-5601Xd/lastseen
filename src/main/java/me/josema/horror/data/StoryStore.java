package me.josema.horror.data;

import me.josema.horror.Main;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Memoria persistente de LASTSEEN (plugins/LASTSEEN/story.yml).
 * Guarda SOLO datos propios del plugin: nunca toca los datos reales de los jugadores.
 */
public final class StoryStore {

    /** Progreso de un jugador que sobrevive a reinicios. */
    public static final class PlayerRecord {
        public String lastName = "";
        /** Minutos jugados con LASTSEEN activo (sin contar AFK). */
        public double exposureMinutes;
        /** Etapa forzada por un admin (-1 = automática). */
        public int forcedStage = -1;
        /** Anomalías presenciadas (sube la etapa poco a poco). */
        public int witnessed;
        /** Cuánto "se ha fijado" THEPROOFERIA en este jugador. */
        public double attention;
        public long lastHunt;
        public long lastEcho;
        /** [1.3] Última cama conocida ("mundo,x,y,z"): las estructuras no se acercan ni con el jugador desconectado. */
        public String bed = "";
        public final Map<String, Integer> seen = new HashMap<>();
        /** Últimos encuentros ("hora|clave|detalle"), máx. 15. Solo para /lastseen debug. */
        public final java.util.List<String> history = new java.util.ArrayList<>();
        /** Marcas de cadena: clave -> hasta cuándo vale (ms). */
        public final Map<String, Long> flags = new HashMap<>();
    }

    /**
     * MEMORIA DE TESTIGOS. Lugares donde pasó algo que importa (no cada evento: solo
     * avistamientos reconocidos, visitas de THEPROOFERIA, estructuras, lecturas).
     * Marcas del mismo tipo a menos de 24 bloques se fusionan (count++). Máx. 80.
     */
    public static final class Mark {
        public String type;
        public String world;
        public int x, y, z;
        public long time;
        public UUID witness;
        public String witnessName = "";
        public int count = 1;

        public Location location() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x + 0.5, y, z + 0.5);
        }
    }

    private final Main plugin;
    private final File file;

    /** Presencia global de THEPROOFERIA (0-100). */
    public double presence;
    public int offeringsAccepted;
    public long lastOffering;
    public long lastLostSession;
    public int serverSessions;
    public Location prooHouse;
    public Location prooChest;
    public Location prooPen;
    public final Map<UUID, PlayerRecord> players = new HashMap<>();
    public final java.util.List<Mark> marks = new java.util.ArrayList<>();
    /** Atril con el diario de su casa (null = se usa el del corral, si lo hay). */
    public Location prooLectern;
    /** 1.4: los sitios de la desaparición de Abel. */
    public Location hiddenRoom;     // la habitación bajo la casa (posición de "victim")
    public Location statue;         // la estatua inacabada de la colina
    public Location pathEnd;        // donde termina el camino hacia el bosque (la caseta sin puerta)
    public Location gallery;        // la entrada de la galería de agua
    public Location galleryChamber; // el bloque de aire con la placa, bajo tierra
    /** Quién ha leído el diario, en orden (historia compartida). */
    public final java.util.List<String> diaryReaders = new java.util.ArrayList<>();
    /** Fragmentos de /lastseen story desbloqueados para todo el servidor. */
    public final java.util.Set<String> storyFlags = new java.util.LinkedHashSet<>();

    private boolean dirty;

    public StoryStore(Main plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "story.yml");
    }

    public void load() {
        players.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        presence = y.getDouble("presence", 0.0);
        offeringsAccepted = y.getInt("offerings-accepted", 0);
        lastOffering = y.getLong("last-offering", 0);
        lastLostSession = y.getLong("last-lost-session", 0);
        serverSessions = y.getInt("server-sessions", 0) + 1; // cada arranque es una "sesión"
        prooHouse = readLoc(y.getString("proo.house"));
        prooChest = readLoc(y.getString("proo.chest"));
        prooPen = readLoc(y.getString("proo.pen"));
        prooLectern = readLoc(y.getString("proo.lectern"));
        hiddenRoom = readLoc(y.getString("abel.hidden-room"));
        statue = readLoc(y.getString("abel.statue"));
        pathEnd = readLoc(y.getString("abel.path-end"));
        gallery = readLoc(y.getString("abel.gallery"));
        galleryChamber = readLoc(y.getString("abel.gallery-chamber"));
        diaryReaders.clear();
        diaryReaders.addAll(y.getStringList("diary-readers"));
        storyFlags.clear();
        storyFlags.addAll(y.getStringList("story-flags"));
        marks.clear();
        for (String raw : y.getStringList("memory")) {
            String[] f = raw.split(";", -1);
            if (f.length < 9) continue;
            try {
                Mark m = new Mark();
                m.type = f[0].equals("long-guest") ? "tibicena" : f[0];   // 1.4.4: nombre nuevo
                m.world = f[1];
                m.x = Integer.parseInt(f[2]);
                m.y = Integer.parseInt(f[3]);
                m.z = Integer.parseInt(f[4]);
                m.time = Long.parseLong(f[5]);
                m.witness = f[6].isEmpty() ? null : UUID.fromString(f[6]);
                m.witnessName = f[7];
                m.count = Integer.parseInt(f[8]);
                marks.add(m);
            } catch (IllegalArgumentException ignored) {
                // marca corrupta
            }
        }
        ConfigurationSection ps = y.getConfigurationSection("players");
        if (ps != null) {
            for (String key : ps.getKeys(false)) {
                try {
                    UUID id = UUID.fromString(key);
                    ConfigurationSection s = ps.getConfigurationSection(key);
                    if (s == null) continue;
                    PlayerRecord r = new PlayerRecord();
                    r.lastName = s.getString("name", "");
                    r.exposureMinutes = s.getDouble("exposure-minutes", 0);
                    r.forcedStage = s.getInt("forced-stage", -1);
                    r.witnessed = s.getInt("witnessed", 0);
                    r.attention = s.getDouble("attention", 0);
                    r.lastHunt = s.getLong("last-hunt", 0);
                    r.lastEcho = s.getLong("last-echo", 0);
                    r.bed = s.getString("bed", "");
                    r.history.addAll(s.getStringList("history"));
                    ConfigurationSection fl = s.getConfigurationSection("flags");
                    if (fl != null) for (String k : fl.getKeys(false)) r.flags.put(k, fl.getLong(k));
                    ConfigurationSection seen = s.getConfigurationSection("seen");
                    if (seen != null) {
                        for (String k : seen.getKeys(false))   // 1.4.4: long-guest -> tibicena
                            r.seen.merge(k.startsWith("long-guest") ? "tibicena" + k.substring(10) : k, seen.getInt(k), Integer::sum);
                    }
                    players.put(id, r);
                } catch (IllegalArgumentException ignored) {
                    // clave corrupta: se ignora
                }
            }
        }
        dirty = true;
    }

    public void save() {
        if (!dirty) return;
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(java.util.List.of(
                "LASTSEEN - memoria del servidor. No contiene datos reales de jugadores.",
                "Borrar este archivo (con el servidor apagado) reinicia la historia."));
        y.set("presence", round(presence));
        y.set("offerings-accepted", offeringsAccepted);
        y.set("last-offering", lastOffering);
        y.set("last-lost-session", lastLostSession);
        y.set("server-sessions", serverSessions);
        y.set("proo.house", writeLoc(prooHouse));
        y.set("proo.chest", writeLoc(prooChest));
        y.set("proo.pen", writeLoc(prooPen));
        y.set("proo.lectern", writeLoc(prooLectern));
        y.set("abel.hidden-room", writeLoc(hiddenRoom));
        y.set("abel.statue", writeLoc(statue));
        y.set("abel.path-end", writeLoc(pathEnd));
        y.set("abel.gallery", writeLoc(gallery));
        y.set("abel.gallery-chamber", writeLoc(galleryChamber));
        y.set("diary-readers", new java.util.ArrayList<>(diaryReaders));
        y.set("story-flags", new java.util.ArrayList<>(storyFlags));
        java.util.List<String> mem = new java.util.ArrayList<>();
        for (Mark m : marks) {
            mem.add(m.type + ";" + m.world + ";" + m.x + ";" + m.y + ";" + m.z + ";" + m.time + ";"
                    + (m.witness == null ? "" : m.witness) + ";" + m.witnessName.replace(";", "") + ";" + m.count);
        }
        y.set("memory", mem);
        for (Map.Entry<UUID, PlayerRecord> e : players.entrySet()) {
            String base = "players." + e.getKey() + ".";
            PlayerRecord r = e.getValue();
            y.set(base + "name", r.lastName);
            y.set(base + "exposure-minutes", round(r.exposureMinutes));
            y.set(base + "forced-stage", r.forcedStage);
            y.set(base + "witnessed", r.witnessed);
            y.set(base + "attention", round(r.attention));
            y.set(base + "last-hunt", r.lastHunt);
            y.set(base + "last-echo", r.lastEcho);
            if (!r.bed.isEmpty()) y.set(base + "bed", r.bed);
            for (Map.Entry<String, Integer> s : r.seen.entrySet()) y.set(base + "seen." + s.getKey(), s.getValue());
            y.set(base + "history", new java.util.ArrayList<>(r.history));
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Long> f : r.flags.entrySet()) {
                if (f.getValue() > now) y.set(base + "flags." + f.getKey(), f.getValue());
            }
        }
        try {
            if (file.getParentFile() != null && !file.getParentFile().exists()) file.getParentFile().mkdirs();
            y.save(file);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar story.yml: " + ex.getMessage());
        }
    }

    public void markDirty() { dirty = true; }

    /** Camas conocidas de todos los jugadores (también desconectados) en un mundo. */
    public java.util.List<org.bukkit.Location> knownBeds(org.bukkit.World w) {
        java.util.List<org.bukkit.Location> out = new java.util.ArrayList<>();
        for (PlayerRecord r : players.values()) {
            if (r.bed == null || r.bed.isEmpty()) continue;
            String[] p = r.bed.split(",");
            if (p.length != 4 || !p[0].equals(w.getName())) continue;
            try {
                out.add(new org.bukkit.Location(w, Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])));
            } catch (NumberFormatException ignored) {
                // dato corrupto
            }
        }
        return out;
    }

    public void rememberBed(org.bukkit.entity.Player p) {
        org.bukkit.Location b = p.getRespawnLocation();
        if (b == null || b.getWorld() == null) return;
        String s = b.getWorld().getName() + "," + b.getBlockX() + "," + b.getBlockY() + "," + b.getBlockZ();
        PlayerRecord r = record(p.getUniqueId());
        if (!s.equals(r.bed)) {
            r.bed = s;
            markDirty();
        }
    }

    public PlayerRecord record(UUID id) {
        dirty = true;
        return players.computeIfAbsent(id, k -> new PlayerRecord());
    }

    public void addPresence(double amount) {
        presence = Math.max(0.0, Math.min(100.0, presence + amount));
        dirty = true;
    }

    public void countSeen(UUID id, String key) {
        PlayerRecord r = record(id);
        r.seen.merge(key, 1, Integer::sum);
        r.witnessed++;
    }

    // ------------------------------------------------------------------
    //  Memoria de testigos
    // ------------------------------------------------------------------

    /** Recuerda que aquí pasó algo. Fusiona con una marca cercana del mismo tipo. */
    public Mark remember(String type, Location at, org.bukkit.entity.Player witness) {
        if (at == null || at.getWorld() == null) return null;
        dirty = true;
        long now = System.currentTimeMillis();
        for (Mark m : marks) {
            if (!m.type.equals(type) || !m.world.equals(at.getWorld().getName())) continue;
            double dx = m.x - at.getX(), dz = m.z - at.getZ();
            if (dx * dx + dz * dz < 24 * 24) {
                m.count++;
                m.time = now;
                if (witness != null) {
                    m.witness = witness.getUniqueId();
                    m.witnessName = witness.getName();
                }
                return m;
            }
        }
        Mark m = new Mark();
        m.type = type;
        m.world = at.getWorld().getName();
        m.x = at.getBlockX();
        m.y = at.getBlockY();
        m.z = at.getBlockZ();
        m.time = now;
        if (witness != null) {
            m.witness = witness.getUniqueId();
            m.witnessName = witness.getName();
        }
        marks.add(m);
        while (marks.size() > 80) {
            // se olvida la más antigua (salvo las de su casa, que no se olvidan)
            Mark oldest = null;
            for (Mark o : marks) if (!o.type.equals("proo-house") && (oldest == null || o.time < oldest.time)) oldest = o;
            if (oldest == null) break;
            marks.remove(oldest);
        }
        return m;
    }

    /** Marcas de un tipo (o de cualquiera si type es null) cerca de un punto. */
    public java.util.List<Mark> marksNear(String type, Location at, double radius) {
        java.util.List<Mark> out = new java.util.ArrayList<>();
        if (at == null || at.getWorld() == null) return out;
        double r2 = radius * radius;
        for (Mark m : marks) {
            if (type != null && !m.type.equals(type)) continue;
            if (!m.world.equals(at.getWorld().getName())) continue;
            double dx = m.x - at.getX(), dz = m.z - at.getZ();
            if (dx * dx + dz * dz <= r2) out.add(m);
        }
        return out;
    }

    /** Marcas presenciadas por OTRO jugador (pruebas de lo que les pasó a los demás). */
    public java.util.List<Mark> marksByOthers(UUID notWitness, String world) {
        java.util.List<Mark> out = new java.util.ArrayList<>();
        for (Mark m : marks) {
            if (m.witness == null || m.witness.equals(notWitness)) continue;
            if (world != null && !m.world.equals(world)) continue;
            out.add(m);
        }
        return out;
    }

    /** Anota un encuentro en el historial del jugador (máx. 15). */
    public void log(UUID id, String key, String detail) {
        PlayerRecord r = record(id);
        String when = new java.text.SimpleDateFormat("dd/MM HH:mm").format(new java.util.Date());
        r.history.add(when + "|" + key + "|" + (detail == null ? "" : detail.replace("|", "/")));
        while (r.history.size() > 15) r.history.remove(0);
    }

    public void flag(UUID id, String key, long untilMillis) {
        record(id).flags.put(key, untilMillis);
    }

    public boolean hasFlag(UUID id, String key) {
        Long until = record(id).flags.get(key);
        return until != null && until > System.currentTimeMillis();
    }

    private static double round(double v) { return Math.round(v * 100.0) / 100.0; }

    private static String writeLoc(Location l) {
        if (l == null || l.getWorld() == null) return null;
        return l.getWorld().getName() + ";" + l.getBlockX() + ";" + l.getBlockY() + ";" + l.getBlockZ();
    }

    private static Location readLoc(String s) {
        if (s == null || s.isEmpty()) return null;
        String[] p = s.split(";");
        if (p.length != 4) return null;
        World w = Bukkit.getWorld(p[0]);
        if (w == null) return null;
        try {
            return new Location(w, Integer.parseInt(p[1]) + 0.5, Integer.parseInt(p[2]), Integer.parseInt(p[3]) + 0.5);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
