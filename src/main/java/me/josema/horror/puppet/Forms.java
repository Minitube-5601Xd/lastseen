package me.josema.horror.puppet;

import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Las formas verdaderas de LOS PRESTADOS (1.3.1). Cada especie tiene su propia anatomía, su forma
 * de moverse y su ataque. Ninguna es "el mismo monstruo con otra textura".
 *
 * <ul>
 *   <li><b>La Res</b> (vaca) — se levanta sobre cuatro patas de casi tres bloques, con las rodillas al
 *       revés. El cuello se estira hacia delante y hacia ABAJO: la cabeza cuelga más baja que el
 *       cuerpo y puede girar del todo. A veces la cabeza da un tirón de lado. Ataca embistiendo con
 *       el cuello (alcance largo). Acecha despacio, se para en seco y arranca a galope.</li>
 *   <li><b>El Vellón</b> (oveja) — la lana se queda en alto, sobre seis patas finas y negras con las
 *       rodillas por ENCIMA del cuerpo, como una araña. No tiene cabeza: la cara (un parche oscuro
 *       con dos ojos desparejos) se desliza alrededor de la lana para mirarte. Corre a trompicones y
 *       se congela; ataca dejándose caer encima.</li>
 *   <li><b>El Cebado</b> (cerdo) — el cuerpo se alarga en tres tramos que serpentean, sobre cuatro
 *       brazos con los codos en alto, como alguien gateando mal. La cabeza está del revés. Va pegado
 *       al suelo, constante, y muerde de cerca y deprisa.</li>
 * </ul>
 *
 * Todas usan {@code unfold}: 0 = plegada, con el tamaño y la silueta del animal (para el cambio
 * sin saltos), 1 = forma completa. Se envían como {@link Transformation} explícitas, igual que el
 * humanoide (sin matrices: ver la explicación del parpadeo en {@link Silhouette}).
 */
public final class Forms {
    private Forms() {}

    public enum Species { COW, SHEEP, PIG }

    public static Silhouette.Plan plan(Species s) {
        return switch (s) {
            case COW -> new Res();
            case SHEEP -> new Vellon();
            case PIG -> new Cebado();
        };
    }

    /** Materiales por defecto de cada pieza (mismo orden que {@code pose}). */
    public static String[] defaultBlocks(Species s) {
        String brown = "minecraft:brown_terracotta", white = "minecraft:white_terracotta",
                black = "minecraft:black_terracotta", wool = "minecraft:white_wool",
                gray = "minecraft:gray_terracotta", pink = "minecraft:pink_terracotta",
                pinkC = "minecraft:pink_concrete";
        return switch (s) {
            case COW -> new String[]{brown, white, brown, white, brown, brown, brown, brown, black, black, black, black};
            case SHEEP -> new String[]{wool, wool, black, gray, gray, gray, gray, gray, gray, black, black, black, black, black, black};
            case PIG -> new String[]{pink, pink, pink, pink, pinkC, pink, pink, pink, pink, white, white, white, white};
        };
    }

    /** Caja de golpes aproximada de la forma completa: {ancho, alto}. */
    public static float[] hitbox(Species s) {
        return switch (s) {
            case COW -> new float[]{1.3f, 3.4f};
            case SHEEP -> new float[]{1.8f, 2.6f};
            case PIG -> new float[]{1.2f, 1.1f};
        };
    }

    /** Forma de andar recomendada para el {@link Chaser}. */
    public static String gait(Species s) {
        return switch (s) {
            case COW -> "gallop";
            case SHEEP -> "skitter";
            case PIG -> "crawl";
        };
    }

    // ------------------------------------------------------------------
    //  EL INVITADO LARGO (1.4) — la figura del barranco
    // ------------------------------------------------------------------

