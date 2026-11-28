package me.josema.horror.puppet;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Operaciones de JOML hechas a mano con los campos públicos.
 *
 * <p>Por qué existe: Paper incluye su propia copia de JOML y no es la misma versión que la del
 * {@code paper-api} con el que se compila. Llamar a un método cuya firma cambió entre versiones
 * compila bien pero revienta en el servidor con {@link NoSuchMethodError}. Los campos
 * {@code x, y, z, w} son públicos y no han cambiado nunca, así que todo lo que es "comparar" se
 * hace aquí. La prueba {@code JomlLinkTest} revisa el bytecode del jar y falla si alguna clase
 * llama a un método de JOML con un parámetro de clase concreta (el tipo de firma que cambió).</p>
 */
public final class JomlCompat {
    private JomlCompat() {}

    public static float dot(Quaternionf a, Quaternionf b) {
        return a.x * b.x + a.y * b.y + a.z * b.z + a.w * b.w;
    }

    public static float dist2(Vector3f a, Vector3f b) {
        float dx = a.x - b.x, dy = a.y - b.y, dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** q·v·q⁻¹ con los campos públicos (v = {x, y, z}). */
    public static float[] rotate(Quaternionf q, float[] v) {
        float qx = q.x, qy = q.y, qz = q.z, qw = q.w;
        // t = 2·(q × v); v' = v + w·t + q × t
        float tx = 2f * (qy * v[2] - qz * v[1]);
        float ty = 2f * (qz * v[0] - qx * v[2]);
        float tz = 2f * (qx * v[1] - qy * v[0]);
        return new float[]{
                v[0] + qw * tx + (qy * tz - qz * ty),
                v[1] + qw * ty + (qz * tx - qx * tz),
                v[2] + qw * tz + (qx * ty - qy * tx)};
    }
}
