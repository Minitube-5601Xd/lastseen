package me.josema.horror.puppet;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Una figura hecha con BlockDisplays: cabeza, torso, dos brazos, dos piernas y, si se pide,
 * dos ojos.
 *
 * <h2>Por qué se dibuja así (arreglo 1.3 del "parpadeo" de la Tibicena)</h2>
 * Antes cada pieza se enviaba como una matriz 4x4 ({@code setTransformationMatrix}). El servidor
 * la DESCOMPONE (traslación, rotación, escala, rotación) y el cliente interpola esas piezas.
 * Una extremidad fina tiene dos anchos iguales: esa descomposición no es única y, de un tick a
 * otro, salían rotaciones distintas pero "equivalentes". El cliente interpolaba entre ellas y
 * el cuerpo se retorcía, se aplastaba o parpadeaba, sobre todo al girar la cabeza (que reenviaba
 * todas las piezas). Además, el yaw del cuerpo iba en la entidad (salto instantáneo) mientras la
 * cabeza relativa se interpolaba (deslizamiento): los dos se peleaban.
 *
 * Ahora:
 *  - cada pieza se envía como {@link Transformation} explícita (traslación + un cuaternión +
 *    escala), que el cliente interpola de forma continua;
 *  - el yaw del cuerpo va DENTRO de la transformación; el yaw de las entidades no cambia nunca;
 *  - solo se envía una pieza si ha cambiado de verdad (menos paquetes, sin reinicios de
 *    interpolación).
 *
 * El orden de las piezas: cabeza, torso, brazo izq., brazo der., pierna izq., pierna der.,
 * [ojo izq., ojo der.]. Todas comparten el origen (los pies).
 */
public final class Silhouette {

    /** Proporciones en bloques. */
    public record Proportions(float legHeight, float legWidth, float torsoHeight, float torsoWidth,
                              float torsoDepth, float head, float armLength, float armWidth) {

        /** Un jugador normal (32 píxeles = 2 bloques). */
        public static Proportions player() {
            return new Proportions(0.75f, 0.25f, 0.75f, 0.5f, 0.25f, 0.5f, 0.75f, 0.25f);
        }

        /** La Tibicena: ~3.9 bloques, extremidades muy largas y finas, cabeza pequeña. */
        public static Proportions tibicena(float height) {
            float k = height / 3.9f;
            return new Proportions(2.2f * k, 0.13f * k, 1.3f * k, 0.34f * k, 0.15f * k, 0.4f * k, 2.5f * k, 0.11f * k);
        }

        /** Los de abajo: anchos, cortos, encorvados, con brazos que llegan al suelo. */
        public static Proportions belowOne() {
            return new Proportions(0.55f, 0.3f, 0.8f, 0.72f, 0.42f, 0.46f, 1.15f, 0.26f);
        }

        /** La forma de verdad de un Prestado: alto, fino y con la cabeza demasiado grande. */
        public static Proportions borrowed(float height) {
            float k = height / 3.2f;
            return new Proportions(1.7f * k, 0.12f * k, 1.0f * k, 0.3f * k, 0.14f * k, 0.5f * k, 1.9f * k, 0.1f * k);
        }

        public float height() { return legHeight + torsoHeight + head; }
    }

    /** Aspecto: material por pieza, brillo y ojos. */
    public record Style(BlockData[] blocks, Display.Brightness brightness, boolean eyes, BlockData eyeBlock, String[] models,
                        Display.Brightness modelBrightness) {
        public Style(BlockData[] blocks, Display.Brightness brightness, boolean eyes, BlockData eyeBlock) {
            this(blocks, brightness, eyes, eyeBlock, null, null);
        }

        public static Style solid(BlockData b) {
            return new Style(new BlockData[]{b, b, b, b, b, b}, new Display.Brightness(0, 0), false, null);
        }

        /**
         * 1.5: las mismas piezas, pero con modelo del resource pack. Cada pieza con modelo es una
         * ItemDisplay del bloque de siempre con {@code custom_model_data} = el nombre del modelo: con el
         * pack se ve el modelo (pelo, orejas, garras…); sin el pack, el bloque normal. Nadie ve un error.
         */
        public Style withModels(String[] models, Display.Brightness modelBrightness) {
            return new Style(blocks, brightness, eyes, eyeBlock, models, modelBrightness);
        }
    }