    /**
     * La Tibicena como lo describió Juan Manuel, pasado por un juego que no sabía dibujarlo:
     * un humanoide de ~3,9 bloques, hombros hundidos, cuello fino adelantado, cabeza demasiado
     * pequeña e inclinada hacia un lado, un hocico oscuro (como un perro que aprendió a ir erguido)
     * y dos cuernos curvados hacia atrás. Los brazos le llegan por debajo de las rodillas.
     *
     * Piezas: 0-5 humanoide (cabeza, torso, brazos, piernas), 6 cuello, 7 hocico,
     * 8-9 cuerno izquierdo (base, punta), 10-11 cuerno derecho; 12-13 ojos (rojizos y apagados).
     */
    public static Silhouette.Plan tibicena(Silhouette.Proportions p) {
        // El cuello añade altura: se reescala todo para que piernas+torso+cuello+cabeza = la altura pedida.
        float neckUp = p.head() * 0.9f * (float) Math.cos(0.55);
        float f = p.height() / (p.height() + neckUp);
        return new Tibicena(new Silhouette.Proportions(p.legHeight() * f, p.legWidth() * f, p.torsoHeight() * f,
                p.torsoWidth() * f, p.torsoDepth() * f, p.head() * f, p.armLength() * f, p.armWidth() * f));
    }

    public static final int TIBICENA_PARTS = 13;   // 1.4.2: + la cola

    static final class Tibicena implements Silhouette.Plan {
        private final Silhouette.Proportions p;
        private final float neckLen;

        Tibicena(Silhouette.Proportions p) {
            this.p = p;
            this.neckLen = p.head() * 0.9f;
        }

        @Override public int bodyParts() { return TIBICENA_PARTS; }
        @Override public float stride() { return p.legHeight(); }

        /** Altura de los hombros (con lo agachado que esté). */
        private Vector3f shoulder(Silhouette.Pose s) {
            // igual que Silhouette.walking (con la zancada x0.75): mismo torso, misma cadera
            float amp = s.amp() * 0.75f;
            float legA = (float) Math.sin(s.swing()) * 0.62f * amp;
            float lean = (float) Math.toRadians(38f * s.crouch()) + 0.04f * amp;
            float legH = p.legHeight() * (1f - 0.35f * s.crouch());
            float hipY = legH * (float) Math.cos(legA) + p.legWidth() / 2 * (float) Math.abs(Math.sin(legA));
            Quaternionf qTorso = new Quaternionf().rotateY(legA * 0.12f).rotateX(lean);
            return new Vector3f(0, p.torsoHeight(), 0).rotate(qTorso).add(0, hipY, 0);
        }

        private Quaternionf neckQ() { return new Quaternionf().rotateX((float) Math.PI + 0.55f); } // arriba y adelante

        private Quaternionf headQ(Silhouette.Pose s) {
            return new Quaternionf().rotateY(rad(-s.headRel())).rotateX(rad(s.pitch() + 8f)).rotateZ(0.2f); // ladeada
        }

        private Vector3f headBase(Silhouette.Pose s) { return tip(shoulder(s), neckQ(), neckLen); }

        @Override public float height(Silhouette.Pose s) { return headBase(s).y + p.head() * 2.2f; }
        @Override public float eyeHeight(Silhouette.Pose s) { return headBase(s).y + p.head() * 0.55f; }

