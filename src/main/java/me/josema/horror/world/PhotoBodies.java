package me.josema.horror.world;

import org.bukkit.ChunkSnapshot;
import org.bukkit.util.Vector;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * LO QUE SALE EN LAS FOTOS (1.4.4): jugadores, animales, monstruos, figuras.
 *
 * <p>La cámara ({@link Camera}) dibuja los bloques lanzando un rayo por píxel. Los cuerpos se dibujan
 * igual, con su profundidad: cada uno es una lista de CAJAS orientadas ({@link Box}) y cada rayo prueba
 * si choca con alguna antes que con el bloque que ya tenía. Así un árbol tapa a una vaca, y una vaca tapa
 * el árbol de detrás.
 *
 * <ul>
 *   <li><b>Las figuras de LASTSEEN</b> (la Tibicena, el Observador, Los de Abajo…) están hechas de
 *       BlockDisplays: se copia cada pieza TAL CUAL (su bloque, su posición, su giro y su escala), así que
 *       salen exactamente como están, en la postura en la que estén. Lo mismo con cualquier BlockDisplay
 *       del mundo (también la placa negra de la cara borrada).</li>
 *   <li><b>Jugadores y criaturas</b>: un modelo de cajas según su forma (humanoide de 32 "píxeles" como el
 *       de Minecraft, cuadrúpedo, creeper, araña…) con los colores de cada tipo, girado como mira.</li>
 * </ul>
 *
 * <p>Todo se COPIA en el hilo principal ({@link #capture}); aquí solo hay números, así que el dibujo va
 * fuera del hilo principal como el resto de la foto. Sin JOML (las rotaciones se hacen a mano).
 */
final class PhotoBodies {

    private PhotoBodies() {}

    /**
     * Una caja: el cubo unidad [0,1]³ llevado al mundo por {@code p = origin + M·u}. Se guarda la inversa
     * (mundo → cubo) para probar los rayos. {@code light}: dónde mirar la luz (x, y, z de bloque).
     */
    record Box(double[] inv, double ox, double oy, double oz, double[] corners, int color, boolean glow, int lx, int ly, int lz) {}

    // ------------------------------------------------------------------
    //  Construir cajas
    // ------------------------------------------------------------------

    /** Matriz 3×3 (por filas) a partir de un cuaternión (x, y, z, w). */
    static double[] quat(double x, double y, double z, double w) {
        double n = Math.sqrt(x * x + y * y + z * z + w * w);
        if (n < 1e-12) return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        x /= n; y /= n; z /= n; w /= n;
        return new double[]{
                1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w),
                2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w),
                2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)};
    }

    static double[] mul(double[] a, double[] b) {
        double[] r = new double[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++)
            r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j];
        return r;
    }

    static double[] diag(double x, double y, double z) { return new double[]{x, 0, 0, 0, y, 0, 0, 0, z}; }

    static double[] inverse(double[] m) {
        double a = m[0], b = m[1], c = m[2], d = m[3], e = m[4], f = m[5], g = m[6], h = m[7], i = m[8];
        double A = e * i - f * h, B = -(d * i - f * g), C = d * h - e * g;
        double det = a * A + b * B + c * C;
        if (Math.abs(det) < 1e-12) return null;
        return new double[]{
                A / det, -(b * i - c * h) / det, (b * f - c * e) / det,
                B / det, (a * i - c * g) / det, -(a * f - c * d) / det,
                C / det, -(a * h - b * g) / det, (a * e - b * d) / det};
    }

    /** Una caja a partir de su matriz lineal {@code m} y su origen (o null si está aplastada). */
    static Box box(double[] m, double ox, double oy, double oz, int color, boolean glow, int lx, int ly, int lz) {
        double[] inv = inverse(m);
        if (inv == null) return null;
        double[] c = new double[24];
        for (int k = 0; k < 8; k++) {
            double ux = k & 1, uy = (k >> 1) & 1, uz = (k >> 2) & 1;
            c[k * 3] = ox + m[0] * ux + m[1] * uy + m[2] * uz;
            c[k * 3 + 1] = oy + m[3] * ux + m[4] * uy + m[5] * uz;
            c[k * 3 + 2] = oz + m[6] * ux + m[7] * uy + m[8] * uz;
        }
        return new Box(inv, ox, oy, oz, c, color, glow, lx, ly, lz);
    }

    /**
     * Una pieza de BlockDisplay: {@code p = loc + T + Rl·(S·(Rr·u))}, con el giro de la entidad (yaw/pitch;
     * las figuras de LASTSEEN lo tienen a 0, pero cualquier display del mundo puede tenerlo).
     */
    static Box display(double lx, double ly, double lz, float yaw, float pitch, float[] t, float[] left, float[] s, float[] right,
                       int color, boolean glow) {
        double[] m = mul(quat(left[0], left[1], left[2], left[3]), mul(diag(s[0], s[1], s[2]), quat(right[0], right[1], right[2], right[3])));
        double[] o = {t[0], t[1], t[2]};
        if (yaw != 0 || pitch != 0) {
            // el display gira como una entidad: primero yaw (alrededor de -Y), luego pitch
            double[] ry = rotY(-Math.toRadians(yaw)), rx = rotX(Math.toRadians(pitch));
            double[] r = mul(ry, rx);
            m = mul(r, m);
            o = apply(r, o);
        }
        return box(m, lx + o[0], ly + o[1], lz + o[2], color, glow, (int) Math.floor(lx), (int) Math.floor(ly + 0.5), (int) Math.floor(lz));
    }

    static double[] rotY(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{c, 0, s, 0, 1, 0, -s, 0, c}; }
    static double[] rotX(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[]{1, 0, 0, 0, c, -s, 0, s, c}; }
    static double[] apply(double[] m, double[] v) {
        return new double[]{m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[3] * v[0] + m[4] * v[1] + m[5] * v[2], m[6] * v[0] + m[7] * v[1] + m[8] * v[2]};
    }

    /**
     * Un cuerpo de criatura: cajas en su marco (x a su derecha, y arriba, z hacia delante), en "píxeles"
     * de modelo ({@code px} bloques cada uno), giradas con su yaw de Minecraft (0 = mira al sur, +Z).
     */
    private static final class Body {
        final List<Box> out;
        final double fx, fy, fz, px, rX, rZ, fX, fZ;
        final int lx, ly, lz;

        Body(List<Box> out, double x, double y, double z, float yaw, double px, int lightY) {
            this.out = out;
            this.fx = x; this.fy = y; this.fz = z; this.px = px;
            double a = Math.toRadians(yaw);
            this.fX = -Math.sin(a); this.fZ = Math.cos(a);   // delante
            this.rX = -fZ; this.rZ = fX;                     // su derecha (perpendicular)
            this.lx = (int) Math.floor(x); this.ly = lightY; this.lz = (int) Math.floor(z);
        }

        /** Caja de {@code (x0,y0,z0)} a {@code (x1,y1,z1)} en píxeles de modelo. */
        void cube(double x0, double y0, double z0, double x1, double y1, double z1, int color) {
            cube(x0, y0, z0, x1, y1, z1, color, false);
        }

        void cube(double x0, double y0, double z0, double x1, double y1, double z1, int color, boolean glow) {
            double sx = (x1 - x0) * px, sy = (y1 - y0) * px, sz = (z1 - z0) * px;
            double[] m = {rX * sx, 0, fX * sz, 0, sy, 0, rZ * sx, 0, fZ * sz};
            double ox = fx + rX * x0 * px + fX * z0 * px, oy = fy + y0 * px, oz = fz + rZ * x0 * px + fZ * z0 * px;
            Box b = box(m, ox, oy, oz, color, glow, lx, ly, lz);
            if (b != null) out.add(b);
        }
    }

    /** Los colores de un humanoide: piel, pelo, camiseta, pantalón, zapatos. */
    record Look(int skin, int hair, int shirt, int pants, int shoes, int eyes) {}

    static int hashColor(String s) {
        int h = s.toLowerCase(Locale.ROOT).hashCode();
        float hue = ((h >>> 8) & 0xFF) / 255f, sat = 0.45f + ((h >>> 4) & 0xF) / 60f;
        return java.awt.Color.HSBtoRGB(hue, Math.min(0.8f, sat), 0.55f) & 0xFFFFFF;
    }

    static Look look(String type, String name) {
        return switch (type) {
            case "PLAYER" -> new Look(0xC8A07E, 0x3A2A1C, hashColor(name), 0x2C2E6A, 0x404040, 0x4A5FB0);
            case "MANNEQUIN" -> new Look(0xC8A07E, 0x2A2018, 0x2E2E34, 0x202028, 0x1A1A1A, 0x3A3A3A);
            case "ZOMBIE", "ZOMBIE_VILLAGER" -> new Look(0x5E8E4E, 0x3E6A34, 0x2E9AA0, 0x3A3A8A, 0x404040, 0x101010);
            case "HUSK" -> new Look(0xA08E64, 0x7A6A48, 0x7A6A48, 0x5A4E36, 0x4A4030, 0x101010);
            case "DROWNED" -> new Look(0x4E9A8E, 0x2E6E64, 0x6A9A70, 0x3A6A5A, 0x2E4A44, 0x7FE0FF);
            case "SKELETON", "STRAY", "BOGGED" -> new Look(0xC8C8C0, 0xB4B4AC, 0xBEBEB6, 0xB0B0A8, 0xA0A098, 0x202020);
            case "WITHER_SKELETON" -> new Look(0x2A2A2A, 0x202020, 0x262626, 0x222222, 0x1A1A1A, 0x0A0A0A);
            case "VILLAGER", "WANDERING_TRADER" -> new Look(0xB4846C, 0x6B4A30, 0x6B4A30, 0x5A3E28, 0x3A2A1C, 0x2E7D32);
            case "PILLAGER", "VINDICATOR", "EVOKER", "ILLUSIONER" -> new Look(0x8A8E8C, 0x2A2A2A, 0x3A3E44, 0x2E2E34, 0x1E1E1E, 0x2E6E3A);
            case "WITCH" -> new Look(0xA88870, 0x3A2A4A, 0x4A2A6A, 0x3A2A4A, 0x2A1A2A, 0x2E7D32);
            case "PIGLIN", "PIGLIN_BRUTE", "ZOMBIFIED_PIGLIN" -> new Look(0xE4A49A, 0x6A4A2A, 0x7A5A34, 0x5A4026, 0x3A2A1C, 0x101010);
            case "ENDERMAN" -> new Look(0x111114, 0x0C0C0E, 0x111114, 0x0E0E10, 0x0C0C0E, 0xD27EFF);
            case "ARMOR_STAND" -> new Look(0x9C7A4C, 0x9C7A4C, 0x9C7A4C, 0x9C7A4C, 0x7A7A7A, 0x9C7A4C);
            default -> new Look(0x9A9A9A, 0x7A7A7A, 0x8A8A8A, 0x6A6A6A, 0x5A5A5A, 0x202020);
        };
    }

    static int animalColor(String type) {
        return switch (type) {
            case "COW" -> 0x4E3626;
            case "MOOSHROOM" -> 0xA02A22;
            case "PIG" -> 0xEFA6A0;
            case "SHEEP" -> 0xE6E6E2;
            case "HORSE", "DONKEY", "MULE", "CAMEL" -> 0x8A5A30;
            case "LLAMA", "TRADER_LLAMA", "GOAT" -> 0xD6CCB4;
            case "WOLF" -> 0xD4D0CC;
            case "FOX" -> 0xD8782E;
            case "CAT", "OCELOT" -> 0xC9A060;
            case "POLAR_BEAR" -> 0xEEEEE8;
            case "PANDA" -> 0xE8E8E8;
            case "SPIDER" -> 0x3A322C;
            case "CAVE_SPIDER" -> 0x1E3A40;
            case "HOGLIN", "ZOGLIN" -> 0x9A6A54;
            case "RAVAGER" -> 0x5A5650;
            case "ARMADILLO" -> 0xA4706A;
            case "SNIFFER" -> 0x8A3A2A;
            case "CHICKEN" -> 0xF0F0F0;
            case "RABBIT" -> 0x9A7A5A;
            case "CREEPER" -> 0x5DAA48;
            case "IRON_GOLEM" -> 0xC6BEB2;
            case "SLIME" -> 0x6EBE5A;
            case "MAGMA_CUBE" -> 0x4A1E0E;
            case "BOAT", "OAK_BOAT", "CHEST_BOAT" -> 0x8A6A40;
            case "MINECART" -> 0x6A6A6A;
            default -> 0x7C7C7C;
        };
    }

    static boolean humanoid(String t) {
        return switch (t) {
            case "PLAYER", "MANNEQUIN", "ZOMBIE", "ZOMBIE_VILLAGER", "HUSK", "DROWNED", "SKELETON", "STRAY", "BOGGED",
                 "WITHER_SKELETON", "VILLAGER", "WANDERING_TRADER", "PILLAGER", "VINDICATOR", "EVOKER", "ILLUSIONER", "WITCH",
                 "PIGLIN", "PIGLIN_BRUTE", "ZOMBIFIED_PIGLIN", "ENDERMAN", "ARMOR_STAND" -> true;
            default -> false;
        };
    }

    static boolean quadruped(String t) {
        return switch (t) {
            case "COW", "MOOSHROOM", "PIG", "SHEEP", "HORSE", "DONKEY", "MULE", "CAMEL", "LLAMA", "TRADER_LLAMA", "GOAT",
                 "WOLF", "FOX", "CAT", "OCELOT", "POLAR_BEAR", "PANDA", "HOGLIN", "ZOGLIN", "RAVAGER", "ARMADILLO", "SNIFFER",
                 "SPIDER", "CAVE_SPIDER" -> true;
            default -> false;
        };
    }

    /**
     * El cuerpo de una criatura con su forma. {@code w}/{@code h}: su caja de colisión; {@code yaw}: hacia
     * dónde mira el cuerpo; {@code sneaking}: agachado (jugadores).
     */
    static void creature(List<Box> out, String type, String name, double x, double y, double z, float yaw,
                         double w, double h, boolean sneaking, boolean baby) {
        int lightY = (int) Math.floor(y + Math.min(h, 1.6) * 0.8);
        if (humanoid(type)) {
            // 32 "píxeles" de alto como el modelo de Minecraft (el de los jugadores: 1,8 bloques)
            double ph = sneaking ? h / 0.83 : h;
            Body b = new Body(out, x, y, z, yaw, ph / 32.0, lightY);
            Look l = look(type, name);
            boolean thin = type.contains("SKELETON") || type.equals("STRAY") || type.equals("BOGGED") || type.equals("ENDERMAN");
            double limb = thin ? 1 : 2, legLen = type.equals("ENDERMAN") ? 15 : 12;
            double hip = sneaking ? legLen - 2 : legLen;
            // piernas (con zapatos)
            b.cube(-2 - limb, 0, -limb, -2 + limb, 2, limb, l.shoes());
            b.cube(2 - limb, 0, -limb, 2 + limb, 2, limb, l.shoes());
            b.cube(-2 - limb, 2, -limb, -2 + limb, hip, limb, l.pants());
            b.cube(2 - limb, 2, -limb, 2 + limb, hip, limb, l.pants());
            // cuerpo (inclinado hacia delante si se agacha: basta con adelantarlo)
            double lean = sneaking ? 2 : 0;
            b.cube(-4, hip, -2 + lean, 4, hip + 12, 2 + lean, l.shirt());
            // brazos: camiseta arriba, piel abajo (los aldeanos los llevan cruzados delante)
            if (type.equals("VILLAGER") || type.equals("WANDERING_TRADER")) {
                b.cube(-4, hip + 5, 2 + lean, 4, hip + 9, 5 + lean, l.shirt());
            } else {
                double armLen = type.equals("ENDERMAN") ? 18 : 12;
                b.cube(-4 - 2 * limb, hip + 12 - 4, -limb + lean, -4, hip + 12, limb + lean, l.shirt());
                b.cube(4, hip + 12 - 4, -limb + lean, 4 + 2 * limb, hip + 12, limb + lean, l.shirt());
                b.cube(-4 - 2 * limb, hip + 12 - armLen, -limb + lean, -4, hip + 12 - 4, limb + lean, l.skin());
                b.cube(4, hip + 12 - armLen, -limb + lean, 4 + 2 * limb, hip + 12 - 4, limb + lean, l.skin());
            }
            // cabeza: piel, pelo por arriba y por detrás, y los ojos en la cara
            double hy = hip + 12, hz = lean;
            b.cube(-4, hy, -4 + hz, 4, hy + 8, 4 + hz, l.skin());
            b.cube(-4.05, hy + 6, -4.05 + hz, 4.05, hy + 8.05, 4.05 + hz, l.hair());
            b.cube(-4.05, hy + 2, -4.05 + hz, 4.05, hy + 6, -3.5 + hz, l.hair());
            boolean glowEyes = type.equals("ENDERMAN") || type.equals("DROWNED");
            b.cube(-3, hy + 3, 4 + hz, -1, hy + 4, 4.08 + hz, 0xF4F4F4, glowEyes);
            b.cube(1, hy + 3, 4 + hz, 3, hy + 4, 4.08 + hz, 0xF4F4F4, glowEyes);
            b.cube(-2, hy + 3, 4.02 + hz, -1, hy + 4, 4.1 + hz, l.eyes(), glowEyes);
            b.cube(1, hy + 3, 4.02 + hz, 2, hy + 4, 4.1 + hz, l.eyes(), glowEyes);
            if (type.equals("VILLAGER") || type.equals("WANDERING_TRADER") || type.equals("WITCH") || type.contains("PIGLIN"))
                b.cube(-1, hy + 1, 4 + hz, 1, hy + 5, 6 + hz, type.contains("PIGLIN") ? 0xD88A80 : l.skin());   // la nariz
            return;
        }
        int c = animalColor(type);
        if (type.equals("CREEPER")) {
            Body b = new Body(out, x, y, z, yaw, h / 26.0, lightY);
            int dark = 0x3E7A30;
            for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1}) b.cube(sx * 2 - 2, 0, sz * 3 - 2, sx * 2 + 2, 6, sz * 3 + 2, dark);
            b.cube(-4, 6, -2, 4, 18, 2, c);
            b.cube(-4, 18, -4, 4, 26, 4, c);
            b.cube(-3, 22, 4, -1, 24, 4.1, 0x101010);
            b.cube(1, 22, 4, 3, 24, 4.1, 0x101010);
            b.cube(-1, 19, 4, 1, 22, 4.1, 0x101010);
            return;
        }
        if (quadruped(type)) {
            boolean spider = type.contains("SPIDER");
            double len = Math.max(w * 1.5, 0.6);   // las cajas de colisión son cuadradas; los cuerpos, no
            double legH = spider ? h * 0.35 : h * (baby ? 0.3 : 0.42);
            double bodyH = spider ? h * 0.65 : h * 0.4, bodyW = w * 0.8;
            Body b = new Body(out, x, y, z, yaw, 1.0, lightY);
            int leg = mixc(c, 0x000000, 0.25);
            if (spider) {
                for (int i = 0; i < 4; i++) for (int sx : new int[]{-1, 1}) {
                    double zz = -len * 0.35 + i * len * 0.22;
                    b.cube(sx > 0 ? bodyW / 2 : -bodyW / 2 - w * 0.6, legH * 0.6, zz, sx > 0 ? bodyW / 2 + w * 0.6 : -bodyW / 2, legH * 0.6 + 0.1, zz + 0.1, leg);
                }
            } else {
                double lw = Math.max(0.12, w * 0.22);
                for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1})
                    b.cube(sx * bodyW * 0.3 - lw / 2, 0, sz * len * 0.33 - lw / 2, sx * bodyW * 0.3 + lw / 2, legH, sz * len * 0.33 + lw / 2, leg);
            }
            b.cube(-bodyW / 2, legH, -len / 2, bodyW / 2, legH + bodyH, len / 2, c);
            if (type.equals("COW")) b.cube(-bodyW / 2 - 0.01, legH + bodyH * 0.3, -len * 0.2, bodyW / 2 + 0.01, legH + bodyH * 0.8, len * 0.15, 0xE6E2DA);
            double hs = Math.max(0.25, Math.min(h * (spider ? 0.55 : 0.42), w * 0.75));
            double headY = spider ? legH : legH + bodyH * 0.55;
            int hc = type.equals("SHEEP") ? 0xC8B49A : type.equals("PANDA") ? 0xE8E8E8 : c;
            b.cube(-hs / 2, headY, len / 2 - hs * 0.15, hs / 2, headY + hs, len / 2 + hs * 0.85, hc);
            double ey = headY + hs * 0.6, ez = len / 2 + hs * 0.85;
            int eye = spider ? 0xB01818 : 0x101010;
            b.cube(-hs * 0.35, ey, ez, -hs * 0.15, ey + hs * 0.12, ez + 0.01, eye, spider);
            b.cube(hs * 0.15, ey, ez, hs * 0.35, ey + hs * 0.12, ez + 0.01, eye, spider);
            if (type.equals("PIG")) b.cube(-hs * 0.25, headY + hs * 0.15, ez, hs * 0.25, headY + hs * 0.4, ez + hs * 0.1, 0xE58A86);
            if (!spider) b.cube(-0.04, legH + bodyH * 0.5, -len / 2 - Math.max(0.1, h * 0.3), 0.04, legH + bodyH * 0.95, -len / 2, c);   // la cola
            return;
        }
        if (type.equals("CHICKEN")) {
            Body b = new Body(out, x, y, z, yaw, h / 16.0, lightY);
            b.cube(-0.5, 0, -0.5, 0.5, 5, 0.5, 0xE0A020);
            b.cube(-3, 5, -4, 3, 11, 4, c);
            b.cube(-2, 9, 2, 2, 15, 5, c);
            b.cube(-2, 11, 5, 2, 13, 7, 0xE0A020);
            b.cube(-1, 9, 5, 1, 11, 6, 0xC81E1E);
            return;
        }
        // cualquier otra cosa: su caja, de su color
        Body b = new Body(out, x, y, z, yaw, 1.0, lightY);
        b.cube(-w / 2, 0, -w / 2, w / 2, h, w / 2, c);
    }

    static int mixc(int a, int b, double t) {
        return Camera.mixPublic(a, b, t);
    }

    // ------------------------------------------------------------------
    //  Dibujar
    // ------------------------------------------------------------------

    /**
     * Pasa todas las cajas por la foto. {@code depth}: lo que ya había en cada píxel (bloques); se
     * actualiza. {@code dirs}: la dirección del rayo de cada píxel (x, y, z seguidos).
     */
    static void draw(BufferedImage im, double[] depth, double[] dirs, Camera.Shot s, List<Box> boxes, double range,
                     double day, int fogColor) {
        int S = Camera.S;
        double ex = s.eye().getX(), ey = s.eye().getY(), ez = s.eye().getZ();
        for (Box b : boxes) {
            // dónde cae en la foto (por las 8 esquinas); si alguna está detrás de la cámara, toda la foto
            int x0 = S, y0 = S, x1 = -1, y1 = -1;
            boolean behind = false, anyFront = false;
            for (int k = 0; k < 8; k++) {
                double vx = b.corners()[k * 3] - ex, vy = b.corners()[k * 3 + 1] - ey, vz = b.corners()[k * 3 + 2] - ez;
                double zf = vx * s.fwd().getX() + vy * s.fwd().getY() + vz * s.fwd().getZ();
                if (zf < 0.05) { behind = true; continue; }
                anyFront = true;
                double fx = (vx * s.right().getX() + vy * s.right().getY() + vz * s.right().getZ()) / zf / s.tanHalf();
                double fy = (vx * s.up().getX() + vy * s.up().getY() + vz * s.up().getZ()) / zf / s.tanHalf();
                int px = (int) Math.floor((fx + 1) / 2 * S), py = (int) Math.floor((1 - fy) / 2 * S);
                x0 = Math.min(x0, px); x1 = Math.max(x1, px); y0 = Math.min(y0, py); y1 = Math.max(y1, py);
            }
            if (!anyFront) continue;
            if (behind) { x0 = 0; y0 = 0; x1 = S - 1; y1 = S - 1; }
            x0 = Math.max(0, x0 - 1); y0 = Math.max(0, y0 - 1); x1 = Math.min(S - 1, x1 + 1); y1 = Math.min(S - 1, y1 + 1);
            if (x0 > x1 || y0 > y1) continue;
            double[] inv = b.inv();
            double rx = ex - b.ox(), ry = ey - b.oy(), rz = ez - b.oz();
            double lo0 = inv[0] * rx + inv[1] * ry + inv[2] * rz, lo1 = inv[3] * rx + inv[4] * ry + inv[5] * rz, lo2 = inv[6] * rx + inv[7] * ry + inv[8] * rz;
            double light = -1;
            for (int j = y0; j <= y1; j++) {
                for (int i = x0; i <= x1; i++) {
                    int p = j * S + i;
                    double dx = dirs[p * 3], dy = dirs[p * 3 + 1], dz = dirs[p * 3 + 2];
                    double d0 = inv[0] * dx + inv[1] * dy + inv[2] * dz, d1 = inv[3] * dx + inv[4] * dy + inv[5] * dz, d2 = inv[6] * dx + inv[7] * dy + inv[8] * dz;
                    double tmin = 0.05, tmax = Math.min(range, depth[p]);
                    int axis = -1, sign = 0;
                    double[] o = {lo0, lo1, lo2}, d = {d0, d1, d2};
                    boolean miss = false;
                    for (int a = 0; a < 3 && !miss; a++) {
                        if (Math.abs(d[a]) < 1e-12) {
                            if (o[a] < 0 || o[a] > 1) miss = true;
                            continue;
                        }
                        double ta = (0 - o[a]) / d[a], tb = (1 - o[a]) / d[a];
                        int sg = -1;
                        if (ta > tb) { double tt = ta; ta = tb; tb = tt; sg = 1; }
                        if (ta > tmin) { tmin = ta; axis = a; sign = sg; }
                        if (tb < tmax) tmax = tb;
                        if (tmin > tmax) miss = true;
                    }
                    if (miss || axis < 0) continue;
                    if (light < 0) light = lightAt(s, b.lx(), b.ly(), b.lz(), day);
                    double shade = axis == 1 ? (sign < 0 ? 0.55 : 1.0) : axis == 0 ? 0.82 : 0.7;
                    int c = b.glow() ? b.color() : Camera.scalePublic(b.color(), shade * light);
                    double f = Math.pow(tmin / range, 1.6);
                    c = Camera.mixPublic(c, fogColor, f * 0.85);
                    im.setRGB(i, j, c);
                    depth[p] = tmin;
                }
            }
        }
    }

    /** La luz donde está el cuerpo (cielo según la hora, o antorchas). */
    static double lightAt(Camera.Shot s, int x, int y, int z, double day) {
        ChunkSnapshot cs = s.chunks().get(((long) (x >> 4) << 32) ^ ((z >> 4) & 0xFFFFFFFFL));
        if (cs == null || y < s.minY() || y >= s.maxY()) return 0.5 + 0.5 * day;
        try {
            int sky = cs.getBlockSkyLight(x & 15, y, z & 15), emit = cs.getBlockEmittedLight(x & 15, y, z & 15);
            double l = Math.max(sky / 15.0 * day, emit / 15.0 * 0.9);
            return 0.1 + 0.9 * Math.pow(l, 1.3);
        } catch (RuntimeException ex) {
            return 0.5 + 0.5 * day;
        }
    }

    /** Para pruebas y para el registro: cuántas cajas tiene cada cosa. */
    static List<Box> of(String type, double x, double y, double z, float yaw, double w, double h) {
        List<Box> l = new ArrayList<>();
        creature(l, type, type, x, y, z, yaw, w, h, false, false);
        return l;
    }
}
