package me.josema.horror;

import me.josema.horror.commands.LastSeenCommand;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.EncounterRegistry;
import me.josema.horror.encounter.SessionRunner;
import me.josema.horror.encounter.anomaly.BlockAnomaly;
import me.josema.horror.encounter.anomaly.ChatAnomaly;
import me.josema.horror.encounter.anomaly.SoundAnomalies;
import me.josema.horror.encounter.anomaly.WorldAnomalies;
import me.josema.horror.encounter.entity.Absent;
import me.josema.horror.encounter.entity.BelowOne;
import me.josema.horror.encounter.entity.LastResident;
import me.josema.horror.encounter.entity.Tibicena;
import me.josema.horror.encounter.entity.Prooferia;
import me.josema.horror.encounter.entity.Rerun;
import me.josema.horror.encounter.entity.StandIn;
import me.josema.horror.encounter.entity.Tenant;
import me.josema.horror.encounter.entity.Watcher;
import me.josema.horror.events.PassiveEvents;
import me.josema.horror.events.PlayerEvents;
import me.josema.horror.events.WorldEvents;
import me.josema.horror.lore.Archive;
import me.josema.horror.lore.Lore;
import me.josema.horror.puppet.PuppetManager;
import me.josema.horror.systems.AmbientSystem;
import me.josema.horror.systems.Breadcrumbs;
import me.josema.horror.systems.EventSystem;
import me.josema.horror.systems.SanitySystem;
import me.josema.horror.systems.StageSystem;
import me.josema.horror.world.StructureSystem;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * LASTSEEN. Punto de entrada: solo cablea piezas, la lógica vive en los sistemas.
 */
public final class Main extends JavaPlugin {

    // Solo se toca desde el hilo principal.
    private final Map<UUID, PlayerData> players = new HashMap<>();
    private boolean debug;

    private StoryStore story;
    private WorldEvents worldEvents;
    private SanitySystem sanity;
    private StageSystem stages;
    private AmbientSystem ambient;
    private me.josema.horror.systems.Drone drone;
    private me.josema.horror.encounter.entity.TibicenaFriend tibicenaFriend;
    private Lore lore;
    private me.josema.horror.lore.StoryWiki wiki;
    private me.josema.horror.systems.Director director;
    private Archive archive;
    private SessionRunner sessions;
    private PuppetManager puppets;
    private EncounterRegistry encounters;
    private StructureSystem structures;
    private me.josema.horror.world.BuildGuard guard;
    private Breadcrumbs breadcrumbs;
    private PassiveEvents passive;
    private EventSystem events;
    private me.josema.horror.systems.ResourcePack pack;
    private me.josema.horror.systems.MusicSystem music;
    private me.josema.horror.lore.Notebook notebook;
    private me.josema.horror.world.Dungeon dungeon;
    private me.josema.horror.encounter.anomaly.Presence.HomeWatch homeWatch;

    /** 1.5: el resource pack (sonidos, fuente, modelos) y su plan B. */
    public me.josema.horror.systems.ResourcePack pack() { return pack; }
    public me.josema.horror.systems.MusicSystem music() { return music; }
    public me.josema.horror.lore.Notebook notebook() { return notebook; }
    public me.josema.horror.world.Dungeon dungeon() { return dungeon; }