        @Override
        public Transformation[] pose(Silhouette.Pose s) {
            // Cuerpo humanoide (con el andar de 1.4.1, zancada algo más corta); lo encorvado lo da el cuello
            Silhouette.Pose body0 = new Silhouette.Pose(s.swing(), s.amp() * 0.75f, s.bodyYaw(), s.headRel(), s.pitch(),
                    s.thin(), s.crouch(), false, false, 1f, s.strike(), s.time());
            Transformation[] h = Silhouette.walking(p, body0);
            Transformation[] t = new Transformation[s.eyes() ? TIBICENA_PARTS + 2 : TIBICENA_PARTS];
            System.arraycopy(h, 0, t, 0, 6);
            Quaternionf body = bodyQ(s.bodyYaw());
            float thin = s.thin(), hd = p.head();
            Vector3f sh = shoulder(s);
            Vector3f base = headBase(s);
            Quaternionf hq = headQ(s);
            // la cabeza va encima del cuello, no de los hombros
            t[0] = Silhouette.part(body, thin, base, hq, new Vector3f(-hd / 2, 0, -hd / 2), new Vector3f(hd, hd, hd));
            t[6] = seg(body, thin, sh, neckQ(), hd * 0.28f, neckLen);
            // hocico: sale de la mitad baja de la cara
            float sw = hd * 0.42f, sht = hd * 0.36f, sl = hd * 0.6f;
            t[7] = Silhouette.part(body, thin, base, hq, new Vector3f(-sw / 2, hd * 0.06f, hd / 2 - 0.02f), new Vector3f(sw, sht, sl));
            // cuernos: hacia arriba y afuera, y la punta curvada hacia atrás
            for (int side = 0; side < 2; side++) {
                float sx = side == 0 ? 1f : -1f;
                Vector3f root = new Vector3f(sx * hd * 0.28f, hd * 0.95f, -hd * 0.05f).rotate(hq).add(base.x, base.y, base.z);
                Quaternionf q1 = new Quaternionf(hq).mul(new Quaternionf().rotateX(-0.35f).rotateZ(sx * ((float) Math.PI - 0.55f)));
                float l1 = hd * 0.75f, l2 = hd * 0.6f;
                Vector3f mid = tip(root, q1, l1);
                Quaternionf q2 = new Quaternionf(hq).mul(new Quaternionf().rotateX(-1.15f).rotateZ(sx * ((float) Math.PI - 0.25f)));
                t[8 + side * 2] = seg(body, thin, root, q1, hd * 0.16f, l1);
                t[9 + side * 2] = seg(body, thin, mid, q2, hd * 0.1f, l2);
            }
            // 1.4.2 — la cola: larga, fina, cuelga hacia atrás. Casi nunca se mueve; cuando lo hace es UNA
            // vez, despacio (el "unfold" de esta forma es la cola: 1 = quieta, 0.5 = el punto más ladeado).
            {
                float amp = s.amp() * 0.75f;
                float legA = (float) Math.sin(s.swing()) * 0.62f * amp;
                float legH = p.legHeight() * (1f - 0.35f * s.crouch());
                float hipY = legH * (float) Math.cos(legA) + p.legWidth() / 2 * (float) Math.abs(Math.sin(legA));
                float wag = (float) Math.sin(Math.PI * Math.max(0f, Math.min(1f, s.unfold())));
                Vector3f root = new Vector3f(0, hipY + p.legWidth() * 0.2f, -p.legWidth() * 0.55f);
                Quaternionf tq = new Quaternionf().rotateZ(0.8f * wag).rotateX(0.42f + 0.25f * s.crouch());
                t[12] = seg(body, thin, root, tq, hd * 0.16f, p.legHeight() * 0.78f);
            }
            if (s.eyes()) {
                float ew = hd * 0.13f, eh = hd * 0.08f;
                t[13] = eye(body, thin, base, hq, hd * 0.2f, hd * 0.6f, hd / 2, ew, eh, s.eyesOpen());
                t[14] = eye(body, thin, base, hq, -hd * 0.2f, hd * 0.6f, hd / 2, ew, eh, s.eyesOpen());
            }
            return t;
        }
    }

    // ------------------------------------------------------------------
    //  Utilidades
    // ------------------------------------------------------------------

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    static float rad(float deg) { return (float) Math.toRadians(deg); }

    static Quaternionf bodyQ(float bodyYawDeg) { return new Quaternionf().rotateY(rad(-bodyYawDeg)); }

    /** Caja centrada en {@code center}, girada {@code q}. */
    static Transformation box(Quaternionf body, float thin, Vector3f center, Quaternionf q, float sx, float sy, float sz) {
        return Silhouette.part(body, thin, center, q, new Vector3f(-sx / 2, -sy / 2, -sz / 2), new Vector3f(sx, sy, sz));
    }