    /**
     * Plan corporal (1.3.1). Decide cuántas piezas tiene la figura y dónde va cada una.
     * El humanoide de siempre es {@link Humanoid}; las formas de Los Prestados están en {@link Forms}.
     * Las dos últimas piezas (si hay ojos) son siempre los ojos.
     */
    public interface Plan {
        /** Piezas del cuerpo (sin contar los ojos). */
        int bodyParts();
        /** Altura total (para la línea de visión). */
        float height(Pose s);
        /** Altura de los ojos sobre los pies. */
        float eyeHeight(Pose s);
        /** Longitud de zancada: cuánto avanza la animación por bloque andado. */
        float stride();
        /** Todas las transformaciones: {@code bodyParts()} piezas + 2 ojos si {@code s.eyes()}. */
        Transformation[] pose(Pose s);
    }

    /**
     * Estado de la figura en un instante.
     * @param swing fase de la animación de andar (rad) · @param amp cuánto se mueve (0-1)
     * @param headRel giro de la cabeza respecto al cuerpo · @param unfold 0 = plegado (como animal), 1 = forma completa
     * @param strike 0-1, golpe en curso · @param time ticks desde que existe (temblores, respiración)
     */
    public record Pose(float swing, float amp, float bodyYaw, float headRel, float pitch, float thin,
                       float crouch, boolean eyes, boolean eyesOpen, float unfold, float strike, int time) {}

    /** El humanoide de siempre (jugador, Observador, Tibicena, Los de Abajo). */
    public record Humanoid(Proportions p) implements Plan {
        @Override public int bodyParts() { return 6; }
        @Override public float height(Pose s) { return p.height() * (1f - 0.25f * s.crouch()); }
        @Override public float eyeHeight(Pose s) { return height(s) - p.head() * 0.5f; }
        @Override public float stride() { return p.legHeight(); }
        @Override public Transformation[] pose(Pose s) {
            return walking(p, s);
        }
    }

    static final int HEAD = 0, TORSO = 1, ARM_L = 2, ARM_R = 3, LEG_L = 4, LEG_R = 5, EYE_L = 6, EYE_R = 7;

    private final List<Display> parts = new ArrayList<>();
    private final Proportions prop;   // null en las formas que no son humanoides
    private final Plan plan;
    private float unfold = 1f;
    private float strike;
    private int time;
    private final Transformation[] sent;
    private float bodyYaw;
    private float headYaw;   // absoluto
    private float pitch;
    private float swing;     // fase de la animación de andar
    private float swingAmp;
    private float thin = 1f; // 1 = normal, 0 = una línea
    private float crouch;    // 0 = de pie, 1 = muy encorvado (los de abajo)
    private boolean removed;

    Silhouette(List<Display> parts, Proportions prop, float yaw) {
        this(parts, new Humanoid(prop), prop, yaw);
    }

    Silhouette(List<Display> parts, Plan plan, float yaw) {
        this(parts, plan, plan instanceof Humanoid h ? h.p() : null, yaw);
    }

    private Silhouette(List<Display> parts, Plan plan, Proportions prop, float yaw) {
        this.parts.addAll(parts);
        this.plan = plan;
        this.prop = prop;
        this.sent = new Transformation[parts.size()];
        this.bodyYaw = yaw;
        this.headYaw = yaw;
        apply(0);
    }