    @Override
    public void onEnable() {
        migrateLegacyFolder();
        saveDefaultConfig();
        me.josema.horror.systems.ConfigMigrator.migrate(this);
        getConfig().options().copyDefaults(true);

        story = new StoryStore(this);
        story.load();
        worldEvents = new WorldEvents(this);
        sanity = new SanitySystem(this, worldEvents);
        stages = new StageSystem(this);
        ambient = new AmbientSystem(this);
        drone = new me.josema.horror.systems.Drone(this);
        pack = new me.josema.horror.systems.ResourcePack(this);
        getServer().getPluginManager().registerEvents(pack, this);
        music = new me.josema.horror.systems.MusicSystem(this);
        tibicenaFriend = new me.josema.horror.encounter.entity.TibicenaFriend(this);
        getServer().getPluginManager().registerEvents(tibicenaFriend, this);
        lore = new Lore(this);
        wiki = new me.josema.horror.lore.StoryWiki(this);
        archive = new Archive(this);
        photos = new me.josema.horror.lore.Photos(this);
        getServer().getPluginManager().registerEvents(photos, this);
        getServer().getScheduler().runTask(this, photos::restore);   // con los mundos ya cargados
        sessions = new SessionRunner(this);
        puppets = new PuppetManager(this);
        guard = new me.josema.horror.world.BuildGuard(this);
        guard.load();
        structures = new StructureSystem(this);
        keeper = new me.josema.horror.world.Keeper(this);
        keeper.start();
        camera = new me.josema.horror.world.Camera(this);
        getServer().getPluginManager().registerEvents(camera, this);
        structures.load();
        breadcrumbs = new Breadcrumbs(this);
        passive = new PassiveEvents(this);
        events = new EventSystem(this, worldEvents, sanity);
        director = new me.josema.horror.systems.Director(this);

        encounters = new EncounterRegistry(this);
        registerEncounters();

        loadConfigIntoSystems();

        var pm = getServer().getPluginManager();
        pm.registerEvents(new PlayerEvents(this), this);
        pm.registerEvents(worldEvents, this);
        pm.registerEvents(puppets, this);
        pm.registerEvents(guard, this);
        // Guardado periódico de las columnas tocadas (solo si ha cambiado algo).
        getServer().getScheduler().runTaskTimer(this, guard::save, 20L * 300, 20L * 300);
        // 1.3: el Refugio de Reconexión ya no forma parte de la historia. Se retiran los que
        // existan (solo los bloques que siguen como los dejó LASTSEEN; lo que tocó un jugador, se queda).
        if (getConfig().getBoolean("structures.remove-reconnect-rooms", true)) {
            getServer().getScheduler().runTaskLater(this, () -> {
                StructureSystem.Cleanup c = structures.cleanup("reconnect-room");
                if (c.structures() > 0) getLogger().info("Refugios de Reconexión retirados: " + c.structures()
                        + " (" + c.restored() + " bloques restaurados, " + c.keptChanged() + " respetados por cambios de jugadores)");
            }, 100L);
        }
        pm.registerEvents(passive, this);

        PluginCommand cmd = getCommand("lastseen");
        if (cmd != null) {
            LastSeenCommand handler = new LastSeenCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        } else {
            getLogger().severe("El comando /lastseen no está en plugin.yml.");
        }

        // Por si el plugin se carga con jugadores ya conectados (/reload).
        for (Player p : getServer().getOnlinePlayers()) dataOf(p);

        int swept = puppets.sweep();
        if (swept > 0) getLogger().info("Eliminadas " + swept + " figuras huérfanas de una sesión anterior.");

        sessions.start();
        breadcrumbs.start();
        events.start();
        music.start();
        notebook = new me.josema.horror.lore.Notebook(this);
        pm.registerEvents(notebook, this);
        dungeon = new me.josema.horror.world.Dungeon(this);
        pm.registerEvents(dungeon, this);
        homeWatch = new me.josema.horror.encounter.anomaly.Presence.HomeWatch(this);
        homeWatch.start();
        getLogger().info("LASTSEEN cargado. " + encounters.all().size() + " encuentros registrados.");
    }

    private void registerEncounters() {
        // Sonido
        encounters.register(new SoundAnomalies.Footsteps(this));
        encounters.register(new SoundAnomalies.DistantDoor(this));
        encounters.register(new SoundAnomalies.CaveWhisper(this));
        encounters.register(new SoundAnomalies.DistantMining(this));
        encounters.register(new SoundAnomalies.Silence(this));
        encounters.register(new SoundAnomalies.PlayerNoises(this));
        encounters.register(new SoundAnomalies.Distortion(this));
        // Chat / servidor
        for (ChatAnomaly.Kind k : ChatAnomaly.Kind.values()) encounters.register(new ChatAnomaly(this, k));
        // Mundo (solo en el cliente)
        encounters.register(new BlockAnomaly(this));
        encounters.register(new WorldAnomalies.LoneTorch(this));
        encounters.register(new WorldAnomalies.LostTime(this));
        encounters.register(new WorldAnomalies.CompassDrift(this));
        encounters.register(new WorldAnomalies.SignShift(this));
        // 1.5: lo que pasa delante de ti (y en tu casa)
        encounters.register(new me.josema.horror.encounter.anomaly.Presence.Poltergeist(this));
        encounters.register(new me.josema.horror.encounter.anomaly.Presence.Blackout(this));
        encounters.register(new me.josema.horror.encounter.anomaly.Presence.Corruption(this));
        encounters.register(new me.josema.horror.encounter.anomaly.Presence.HomeVisit(this));
        // Entidades
        encounters.register(new Watcher(this));
        encounters.register(new StandIn(this));
        encounters.register(new BelowOne(this));
        encounters.register(new LastResident(this));
        encounters.register(new Absent(this));
        encounters.register(new me.josema.horror.encounter.entity.Borrowed(this));
        encounters.register(new Prooferia(this));
        encounters.register(new Tibicena(this));
        encounters.register(new me.josema.horror.encounter.anomaly.AbelClues(this));
        // Estructuras (modifican el mundo, con registro para deshacer)
        structures.registerEncounters(encounters);
    }