    /** Segmento que sale de {@code from} a lo largo de q·(0,-1,0). */
    static Transformation seg(Quaternionf body, float thin, Vector3f from, Quaternionf q, float w, float len) {
        return Silhouette.part(body, thin, from, q, new Vector3f(-w / 2, -len, -w / 2), new Vector3f(w, len, w));
    }

    static Vector3f tip(Vector3f from, Quaternionf q, float len) {
        return new Vector3f(0, -len, 0).rotate(q).add(from.x, from.y, from.z);
    }

    /** Ojo pegado a una cara: {@code (x, y)} relativos al centro de la cara, {@code z} = profundidad de la cara. */
    static Transformation eye(Quaternionf body, float thin, Vector3f center, Quaternionf q, float x, float y, float z,
                              float w, float h, boolean open) {
        float ew = open ? w : 0f, eh = open ? h : 0f;
        return Silhouette.part(body, thin, center, q, new Vector3f(x - w / 2, y - h / 2, z + 0.006f),
                new Vector3f(ew, eh, 0.02f));
    }

    // ------------------------------------------------------------------
    //  LA RES (vaca)
    // ------------------------------------------------------------------

    static final class Res implements Silhouette.Plan {
        @Override public int bodyParts() { return 12; }
        @Override public float stride() { return 1.2f; }

        private float hip(Silhouette.Pose s) {
            // La cadera queda a la altura que hace que las patas (en reposo) toquen el suelo.
            float u = s.unfold();
            float up = lerp(0.38f, 1.55f, u), low = lerp(0.38f, 1.45f, u);
            float a1 = 0.5f * u, a2 = -0.45f * u;
            return (float) (up * Math.cos(a1) * Math.cos(0.18f * u) + low * Math.cos(a2));
        }

        private Layout layout(Silhouette.Pose s) {
            float u = s.unfold(), st = s.strike();
            float phase = s.swing(), amp = s.amp();
            float H = hip(s) + 0.05f * amp * (float) Math.abs(Math.sin(phase));
            float L = lerp(1.3f, 1.7f, u), W = lerp(0.85f, 0.5f, u), Hb = lerp(0.75f, 0.45f, u);
            Layout o = new Layout();
            o.H = H; o.L = L; o.W = W; o.Hb = Hb;
            o.neckBase = new Vector3f(0, H + Hb * 0.55f, L / 2 - 0.05f);
            float neckA = lerp(-2.09f, -0.98f, u) - 0.42f * st;
            o.neckQ = new Quaternionf().rotateY(rad(-s.headRel() * 0.5f)).rotateX(neckA);
            o.neckLen = lerp(0.35f, 1.9f, u) + 0.7f * st;
            Vector3f nt = tip(o.neckBase, o.neckQ, o.neckLen);
            // Tirón de cabeza: cada ~2.4 s, 3 ticks ladeada (solo ya desplegada).
            float jerk = (u > 0.9f && s.time() % 47 < 3) ? 0.6f : 0f;
            o.headQ = new Quaternionf().rotateY(rad(-s.headRel())).rotateX(rad(s.pitch())).rotateZ(jerk);
            o.head = new Vector3f(0, -0.05f, 0.25f).rotate(o.headQ).add(nt.x, nt.y, nt.z);
            return o;
        }

        @Override public float height(Silhouette.Pose s) {
            Layout o = layout(s);
            return Math.max(o.H + o.Hb, o.head.y + 0.3f);
        }

        @Override public float eyeHeight(Silhouette.Pose s) { return layout(s).head.y + 0.15f; }