    /** Crea las piezas (invisibles para todos hasta que se añadan espectadores). */
    static List<Display> spawnParts(Location at, Style style, float viewRange, java.util.function.Consumer<Display> tag) {
        World w = at.getWorld();
        List<Display> out = new ArrayList<>();
        Location base = at.clone();
        base.setYaw(0f);      // el yaw del cuerpo va en la transformación (ver arriba)
        base.setPitch(0f);
        int body = style.blocks().length;
        int n = style.eyes() ? body + 2 : body;
        for (int i = 0; i < n; i++) {
            final boolean eye = i >= body;
            final BlockData b = eye ? style.eyeBlock() : style.blocks()[i];
            final String model = !eye && style.models() != null && i < style.models().length ? style.models()[i] : null;
            java.util.function.Consumer<Display> common = d -> {
                tag.accept(d);
                d.setVisibleByDefault(false);
                d.setPersistent(false);
                if (eye) d.setBrightness(new Display.Brightness(15, 15));   // se ven en la oscuridad
                else if (model != null && style.modelBrightness() != null) d.setBrightness(style.modelBrightness());
                else if (style.brightness() != null) d.setBrightness(style.brightness());
                d.setShadowRadius(0f);
                d.setShadowStrength(0f);
                d.setViewRange(viewRange);
                d.setTeleportDuration(3);
                d.setInterpolationDuration(0);
                d.setBillboard(Display.Billboard.FIXED);
            };
            if (model != null && b.getMaterial().isItem()) {
                org.bukkit.inventory.ItemStack it = new org.bukkit.inventory.ItemStack(b.getMaterial());
                org.bukkit.inventory.meta.ItemMeta m = it.getItemMeta();
                try {
                    var cmd = m.getCustomModelDataComponent();
                    cmd.setStrings(List.of(model));
                    m.setCustomModelDataComponent(cmd);
                    it.setItemMeta(m);
                } catch (RuntimeException | LinkageError ex) {
                    // sin custom_model_data: el bloque de siempre
                }
                out.add(w.spawn(base, ItemDisplay.class, d -> {
                    common.accept(d);
                    d.setItemStack(it);
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                }));
            } else {
                out.add(w.spawn(base, BlockDisplay.class, d -> {
                    common.accept(d);
                    d.setBlock(b);
                }));
            }
        }
        return out;
    }

    public List<Display> parts() { return parts; }
    /** Proporciones humanoides (null en las formas animales). */
    public Proportions proportions() { return prop; }
    public Plan plan() { return plan; }
    public float height() { return plan.height(state()); }
    public UUID id() { return parts.get(0).getUniqueId(); }
    public boolean hasEyes() { return parts.size() > plan.bodyParts(); }
    public float unfold() { return unfold; }

    public boolean valid() {
        if (removed) return false;
        for (Display d : parts) if (!d.isValid()) return false;
        return true;
    }

    public Location location() {
        Location l = parts.get(0).getLocation();
        l.setYaw(headYaw);
        l.setPitch(pitch);
        return l;
    }

    public Location eyeLocation() {
        return location().add(0, plan.eyeHeight(state()), 0);
    }

    public float bodyYaw() { return bodyYaw; }
    public float headYaw() { return headYaw; }
    public float pitch() { return pitch; }

    public void show(Plugin plugin, Player p) { for (Display d : parts) p.showEntity(plugin, d); }
    public void hide(Plugin plugin, Player p) { for (Display d : parts) p.hideEntity(plugin, d); }

    /** Rotación: la cabeza puede mirar a un lado distinto del cuerpo. */
    public void setRotation(float headYaw, float pitch, float bodyYaw) {
        this.headYaw = headYaw;
        this.pitch = Math.max(-60f, Math.min(60f, pitch));
        this.bodyYaw = bodyYaw;
        apply(2);
    }

    /** Mueve todas las piezas (el cliente interpola en 3 ticks). El yaw de las entidades no cambia. */
    public void teleport(Location to) {
        Location l = to.clone();
        l.setYaw(0f);
        l.setPitch(0f);
        for (Display d : parts) d.teleport(l);
    }

    /** Avanza la animación de andar según la distancia recorrida en este tick. */
    /** true si en este tick ya se animó (walk/idle); lo usa {@link #settle()}. */
    private boolean animated;

    /**
     * Fin de tick: si nadie la ha movido, la figura se asienta (las piernas vuelven a juntarse en
     * vez de quedarse congeladas a mitad de paso) y respira. Lo llama PuppetSession cada tick.
     */
    public void settle() {
        if (!animated) {
            time++;
            boolean moving = swingAmp > 0f;
            swingAmp = Math.max(0f, swingAmp - 0.1f);
            strike = Math.max(0f, strike - 0.25f);
            // mientras se asienta, cada tick; luego solo la respiración, cada 4 ticks
            if (moving) apply(2);
            else if (time % 4 == 0) apply(4);
        }
        animated = false;
    }

