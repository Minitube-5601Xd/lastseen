import me.josema.horror.systems.ConfigMigrator;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.io.InputStreamReader;

public class V131Test {
    static int fails = 0;
    static void check(String n, boolean ok) { if (!ok) { fails++; System.out.println("FAIL " + n); } else System.out.println("ok   " + n); }
    public static void main(String[] a) throws Exception {
        YamlConfiguration now = YamlConfiguration.loadConfiguration(new File("/home/claude/lastseen/src/main/resources/config.yml"));
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("/tmp/c13/config.yml"));   // la config REAL de 1.3.0
        check("partimos de v5", user.getInt("config-version") == 5);
        user.set("entities.borrowed.reveal.hostile.damage", 6.5);            // personalizado
        user.set("entities.borrowed.reveal.hostile.pursuit-seconds", 40);     // personalizado (ya no se usa)
        user.set("entities.long-guest.hostile.damage", 9.0);                  // otro valor del usuario: intacto
        user.setDefaults(now);
        var out = ConfigMigrator.apply(user, 5, null, now);
        check("versión actual", user.getInt("config-version") == ConfigMigrator.CURRENT);
        check("reveal.height retirado", !user.isSet("entities.borrowed.reveal.height"));
        check("reveal.hostile.move-speed retirado", !user.isSet("entities.borrowed.reveal.hostile.move-speed"));
        check("daño personalizado copiado a las tres formas",
                user.getDouble("entities.borrowed.forms.cow.damage") == 6.5 && user.getDouble("entities.borrowed.forms.sheep.damage") == 6.5
                        && user.getDouble("entities.borrowed.forms.pig.damage") == 6.5);
        check("pursuit personalizado se conserva (avisado)", user.getInt("entities.borrowed.reveal.hostile.pursuit-seconds") == 40);
        check("otros valores del usuario intactos", user.getDouble("entities.tibicena.hostile.damage") == 9.0);
        check("death-messages siguen", !user.getStringList("entities.borrowed.reveal.hostile.death-messages").isEmpty());
        check("hostile.enabled sigue", user.getBoolean("entities.borrowed.reveal.hostile.enabled"));
        check("formas nuevas visibles (por defecto)", "skitter".equals(user.getString("entities.borrowed.forms.sheep.gait"))
                && user.getDouble("entities.borrowed.forms.cow.reach") == 3.2);
        check("provoke por defecto", user.getBoolean("entities.borrowed.provoke.enabled"));
        System.out.println("cambiados: " + out.changed().size() + ", conservados: " + out.kept());
        // idempotente
        String before = user.saveToString();
        ConfigMigrator.apply(user, 6, null, now);
        check("idempotente", before.equals(user.saveToString()));
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
