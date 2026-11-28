import me.josema.horror.systems.ConfigMigrator;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;

public class V14Test {
    static int fails = 0;
    static void check(String n, boolean ok) { if (!ok) { fails++; System.out.println("FAIL " + n); } else System.out.println("ok   " + n); }
    public static void main(String[] a) throws Exception {
        YamlConfiguration now = YamlConfiguration.loadConfiguration(new File("/home/claude/lastseen/src/main/resources/config.yml"));
        YamlConfiguration old13 = YamlConfiguration.loadConfiguration(new File("/home/claude/lastseen/src/main/resources/defaults-1.3.yml"));
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("/tmp/c131/config.yml"));   // config REAL de 1.3.1
        check("partimos de v6", user.getInt("config-version") == 6);
        user.set("entities.theprooferia.lines.house", java.util.List.of("mi frase"));      // personalizado
        user.set("entities.long-guest.hostile.damage", 9.0);
        user.setDefaults(now);
        var out = ConfigMigrator.apply(user, 6, null, old13, now);
        check("versión actual", user.getInt("config-version") == ConfigMigrator.CURRENT);
        check("historia nueva: fragmentos", user.getStringList("lore.fragments.generic").contains("jugador conectado: Abel"));
        check("sin mundo_pre111 en ninguna lista", !user.saveToString().contains("mundo_pre111"));
        check("sin el foso", !user.saveToString().contains("foso"));
        check("Invitado Largo de lana negra", "minecraft:black_wool".equals(user.getString("entities.tibicena.block")));
        check("frase personalizada respetada", user.getStringList("entities.theprooferia.lines.house").equals(java.util.List.of("mi frase")));
        check("daño personalizado respetado", user.getDouble("entities.tibicena.hostile.damage") == 9.0);
        check("vigil en los repartos", user.getDouble("entities.theprooferia.variants-by-stage.3.vigil") == 1.5);
        check("trap-sign-lines retirado", !user.isSet("structures.prooferia-house.trap-sign-lines"));
        check("reparto nuevo visible", "Abel".equals(user.getString("lore.cast.missing")));
        check("stage-scaling por defecto", user.getBoolean("stage-scaling.enabled") && !user.getBoolean("stage-scaling.hard-gates"));
        check("estructuras de Abel", user.getInt("structures.abel-gallery.min-distance") == 55);
        check("pistas", user.getDouble("anomalies.abel-clue.weight") == 1.4);
        check("below-one con forma de jugador", "player".equals(user.getString("entities.below-one.shape")));
        System.out.println("cambios: " + out.changed());
        String before = user.saveToString();
        ConfigMigrator.apply(user, 7, null, old13, now);
        check("idempotente", before.equals(user.saveToString()));
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