    public void walk(double moved) {
        animated = true;
        if (moved < 0.005) {
            swingAmp = Math.max(0f, swingAmp - 0.08f);
        } else {
            swingAmp = Math.min(1f, swingAmp + 0.15f);
            swing += (float) (moved * 4.2 / Math.max(0.6, plan.stride() / 0.75));
        }
        strike = Math.max(0f, strike - 0.25f);
        time++;
        apply(2);
    }

    /** Levanta un brazo un instante (equivalente a "golpear"). */
    public void raiseArm() {
        if (plan instanceof Humanoid) swing += (float) Math.PI;
        strike = 1f;   // las formas animales usan esto para su propio ataque (embestida, mordisco...)
        apply(3);
    }

    /** Brillo de los ojos (15 = se ven en la oscuridad; bajo = apagados, "absorben la luz"). */
    public void setEyeLight(int level) {
        int l = Math.max(0, Math.min(15, level));
        for (int i = plan.bodyParts(); i < parts.size(); i++) parts.get(i).setBrightness(new Display.Brightness(l, l));
    }

    /** Desplegarse (0 = plegado con tamaño de animal, 1 = forma completa), interpolado. */
    public void setUnfold(float u, int ticks) {
        unfold = Math.max(0f, Math.min(1f, u));
        apply(Math.max(1, ticks));
    }

    /** Un tick sin moverse: respira/tiembla (solo las formas que lo usan) y el golpe se apaga. */
    public void idle() {
        animated = true;
        time++;
        strike = Math.max(0f, strike - 0.25f);
        swingAmp = Math.max(0f, swingAmp - 0.08f);
        apply(2);
    }

    /** Encorvarse (0..1), interpolado en {@code ticks}. */
    public void setCrouch(float c, int ticks) {
        crouch = Math.max(0f, Math.min(1f, c));
        apply(Math.max(1, ticks));
    }

    /** Cambia el material de las piezas del cuerpo (camuflaje). Los ojos no cambian. */
    public void setBlock(BlockData b) {
        for (int i = 0; i < Math.min(plan.bodyParts(), parts.size()); i++) setBlock(i, b);
    }

    public void setBlock(int part, BlockData b) {
        if (part < 0 || part >= parts.size()) return;
        if (parts.get(part) instanceof BlockDisplay bd) bd.setBlock(b);
        else if (parts.get(part) instanceof ItemDisplay id && b.getMaterial().isItem()) {
            org.bukkit.inventory.ItemStack it = id.getItemStack();
            if (it == null || it.getType() == b.getMaterial()) return;
            org.bukkit.inventory.ItemStack n = it.withType(b.getMaterial());
            id.setItemStack(n);
        }
    }

    /** Abre o cierra los ojos (escala 0 = no se ven). */
    public void setEyesOpen(boolean open) {
        eyesOpen = open;
        apply(2);
    }
    private boolean eyesOpen = true;

    /** Se va estrechando hasta ser una línea (desaparición). @param ticks duración. */
    public void thinOut(int ticks) {
        thin = 0.02f;
        swingAmp = 0f;
        apply(Math.max(1, ticks));
    }

    private Pose state() {
        return new Pose(swing, swingAmp, bodyYaw, wrap(headYaw - bodyYaw), pitch, thin, crouch,
                parts.size() > plan.bodyParts(), eyesOpen, unfold, strike, time);
    }

    private void apply(int interpolation) {
        if (parts.size() < plan.bodyParts()) return;
        Transformation[] t = plan.pose(state());
        for (int i = 0; i < Math.min(parts.size(), t.length); i++) set(i, t[i], interpolation);
    }

