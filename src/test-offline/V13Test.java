import me.josema.horror.puppet.Silhouette;
import me.josema.horror.systems.ConfigMigrator;
import me.josema.horror.world.BuildGuard;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Transformation;
import java.io.File;
import java.util.List;

public class V13Test {
  static int fails=0;
  static void check(String n, boolean ok){ System.out.println((ok?"OK   ":"FAIL ")+n); if(!ok)fails++; }
  static boolean same(Transformation a, Transformation b){
    return a.getTranslation().distanceSquared(b.getTranslation())<1e-6f && a.getScale().distanceSquared(b.getScale())<1e-6f
        && Math.abs(a.getLeftRotation().dot(b.getLeftRotation()))>0.99999f;
  }
  public static void main(String[] args) throws Exception {
    var lg = Silhouette.Proportions.tibicena(3.9f);
    // ---- 1. girar SOLO la cabeza: el cuerpo no cambia ni un bit (no se reenvía) ----
    Transformation[] base = Silhouette.transforms(lg, 0f, 30f, 0f, 0f, 1f, 0f, true, true);
    boolean bodyStill = true, headCont = true, scaleStable = true;
    Transformation[] prev = base;
    for (int h = 1; h <= 120; h++) {
      Transformation[] t = Silhouette.transforms(lg, 0f, 30f, h * 0.75f, (float)Math.sin(h/10.0)*20f, 1f, 0f, true, true);
      for (int i = 1; i <= 5; i++) if (!same(t[i], base[i])) bodyStill = false;
      if (Math.abs(t[0].getLeftRotation().dot(prev[0].getLeftRotation())) < 0.999f) headCont = false;
      for (int i = 0; i < t.length; i++) if (t[i].getScale().distanceSquared(base[i].getScale()) > 1e-8f) scaleStable = false;
      prev = t;
    }
    check("cabeza girando 90º: torso, brazos y piernas idénticos (no se reenvían)", bodyStill);
    check("cabeza girando: rotación continua tick a tick", headCont);
    check("ninguna pieza cambia de escala (antes: aplastamientos)", scaleStable);
    // ---- 2. girar el cuerpo 360º: todo continuo, sin escalas raras ----
    boolean cont = true, sc = true;
    prev = Silhouette.transforms(lg, 0f, 0f, 0f, 0f, 1f, 0f, true, true);
    for (int y = 1; y <= 360; y++) {
      Transformation[] t = Silhouette.transforms(lg, 0f, y, 0f, 0f, 1f, 0f, true, true);
      for (int i = 0; i < t.length; i++) {
        if (Math.abs(t[i].getLeftRotation().dot(prev[i].getLeftRotation())) < 0.9995f) cont = false;
        if (t[i].getTranslation().distance(prev[i].getTranslation()) > 0.06f) cont = false;
        if (t[i].getScale().distanceSquared(base[i].getScale()) > 1e-8f) sc = false;
      }
      prev = t;
    }
    check("cuerpo girando 360º de grado en grado: sin saltos", cont);
    check("cuerpo girando: proporciones estables", sc);
    // ---- 3. andar: las piernas cambian solo su rotación, nunca su tamaño ----
    boolean walkOk = true;
    for (int k = 0; k < 40; k++) {
      Transformation[] t = Silhouette.transforms(lg, (float)Math.sin(k/4.0)*0.6f, 10f, 0f, 0f, 1f, 0f, true, true);
      for (int i = 2; i <= 5; i++) if (t[i].getScale().distanceSquared(base[i].getScale()) > 1e-8f) walkOk = false;
    }
    check("andando: extremidades sin deformarse", walkOk);
    // ---- 4. ojos: cerrados = escala 0, abiertos = visibles; delante de la cara ----
    Transformation[] open = Silhouette.transforms(lg, 0f, 0f, 0f, 0f, 1f, 0f, true, true);
    Transformation[] shut = Silhouette.transforms(lg, 0f, 0f, 0f, 0f, 1f, 0f, true, false);
    check("ojos abiertos se ven, cerrados no", open[6].getScale().x > 0.01f && shut[6].getScale().x == 0f);
    check("ojos delante de la cara (z>0 con yaw 0)", open[6].getTranslation().z > lg.head() * 0.45f);
    // ---- 5. encorvado (los de abajo): más bajo y sin atravesar el suelo ----
    var bo = Silhouette.Proportions.belowOne();
    Transformation[] cr = Silhouette.transforms(bo, 0f, 0f, 0f, 0f, 1f, 1f, true, false);
    float minY = 1e9f; for (Transformation t : cr) minY = Math.min(minY, t.getTranslation().y);
    check("encorvado: nada por debajo del suelo", minY > -0.8f);

    // ---- 6. guardia: columnas tocadas ----
    BuildGuard g = new BuildGuard(null);
    java.lang.reflect.Method mark = BuildGuard.class.getDeclaredMethod("mark", String.class, int.class, int.class);
    mark.setAccessible(true);
    mark.invoke(g, "world", 100, -37);
    mark.invoke(g, "world", -1, -1);
    check("columna marcada se recuerda", g.isTouched("world", 100, -37) && !g.isTouched("world", 101, -37));
    check("coordenadas negativas", g.isTouched("world", -1, -1) && !g.isTouched("world", -1, 0));
    check("otro mundo no cuenta", !g.isTouched("world_nether", 100, -37));
    int[] hit = g.touchedIn("world", 80, -60, 120, -20);
    check("búsqueda por zona la encuentra", hit != null && hit[0] == 100 && hit[1] == -37);
    check("zona sin tocar: null", g.touchedIn("world", 200, 200, 260, 260) == null);
    check("contador", g.touchedColumns() == 2);

    // ---- 7. migración 1.2 -> 1.3 con la config REAL de 1.2 ----
    YamlConfiguration old12 = YamlConfiguration.loadConfiguration(new File("../lastseen/src/main/resources/defaults-1.2.yml"));
    YamlConfiguration now = YamlConfiguration.loadConfiguration(new File("../lastseen/src/main/resources/config.yml"));
    YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("../lastseen/src/main/resources/defaults-1.2.yml"));
    user.set("entities.long-guest.hostile.damage", 5.5);                // personalizado
    user.set("anomalies.flicker.lines", List.of("mi frase"));            // personalizado
    user.setDefaults(now);
    check("1.2 es config-version 4", user.getInt("config-version") == 4);
    var out = ConfigMigrator.apply(user, 4, old12, now);
    check("config-version actual", user.getInt("config-version") == me.josema.horror.systems.ConfigMigrator.CURRENT);
    check("textos nuevos: ghost-chat ya no es chat falso de compañeros", user.getDouble("anomalies.ghost-chat.class-weight") == 0.0);
    check("frases de él actualizadas (sin 'hazme tp')", !user.getStringList("entities.theprooferia.lines.hunt").contains("hazme tp"));
    check("cacería persistente: 96 bloques", user.getInt("entities.theprooferia.hunt.max-pursuit-distance") == 96);
    check("personalizado respetado (daño 5.5)", user.getDouble("entities.tibicena.hostile.damage") == 5.5);
    check("personalizado respetado (lista)", user.getStringList("anomalies.flicker.lines").equals(List.of("mi frase")));
    check("se informa de lo respetado", out.kept().contains("entities.long-guest.hostile.damage"));
    check("reconnect room retirado de la config", !user.isSet("structures.reconnect-room.weight"));
    check("secciones nuevas visibles (director, borrowed, safety)", user.getInt("director.min-stage") == 5
        && user.contains("entities.borrowed.reveal.hostile.chance") && user.getInt("structures.safety.touched-margin") == 16);
    String dump = user.saveToString();
    check("nada de 'hazme tp' tras migrar", !dump.contains("hazme tp"));
    YamlConfiguration again = new YamlConfiguration(); again.loadFromString(dump); again.setDefaults(now);
    var out2 = ConfigMigrator.apply(again, 5, old12, now);
    check("migrar otra vez no cambia nada", out2.changed().isEmpty());
    System.out.println("cambiados: " + out.changed().size() + ", respetados: " + out.kept());
    System.out.println(fails == 0 ? "ALL PASSED" : "FAILURES: " + fails);
    if (fails > 0) System.exit(1);
  }
}
