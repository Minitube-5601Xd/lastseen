package me.josema.horror.lore;

import me.josema.horror.Main;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * LAS FOTOS (1.4.2). En la historia, {proo} convirtió sus capturas y las fotos de la cámara en mapas
 * del juego "píxel a píxel"; aquí son mapas de verdad, con la imagen de {@link PhotoArt}.
 *
 * <p>Persistencia: el mapa (su número) lo guarda el mundo; qué foto es cada número se apunta en la
 * historia ({@code storyFlags}: "photo:&lt;id&gt;:&lt;clave&gt;"). Al arrancar y cuando el servidor carga un mapa
 * ({@link MapInitializeEvent}), se le vuelve a poner su dibujo. Sin paquetes ni NMS: API de mapas.
 */
public final class Photos implements Listener {

    private final Main plugin;
    private final Map<String, BufferedImage> cache = new HashMap<>();

    public Photos(Main plugin) {
        this.plugin = plugin;
    }

    private BufferedImage img(String key) {
        return cache.computeIfAbsent(key, k -> {
            if (!k.startsWith("file:")) return PhotoArt.image(k);
            // 1.4.3: las fotos de la cámara compacta se guardan en plugins/LASTSEEN/photos/
            java.io.File f = new java.io.File(new java.io.File(plugin.getDataFolder(), "photos"), k.substring(5));
            try {
                BufferedImage im = javax.imageio.ImageIO.read(f);
                if (im != null) return im;
            } catch (java.io.IOException ignored) {
                // se perdió el archivo: queda en negro
            }
            return new BufferedImage(PhotoArt.S, PhotoArt.S, BufferedImage.TYPE_INT_RGB);
        });
    }

    /** 1.4.3 — Una foto nueva (de la cámara): guarda la imagen y devuelve el mapa ya revelado. */
    public ItemStack custom(World w, BufferedImage im, String title, List<String> back) throws java.io.IOException {
        java.io.File dir = new java.io.File(plugin.getDataFolder(), "photos");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("no se pudo crear " + dir);
        String name = System.currentTimeMillis() + "-" + Integer.toHexString(java.util.concurrent.ThreadLocalRandom.current().nextInt(0x10000)) + ".png";
        javax.imageio.ImageIO.write(im, "png", new java.io.File(dir, name));
        String key = "file:" + name;
        cache.put(key, im);
        MapView v = Bukkit.createMap(w);
        attach(v, key);
        plugin.story().storyFlags.add("photo:" + v.getId() + ":" + key);
        plugin.story().markDirty();
        ItemStack it = new ItemStack(Material.FILLED_MAP);
        if (it.getItemMeta() instanceof MapMeta mm) {
            mm.setMapView(v);
            mm.displayName(Component.text(title, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String l : back) lore.add(Component.text(l, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, true));
            mm.lore(lore);
            it.setItemMeta(mm);
        }
        return it;
    }

    /** Dibuja la foto una vez (el mapa no cambia). */
    private final class Renderer extends MapRenderer {
        private final String key;
        private final java.util.Set<java.util.UUID> done = new java.util.HashSet<>();

        Renderer(String key) {
            super(true);
            this.key = key;
        }

        @Override
        public void render(MapView map, MapCanvas canvas, Player player) {
            if (!done.add(player.getUniqueId())) return;
            BufferedImage im = img(key);
            for (int x = 0; x < PhotoArt.S; x++) for (int y = 0; y < PhotoArt.S; y++) {
                canvas.setPixelColor(x, y, new java.awt.Color(im.getRGB(x, y)));
            }
        }
    }

    private void attach(MapView view, String key) {
        for (MapRenderer r : new ArrayList<>(view.getRenderers())) view.removeRenderer(r);
        view.addRenderer(new Renderer(key));
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
    }

    /** Qué foto es el mapa {@code id} (o null). */
    private String keyOf(int id) {
        String pre = "photo:" + id + ":";
        for (String f : plugin.story().storyFlags) if (f.startsWith(pre)) return f.substring(pre.length());
        return null;
    }

    /** Al arrancar: vuelve a poner el dibujo a todos los mapas-foto ya creados. */
    public void restore() {
        for (String f : new ArrayList<>(plugin.story().storyFlags)) {
            if (!f.startsWith("photo:")) continue;
            String[] p = f.split(":", 3);
            if (p.length < 3) continue;
            try {
                MapView v = Bukkit.getMap(Integer.parseInt(p[1]));
                if (v != null) attach(v, p[2]);
            } catch (RuntimeException ignored) {
                // número raro o mapa que ya no existe: se ignora
            }
        }
    }

    @EventHandler
    public void onMapInit(MapInitializeEvent e) {
        String key = keyOf(e.getMap().getId());
        if (key != null) attach(e.getMap(), key);
    }

    /** Un mapa nuevo con la foto {@code key} (se crea en el mundo {@code w}). */
    public ItemStack photo(World w, String key) {
        PhotoArt.Info info = PhotoArt.info(key);
        if (info == null) info = PhotoArt.ALL.get(0);
        MapView v = Bukkit.createMap(w);
        attach(v, info.key());
        plugin.story().storyFlags.add("photo:" + v.getId() + ":" + info.key());
        plugin.story().markDirty();
        ItemStack it = new ItemStack(Material.FILLED_MAP);
        if (it.getItemMeta() instanceof MapMeta mm) {
            mm.setMapView(v);
            mm.displayName(Component.text(info.title(), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String l : info.back()) lore.add(Component.text(l, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, true));
            mm.lore(lore);
            mm.getPersistentDataContainer().set(Notebook.photoKey(plugin), org.bukkit.persistence.PersistentDataType.STRING, info.key());
            mm.getPersistentDataContainer().set(Notebook.photoKey(plugin), org.bukkit.persistence.PersistentDataType.STRING, info.key());
            it.setItemMeta(mm);
        }
        return it;
    }
}
