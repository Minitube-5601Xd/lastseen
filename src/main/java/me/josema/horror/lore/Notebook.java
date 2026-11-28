package me.josema.horror.lore;

import me.josema.horror.Main;
import me.josema.horror.data.StoryStore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LecternInventory;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * EL CUADERNO (1.5). En la historia, Dani y Ale no se llevan nada: copian lo que encuentran en el puesto.
 * Aquí igual: cada documento que lees (un libro, el atril, una foto, los carteles de la habitación de
 * abajo, de la galería o de un refugio) se anota en TU cuaderno, y {@code /lastseen cuaderno} lo abre
 * entero, en orden, con índice. Así no hace falta cargar con veinte libros.
 *
 * <p>Se guarda en tu registro ({@code doc:N}). Los documentos salen del Archivo de la novela: lo que
 * lees en el cuaderno es lo mismo que el libro del juego y el PDF.
 */
public final class Notebook implements Listener {

    /** Cuántos documentos hay en el Archivo (1.5: 19). */
    public static final int DOCS = 19;

    private final Main plugin;

    public Notebook(Main plugin) {
        this.plugin = plugin;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::nearSigns, 100L, 40L);
    }

    public static NamespacedKey docKey(org.bukkit.plugin.Plugin plugin) { return new NamespacedKey(plugin, "doc"); }
    public static NamespacedKey photoKey(org.bukkit.plugin.Plugin plugin) { return new NamespacedKey(plugin, "photo"); }

    /** Qué documento es cada foto. */
    static int photoDoc(String key) {
        return switch (key) {
            case "captura-0811" -> 4;
            case "segunda-entrada" -> 10;
            case "camara-1911" -> 15;
            default -> 0;
        };
    }

    public boolean has(Player p, int n) {
        return plugin.story().record(p.getUniqueId()).seen.getOrDefault("doc:" + n, 0) > 0;
    }

    public int count(Player p) {
        int c = 0;
        for (int i = 1; i <= DOCS; i++) if (has(p, i)) c++;
        return c;
    }

    /** Anota el documento {@code n} (la primera vez, un aviso discreto). */
    public void found(Player p, int n) {
        if (n < 1 || n > DOCS || has(p, n)) return;
        StoryStore.PlayerRecord rec = plugin.story().record(p.getUniqueId());
        rec.seen.put("doc:" + n, 1);
        plugin.story().markDirty();
        p.sendActionBar(Component.text("anotado en tu cuaderno (" + count(p) + "/" + DOCS + ") · /lastseen cuaderno", NamedTextColor.DARK_GRAY));
    }

    private void check(Player p, ItemStack it) {
        if (it == null || !it.hasItemMeta()) return;
        var pdc = it.getItemMeta().getPersistentDataContainer();
        Integer n = pdc.get(docKey(plugin), PersistentDataType.INTEGER);
        if (n != null) found(p, n);
        String photo = pdc.get(photoKey(plugin), PersistentDataType.STRING);
        if (photo != null) found(p, photoDoc(photo));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRead(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        if (it != null && it.getType() == Material.WRITTEN_BOOK) check(e.getPlayer(), it);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLectern(InventoryOpenEvent e) {
        if (!(e.getInventory() instanceof LecternInventory li) || !(e.getPlayer() instanceof Player p)) return;
        check(p, li.getBook());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHold(PlayerItemHeldEvent e) {
        ItemStack it = e.getPlayer().getInventory().getItem(e.getNewSlot());
        if (it != null && it.getType() == Material.FILLED_MAP) check(e.getPlayer(), it);
    }

    /** Los documentos que son carteles: la habitación de abajo (08), la galería (14), un refugio (13). */
    private void nearSigns() {
        StoryStore st = plugin.story();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            Location l = p.getLocation();
            if (near(st.hiddenRoom, l, 5)) found(p, 8);
            if (near(st.gallery, l, 9)) found(p, 14);
            for (StoryStore.Mark m : st.marks) {
                if (!m.type.equals("devercly-shelter") || !m.world.equals(l.getWorld().getName())) continue;
                double dx = m.x - l.getX(), dz = m.z - l.getZ();
                if (dx * dx + dz * dz < 25) found(p, 13);
            }
        }
    }

    private static boolean near(Location a, Location b, double r) {
        return a != null && a.getWorld() == b.getWorld() && a.distanceSquared(b) < r * r;
    }

    /** El cuaderno de este jugador: índice + los documentos encontrados, en orden. */
    public ItemStack book(Player p) {
        Lore lore = plugin.lore();
        StoryWiki w = plugin.wiki();
        int stage = plugin.stages().stageOf(p);
        List<Integer> mine = new ArrayList<>();
        for (int i = 1; i <= DOCS; i++) if (has(p, i)) mine.add(i);
        int[] starts = new int[mine.size()];
        Archive.BookPager pg = null;
        for (int pass = 0; pass < 2; pass++) {
            pg = new Archive.BookPager();
            pg.text("cuaderno de " + p.getName(), NamedTextColor.DARK_RED);
            pg.text(mine.size() + " de " + DOCS + " documentos", NamedTextColor.GRAY);
            pg.blank();
            if (mine.isEmpty()) pg.text("Todavía no has encontrado nada. Los documentos están en el mundo: libros, atriles, fotos, carteles.", NamedTextColor.DARK_GRAY);
            for (int i = 0; i < mine.size(); i++) {
                String t = lore.docTitle(mine.get(i));
                String label = t == null ? "Documento " + mine.get(i) : t.replaceFirst("^Documento ", "");
                if (pass == 0) pg.text(label, NamedTextColor.BLACK);
                else pg.link(label, NamedTextColor.DARK_BLUE, starts[i]);
            }
            for (int i = 0; i < mine.size(); i++) {
                int n = mine.get(i);
                pg.newPage();
                if (pg.currentPage() > 96) {
                    pg.text("(el cuaderno está lleno: el resto está en /lastseen story)", NamedTextColor.DARK_GRAY);
                    break;
                }
                starts[i] = pg.currentPage();
                String t = lore.docTitle(n);
                pg.text(t == null ? "Documento " + n : t, NamedTextColor.DARK_RED);
                for (Novel.Block b : lore.docExtras(n)) {
                    if (b.kind() == Novel.Kind.SUB) pg.text(b.text(), NamedTextColor.GRAY);
                    else {
                        PhotoArt.Info info = PhotoArt.info(b.text());
                        pg.text("[fotografía] " + (info == null ? b.text() : w.fill(info.caption())), NamedTextColor.DARK_GRAY);
                    }
                }
                pg.blank();
                List<Component> pages = lore.docPages(n, stage);
                for (int k = 0; k < pages.size(); k++) {
                    if (k > 0) pg.newPage();
                    pg.component(pages.get(k));
                }
            }
        }
        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta meta = (BookMeta) book.getItemMeta();
        meta.setTitle("cuaderno");
        meta.setAuthor(p.getName());
        for (Component c : pg.pages()) meta.addPages(c);
        book.setItemMeta(meta);
        return book;
    }
}
