package me.josema.horror.systems;

import me.josema.horror.Main;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * EL RESOURCE PACK (1.5). Nadie instala nada: al entrar, el servidor le pide al juego que se descargue
 * el pack de la URL configurada (una GitHub Release, por ejemplo) y el jugador solo tiene que aceptar.
 * No hace falta abrir puertos: el cliente lo descarga de GitHub, no del PC del servidor.
 *
 * <p>Todo tiene un plan B: si alguien rechaza el pack (o falla la descarga), oye los sonidos de
 * Minecraft de siempre, ve las figuras de bloques de siempre y el apagón es ceguera + oscuridad.
 * Nada se rompe sin el pack.
 *
 * <p>Lo que trae el pack (todo en su propio espacio de nombres {@code lastseen:}, sin tocar texturas
 * ni sonidos de Minecraft): los sonidos ({@link #sound}), la fuente con los glifos del apagón, el
 * visor de la cámara y los iconos de llamada/mensaje, y los modelos de la tibicena.
 */
public final class ResourcePack implements Listener {

    /** Glifos de la fuente {@code lastseen:ui}. */
    public static final String BLACKOUT = "", VIEWFINDER = "", PHONE = "", MESSAGE = "";
    public static final Key FONT = Key.key("lastseen", "ui");
    /** Identificador fijo del pack (para que el juego lo reemplace en vez de apilarlo). */
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("lastseen-resource-pack".getBytes(java.nio.charset.StandardCharsets.UTF_8));

    private final Main plugin;
    private final Set<UUID> loaded = new HashSet<>();

    public ResourcePack(Main plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection cfg() { return plugin.getConfig().getConfigurationSection("resource-pack"); }

    public boolean enabled() {
        ConfigurationSection c = cfg();
        if (c == null || !c.getBoolean("enabled", false)) return false;
        String url = c.getString("url", "").trim();
        return !url.isBlank() && !url.contains("<") && url.startsWith("http");   // la de ejemplo (<usuario>) no vale
    }

    /** ¿Este jugador tiene el pack cargado? (Para elegir sonido/modelo de pack o el plan B.) */
    public boolean has(Player p) {
        if (p == null) return false;
        if (cfg() != null && cfg().getBoolean("assume-loaded", false)) return true;   // pruebas: pack puesto a mano
        return loaded.contains(p.getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!enabled()) return;
        Player p = e.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> send(p), 30L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { loaded.remove(e.getPlayer().getUniqueId()); }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent e) {
        switch (e.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                loaded.add(e.getPlayer().getUniqueId());
                plugin.debug("pack: " + e.getPlayer().getName() + " lo tiene");
            }
            case DECLINED, FAILED_DOWNLOAD, FAILED_RELOAD, INVALID_URL, DISCARDED -> {
                loaded.remove(e.getPlayer().getUniqueId());
                plugin.debug("pack: " + e.getPlayer().getName() + " sin pack (" + e.getStatus() + ")");
            }
            default -> { }
        }
    }

    /** Pide al juego del jugador que descargue el pack. */
    /** Para /lastseen status y /lastseen pack. */
    public String status() {
        if (!enabled()) return "§7desactivado §8(resource-pack.enabled / url)";
        int n = 0;
        for (Player p : plugin.getServer().getOnlinePlayers()) if (has(p)) n++;
        return "§aactivo §7· lo tienen " + n + "/" + plugin.getServer().getOnlinePlayers().size()
                + (hex(cfg().getString("sha1", "")) == null ? " §e· sin sha1 (se descarga cada vez)" : "");
    }

    public boolean send(Player p) {
        if (!enabled() || p == null || !p.isOnline()) return false;
        ConfigurationSection c = cfg();
        String url = c.getString("url", "").trim();
        byte[] hash = hex(c.getString("sha1", ""));
        Component prompt = Component.text(c.getString("prompt",
                "LASTSEEN usa su propio pack (sonidos y modelos). Sin él también se puede jugar."), NamedTextColor.GRAY);
        try {
            p.setResourcePack(PACK_ID, url, hash, prompt, c.getBoolean("required", false));
            return true;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("No se pudo enviar el resource pack a " + p.getName() + ": " + ex.getMessage());
            return false;
        }
    }

    private static byte[] hex(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.length() != 40) return null;
        byte[] out = new byte[20];
        try {
            for (int i = 0; i < 20; i++) out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        } catch (NumberFormatException ex) {
            return null;
        }
        return out;
    }

    // ------------------------------------------------------------------
    //  Ayudas para el resto del plugin
    // ------------------------------------------------------------------

    /**
     * Un sonido del pack ({@code lastseen:...}) si el jugador lo tiene; si no, el de Minecraft que se
     * indique (o nada, si {@code fallback} es null).
     */
    public void sound(Player p, Location at, String packKey, String fallback, SoundCategory cat, double volume, float pitch) {
        if (p == null || at == null) return;
        String k = has(p) ? packKey : fallback;
        if (k == null) return;
        p.playSound(at, k, cat, (float) volume, pitch);
    }

    /**
     * EL APAGÓN: un instante de pantalla completamente negra. Con pack, un glifo negro gigante en el
     * título (no hay parpadeo repetido: es UNO); sin pack, ceguera + oscuridad un segundo.
     */
    public void blackout(Player p, int ticks) {
        if (p == null) return;
        ticks = Math.max(4, Math.min(60, ticks));
        if (has(p)) {
            Component g = Component.text(BLACKOUT + BLACKOUT + BLACKOUT).font(FONT);
            p.showTitle(Title.title(g, Component.empty(),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(ticks * 50L), Duration.ofMillis(150))));
        } else {
            p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, ticks + 10, 0, false, false, false));
            p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, ticks + 30, 0, false, false, false));
        }
        sound(p, p.getLocation(), "lastseen:fx.blackout", "minecraft:entity.warden.heartbeat", SoundCategory.MASTER, 1.0, 0.6f);
    }

    /** El visor de la cámara, un instante, al hacer la foto (solo con pack). */
    public void viewfinder(Player p) {
        if (!has(p)) return;
        p.showTitle(Title.title(Component.text(VIEWFINDER).font(FONT), Component.empty(),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(350), Duration.ofMillis(200))));
    }

    /** Icono de llamada / de mensaje para el chat (con pack, un glifo; sin pack, un símbolo normal). */
    public Component icon(Player p, boolean phone) {
        if (has(p)) return Component.text(phone ? PHONE : MESSAGE).font(FONT).append(Component.text(" "));
        return Component.text(phone ? "☎ " : "✉ ", NamedTextColor.GRAY);
    }
}