        @Override
        public Transformation[] pose(Silhouette.Pose s) {
            Layout o = layout(s);
            float u = s.unfold(), thin = s.thin();
            Quaternionf body = bodyQ(s.bodyYaw());
            Transformation[] t = new Transformation[s.eyes() ? 14 : 12];
            float bob = o.H + o.Hb * 0.3f;
            t[0] = box(body, thin, new Vector3f(0, bob, o.L / 4), new Quaternionf(), o.W, o.Hb, o.L / 2);
            // la mitad de atrás cuelga un poco (como una piel)
            t[1] = box(body, thin, new Vector3f(0, bob - 0.04f * u, -o.L / 4), new Quaternionf().rotateX(0.08f * u), o.W * 0.96f, o.Hb, o.L / 2);
            t[2] = seg(body, thin, o.neckBase, o.neckQ, lerp(0.4f, 0.17f, u), o.neckLen);
            t[3] = box(body, thin, o.head, o.headQ, 0.5f, 0.45f, 0.6f);
            float legW = lerp(0.18f, 0.11f, u);
            float up = lerp(0.38f, 1.55f, u), low = lerp(0.38f, 1.45f, u);
            float sw = (float) Math.sin(s.swing()) * 0.5f * s.amp();
            // FL, FR, BL, BR — pares en diagonal
            float[] xs = {1, -1, 1, -1}, zs = {1, 1, -1, -1}, ph = {1, -1, -1, 1};
            for (int i = 0; i < 4; i++) {
                Vector3f hip = new Vector3f(xs[i] * (o.W / 2 - legW / 2), o.H, zs[i] * (o.L / 2 - 0.15f));
                Quaternionf q1 = new Quaternionf().rotateX(0.5f * u + ph[i] * sw).rotateZ(xs[i] * 0.18f * u);
                Vector3f knee = tip(hip, q1, up);
                Quaternionf q2 = new Quaternionf().rotateX(-0.45f * u - ph[i] * sw * 0.6f);
                t[4 + i] = seg(body, thin, hip, q1, legW, up);
                t[8 + i] = seg(body, thin, knee, q2, legW * 0.85f, low);
            }
            if (s.eyes()) {
                // demasiado arriba y demasiado separados
                t[12] = eye(body, thin, o.head, o.headQ, 0.2f, 0.15f, 0.3f, 0.09f, 0.07f, s.eyesOpen());
                t[13] = eye(body, thin, o.head, o.headQ, -0.2f, 0.15f, 0.3f, 0.09f, 0.07f, s.eyesOpen());
            }
            return t;
        }

        private static final class Layout {
            float H, L, W, Hb, neckLen;
            Vector3f neckBase, head;
            Quaternionf neckQ, headQ;
        }
    }

    // ------------------------------------------------------------------
    //  EL VELLÓN (oveja)
    // ------------------------------------------------------------------

    static final class Vellon implements Silhouette.Plan {
        @Override public int bodyParts() { return 15; }
        @Override public float stride() { return 0.8f; }

        private float bodyY(Silhouette.Pose s) {
            float y = lerp(0.75f, 1.75f, s.unfold()) + 0.06f * s.amp() * (float) Math.abs(Math.sin(s.swing() * 2));
            return y - 0.9f * s.strike();
        }

        /** La cara gira ALREDEDOR de la lana para mirar (no tiene cuello). */
        private Vector3f face(Silhouette.Pose s, float W, float H, float L) {
            float r = (float) Math.toRadians(-s.headRel());
            float fx = -0.1f, fz = L / 2 + 0.03f;
            float x = (float) (fx * Math.cos(r) + fz * Math.sin(r));
            float z = (float) (-fx * Math.sin(r) + fz * Math.cos(r));
            return new Vector3f(x, bodyY(s) - H * 0.15f, z + 0.8f * s.strike());
        }

        @Override public float height(Silhouette.Pose s) { return bodyY(s) + 0.45f + 0.5f; }

        @Override public float eyeHeight(Silhouette.Pose s) { return bodyY(s) - 0.13f; }

