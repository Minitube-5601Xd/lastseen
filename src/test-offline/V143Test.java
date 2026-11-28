import me.josema.horror.systems.ConfigMigrator;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
public class V143Test {
    static int fails = 0;
    static void check(String n, boolean ok) { System.out.println((ok ? "ok   " : "FAIL ") + n); if (!ok) fails++; }
    public static void main(String[] a) throws Exception {
        YamlConfiguration now = YamlConfiguration.loadConfiguration(new File("/home/claude/lastseen/src/main/resources/config.yml"));
        // una config de 1.4.3 (v11) con el periódico inventado y el aviso viejo
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("/home/claude/lastseen/src/main/resources/config.yml"));
        user.set("config-version", 11);
        user.set("lore.newspaper-name", "El Diario del Interior");
        user.set("lore.fiction-notice", "LASTSEEN es ficción. Abel, la desaparición, la «otra abertura» de la mina de Los Llanetes, las llamadas, el recorte y todos los documentos son inventados. Los lugares de Valsequillo son reales; lo que pasa en ellos, no.");
        user.set("entities.long-guest.hostile.chance", 0.2);   // tocado a mano: se respeta
        user.setDefaults(now);
        var out = ConfigMigrator.apply(user, 11, null, null, now);
        System.out.println(out.changed());
        check("versión actual", user.getInt("config-version") == ConfigMigrator.CURRENT);
        check("sin periódico configurable", !user.isSet("lore.newspaper-name"));
        check("el aviso dice que Canarias7 no publicó nada", user.getString("lore.fiction-notice").contains("Canarias7"));
        check("lo tocado a mano se respeta", user.getDouble("entities.tibicena.hostile.chance") == 0.2);
        String before = user.saveToString();
        ConfigMigrator.apply(user, 12, null, null, now);
        check("aplicarla otra vez no cambia nada", before.equals(user.saveToString()));
        String all = new String(java.nio.file.Files.readAllBytes(new File("/home/claude/lastseen/src/main/resources/config.yml").toPath()), "UTF-8")
                + new String(java.nio.file.Files.readAllBytes(new File("/home/claude/lastseen/src/main/resources/lore/el-ultimo-registro.txt").toPath()), "UTF-8");
        check("ni rastro del periódico inventado", !all.contains("Diario del Interior"));
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