    /**
     * Transformaciones de todas las piezas (cubo unidad [0,1]^3 -> mundo, relativo a los pies).
     * Público y estático para poder comprobar proporciones y continuidad sin servidor.
     */
    public static Transformation[] transforms(Proportions p, float swingRad, float bodyYawDeg, float headRelYawDeg,
                                              float pitchDeg, float thin, float crouch, boolean eyes, boolean eyesOpen) {
        Quaternionf body = new Quaternionf().rotateY((float) Math.toRadians(-bodyYawDeg));
        float lean = (float) Math.toRadians(38f * crouch);          // el torso se inclina hacia delante
        float legH = p.legHeight() * (1f - 0.35f * crouch);
        float hipY = legH;
        Transformation[] out = new Transformation[eyes ? 8 : 6];

        // Torso: gira sobre la cadera
        Quaternionf qTorso = new Quaternionf().rotateX(lean);
        out[TORSO] = part(body, thin, new Vector3f(0, hipY, 0), qTorso,
                new Vector3f(-p.torsoWidth() / 2, 0, -p.torsoDepth() / 2),
                new Vector3f(p.torsoWidth(), p.torsoHeight(), p.torsoDepth()));

        // Hombros: el extremo superior del torso (inclinado)
        Vector3f shoulder = new Vector3f(0, p.torsoHeight(), 0).rotate(qTorso).add(0, hipY, 0);

        // Cabeza
        Quaternionf qHead = new Quaternionf().rotateY((float) Math.toRadians(-headRelYawDeg))
                .rotateX((float) Math.toRadians(pitchDeg));
        out[HEAD] = part(body, thin, shoulder, qHead, new Vector3f(-p.head() / 2, 0, -p.head() / 2),
                new Vector3f(p.head(), p.head(), p.head()));

        // Brazos (cuelgan de los hombros) y piernas (de la cadera)
        float armX = p.torsoWidth() / 2 + p.armWidth() / 2;
        Vector3f shL = new Vector3f(armX, 0, 0).rotate(qTorso).add(shoulder.x, shoulder.y - 0.02f, shoulder.z);
        Vector3f shR = new Vector3f(-armX, 0, 0).rotate(qTorso).add(shoulder.x, shoulder.y - 0.02f, shoulder.z);
        out[ARM_L] = limb(body, thin, shL, -swingRad + lean * 0.4f, p.armWidth(), p.armLength());
        out[ARM_R] = limb(body, thin, shR, swingRad + lean * 0.4f, p.armWidth(), p.armLength());
        float legX = p.torsoWidth() / 2 - p.legWidth() / 2;
        out[LEG_L] = limb(body, thin, new Vector3f(legX, hipY, 0), swingRad, p.legWidth(), legH);
        out[LEG_R] = limb(body, thin, new Vector3f(-legX, hipY, 0), -swingRad, p.legWidth(), legH);

        if (eyes) {
            float h = p.head();
            float e = eyesOpen ? h * 0.17f : 0f;
            float ey = h * 0.5f;
            float dx = h * 0.22f;
            out[EYE_L] = part(body, thin, shoulder, qHead, new Vector3f(dx - h * 0.085f, ey, h / 2 + 0.006f),
                    new Vector3f(e, eyesOpen ? h * 0.12f : 0f, 0.02f));
            out[EYE_R] = part(body, thin, shoulder, qHead, new Vector3f(-dx - h * 0.085f, ey, h / 2 + 0.006f),
                    new Vector3f(e, eyesOpen ? h * 0.12f : 0f, 0.02f));
        }
        return out;
    }