        @Override
        public Transformation[] pose(Silhouette.Pose s) {
            float u = s.unfold(), thin = s.thin(), st = s.strike();
            Quaternionf body = bodyQ(s.bodyYaw());
            Transformation[] t = new Transformation[s.eyes() ? 17 : 15];
            float W = lerp(0.9f, 1.0f, u), H = lerp(0.85f, 0.9f, u), L = lerp(1.2f, 1.25f, u);
            float y = bodyY(s);
            Vector3f c = new Vector3f(0, y, 0.8f * st);
            Quaternionf tilt = new Quaternionf().rotateX(0.5f * st);
            t[0] = box(body, thin, c, tilt, W, H, L);
            t[1] = box(body, thin, new Vector3f(0.18f * u, y + H / 2 + 0.2f * u, -0.15f + 0.8f * st),
                    new Quaternionf().rotateZ(0.3f * u), 0.6f, 0.5f, 0.6f);
            Vector3f f = face(s, W, H, L);
            Quaternionf fq = new Quaternionf().rotateY(rad(-s.headRel()));
            t[2] = box(body, thin, f, fq, 0.5f, 0.35f, 0.06f);
            float legW = lerp(0.2f, 0.07f, u);
            float upLen = lerp(0.25f, 1.1f, u);
            float sw = (float) Math.sin(s.swing()) * 0.35f * s.amp();
            // L0 L1 L2 R0 R1 R2 (delante, medio, detrás); trípodes alternos
            for (int i = 0; i < 6; i++) {
                float side = i < 3 ? 1f : -1f;
                int row = i % 3;
                float z = (row == 0 ? 0.4f : row == 1 ? 0f : -0.4f) * L + 0.8f * st;
                boolean groupA = (i == 0 || i == 2 || i == 4);
                float swing = groupA ? sw : -sw;
                // temblor en reposo: de vez en cuando una pata se levanta sola
                float twitch = (s.amp() < 0.2f && (s.time() + i * 7) % 37 < 2) ? 0.35f : 0f;
                Vector3f hip = new Vector3f(side * W / 2, y, z);
                float az1 = side * lerp(0f, 2.5f, u);
                Quaternionf q1 = new Quaternionf().rotateX(swing + twitch).rotateZ(az1);
                Vector3f knee = tip(hip, q1, upLen);
                float az2 = side * 0.36f * u;
                float lowLen = (float) Math.max(0.2, knee.y / Math.cos(az2));
                Quaternionf q2 = new Quaternionf().rotateX(swing * 0.5f).rotateZ(az2);
                t[3 + i] = seg(body, thin, hip, q1, legW, upLen);
                t[9 + i] = seg(body, thin, knee, q2, legW * 0.8f, lowLen);
            }
            if (s.eyes()) {
                // desparejos: uno más alto que otro
                t[15] = eye(body, thin, f, fq, -0.12f, 0.03f, 0.03f, 0.08f, 0.08f, s.eyesOpen());
                t[16] = eye(body, thin, f, fq, 0.14f, -0.04f, 0.03f, 0.08f, 0.08f, s.eyesOpen());
            }
            return t;
        }
    }

    // ------------------------------------------------------------------
    //  EL CEBADO (cerdo)
    // ------------------------------------------------------------------

    static final class Cebado implements Silhouette.Plan {
        @Override public int bodyParts() { return 13; }
        @Override public float stride() { return 0.7f; }

        private record Chain(Vector3f[] c, Quaternionf[] q, float segLen, float w, float h) {}

        private Chain chain(Silhouette.Pose s) {
            float u = s.unfold(), st = s.strike();
            float segLen = lerp(0.35f, 1.0f, u), w = lerp(0.65f, 0.55f, u), h = lerp(0.6f, 0.45f, u);
            float y0 = lerp(0.5f, 0.55f, u);
            Vector3f[] c = new Vector3f[3];
            Quaternionf[] q = new Quaternionf[3];
            c[0] = new Vector3f(0, y0 + 0.15f * st, segLen + 0.6f * st);
            for (int i = 0; i < 3; i++) {
                float th = 0.25f * s.amp() * (float) Math.sin(s.swing() - i * 1.2f)
                        + 0.05f * (float) Math.sin(s.time() * 0.2f + i);
                q[i] = new Quaternionf().rotateY(th * u);
                if (i < 2) {
                    Vector3f back = new Vector3f(0, 0, -segLen).rotate(q[i]);
                    c[i + 1] = new Vector3f(c[i]).add(back.x, -0.15f * st * (i == 0 ? 1 : 0), back.z);
                }
            }
            return new Chain(c, q, segLen, w, h);
        }