    /** Si existía la carpeta del antiguo plugin NULL, guarda su config como referencia. */
    private void migrateLegacyFolder() {
        try {
            File legacy = new File(getDataFolder().getParentFile(), "NULL");
            File legacyCfg = new File(legacy, "config.yml");
            File target = new File(getDataFolder(), "legacy-null-config.yml");
            if (legacyCfg.isFile() && !target.exists()) {
                getDataFolder().mkdirs();
                Files.copy(legacyCfg.toPath(), target.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
                getLogger().info("Encontrada la config del antiguo NULL: copiada a LASTSEEN/legacy-null-config.yml "
                        + "(solo como referencia; la nueva config es más completa). Puedes borrar plugins/NULL.");
            }
        } catch (IOException ex) {
            getLogger().warning("No se pudo revisar la carpeta antigua de NULL: " + ex.getMessage());
        }
    }

    @Override
    public void onDisable() {
        if (events != null) events.stop();
        if (music != null) music.stop();
        if (dungeon != null) dungeon.shutdown();
        if (keeper != null) keeper.stop();
        if (breadcrumbs != null) breadcrumbs.stop();
        if (sessions != null) {
            sessions.cancelAll();   // restaura bloques falsos, quita figuras, resetea tiempos
            sessions.stop();
        }
        if (puppets != null) puppets.removeAll();
        if (passive != null) passive.resetAllClients();
        if (structures != null) structures.save();
        if (guard != null) guard.save();
        if (story != null) story.save();
        getServer().getScheduler().cancelTasks(this);
        for (PlayerData d : players.values()) d.cancelTasks();
        players.clear();
        getLogger().info("LASTSEEN descargado.");
    }

    /** Recarga config.yml y reinicia las tareas. */
    public void reloadSystems() {
        reloadConfig();
        getConfig().options().copyDefaults(true);
        loadConfigIntoSystems();
        events.start();
        breadcrumbs.start();
    }

    private void loadConfigIntoSystems() {
        debug = getConfig().getBoolean("debug", false);
        if (wiki != null) wiki.reload();   // 1.4.2: la novela se vuelve a leer (reparto, copia del admin)
        sanity.reload();
        stages.reload();
        ambient.reload();
        events.reload();
    }

    /** Datos del jugador; se crean la primera vez que se piden. */
    public PlayerData dataOf(Player p) {
        return players.computeIfAbsent(p.getUniqueId(), id ->
                new PlayerData(id, sanity.startValue(), System.currentTimeMillis() + events.joinGraceMillis()));
    }

    public PlayerData peekData(UUID id) { return players.get(id); }

    /** Limpia los datos temporales de un jugador (salida del servidor). */
    public void removeData(Player p) {
        PlayerData d = players.remove(p.getUniqueId());
        if (d != null) d.cancelTasks();
    }

    public int trackedPlayers() { return players.size(); }

    public boolean isDebug() { return debug; }
    public void setDebug(boolean value) { this.debug = value; }

    public void debug(String msg) {
        if (debug) getLogger().info("[debug] " + msg);
    }

    public StoryStore story() { return story; }
    public WorldEvents worldEvents() { return worldEvents; }
    public SanitySystem sanity() { return sanity; }
    public StageSystem stages() { return stages; }
    public AmbientSystem ambient() { return ambient; }
    public me.josema.horror.systems.Drone drone() { return drone; }
    public me.josema.horror.encounter.entity.TibicenaFriend tibicenaFriend() { return tibicenaFriend; }
    public Lore lore() { return lore; }
    public me.josema.horror.lore.StoryWiki wiki() { return wiki; }
    public me.josema.horror.systems.Director director() { return director; }
    public Archive archive() { return archive; }

    private me.josema.horror.lore.Photos photos;
    public me.josema.horror.lore.Photos photos() { return photos; }
    public SessionRunner sessions() { return sessions; }
    public PuppetManager puppets() { return puppets; }
    public EncounterRegistry encounters() { return encounters; }
    public StructureSystem structures() { return structures; }

    private me.josema.horror.world.Keeper keeper;
    public me.josema.horror.world.Keeper keeper() { return keeper; }

    private me.josema.horror.world.Camera camera;
    public me.josema.horror.world.Camera camera() { return camera; }
    public me.josema.horror.world.BuildGuard guard() { return guard; }
    public Breadcrumbs breadcrumbs() { return breadcrumbs; }
    public PassiveEvents passive() { return passive; }
    public EventSystem events() { return events; }
}
