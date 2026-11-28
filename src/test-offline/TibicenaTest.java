import me.josema.horror.puppet.Forms;
import me.josema.horror.puppet.Silhouette;
import org.bukkit.util.Transformation;
import org.joml.Vector3f;

public class TibicenaTest {
    static int fails = 0;
    static void check(String n, boolean ok) { System.out.println((ok ? "ok   " : "FAIL ") + n); if (!ok) fails++; }
    static Silhouette.Pose pose(float yaw, float head, float swing, float amp) {
        return new Silhouette.Pose(swing, amp, yaw, head, 0f, 1f, 0f, true, true, 1f, 0f, 0);
    }
    static float[] box(Transformation t) { // minY maxY, centro x z
        float minY = 1e9f, maxY = -1e9f, cx = 0, cz = 0;
        Vector3f s = t.getScale();
        for (int x = 0; x < 2; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) {
            Vector3f v = new Vector3f(x * s.x, y * s.y, z * s.z).rotate(t.getLeftRotation()).add(t.getTranslation());
            minY = Math.min(minY, v.y); maxY = Math.max(maxY, v.y); cx += v.x / 8; cz += v.z / 8;
        }
        return new float[]{minY, maxY, cx, cz};
    }
    public static void main(String[] a) {
        Silhouette.Plan plan = Forms.tibicena(Silhouette.Proportions.tibicena(3.9f));
        Transformation[] t = plan.pose(pose(0, 0, 0, 0));
        check("13 piezas + 2 ojos", t.length == 15 && plan.bodyParts() == 13);
        float minY = 1e9f, topBody = 0, topAll = 0;
        for (int i = 0; i < 13; i++) { float[] b = box(t[i]); minY = Math.min(minY, b[0]); topAll = Math.max(topAll, b[1]); if (i < 8) topBody = Math.max(topBody, b[1]); }
        System.out.printf("altura sin cuernos %.2f, con cuernos %.2f, height()=%.2f, ojos a %.2f%n", topBody, topAll, plan.height(pose(0,0,0,0)), plan.eyeHeight(pose(0,0,0,0)));
        check("pies en el suelo", Math.abs(minY) < 0.05f);
        check("~3.9 bloques sin cuernos", topBody > 3.7f && topBody < 4.3f);
        check("cuernos por encima de la cabeza", box(t[9])[1] > box(t[0])[1] + 0.2f && box(t[11])[1] > box(t[0])[1] + 0.2f);
        check("cuernos a cada lado", box(t[8])[2] * box(t[10])[2] < 0);
        check("puntas hacia atrás (z<0 respecto a la base)", box(t[9])[3] < box(t[8])[3]);
        check("hocico delante de la cabeza (mira a +Z)", box(t[7])[3] > box(t[0])[3] + 0.1f);
        check("brazos por debajo de las rodillas", box(t[2])[0] < 2.2f * 0.5f);
        check("height() cubre los cuernos", plan.height(pose(0,0,0,0)) >= topAll - 0.05f);
        // cuello pegado al torso: base del cuello = arriba del torso
        check("cuello unido al torso", Math.abs(box(t[1])[1] - box(t[6])[0]) < 0.12f);
        check("cabeza encima del cuello", Math.abs(box(t[6])[1] - box(t[0])[0]) < 0.15f);
        // girar la cabeza no mueve torso/piernas/brazos; los cuernos y el hocico van con ella
        Transformation[] h = plan.pose(pose(0, 60, 0, 0));
        boolean still = true;
        for (int i : new int[]{1, 2, 3, 4, 5, 6}) still &= t[i].getTranslation().distance(h[i].getTranslation()) < 1e-4f;
        check("girar la cabeza no mueve el cuerpo", still);
        check("los cuernos giran con la cabeza", t[9].getTranslation().distance(h[9].getTranslation()) > 0.05f);
        // giro continuo
        float maxJump = 0; Transformation[] prev = null;
        for (float y = 0; y <= 360; y += 2) {
            Transformation[] c = plan.pose(pose(y, 20, 1.1f, 0.6f));
            if (prev != null) for (int i = 0; i < c.length; i++) maxJump = Math.max(maxJump, c[i].getTranslation().distance(prev[i].getTranslation()));
            prev = c;
        }
        check("giro continuo (" + maxJump + ")", maxJump < 0.25f);
        // la cola: detrás, sin tocar el suelo, y se mueve al menear (unfold 0.5)
        float[] tail = box(t[12]);
        check("cola detrás del cuerpo", tail[3] < box(t[1])[3] - 0.2f);
        check("cola por encima del suelo (" + tail[0] + ")", tail[0] > 0.3f);
        Transformation[] w = plan.pose(new Silhouette.Pose(0, 0, 0, 0, 0f, 1f, 0f, true, true, 0.5f, 0f, 0));
        check("la cola se menea hacia un lado", Math.abs(box(w[12])[2] - tail[2]) > 0.3f);
        check("menear la cola no mueve nada más", w[1].getTranslation().distance(t[1].getTranslation()) < 1e-4f);
        for (Transformation x : plan.pose(pose(33, -120, 2.2f, 1))) check("finito", Float.isFinite(x.getTranslation().y + x.getScale().x));
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