        private Vector3f head(Silhouette.Pose s, Chain ch) {
            Vector3f f = new Vector3f(0, 0.05f + 0.1f * s.strike(), ch.segLen() / 2 + 0.22f).rotate(ch.q()[0]);
            return f.add(ch.c()[0].x, ch.c()[0].y, ch.c()[0].z);
        }

        @Override public float height(Silhouette.Pose s) {
            Chain ch = chain(s);
            return ch.c()[0].y + ch.h() / 2 + lerp(0.05f, 0.55f, s.unfold());
        }

        @Override public float eyeHeight(Silhouette.Pose s) { return head(s, chain(s)).y - 0.08f; }

        @Override
        public Transformation[] pose(Silhouette.Pose s) {
            float u = s.unfold(), thin = s.thin();
            Quaternionf body = bodyQ(s.bodyYaw());
            Chain ch = chain(s);
            Transformation[] t = new Transformation[s.eyes() ? 15 : 13];
            for (int i = 0; i < 3; i++) t[i] = box(body, thin, ch.c()[i], ch.q()[i], ch.w(), ch.h(), ch.segLen());
            Vector3f hc = head(s, ch);
            // la cabeza, del revés
            Quaternionf hq = new Quaternionf().rotateY(rad(-s.headRel())).rotateX(rad(s.pitch())).rotateZ((float) Math.PI * u);
            t[3] = box(body, thin, hc, hq, 0.5f, 0.45f, 0.45f);
            Vector3f snout = new Vector3f(0, -0.05f, 0.26f).rotate(hq).add(hc.x, hc.y, hc.z);
            t[4] = box(body, thin, snout, hq, 0.25f, 0.18f, 0.08f);
            float armW = lerp(0.2f, 0.13f, u);
            float upLen = lerp(0.25f, 0.9f, u);
            float sw = (float) Math.sin(s.swing()) * 0.45f * s.amp();
            // FL FR (tramo delantero), BL BR (tramo trasero); a gatas, en diagonal
            int[] seg = {0, 0, 2, 2};
            float[] side = {1, -1, 1, -1}, ph = {1, -1, -1, 1}, fwd = {0.4f, 0.4f, -0.4f, -0.4f};
            for (int i = 0; i < 4; i++) {
                Vector3f sh = new Vector3f(side[i] * ch.w() / 2, 0.1f, 0).rotate(ch.q()[seg[i]]);
                sh.add(ch.c()[seg[i]].x, ch.c()[seg[i]].y, ch.c()[seg[i]].z);
                Quaternionf q1 = new Quaternionf().rotateY(side[i] * fwd[i] * u).rotateX(ph[i] * sw)
                        .rotateZ(side[i] * lerp(0.2f, 2.2f, u));
                Vector3f elbow = tip(sh, q1, upLen);
                float az2 = side[i] * 0.2f * u;
                float lowLen = (float) Math.max(0.15, elbow.y / Math.cos(az2));
                Quaternionf q2 = new Quaternionf().rotateX(ph[i] * sw * 0.4f).rotateZ(az2);
                t[5 + i] = seg(body, thin, sh, q1, armW, upLen);
                t[9 + i] = seg(body, thin, elbow, q2, armW * 0.9f, lowLen);
            }
            if (s.eyes()) {
                // con la cabeza del revés, los ojos quedan DEBAJO del hocico
                t[13] = eye(body, thin, hc, hq, 0.12f, 0.08f, 0.225f, 0.08f, 0.06f, s.eyesOpen());
                t[14] = eye(body, thin, hc, hq, -0.12f, 0.08f, 0.225f, 0.08f, 0.06f, s.eyesOpen());
            }
            return t;
        }
    }
}
