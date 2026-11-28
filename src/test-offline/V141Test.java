import me.josema.horror.systems.ConfigMigrator;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
public class V141Test {
    static int fails = 0;
    static void check(String n, boolean ok) { if (!ok) { fails++; System.out.println("FAIL " + n); } }
    public static void main(String[] a) {
        File res = new File("/home/claude/lastseen/src/main/resources");
        YamlConfiguration now = YamlConfiguration.loadConfiguration(new File(res, "config.yml"));
        YamlConfiguration old14 = YamlConfiguration.loadConfiguration(new File(res, "defaults-1.4.yml"));
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File(res, "defaults-1.4.yml"));  // un server en 1.4.0 sin tocar
        user.set("timing.player-min-gap-seconds", 200);   // personalizado
        user.setDefaults(now);
        var out = ConfigMigrator.apply(user, 7, null, null, old14, now);
        check("versión 8", user.getInt("config-version") == ConfigMigrator.CURRENT);
        check("revisión cada 5 s", user.getInt("timing.check-interval-seconds") == 5);
        check("probabilidad base 0.035", user.getDouble("timing.base-chance-per-check") == 0.035);
        check("gracia al entrar 45 s", user.getInt("timing.join-grace-seconds") == 45);
        check("hueco personalizado respetado", user.getInt("timing.player-min-gap-seconds") == 200);
        check("caza de THEPROOFERIA más larga", user.getInt("entities.theprooferia.hunt.max-seconds") == 300);
        check("Invitado Largo hostil más tenaz", user.getInt("entities.tibicena.hostile.pursuit-seconds") == 55);
        check("director más rápido", user.getDouble("director.calm.min-minutes") == 1.5);
        check("caos x60", user.getInt("testing.chaos.chance-multiplier") == 60);
        check("cooldown global 0.5 (nuevo)", user.getDouble("timing.cooldown-multiplier") == 0.5);
        System.out.println("cambios: " + out.changed());
        String before = user.saveToString();
        ConfigMigrator.apply(user, 8, null, null, old14, now);
        check("idempotente", before.equals(user.saveToString()));
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