    /**
     * 1.4.1 — El humanoide andando como un jugador (menos rígido):
     *  - la cadera baja justo lo que "pierde" la pierna inclinada (legH·cos a): los pies no se
     *    hunden ni flotan y el cuerpo sube y baja en cada paso;
     *  - los brazos van un poco por detrás de las piernas y oscilan algo menos;
     *  - la cadera gira un poco con el paso y los hombros al revés;
     *  - parado, los brazos se mecen casi nada (respira).
     * Mismas 6 piezas (+2 ojos) que {@link #transforms}: no cambia nada más.
     */
    public static Transformation[] walking(Proportions p, Pose s) {
        float amp = s.amp(), crouch = s.crouch(), thin = s.thin();
        float legA = (float) Math.sin(s.swing()) * 0.62f * amp;
        float idle = (1f - amp) * 0.035f * (float) Math.sin(s.time() * 0.07f);
        float armA = (float) Math.sin(s.swing() - 0.35f) * 0.5f * amp + idle;
        Quaternionf body = new Quaternionf().rotateY((float) Math.toRadians(-s.bodyYaw()));
        float lean = (float) Math.toRadians(38f * crouch) + 0.04f * amp;      // al andar, un poco hacia delante
        float legH = p.legHeight() * (1f - 0.35f * crouch);
        // el paso baja la cadera; + media pierna de grosor para que la esquina del pie no se hunda
        float hipY = legH * (float) Math.cos(legA) + p.legWidth() / 2 * (float) Math.abs(Math.sin(legA));
        Transformation[] out = new Transformation[s.eyes() ? 8 : 6];
        float twist = legA * 0.12f;
        Quaternionf qTorso = new Quaternionf().rotateY(twist).rotateX(lean);
        out[TORSO] = part(body, thin, new Vector3f(0, hipY, 0), qTorso,
                new Vector3f(-p.torsoWidth() / 2, 0, -p.torsoDepth() / 2),
                new Vector3f(p.torsoWidth(), p.torsoHeight(), p.torsoDepth()));
        Vector3f shoulder = new Vector3f(0, p.torsoHeight(), 0).rotate(qTorso).add(0, hipY, 0);
        Quaternionf qHead = new Quaternionf().rotateY((float) Math.toRadians(-s.headRel()))
                .rotateX((float) Math.toRadians(s.pitch()));
        out[HEAD] = part(body, thin, shoulder, qHead, new Vector3f(-p.head() / 2, 0, -p.head() / 2),
                new Vector3f(p.head(), p.head(), p.head()));
        float armX = p.torsoWidth() / 2 + p.armWidth() / 2;
        Vector3f shL = new Vector3f(armX, 0, 0).rotate(qTorso).add(shoulder.x, shoulder.y - 0.02f, shoulder.z);
        Vector3f shR = new Vector3f(-armX, 0, 0).rotate(qTorso).add(shoulder.x, shoulder.y - 0.02f, shoulder.z);
        out[ARM_L] = part(body, thin, shL, new Quaternionf().rotateX(-armA + lean * 0.4f).rotateZ(0.04f),
                new Vector3f(-p.armWidth() / 2, -p.armLength(), -p.armWidth() / 2), new Vector3f(p.armWidth(), p.armLength(), p.armWidth()));
        out[ARM_R] = part(body, thin, shR, new Quaternionf().rotateX(armA + lean * 0.4f).rotateZ(-0.04f),
                new Vector3f(-p.armWidth() / 2, -p.armLength(), -p.armWidth() / 2), new Vector3f(p.armWidth(), p.armLength(), p.armWidth()));
        float legX = p.torsoWidth() / 2 - p.legWidth() / 2;
        Quaternionf hips = new Quaternionf().rotateY(-twist * 0.5f);
        Vector3f hipL = new Vector3f(legX, 0, 0).rotate(hips).add(0, hipY, 0);
        Vector3f hipR = new Vector3f(-legX, 0, 0).rotate(hips).add(0, hipY, 0);
        out[LEG_L] = limb(body, thin, hipL, legA, p.legWidth(), legH);
        out[LEG_R] = limb(body, thin, hipR, -legA, p.legWidth(), legH);
        if (s.eyes()) {
            float h = p.head();
            float e = s.eyesOpen() ? h * 0.17f : 0f;
            float ey = h * 0.5f, dx = h * 0.22f;
            out[EYE_L] = part(body, thin, shoulder, qHead, new Vector3f(dx - h * 0.085f, ey, h / 2 + 0.006f),
                    new Vector3f(e, s.eyesOpen() ? h * 0.12f : 0f, 0.02f));
            out[EYE_R] = part(body, thin, shoulder, qHead, new Vector3f(-dx - h * 0.085f, ey, h / 2 + 0.006f),
                    new Vector3f(e, s.eyesOpen() ? h * 0.12f : 0f, 0.02f));
        }
        return out;
    }

