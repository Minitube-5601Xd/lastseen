package me.josema.horror.events;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Encounter;
import me.josema.horror.encounter.Timeline;
import me.josema.horror.encounter.anomaly.BlockAnomaly;
import me.josema.horror.lore.Lore;
import me.josema.horror.utils.LocationUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Chest;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Cosas que no "eligen" a un jugador sino que reaccionan a lo que pasa:
 * la lista de servidores, el chat, los comandos, las muertes, dormir, su cofre.
 */
public final class PassiveEvents implements Listener {

    private final Main plugin;
    private long lastChatReply;
    private final Map<UUID, Long> lastMention = new HashMap<>();

    public PassiveEvents(Main plugin) {
        this.plugin = plugin;
    }

    private FileConfiguration cfg() { return plugin.getConfig(); }

    private boolean on(String path) { return cfg().getBoolean("passive." + path + ".enabled", true) && plugin.events().isEnabled(); }

    // ------------------------------------------------------------------
    //  Lista de servidores: un jugador de más
    // ------------------------------------------------------------------

    @EventHandler
    public void onPing(PaperServerListPingEvent e) {
        if (!on("server-list")) return;
        if (plugin.story().presence < cfg().getDouble("passive.server-list.min-presence", 20)) return;
        if (ThreadLocalRandom.current().nextDouble() > cfg().getDouble("passive.server-list.chance", 0.25)) return;
        String name = plugin.lore().prooName();
        if (Bukkit.getPlayerExact(name) != null || e.shouldHidePlayers()) return;
        UUID fake = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
        e.getListedPlayers().add(new PaperServerListPingEvent.ListedPlayerInfo(name, fake));
        if (cfg().getBoolean("passive.server-list.add-to-count", true)) e.setNumPlayers(e.getNumPlayers() + 1);
    }

