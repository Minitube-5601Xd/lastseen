import me.josema.horror.systems.ConfigMigrator;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
public class V142Test {
    public static void main(String[] a) {
        YamlConfiguration now = YamlConfiguration.loadConfiguration(new File("/home/claude/lastseen/src/main/resources/config.yml"));
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("/tmp/c141/config.yml"));   // config REAL de 1.4.1
        int from = user.getInt("config-version");
        user.setDefaults(now);
        var out = ConfigMigrator.apply(user, from, null, null, now);
        boolean ok = user.getInt("config-version") == ConfigMigrator.CURRENT
                && "stride".equals(user.getString("entities.tibicena.hostile.gait"))
                && user.getBoolean("entities.tibicena.friendly.enabled")
                && user.getInt("entities.tibicena.friendly.pet-clicks") == 6
                && user.getDouble("structures.abel-statue.weight") == 1.0
                && user.getString("lore.fiction-notice").contains("Valsequillo")
                && !user.isSet("structures.abel-path.length")
                && user.getDouble("entities.tibicena.hostile.turn-distance") == 30
                && user.getBoolean("entities.theprooferia.hunt.blank-face")
                && !user.isSet("entities.long-guest") && !user.saveToString().contains("long-guest");
        System.out.println("desde v" + from + ": " + out.changed());
        String before = user.saveToString();
        ConfigMigrator.apply(user, ConfigMigrator.CURRENT, null, null, now);
        ok &= before.equals(user.saveToString());
        System.out.println(ok ? "ALL PASSED" : "FAILED");
    }
}
