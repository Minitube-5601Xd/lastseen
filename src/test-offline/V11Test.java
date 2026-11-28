import me.josema.horror.puppet.Silhouette;
import me.josema.horror.systems.ConfigMigrator;
import org.bukkit.configuration.file.YamlConfiguration;
import org.joml.Matrix4f;
import org.bukkit.util.Transformation;
import org.joml.Vector3f;
import java.io.File;
public class V11Test {
  static int fails=0;
  static void check(String n, boolean ok){ System.out.println((ok?"OK   ":"FAIL ")+n); if(!ok)fails++; }
  static float[] box(Matrix4f m){ float[] b={1e9f,1e9f,1e9f,-1e9f,-1e9f,-1e9f};
    for(int i=0;i<8;i++){ Vector3f v=new Vector3f(i&1,(i>>1)&1,(i>>2)&1); m.transformPosition(v);
      b[0]=Math.min(b[0],v.x);b[1]=Math.min(b[1],v.y);b[2]=Math.min(b[2],v.z);b[3]=Math.max(b[3],v.x);b[4]=Math.max(b[4],v.y);b[5]=Math.max(b[5],v.z);} return b; }
  static float minY(Matrix4f[] ms){float y=1e9f; for(Matrix4f m:ms) y=Math.min(y,box(m)[1]); return y;}
  static float maxY(Matrix4f[] ms){float y=-1e9f; for(Matrix4f m:ms) y=Math.max(y,box(m)[4]); return y;}
  static float maxW(Matrix4f[] ms){float w=0; for(Matrix4f m:ms){float[] b=box(m); w=Math.max(w,Math.max(Math.abs(b[0]),Math.abs(b[3])));} return w;}
  static Matrix4f[] m(Transformation[] t){ Matrix4f[] o=new Matrix4f[t.length]; for(int i=0;i<t.length;i++){ o[i]=new Matrix4f().translate(t[i].getTranslation()).rotate(t[i].getLeftRotation()).scale(t[i].getScale()).rotate(t[i].getRightRotation()); } return o; }
  // firma antigua: (prop, swing, headRel, pitch, thin)
  static Matrix4f[] mats(Silhouette.Proportions p, float swing, float headRel, float pitch, float thin){ return m(Silhouette.transforms(p, swing, 0f, headRel, pitch, thin, 0f, false, true)); }
  public static void main(String[] a) throws Exception {
    var pl = mats(Silhouette.Proportions.player(),0,0,0,1);
    check("jugador: pies en y=0", Math.abs(minY(pl))<1e-4);
    check("jugador: 2.0 bloques", Math.abs(maxY(pl)-2.0f)<1e-4);
    float[] head=box(pl[0]); check("cabeza 0.5 centrada", Math.abs(head[3]-head[0]-0.5f)<1e-4 && Math.abs(head[0]+0.25f)<1e-4 && Math.abs(head[1]-1.5f)<1e-4);
    float[] torso=box(pl[1]); check("torso 0.5x0.75x0.25", Math.abs(torso[3]-torso[0]-0.5f)<1e-4 && Math.abs(torso[4]-torso[1]-0.75f)<1e-4 && Math.abs(torso[5]-torso[2]-0.25f)<1e-4);
    check("ancho total 1.0 (brazos fuera del torso)", Math.abs(maxW(pl)-0.5f)<1e-4);
    float[] armL=box(pl[2]), torsoB=box(pl[1]); check("brazo a un lado del torso, sin solaparse", armL[0] >= torsoB[3]-1e-4 || armL[3] <= torsoB[0]+1e-4);
    var lg = mats(Silhouette.Proportions.tibicena(3.9f),0,0,0,1);
    check("invitado largo ~3.9 bloques ("+maxY(lg)+")", Math.abs(maxY(lg)-3.9f)<0.01);
    check("invitado: brazos hasta la rodilla", box(lg[2])[1] < Silhouette.Proportions.tibicena(3.9f).legHeight()*0.5f);
    check("invitado: cabeza pequeña (<0.45)", box(lg[0])[3]-box(lg[0])[0] < 0.45f);
    check("invitado: muy delgado (ancho total < 0.6)", maxW(lg)*2 < 0.6f);
    var sw = mats(Silhouette.Proportions.player(),0.6f,0,0,1);
    check("andar: una pierna delante, otra detrás, sin atravesar el suelo", minY(sw) >= 0f && box(sw[5])[5] > 0.4f && box(sw[4])[2] < -0.4f);
    var th = mats(Silhouette.Proportions.player(),0,0,0,0.02f);
    check("desaparecer: se queda en una línea (<0.02 de ancho)", maxW(th) < 0.011f && Math.abs(maxY(th)-2f)<1e-4);
    var hd = mats(Silhouette.Proportions.player(),0,45,0,1);
    float[] hb=box(hd[0]); check("girar cabeza 45º: sigue en el cuello", Math.abs((hb[0]+hb[3])/2)<1e-3 && Math.abs(hb[1]-1.5f)<1e-3);

    // ---- migración con la config REAL de 1.0 ----
    YamlConfiguration old = YamlConfiguration.loadConfiguration(new File("v10/src/main/resources/config.yml"));
    old.set("entities.stand-in.approach-distance", 15); // valor personalizado
    YamlConfiguration def = YamlConfiguration.loadConfiguration(new File("../lastseen/src/main/resources/config.yml"));
    old.setDefaults(def);
    check("1.0 era config-version 2", old.getInt("config-version")==2);
    var out = ConfigMigrator.apply(old);
    check("watcher approach 11->20", old.getInt("entities.watcher.approach-distance")==20);
    check("watcher min 14->22", old.getInt("entities.watcher.min-distance")==22);
    check("proo distant max 70->56", old.getInt("entities.theprooferia.distant.max-distance")==56);
    check("valor personalizado respetado (15)", old.getInt("entities.stand-in.approach-distance")==15 && out.kept().contains("entities.stand-in.approach-distance"));
    check("Devercly añadido a class-names", old.getStringList("lore.class-names").contains("Devercly"));
    check("los demás nombres siguen", old.getStringList("lore.class-names").contains("THEPROOFERIA")==false && old.getStringList("lore.class-names").contains("61boy"));
    check("config-version actual", old.getInt("config-version")==me.josema.horror.systems.ConfigMigrator.CURRENT);
    check("v4: routine añadido a los repartos por etapa", old.getDouble("entities.theprooferia.variants-by-stage.3.routine")==2.0);
    check("v4: gaze añadido a variantes del doble", old.getDouble("entities.stand-in.variants.gaze")==1.2);
    check("v4: hunt usa waypoints por defecto", "waypoints".equals(old.getString("entities.theprooferia.hunt.method")));
    check("v4: modo caos apagado por defecto", !old.getBoolean("testing.chaos.enabled") && old.getDouble("testing.chaos.chance-multiplier")>=30);
    check("v4: hostil del doble y del inquilino en config", old.getDouble("entities.stand-in.hostile.chance")==0.05 && old.getDouble("entities.tibicena.hostile.damage")==7.0);
    check("v5: ya no hay reconnect room en la config", !old.contains("structures.reconnect-room"));
    check("v4: hunt viejo (speed) se conserva", old.getDouble("entities.theprooferia.hunt.speed")==0.27);
    check("sección nueva visible por defecto (long-guest)", old.getDouble("entities.tibicena.height")==3.9);
    check("watcher body por defecto silhouette", "silhouette".equals(old.getString("entities.watcher.body")));
    YamlConfiguration saved = new YamlConfiguration(); saved.loadFromString(old.saveToString());
    check("al guardar se escriben las secciones nuevas", saved.contains("entities.tibicena") && saved.contains("chains.links"));
    check("y no se pierde nada de 1.0", !saved.getStringList("anomalies.ghost-chat.lines.prooferia").isEmpty());
    var again = ConfigMigrator.apply(saved);
    check("migrar dos veces no cambia nada más", again.changed().isEmpty());
    System.out.println("cambiados: "+out.changed().size()+", respetados: "+out.kept());
    System.out.println(fails==0?"ALL PASSED":"FAILURES: "+fails);
  }
}