    /** Pieza = cuerpo * T(pivot) * q * T(offset) * S(scale), sin cizalla. */
    static Transformation part(Quaternionf body, float thin, Vector3f pivot, Quaternionf q,
                                       Vector3f offset, Vector3f scale) {
        Vector3f t = new Vector3f(offset).rotate(q).add(pivot);
        t.x *= thin;
        t.z *= thin;
        t.rotate(body);
        Quaternionf left = new Quaternionf(body).mul(q);
        Vector3f s = new Vector3f(scale.x * thin, scale.y, scale.z * thin);
        return new Transformation(t, left, s, new Quaternionf());
    }

    /** Extremidad colgando desde {@code pivot}, girada alrededor del eje X. */
    private static Transformation limb(Quaternionf body, float thin, Vector3f pivot, float angle, float width, float length) {
        return part(body, thin, pivot, new Quaternionf().rotateX(angle),
                new Vector3f(-width / 2, -length, -width / 2), new Vector3f(width, length, width));
    }

    /**
     * Una ItemDisplay pinta el cubo centrado en su origen (-0,5..0,5); una BlockDisplay, desde la esquina
     * (0..1). Para que la misma transformación ponga la pieza en el mismo sitio: T' = T + L·S·R·(½,½,½).
     * Aritmética propia sobre los campos públicos (sin llamar a métodos de JOML: ver {@link JomlCompat}).
     */
    static Transformation centered(Transformation t) {
        org.joml.Vector3f s = t.getScale();
        float[] v = JomlCompat.rotate(t.getRightRotation(), new float[]{0.5f, 0.5f, 0.5f});   // R·½ (R suele ser identidad)
        v[0] *= s.x;
        v[1] *= s.y;
        v[2] *= s.z;
        v = JomlCompat.rotate(t.getLeftRotation(), v);                                        // L·(S·(R·½))
        org.joml.Vector3f tr = t.getTranslation();
        return new Transformation(new org.joml.Vector3f(tr.x + v[0], tr.y + v[1], tr.z + v[2]),
                t.getLeftRotation(), t.getScale(), t.getRightRotation());
    }

    /** Lo contrario de {@link #centered}: de la transformación de una ItemDisplay a la de una BlockDisplay. */
    public static Transformation cornerOf(Transformation t) {
        org.joml.Vector3f s = t.getScale();
        float[] v = JomlCompat.rotate(t.getRightRotation(), new float[]{0.5f, 0.5f, 0.5f});
        v[0] *= s.x;
        v[1] *= s.y;
        v[2] *= s.z;
        v = JomlCompat.rotate(t.getLeftRotation(), v);
        org.joml.Vector3f tr = t.getTranslation();
        return new Transformation(new org.joml.Vector3f(tr.x - v[0], tr.y - v[1], tr.z - v[2]),
                t.getLeftRotation(), t.getScale(), t.getRightRotation());
    }

    private void set(int idx, Transformation t, int interpolation) {
        Transformation last = sent[idx];
        if (last != null && same(last, t)) return;   // nada que enviar: no se reinicia la interpolación
        sent[idx] = t;
        Display d = parts.get(idx);
        if (d instanceof ItemDisplay) t = centered(t);
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(interpolation);
        d.setTransformation(t);
    }

    /**
     * ¿Dos transformaciones son (casi) iguales? Se compara con los campos públicos x/y/z/w de JOML y
     * aritmética propia, SIN llamar a métodos de JOML: el plugin se compila contra un JOML más antiguo
     * (1.10.8) que el que carga Paper 26.3, y entre versiones cambió la firma de
     * {@code Quaternionf.dot(Quaternionf)} → {@code dot(Quaternionfc)} (NoSuchMethodError en 1.3.0).
     * Los campos existen en todas las versiones.
     */
    static boolean same(Transformation a, Transformation b) {
        return JomlCompat.dist2(a.getTranslation(), b.getTranslation()) < 1.0E-6f
                && JomlCompat.dist2(a.getScale(), b.getScale()) < 1.0E-6f
                && Math.abs(JomlCompat.dot(a.getLeftRotation(), b.getLeftRotation())) > 0.99999f;
    }

    private static float wrap(float deg) {
        float d = deg % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    public void remove() {
        if (removed) return;
        removed = true;
        for (Display d : parts) if (d.isValid()) d.remove();
    }
}