    // ------------------------------------------------------------------
    //  Chat: si le nombras, se entera. A veces contesta.
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).toLowerCase(Locale.ROOT);
        UUID id = e.getPlayer().getUniqueId();
        // Todo lo que toca estado se hace en el hilo principal.
        Bukkit.getScheduler().runTask(plugin, () -> handleChat(id, text));
    }

    private final java.util.Map<UUID, Long> lastAbelReply = new java.util.HashMap<>();

    /**
     * 1.4.1 — Huevo de pascua. La brújula del barril "no apuntaba a ningún sitio". Si a una brújula
     * le pones de nombre "Abel" (yunque) y la coges en la mano, apunta a la cámara sellada de la
     * galería (o a la habitación de abajo si aún no hay galería): el único sitio al que no se puede
     * entrar. Solo cambia esa brújula; no se anuncia en ningún sitio.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHoldCompass(org.bukkit.event.player.PlayerItemHeldEvent e) {
        if (!cfg().getBoolean("passive.abel-compass", true)) return;
        Player p = e.getPlayer();
        org.bukkit.inventory.ItemStack it = p.getInventory().getItem(e.getNewSlot());
        if (it == null || it.getType() != org.bukkit.Material.COMPASS) return;
        if (!(it.getItemMeta() instanceof org.bukkit.inventory.meta.CompassMeta cm) || !cm.hasDisplayName()) return;
        String name = PlainTextComponentSerializer.plainText().serialize(cm.displayName()).trim();
        if (!name.equalsIgnoreCase(plugin.wiki().cast("missing", "Abel"))) return;
        var st = plugin.story();
        Location target = st.galleryChamber != null ? st.galleryChamber : st.hiddenRoom;
        if (target == null || target.getWorld() != p.getWorld()) return;
        if (cm.hasLodestone() && target.equals(cm.getLodestone())) return;
        cm.setLodestone(target);
        cm.setLodestoneTracked(false);
        it.setItemMeta(cm);
        if (st.record(p.getUniqueId()).seen.merge("abel-compass", 1, Integer::sum) == 1) {
            st.markDirty();
            p.sendMessage(Component.text("[Server] posición anterior encontrada", net.kyori.adventure.text.format.NamedTextColor.GRAY));
        }
    }

    /** La habitación de abajo: abrir el barril cuenta (para la historia) y a él no le gusta. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpenHidden(org.bukkit.event.inventory.InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        if (!(e.getInventory().getHolder() instanceof org.bukkit.block.Barrel barrel)) return;
        Location room = plugin.story().hiddenRoom;
        if (room == null || room.getWorld() != barrel.getWorld() || room.distanceSquared(barrel.getLocation()) > 36) return;
        var st = plugin.story();
        st.storyFlags.add("hidden-room");
        boolean first = st.record(p.getUniqueId()).seen.merge("hidden-room", 1, Integer::sum) == 1;
        st.markDirty();
        st.addPresence(cfg().getDouble("entities.theprooferia.grudge.hidden-room-presence", 3.0));
        if (first && !p.getName().equalsIgnoreCase(plugin.lore().prooName())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) p.sendMessage(plugin.lore().chat(plugin.lore().prooName(),
                        plugin.lore().line("entities.theprooferia.lines.hidden-room", p, "no bajes aqui")));
            }, 50L);
        }
    }

    private void handleChat(UUID id, String text) {
        Player p = Bukkit.getPlayer(id);
        if (p == null || !plugin.events().isEnabled()) return;
        long now = System.currentTimeMillis();
        plugin.tibicenaFriend().onChat(p, text);
        String proo = plugin.lore().prooName().toLowerCase(Locale.ROOT);
        boolean mention = text.contains("proo") || text.contains(proo);
        if (mention && now - lastMention.getOrDefault(id, 0L) > 600_000L) {
            lastMention.put(id, now);
            plugin.story().addPresence(cfg().getDouble("theprooferia-presence.per-mention", 0.8));
            plugin.story().record(id).attention += 1;
        }
        // 1.4 — Lo primero que pasó en la copia recuperada: alguien escribe y debajo aparece "Abel: no".
        // Solo lo ve quien escribió, rara vez, y como mucho unas pocas veces por jugador.
        if (cfg().getBoolean("passive.abel-reply.enabled", true)) {
            var rec = plugin.story().record(id);
            int times = rec.seen.getOrDefault("abel-no", 0);
            if (times < cfg().getInt("passive.abel-reply.max-per-player", 2)
                    && now - lastAbelReply.getOrDefault(id, 0L) > cfg().getLong("passive.abel-reply.cooldown-seconds", 3600) * 1000L
                    && ThreadLocalRandom.current().nextDouble() < cfg().getDouble("passive.abel-reply.chance", 0.04)) {
                lastAbelReply.put(id, now);
                rec.seen.merge("abel-no", 1, Integer::sum);
                plugin.story().markDirty();
                String abel = plugin.wiki().cast("missing", "Abel");
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline()) p.sendMessage(plugin.lore().chat(abel, "no"));
                }, 8L);
            }
        }
        if (!on("chat-replies")) return;
        if (plugin.story().presence < cfg().getDouble("passive.chat-replies.min-presence", 30)) return;
        if (plugin.stages().stageOf(p) < cfg().getInt("passive.chat-replies.min-stage", 4)) return;
        if (now - lastChatReply < cfg().getLong("passive.chat-replies.cooldown-seconds", 1800) * 1000L) return;
        if (Bukkit.getPlayerExact(plugin.lore().prooName()) != null) return;
        double chance = cfg().getDouble("passive.chat-replies.chance", 0.08) * (mention ? 3 : 1);
        if (ThreadLocalRandom.current().nextDouble() > chance) return;

        String reply = null;
        ConfigurationSection replies = cfg().getConfigurationSection("passive.chat-replies.replies");
        if (replies != null) {
            for (String keyword : replies.getKeys(false)) {
                if (text.contains(keyword.toLowerCase(Locale.ROOT))) {
                    reply = Lore.any(replies.getStringList(keyword));
                    break;
                }
            }
        }
        if (reply == null) {
            if (!mention) return; // sin palabra clave solo contesta si le nombran
            reply = Lore.any(cfg().getStringList("passive.chat-replies.when-named"));
            if (reply == null) reply = "...";
        }
        lastChatReply = now;
        Component line = plugin.lore().chat(plugin.lore().prooName(), reply);
        int delay = LocationUtils.randomBetween(60, 200);
        boolean all = cfg().getBoolean("passive.chat-replies.broadcast", true);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (all) Bukkit.getServer().sendMessage(line);
            else if (p.isOnline()) p.sendMessage(line);
        }, delay);
    }

    // ------------------------------------------------------------------
    //  "/tp THEPROOFERIA" -> el comando falla normal. Más tarde: "no puedo salir".
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!on("teleport-echo")) return;
        String msg = e.getMessage().toLowerCase(Locale.ROOT);
        if (!(msg.startsWith("/tp ") || msg.startsWith("/teleport ") || msg.startsWith("/minecraft:tp "))) return;
        if (!msg.contains("proo")) return;
        Player p = e.getPlayer();
        plugin.story().addPresence(1.0);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            p.sendMessage(plugin.lore().chat(plugin.lore().prooName(),
                    plugin.lore().line("passive.teleport-echo.lines", p, "no puedo salir")));
        }, LocationUtils.randomBetween(cfg().getInt("passive.teleport-echo.min-delay-ticks", 600),
                cfg().getInt("passive.teleport-echo.max-delay-ticks", 1800)));
    }

    // ------------------------------------------------------------------
    //  Al despertar: la puerta está abierta
    // ------------------------------------------------------------------

    @EventHandler
    public void onWake(PlayerBedLeaveEvent e) {
        if (!on("morning-door")) return;
        Player p = e.getPlayer();
        if (!plugin.events().activeIn(p.getWorld())) return;
        if (plugin.stages().stageOf(p) < cfg().getInt("passive.morning-door.min-stage", 3)) return;
        if (ThreadLocalRandom.current().nextDouble() > cfg().getDouble("passive.morning-door.chance", 0.08)) return;
        Encounter enc = plugin.encounters().get("block-anomaly");
        if (!(enc instanceof BlockAnomaly ba)) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) plugin.debug("puerta al despertar: " + ba.doorAfterSleep(p, cfg().getInt("passive.morning-door.seconds", 40)).message());
        }, 10L);
    }

    // ------------------------------------------------------------------
    //  Muertes durante la cacería
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        PlayerData d = plugin.dataOf(p);
        if (plugin.worldEvents().isNight(p.getWorld())) plugin.story().addPresence(0.3);
        if (System.currentTimeMillis() - d.lastHunterHit > 3000) return;
        d.lastHunterHit = 0;
        String path = switch (d.lastHunter) {
            case "tibicena" -> "entities.tibicena.hostile.death-messages";
            case "stand-in" -> "entities.stand-in.hostile.death-messages";
            case "below-one" -> "entities.below-one.hostile.death-messages";
            case "borrowed" -> "entities.borrowed.reveal.hostile.death-messages";
            default -> "entities.theprooferia.hunt.death-messages";
        };
        List<String> msgs = cfg().getStringList(path);
        if (!msgs.isEmpty()) e.deathMessage(plugin.lore().custom(Lore.any(msgs).replace("{proo}", plugin.lore().prooName()), p.getName()));
        plugin.story().addPresence(2.0);
    }

    // ------------------------------------------------------------------
    //  Su cofre: si le devuelves sus cosas...
    // ------------------------------------------------------------------

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        StoryStore s = plugin.story();
        if (s.prooChest == null || !(e.getPlayer() instanceof Player p)) return;
        if (!(e.getInventory().getHolder() instanceof Chest chest)) return;
        Location l = chest.getLocation();
        if (l.getWorld() != s.prooChest.getWorld() || l.getBlockX() != s.prooChest.getBlockX()
                || l.getBlockY() != s.prooChest.getBlockY() || l.getBlockZ() != s.prooChest.getBlockZ()) return;
        long gap = cfg().getLong("entities.theprooferia.offerings.chest-cooldown-hours", 24) * 3_600_000L;
        if (System.currentTimeMillis() - s.lastOffering < gap) return;

        Inventory inv = e.getInventory();
        Set<Material> present = new LinkedHashSet<>();
        for (ItemStack it : inv.getContents()) {
            if (it != null && plugin.lore().isLostItem(it.getType())) present.add(it.getType());
        }
        int needed = cfg().getInt("entities.theprooferia.offerings.required-distinct", 3);
        if (present.size() < needed) return;
        for (Material m : present) inv.removeItem(new ItemStack(m, 1));
        s.offeringsAccepted++;
        s.lastOffering = System.currentTimeMillis();
        s.addPresence(-cfg().getDouble("entities.theprooferia.offerings.chest-presence-reduction", 60));
        s.markDirty();

        List<String> script = cfg().getStringList("entities.theprooferia.offerings.chest-script");
        if (script.isEmpty()) script = List.of("...", "ya esta", "ya puedo salir?");
        Timeline t = new Timeline("offering", p);
        int at = 40;
        for (String line : script) {
            Component c = plugin.lore().chat(plugin.lore().prooName(), line);
            t.at(at, () -> {
                for (Player o : p.getWorld().getPlayers()) o.sendMessage(c);
            });
            at += 80;
        }
        Component bye = plugin.lore().leave(plugin.lore().prooName());
        t.at(at + 60, () -> {
            for (Player o : p.getWorld().getPlayers()) o.sendMessage(bye);
        });
        plugin.sessions().add(t);
    }

    // ------------------------------------------------------------------
    //  Rencor: romper o llevarse cosas de su casa
    // ------------------------------------------------------------------

    private boolean hisPlace(Location l) {
        return plugin.structures().isInsideKind(l, 1, "prooferia-house");
    }

    private void grudge(Player p, String why) {
        if (!plugin.story().hasFlag(p.getUniqueId(), "proo-grudge")) {
            plugin.story().addPresence(cfg().getDouble("entities.theprooferia.grudge.presence", 2.0));
            plugin.debug("rencor de THEPROOFERIA contra " + p.getName() + ": " + why);
            // Un rato después, se queja (como lo hacía de verdad).
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) p.sendMessage(plugin.lore().chat(plugin.lore().prooName(),
                        plugin.lore().line("entities.theprooferia.lines.grudge", p, "otra vez no")));
            }, LocationUtils.randomBetween(400, 1600));
        }
        plugin.story().flag(p.getUniqueId(), "proo-grudge",
                System.currentTimeMillis() + cfg().getLong("entities.theprooferia.grudge.hours", 24) * 3_600_000L);
        plugin.encounters().fire(p, "proo-grudge");
        if (plugin.story().storyFlags.add("grudge")) plugin.story().markDirty();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(org.bukkit.event.block.BlockBreakEvent e) {
        if (hisPlace(e.getBlock().getLocation())) grudge(e.getPlayer(), "rompió un bloque");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTake(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!(e.getInventory().getHolder() instanceof Chest chest)) return;
        if (e.getClickedInventory() != e.getInventory()) return; // solo si saca del cofre
        if (e.getCurrentItem() == null || e.getCurrentItem().getType().isAir()) return;
        if (hisPlace(chest.getLocation())) grudge(p, "se llevó " + e.getCurrentItem().getType());
    }

    // ------------------------------------------------------------------
    //  El diario del atril: mismo atril, distinto libro para cada lector
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onLectern(org.bukkit.event.player.PlayerInteractEvent e) {
        if (e.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (!plugin.archive().isDiary(e.getClickedBlock().getLocation())) {
            // 1.4.2: los atriles de la casa de Abel y del puesto
            org.bukkit.inventory.ItemStack doc = plugin.archive().lecternBook(e.getClickedBlock().getLocation());
            if (doc == null) return;
            e.setCancelled(true);
            p.openBook(doc);
            return;
        }
        e.setCancelled(true);
        p.openBook(plugin.archive().diaryFor(p));
        plugin.encounters().fire(p, "archive-read");
        plugin.story().log(p.getUniqueId(), "diario", "leído");
    }

    // ------------------------------------------------------------------
    //  Restaurar cambios del cliente
    // ------------------------------------------------------------------

    public void tickCompasses(long now) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.peekData(p.getUniqueId());
            if (d != null && d.compassResetAt > 0 && now > d.compassResetAt) {
                p.setCompassTarget(p.getWorld().getSpawnLocation());
                d.compassResetAt = 0;
            }
        }
    }

    public void resetClient(Player p) {
        PlayerData d = plugin.peekData(p.getUniqueId());
        if (d == null) return;
        if (d.playerTimeAltered) p.resetPlayerTime();
        if (d.playerWeatherAltered) p.resetPlayerWeather();
        if (d.compassResetAt > 0) p.setCompassTarget(p.getWorld().getSpawnLocation());
        d.playerTimeAltered = false;
        d.playerWeatherAltered = false;
        d.compassResetAt = 0;
    }

    public void resetAllClients() {
        for (Player p : Bukkit.getOnlinePlayers()) resetClient(p);
    }
}
