package me.josema.horror.encounter.entity;

import me.josema.horror.Main;
import me.josema.horror.data.PlayerData;
import me.josema.horror.data.StoryStore;
import me.josema.horror.encounter.Session;
import me.josema.horror.puppet.Chaser;
import me.josema.horror.puppet.Puppet;
import me.josema.horror.utils.LocationUtils;
import me.josema.horror.utils.Sight;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.SoundCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * UNA VISITA AGRADABLE (secreto; 1.4.3: la tibicena curiosa).
 *
 * <p><b>Cómo empieza.</b> Solo MIENTRAS SE DA LA VUELTA (la variante que viene a por ti, que ya solo
 * empieza a girarse cuando estás a ≈30 bloques, {@code hostile.turn-distance}): agáchate TRES veces
 * seguidas mirándole, o escribe "hola / buenas / guapo / hey…" en el chat. Se para a medio giro,
 * ladea la cabeza y se queda curiosa; si estaba lejos, viene despacio hasta unos metros. Si ya ha
 * terminado de girarse, es tarde. Las apariciones de lejos no se dejan: solo miran.
 *
 * <p><b>Caricias (revamp).</b> El clic derecho sobre una Interaction oculta era poco fiable, así que
 * ahora cualquier gesto cuenta si estás a su alcance ({@code touch-reach}) y mirándole la cabeza:
 * clic derecho (sobre él o al aire, con o sin objeto), clic izquierdo suave con la mano vacía (el
 * primero: "Despacio."), o agacharte. Mantener el gesto alarga la racha: empuja la cabeza contra tu
 * mano. Lo que te deja tocar depende de su ATENCIÓN (0-10, oculta, por UUID): cabeza → detrás de
 * las orejas → cuello y hombros → pecho y flanco.
 *
 * <p><b>Noche.</b> Con mucha atención: a veces te espera agachado junto a un árbol ("Caricias."),
 * a veces está detrás de ti ("Estabas solo." / "Ya no."), y al final viene a tu casa ("¿Puedo
 * pasar?"). Con atención 10 y varias sesiones de caricias: "¿Quieres quedarte un rato?" — se sienta
 * torpemente y, si te quedas agachado a su lado, "Si te quedas… no te haré daño." / "Esta noche."
 *
 * <p>Reglas que no se rompen: un arma en la mano o un golpe de verdad lo acaban todo (ojos rojos y
 * persecución real después); nunca es del todo inofensivo; nunca se queda hasta el amanecer. No sale
 * en /lastseen story ni en ningún menú.
 */
public final class TibicenaFriend implements Listener {

    private final Main plugin;
    private final Map<UUID, java.util.Deque<Long>> lastSneak = new HashMap<>();
    private final Map<UUID, Long> lastTalk = new HashMap<>();
    private final Map<UUID, TalkSession> talking = new HashMap<>();

    private static final TextColor GUEST = TextColor.color(0x8B1A1A);
    private static final TextColor SOFT = TextColor.color(0xFF9EC8);

    public TibicenaFriend(Main plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection cfg() { return plugin.getConfig().getConfigurationSection("entities.tibicena.friendly"); }
    private double num(String k, double d) { return cfg() == null ? d : cfg().getDouble(k, d); }
    private boolean enabled() { return cfg() == null || cfg().getBoolean("enabled", true); }

    // ------------------------------------------------------------------
    //  Memoria por jugador (sobrevive a reinicios: va en su registro)
    // ------------------------------------------------------------------

    private StoryStore.PlayerRecord rec(Player p) { return plugin.story().record(p.getUniqueId()); }

    public int attention(Player p) { return Math.max(0, Math.min(10, rec(p).seen.getOrDefault("guest-attention", 0))); }

    private void addAttention(Player p, int delta) {
        int v = Math.max(0, Math.min(10, attention(p) + delta));
        rec(p).seen.put("guest-attention", v);
        plugin.story().markDirty();
    }

    private boolean flag(Player p, String k) { return count(p, k) > 0; }
    private int count(Player p, String k) { return rec(p).seen.getOrDefault(k, 0); }

    private void mark(Player p, String k) {
        rec(p).seen.merge(k, 1, Integer::sum);
        plugin.story().markDirty();
    }

    /** Qué ha dicho ya este jugador (para no repetir siempre lo mismo). */
    private boolean said(Player p, String id) { return flag(p, "guest-said:" + id); }

    // ------------------------------------------------------------------
    //  Gestos
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent e) {
        Player p = e.getPlayer();
        TalkSession t = talking.get(p.getUniqueId());
        if (t != null) {
            t.sneakChanged(p, e.isSneaking());
            return;
        }
        if (!e.isSneaking()) return;
        // 1.4.3: TRES agachadas seguidas (el saludo exagerado de los jugadores), no dos
        long now = System.currentTimeMillis();
        java.util.Deque<Long> q = lastSneak.computeIfAbsent(p.getUniqueId(), k -> new java.util.ArrayDeque<>());
        q.addLast(now);
        long window = (long) num("sneak-window-millis", 1600);
        while (!q.isEmpty() && now - q.peekFirst() > window) q.removeFirst();
        if (q.size() >= (int) num("sneaks-needed", 3)) {
            q.clear();
            tryStart(p, true);
        }
    }

    /** Clic derecho/izquierdo al aire o sobre un bloque (los de al aire llegan "cancelados": da igual). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != null && e.getHand() != EquipmentSlot.HAND) return;
        TalkSession t = talking.get(e.getPlayer().getUniqueId());
        if (t != null) t.touch(e.getPlayer(), e.getAction().name().startsWith("LEFT") ? "left" : "right");
    }

    /** El brazo se mueve (cualquier clic izquierdo, también el que no llega como interacción). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(PlayerAnimationEvent e) {
        TalkSession t = talking.get(e.getPlayer().getUniqueId());
        if (t != null) t.touch(e.getPlayer(), "left");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastSneak.remove(e.getPlayer().getUniqueId());
    }

    /** Desde el chat (lo llama PassiveEvents, ya en el hilo principal). */
    public void onChat(Player p, String lower) {
        TalkSession t = talking.get(p.getUniqueId());
        if (t != null) return;   // ya está hablando: se contesta con las opciones
        String msg = lower.trim().toLowerCase(Locale.ROOT);
        for (String g : cfg() == null ? List.of("hola", "holi", "buenas", "hey", "hi", "hello", "guapo", "ey")
                : cfg().getStringList("greetings")) {
            if (msg.equals(g) || msg.startsWith(g + " ") || msg.startsWith(g + ",") || msg.startsWith(g + "!") || msg.startsWith(g + ".")) {
                tryStart(p, false);
                return;
            }
        }
    }

    static boolean weapon(ItemStack it) {
        if (it == null) return false;
        String n = it.getType().name();
        return n.endsWith("_SWORD") || n.endsWith("_AXE") || n.equals("BOW") || n.equals("CROSSBOW")
                || n.equals("TRIDENT") || n.equals("MACE");
    }

    /**
     * 1.4.3 — Solo se le puede saludar MIENTRAS SE DA LA VUELTA (la variante que viene a por ti): ese
     * es el momento de "la tibicena curiosa". Las apariciones de lejos no se dejan: solo miran, y al
     * acercarte dejan de estar. Si no le saludas antes de que termine de girarse, viene.
     */
    private void tryStart(Player p, boolean bySneak) {
        String why = tryStartWhy(p, bySneak);
        if (why != null) {
            plugin.debug("tibicena: saludo de " + p.getName() + " ignorado: " + why);
            if (plugin.isDebug() && p.hasPermission("lastseen.admin"))
                p.sendActionBar(Component.text("[debug] saludo ignorado: " + why, NamedTextColor.DARK_GRAY));
        }
    }

    private String tryStartWhy(Player p, boolean bySneak) {
        if (!enabled()) return "desactivado";
        if (talking.containsKey(p.getUniqueId())) return "ya está hablando";
        long now = System.currentTimeMillis();
        // después de pegarle: esa noche (ese día del mundo) no se deja. Antes era PARA SIEMPRE (atención 0).
        long day = p.getWorld().getFullTime() / 24000L;
        if (rec(p).seen.getOrDefault("guest-hit-day", -1) == (int) day) return "le pegaste hoy";
        String seenReason = "no hay ninguna tibicena girándose hacia ti";
        for (Session s : plugin.sessions().active()) {
            if (!(s instanceof PuppetSession ps) || !p.getUniqueId().equals(ps.owner())) continue;
            String n = ps.name();
            if (!n.startsWith("tibicena:") || n.equals("tibicena:amable")) continue;
            if (!ps.calmable()) {
                seenReason = n.contains("hostile") ? "ya ha terminado de girarse" : "esta solo mira (no se deja)";
                continue;
            }
            Puppet body = ps.figure();
            if (body == null || !body.valid() || body.world() != p.getWorld()) continue;
            double dist = LocationUtils.flatDistance(p.getLocation(), body.location());
            double max = num("calm-hostile-distance", 36);
            if (dist > max) return "demasiado lejos (" + (int) dist + " > " + (int) max + ")";
            if (bySneak) {
                if (!LocationUtils.isLooking(p, body.eyeLocation().subtract(0, body.height() * 0.3, 0), 0.7)) return "no le estás mirando";
                if (weapon(p.getInventory().getItemInMainHand())) return "llevas un arma";
            } else if (weapon(p.getInventory().getItemInMainHand())) return "llevas un arma";
            Puppet taken = ps.release();
            lastTalk.put(p.getUniqueId(), now);
            TalkSession t = new TalkSession(p, taken, dist > num("talk-distance", 10) ? Mode.APPROACH : Mode.TALK);
            t.calmedFromHostile = true;
            plugin.sessions().add(t);
            plugin.debug("tibicena: tibicena curiosa con " + p.getName() + " (atención " + attention(p) + ")");
            return null;
        }
        return seenReason;
    }

    /** /lastseen talk <ficha> <opción> — lo que manda cada opción pulsable. */
    public void choose(Player p, String token, String option) {
        TalkSession t = talking.get(p.getUniqueId());
        if (t == null || !t.token.equals(token)) return;   // opción vieja o de otro: no hace nada
        t.pick(option);
    }

    // ------------------------------------------------------------------
    //  Variantes especiales (las elige Tibicena)
    // ------------------------------------------------------------------

    /** ¿Toca una variante especial? (de noche: en tu puerta, detrás de ti, o esperándote junto a un árbol). */
    public String specialVariant(Player p) {
        if (!enabled() || !plugin.worldEvents().isNight(p.getWorld())) return null;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int a = attention(p);
        if (a >= (int) num("visit.min-attention", 9) && nearOwnHome(p) != null
                && r.nextDouble() < num("visit.chance", 0.15)) return "visit";
        if (a >= (int) num("company.min-attention", 7) && r.nextDouble() < num("company.chance", 0.06)) return "company";
        if (flag(p, "guest-goodboy") && r.nextDouble() < num("waiting.chance", 0.05)) return "waiting";
        return null;
    }

    private Location nearOwnHome(Player p) {
        Location bed = p.getRespawnLocation();
        if (bed == null || bed.getWorld() != p.getWorld() || bed.distance(p.getLocation()) > num("visit.home-radius", 24)) return null;
        return bed;
    }

    /** Para pruebas: aparece cerca, a la vista, y empieza a hablar. */
    String startFriendly(Player p, Tibicena lg) {
        Location g = Spots.ground(p, 8, 12, true, false, 60);
        if (g == null) return "no hay suelo libre a 8-12 bloques";
        Puppet body = lg.spawn(p, g);
        if (body == null) return "no se pudo crear la entidad";
        body.face(p.getEyeLocation());
        body.eyes(true);
        plugin.sessions().add(new TalkSession(p, body, Mode.TALK));
        return null;
    }

    /** De noche, agachado junto a un árbol, esperándote. Solo tras A GOOD BOY. */
    String startWaiting(Player p, Tibicena lg, boolean force) {
        Location g = null;
        for (int i = 0; i < 6 && g == null; i++) {
            Location c = Spots.ground(p, 14, 30, true, !force, 30);
            if (c != null && (force || Spots.treeDensity(c, 4) >= 2)) g = c;
        }
        if (g == null) return "no hay un sitio junto a los árboles";
        Puppet body = lg.spawn(p, g);
        if (body == null) return "no se pudo crear la entidad";
        body.crouch(1f, 1);
        body.face(p.getEyeLocation());
        body.rotate(body.yaw(), 40f);   // la cabeza baja: no te ha visto todavía
        plugin.sessions().add(new TalkSession(p, body, Mode.WAITING));
        return null;
    }

    /** De noche, a tu espalda. No te persigue: simplemente está ahí cuando te das la vuelta. */
    String startCompany(Player p, Tibicena lg, boolean force) {
        if (!BehindSighting.suitable(p) && !force) return "el jugador no está de pie en el suelo";
        Location g = BehindSighting.spot(p, 5, 7);
        if (g == null) return "no hay sitio a la espalda del jugador";
        Puppet body = lg.spawn(p, g);
        if (body == null) return "no se pudo crear la entidad";
        body.face(p.getEyeLocation());
        body.eyes(true);
        plugin.sessions().add(new TalkSession(p, body, Mode.COMPANY));
        return null;
    }

    /** Delante de tu casa. Se acerca a la puerta: "¿Puedo pasar?". */
    String startVisit(Player p, Tibicena lg, boolean force) {
        Location home = nearOwnHome(p);
        if (home == null && !force) return "el jugador no está cerca de su cama";
        if (home == null) home = p.getLocation();
        Location g = Spots.groundNear(p, home, 16, 10, 22, true, !force, 60);
        if (g == null) return "no hay sitio fuera de su casa";
        Puppet body = lg.spawn(p, g);
        if (body == null) return "no se pudo crear la entidad";
        body.face(home);
        body.eyes(true);
        TalkSession t = new TalkSession(p, body, Mode.VISIT);
        t.home = home;
        plugin.sessions().add(t);
        return null;
    }

    // ------------------------------------------------------------------
    //  La conversación
    // ------------------------------------------------------------------

    private enum Mode { APPROACH, TALK, PET_WAIT, PETTING, STAY, WAITING, COMPANY, VISIT, VISIT_IN, LEAVING }

    private record Option(String id, String text, Runnable then) {}

    /** Hasta dónde te deja tocarle, según la atención. */
    private enum Zone { HEAD, EARS, NECK, CHEST }

    private Zone zone(Player p) {
        int a = attention(p);
        if (a >= 9) return Zone.CHEST;
        if (a >= 8) return Zone.NECK;
        if (a >= 6) return Zone.EARS;
        return Zone.HEAD;
    }

    private final class TalkSession extends PuppetSession {
        final String token = Long.toHexString(ThreadLocalRandom.current().nextLong());
        private Mode mode;
        private int timer, idle, exchanges, pets, petGoal, hearts, leaveT, lastTouch = -100, streak, stayT;
        private final List<Object[]> queue = new ArrayList<>();   // {tick, Runnable}
        private final Map<String, Option> options = new LinkedHashMap<>();
        private Interaction hitbox;
        private long lastAttack;
        private boolean warnedClose, nice, ended, spoke, thanked, roughWarned, farHint, pushed, sniffed, firstTouch, visited, sitting;
        boolean calmedFromHostile, calmNarrated;
        Location home;
        private Chaser walker;
        private Location exit;
        private Zone zone;

        TalkSession(Player p, Puppet body, Mode mode) {
            super(TibicenaFriend.this.plugin, p, "tibicena:amable", body);
            this.mode = mode;
            this.maxLife = 20 * 60 * 8;
            this.maxDistance = 140;
            this.noticeTicks = 10;
            talking.put(p.getUniqueId(), this);
            body.eyeLight(4);
            hitbox = plugin.puppets().spawnHitbox(body.location(), 1.8f, (float) Math.max(2.5, body.height()), "tibicena");
            if (hitbox != null) {
                p.showEntity(plugin, hitbox);
                lastAttack = hitbox.getLastAttack() == null ? 0 : hitbox.getLastAttack().getTimestamp();
                // clic derecho sobre él (mantenerlo pulsado lo repite cada 4 ticks)
                plugin.puppets().onUse(hitbox, who -> {
                    if (who.getUniqueId().equals(owner)) touch(who, "right");
                });
            }
            if (mode == Mode.TALK) opening(p);
            // al tick siguiente: quien la crea aún tiene que decir si venía de la variante hostil
            if (mode == Mode.APPROACH) later(1, () -> approachStart(p));
        }

        @Override protected String memoryType() { return "tibicena"; }
        @Override protected boolean canVanish(Player p) { return mode == Mode.LEAVING && super.canVanish(p); }
        @Override public String status() { return "conversación · " + mode + " · atención " + attention(player()) + " · caricias " + pets; }

        // --- utilidades de texto ---

        private void later(int ticks, Runnable r) { queue.add(new Object[]{timer + ticks, r}); }

        private void say(Player p, String text) {
            p.sendMessage(Component.text("TIBICENA: ", GUEST, TextDecoration.BOLD)
                    .append(Component.text("«" + text + "»", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
        }

        private void narrate(Player p, String text) {
            p.sendMessage(Component.text(text, NamedTextColor.DARK_GRAY, TextDecoration.ITALIC));
        }

        /** Las opciones pulsables. Cada una manda /lastseen talk <ficha> <id>. */
        private void offer(Player p, List<Option> opts) {
            options.clear();
            idle = 0;
            for (Option o : opts) options.put(o.id(), o);
            for (Option o : opts) {
                p.sendMessage(Component.text("  » ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(o.text(), SOFT)
                                .clickEvent(ClickEvent.runCommand("/lastseen talk " + token + " " + o.id()))
                                .hoverEvent(HoverEvent.showText(Component.text("decirlo", NamedTextColor.GRAY)))));
            }
        }

        void pick(String id) {
            Option o = options.get(id);
            Player p = player();
            if (o == null || p == null) return;
            options.clear();
            idle = 0;
            exchanges++;
            p.sendMessage(Component.text("Tú: ", NamedTextColor.WHITE).append(Component.text(o.text(), NamedTextColor.GRAY)));
            if (!o.id().startsWith("_")) mark(p, "guest-said:" + o.id());
            o.then().run();
        }

        private Option opt(String id, String text, Runnable then) { return new Option(id, text, then); }

        /** La cola: UNA vez, lenta, y se queda quieta (como si controlara el impulso). */
        // --- 1.5: gestos mientras espera tu respuesta (nunca dos iguales seguidos) ---

        private int gestureT = 120, lastGesture = -1;

        private void gesture(Player p) {
            gestureT = 140 + ThreadLocalRandom.current().nextInt(160);
            int g;
            do g = ThreadLocalRandom.current().nextInt(6); while (g == lastGesture);
            lastGesture = g;
            boolean talk = ThreadLocalRandom.current().nextDouble() < 0.4;
            switch (g) {
                case 0 -> {
                    puppet.rotate(puppet.yaw() + (ThreadLocalRandom.current().nextBoolean() ? 16f : -16f), 20f);
                    if (talk) narrate(p, "Ladea la cabeza. Espera.");
                }
                case 1 -> {
                    wagTail();
                    if (talk) narrate(p, "La cola, una vez. Despacio.");
                }
                case 2 -> {
                    puppet.crouch(0.3f, 14);
                    later(30, () -> puppet.crouch(0f, 20));
                    if (talk) narrate(p, "Olisquea el aire en tu dirección.");
                }
                case 3 -> {
                    puppet.eyes(false);
                    later(9, () -> puppet.eyes(true));
                    if (talk) narrate(p, "Parpadea. Demasiado despacio.");
                }
                case 4 -> {
                    if (talk) narrate(p, "Cambia el peso de una pierna a otra. Las rodillas crujen.");
                    plugin.pack().sound(p, puppet.location(), "lastseen:tibicena.creak", "minecraft:block.bamboo.step", org.bukkit.SoundCategory.NEUTRAL, 0.6, 0.6f);
                }
                default -> {
                    plugin.pack().sound(p, puppet.eyeLocation(), "lastseen:tibicena.purr", "minecraft:entity.cat.purr", org.bukkit.SoundCategory.NEUTRAL, 0.5, 0.5f);
                    if (talk) narrate(p, "Hace un ruido grave, muy bajo. Puede que sea impaciencia.");
                }
            }
        }

        /** Una de varias respuestas (para que no conteste siempre lo mismo). */
        private String pick(String... options) { return options[ThreadLocalRandom.current().nextInt(options.length)]; }

        private void wagTail() {
            puppet.unfold(0.5f, 14);
            later(14, () -> puppet.unfold(1f, 18));
        }

        private Location head() {
            Location e = puppet.eyeLocation();
            float yaw = puppet.yaw();
            // la cabeza va un poco por delante del cuerpo cuando se inclina
            return e.add(-Math.sin(Math.toRadians(yaw)) * 0.35, 0.15, Math.cos(Math.toRadians(yaw)) * 0.35);
        }

        // --- el guion ---

        private void approachStart(Player p) {
            if (calmedFromHostile) {
                puppet.eyes(false);
                calmNarrated = true;
                narrate(p, "Se detiene a medio giro. Los ojos se le apagan, despacio. Ladea la cabeza: curiosa.");
            } else {
                narrate(p, "Se ha dado cuenta. Viene hacia ti sin prisa, sin dejar de mirarte.");
            }
            walker = new Chaser(plugin, puppet, p, "tibicena", plugin.getConfig().getConfigurationSection("entities.tibicena.hostile"));
            walker.setPassive(true);
            walker.setSpeed(num("approach-speed", 0.13));
        }

        private void opening(Player p) {
            puppet.eyes(true);
            later(1, () -> {
                if (calmedFromHostile && !calmNarrated) {
                    calmNarrated = true;
                    narrate(p, "Se detiene a medio giro. Ladea la cabeza, despacio. Ya no parece que vaya a venir: parece curiosa.");
                }
            });
            boolean known = flag(p, "guest-goodboy");
            if (known) {
                later(10, () -> say(p, p.getWorld().hasStorm() ? pick("Has vuelto. Te mojas.", "Llueve. Has venido igual.")
                        : plugin.worldEvents().isNight(p.getWorld()) ? pick("Has vuelto.", "De noche se te ve mejor.", "Te oí llegar.")
                        : pick("Has vuelto.", "Es de día. Has venido igual.")));
                // 1.4.3 — una vez, con toda la atención: una línea con la voz de otro. Luego, nada.
                if (attention(p) >= 10 && !flag(p, "guest-abel-voice")) {
                    mark(p, "guest-abel-voice");
                    later(28, () -> p.sendMessage(plugin.lore().chat(plugin.wiki().cast("missing", "Abel"), "juanma")));
                    later(70, () -> narrate(p, "No ha movido la boca. Te sigue mirando como si no hubiera pasado nada."));
                    later(110, () -> offer(p, firstOptions(p)));
                    return;
                }
                later(40, () -> offer(p, firstOptions(p)));
                return;
            }
            later(5, () -> narrate(p, "La criatura está a varios bloques. No se mueve."));
            later(30, () -> say(p, "…"));
            later(55, () -> narrate(p, "Inclina la cabeza. Parece estar esperando a que digas algo."));
            later(75, () -> offer(p, firstOptions(p)));
        }

        private List<Option> firstOptions(Player p) {
            List<Option> l = new ArrayList<>();
            l.add(opt("hola", "«Hola, guapo.»", () -> {
                later(20, () -> say(p, "…Hola."));
                later(50, () -> more(p));
            }));
            l.add(opt("alto", "«¿Siempre has sido tan alto?»", () -> {
                later(25, () -> say(p, "No recuerdo haber sido pequeño."));
                later(55, () -> more(p));
            }));
            l.add(opt("pelaje", "«Tienes un pelaje precioso.»", () -> fur(p)));
            l.add(opt("_silencio", "(No decir nada. Mantener el contacto visual.)", () -> {
                later(40, () -> narrate(p, "Te sostiene la mirada. Mucho rato."));
                later(80, () -> say(p, "Bien."));
                later(90, () -> nice = true);
                later(110, () -> more(p));
            }));
            if (flag(p, "guest-goodboy")) l.add(opt("caricias", "«¿Caricias?»", () -> askPet(p, true)));
            return l;
        }

        /** Rama del pelaje (la del diseño). */
        private void fur(Player p) {
            later(30, () -> narrate(p, "Sus ojos rojizos bajan despacio hasta los tuyos. Parece que has dicho algo que no consigue procesar."));
            later(70, () -> {
                puppet.rotate(puppet.yaw() + 14f, 18f);
                say(p, "¿Pelaje?");
            });
            later(105, () -> narrate(p, "Levanta una mano demasiado larga y se roza el pelo oscuro del antebrazo, como si nunca se hubiera fijado."));
            later(145, () -> say(p, "¿Te gusta?"));
            later(165, () -> offer(p, List.of(opt("bonito", "«Sí. Es muy bonito.»", () -> {
                later(25, () -> {
                    narrate(p, "Da un paso hacia ti. Sus articulaciones crujen un poco.");
                    Location to = puppet.location().add(p.getLocation().toVector().subtract(puppet.location().toVector()).setY(0).normalize().multiply(1.2));
                    puppet.step(to, 0.6, p.getEyeLocation());
                });
                later(60, () -> say(p, "Nadie lo había dicho."));
                later(95, () -> say(p, "Normalmente corren."));
                later(125, () -> {
                    puppet.crouch(0.5f, 16);
                    narrate(p, "Baja el cuerpo y acerca la cara a la tuya. El hocico se mueve: está oliendo el aire.");
                });
                later(160, () -> say(p, "Tú no."));
                later(165, () -> nice = true);
                later(185, () -> offer(p, List.of(
                        opt("correr", "«No tengo motivos para correr.»", () -> {
                            later(25, () -> say(p, "Todavía."));
                            later(50, () -> farewell(p));
                        }),
                        opt("acariciar", "«¿Puedo acariciarte?»", () -> askPet(p, false)),
                        opt("vernos", "«¿Te gustaría que nos viéramos otra vez?»", () -> {
                            later(25, () -> say(p, "Ya nos vemos."));
                            later(55, () -> say(p, "Tú no siempre me ves a mí."));
                            later(80, () -> farewell(p));
                        }),
                        opt("feo", "«¿Quién te ha dicho que eres feo?»", () -> {
                            later(25, () -> say(p, "Nadie habla conmigo."));
                            later(55, () -> say(p, "Hablaban de mí."));
                            later(80, () -> farewell(p));
                        }))));
            }))));
        }

        /** Una pregunta y una réplica tuya: lo que sale de las ramas "directas". */
        private void chain(Player p, String first, String yourId, String yours, String last) {
            later(25, () -> say(p, first));
            later(50, () -> offer(p, List.of(opt(yourId, yours, () -> {
                later(30, () -> say(p, last));
                later(31, () -> nice = true);
                later(60, () -> more(p));
            }))));
        }

        /** Más preguntas: con más atención salen ramas nuevas. Tras unas cuantas, se despide. */
        private void more(Player p) {
            int a = attention(p);
            if (exchanges >= (a >= 7 ? 4 : 3)) {
                if (a >= 4 && !flag(p, "guest-goodboy") && pets == 0) {   // antes de irse, se lo ofrece él
                    later(20, () -> narrate(p, "Te mira la mano. Luego te mira a ti."));
                    later(45, () -> offer(p, List.of(
                            opt("acariciar", "«¿Puedo acariciarte?»", () -> askPet(p, false)),
                            opt("_adios", "«Tengo que irme.»", () -> farewell(p)))));
                    return;
                }
                farewell(p);
                return;
            }
            List<Option> pool = new ArrayList<>();
            pool.add(opt("atractivo", "«¿Me encuentras atractivo?»", () -> reply(p, pick("Te miro, ¿no?", "Te estoy mirando.", "…Sí."))));
            pool.add(opt("pareja", "«¿Tienes pareja?»", () -> reply(p, pick("He esperado mucho tiempo.", "No.", "Tenía. Creo."))));
            pool.add(opt("tocar", "«¿Puedo tocarte?»", () -> reply(p, pick("Ya estás bastante cerca.", "Despacio.", "Todavía no."))));
            pool.add(opt("pelaje", "«Tienes un pelaje precioso.»", () -> fur(p)));
            if (a >= 3) {
                pool.add(opt("acariciar", "«¿Puedo acariciarte?»", () -> askPet(p, false)));
                pool.add(opt("cuanto", "«¿Cuánto mides?»", () -> reply(p, pick("Más que ayer.", "Más que tú.", "Depende de quién mire."))));
                pool.add(opt("nombre", "«¿Tienes nombre?»", () -> reply(p, "Me pusieron uno.", "No es mío.")));
                pool.add(opt("miras", "«¿Siempre miras así a la gente?»", () -> reply(p, pick("Solo a los que se quedan.", "Solo a ti.", "A todos. Tú me miras de vuelta."))));
            }
            if (a >= 5) {
                pool.add(opt("gustas", "«Creo que me gustas.»", () -> reply(p, pick("Lo sé.", "Ya.", "…Lo sé."))));
                pool.add(opt("echado", "«¿Me has echado de menos?»", () -> {
                    later(25, () -> say(p, "Te vi ayer."));
                    later(45, () -> offer(p, List.of(opt("_ayer", "«Ayer estaba en mi casa.»", () -> {
                        later(30, () -> say(p, "Sí."));
                        later(60, () -> more(p));
                    }))));
                }));
                pool.add(opt("volver", "«¿Puedo volver a verte?»", () -> reply(p, "Siempre puedes.", "Yo siempre puedo.")));
                pool.add(opt("que", "«¿Qué eres?»", () -> reply(p, "No lo sé.", "Él tampoco lo sabía.")));
                pool.add(opt("donde", "«¿De dónde vienes?»", () -> reply(p, "De abajo.", "Del agua.")));
            }
            if (a >= 6) {
                pool.add(opt("abel", "«¿Conocías a Abel?»", () -> {
                    later(40, () -> narrate(p, "Por primera vez, aparta la mirada. Hacia el bosque."));
                    later(80, () -> say(p, "Le llamé."));
                    later(115, () -> say(p, "Con la voz de otro."));
                    later(150, () -> farewell(p));
                }));
            }
            if (a >= 7) {   // la rama directa
                pool.add(opt("grande", "«Eres muy grande.»", () -> chain(p, "Lo sé.", "_molesta", "«¿Te molesta?»", "…No cuando tú lo dices.")));
                pool.add(opt("toque", "«¿Te gusta que te toque?»", () -> chain(p, "Me gusta que no corras.", "_mismo", "«Eso no es lo mismo.»", "Para mí sí.")));
                pool.add(opt("observado", "«¿Alguna vez has estado cerca de alguien así?»", () ->
                        chain(p, "He observado.", "_que", "«¿Observado qué?»", "Cómo se tocan. Cómo se quedan. Cómo no se van.")));
                pool.add(opt("mirada", "«Me gusta cómo me miras.»", () -> chain(p, "Te miro porque no huyes.", "_huyo", "«¿Y si un día huyo?»", "Entonces te buscaré.")));
                pool.add(opt("cola", "«Tienes la cola muy larga.»", () -> {
                    later(30, () -> {
                        wagTail();
                        narrate(p, "La cola se mueve una sola vez, lenta. Luego se queda quieta, como si estuviera controlando el impulso.");
                    });
                    later(75, () -> say(p, "¿Quieres tocarla también?"));
                    later(95, () -> offer(p, List.of(
                            opt("_cola_si", "«…Sí.»", () -> askPet(p, true)),
                            opt("_cola_no", "«Mejor otro día.»", () -> {
                                later(25, () -> say(p, "Otro día."));
                                later(50, () -> more(p));
                            }))));
                }));
            }
            // 1.5: más cosas que preguntarle
            if (a >= 3) {
                pool.add(opt("frio", "«¿Tienes frío?»", () -> reply(p, pick("No sé qué es eso.", "El agua estaba fría. Esto no."))));
                pool.add(opt("comes", "«¿Qué comes?»", () -> reply(p, pick("Lo que se queda quieto.", "…Pan no."))));
            }
            if (a >= 5) {
                pool.add(opt("duermes", "«¿Duermes?»", () -> reply(p, "No.", "Espero.")));
                pool.add(opt("porque", "«¿Por qué yo?»", () -> reply(p, pick("Porque volviste.", "Los demás no saludan."))));
            }
            if (a >= 6) pool.add(opt("miedo", "«¿Te da miedo algo?»", () -> reply(p, pick("La luz.", "Que se vayan.", "Las puertas."))));
            if (a >= 7) {
                pool.add(opt("abrazo", "«¿Puedo abrazarte?»", () -> {
                    later(25, () -> say(p, "No sé cómo se hace."));
                    later(50, () -> offer(p, List.of(opt("_asi", "«Así.»", () -> {
                        later(20, () -> {
                            puppet.crouch(0.7f, 20);
                            narrate(p, "Se queda rígido. Es como abrazar un árbol que respira. El pecho le vibra contra tu cara.");
                        });
                        later(80, () -> say(p, "…Otra vez."));
                        later(81, () -> nice = true);
                        later(110, () -> {
                            puppet.crouch(0f, 20);
                            more(p);
                        });
                    }))));
                }));
            }
            if (a >= 8) pool.add(opt("tierra", "«Hueles a tierra mojada.»", () -> reply(p, pick("Tú hueles a casa.", "Es el barranco. No se va."))));
            if (a >= 9) pool.add(opt("proteger", "«¿Me protegerías?»", () -> reply(p, "De todo.", "Menos de mí.")));
            if (a >= 10 && count(p, "guest-pets") >= 3 && !stayedToday(p)) {
                pool.add(opt("quedarte", "«¿Quieres quedarte un rato?»", () -> stay(p)));
            }
            // primero lo que no ha preguntado nunca
            Collections.shuffle(pool);
            pool.sort((x, y) -> Boolean.compare(said(p, x.id()), said(p, y.id())));
            offer(p, pool.subList(0, Math.min(3, pool.size())));
        }

        private void reply(Player p, String... lines) {
            int t = 25;
            for (String l : lines) {
                later(t, () -> say(p, l));
                t += 35;
            }
            later(t, () -> nice = true);
            later(t + 15, () -> more(p));
        }

        // --- caricias ("Soft Spot", ampliado) ---

        private void askPet(Player p, boolean direct) {
            if (attention(p) < (int) num("pet-min-attention", 3) && !direct) {
                later(25, () -> say(p, "¿Acariciarme?"));
                later(60, () -> say(p, "Todavía no."));
                later(80, () -> more(p));
                return;
            }
            if (direct) {
                later(20, () -> say(p, "Sí."));
                later(30, () -> lower(p));
                return;
            }
            later(25, () -> say(p, "¿Acariciarme?"));
            later(55, () -> narrate(p, "Mira tu mano. Después te mira a ti. Inclina la cabeza hacia el otro lado."));
            later(90, () -> {
                puppet.rotate(puppet.yaw() - 14f, 22f);
                say(p, "¿Aquí?");
            });
            later(110, () -> narrate(p, "Se señala torpemente la parte de arriba de la cabeza."));
            later(130, () -> offer(p, List.of(
                    opt("_si", "«Sí, si quieres.»", () -> {
                        later(30, () -> narrate(p, "Pasan unos segundos."));
                        later(60, () -> lower(p));
                    }),
                    opt("_no", "«Mejor no.»", () -> {
                        later(25, () -> say(p, "…"));
                        later(45, () -> farewell(p));
                    }))));
        }

        private void lower(Player p) {
            zone = zone(p);
            float c = switch (zone) { case HEAD -> 0.6f; case EARS -> 0.72f; case NECK -> 0.85f; case CHEST -> 1f; };
            narrate(p, zone == Zone.CHEST
                    ? "Se agacha de verdad, despacio, hasta quedar a tu altura. Los brazos le cuelgan a los lados."
                    : "Baja la cabeza, pero no del todo. Se queda a una altura incómoda: tienes que estirar el brazo.");
            puppet.crouch(c, 30);
            later(35, () -> say(p, flag(p, "guest-goodboy") ? "Sabía que lo harías." : "…Está bien."));
            later(45, () -> narrate(p, "Espera tu mano. (Clic derecho mirándole, o agáchate a su lado.)"));
            mode = Mode.PET_WAIT;
            pets = 0;
            firstTouch = false;
            petGoal = (int) num("pet-clicks", 6);
            idle = 0;
        }

        private boolean petMode() { return mode == Mode.PET_WAIT || mode == Mode.PETTING || mode == Mode.STAY; }

        void sneakChanged(Player p, boolean sneaking) {
            if (mode == Mode.STAY) {
                if (sneaking) sitting = true;
                else if (sitting && stayT > 40) {   // te levantas: él también. Nunca se queda hasta el amanecer.
                    narrate(p, "Te levantas. Él también.");
                    farewell(p);
                    return;
                }
            }
            if (sneaking) touch(p, "sneak");
        }

        /** Cualquier gesto cerca de él, mirándole: una caricia. */
        void touch(Player p, String how) {
            if (!petMode() || ended) return;
            if (timer - lastTouch < 3) return;   // un mismo clic llega por dos sitios: se cuenta una vez
            if (weapon(p.getInventory().getItemInMainHand())) return;
            double reach = num("touch-reach", 4.5);
            Location h = head();
            if (p.getEyeLocation().distance(h) > reach && LocationUtils.flatDistance(p.getLocation(), puppet.location()) > reach - 1) {
                if (!farHint && !how.equals("left")) {
                    farHint = true;
                    narrate(p, "No llegas. Tendrías que acercarte más.");
                }
                return;
            }
            if (!how.equals("sneak") && !LocationUtils.isLooking(p, h, 0.55) && !LocationUtils.isLooking(p, puppet.location().add(0, puppet.height() * 0.5, 0), 0.55)) return;
            streak = timer - lastTouch <= 9 ? streak + 1 : 0;
            lastTouch = timer;
            petTick(p);
        }

        /** Un golpe de verdad con la mano vacía mientras espera caricias: el primero se perdona. */
        private void rough(Player p) {
            if (!roughWarned) {
                roughWarned = true;
                puppet.eyes(true);
                say(p, "Despacio.");
                return;
            }
            betrayed(p);
        }

        private void petTick(Player p) {
            pets++;
            if (!firstTouch) {
                firstTouch = true;
                narrate(p, switch (zone == null ? Zone.HEAD : zone) {
                    case HEAD -> "Le tocas la cabeza. El pelo es más áspero de lo que esperabas, irregular, como si no estuviera pensado para que nadie lo tocara.";
                    case EARS -> "Inclina la cabeza para que le rasques detrás de las orejas. La cola se mueve una vez, lenta, y se queda quieta.";
                    case NECK -> "Baja un poco más y te deja tocarle el cuello y los hombros. Ahí el pelaje es más denso. Y más suave: solo se nota si lo tocas.";
                    case CHEST -> "Te deja pasar la mano por el pecho y el flanco. Bajo el pelaje se le adivinan las costillas. No está flaco. Es largo.";
                });
                if (zone == Zone.NECK) later(30, () -> say(p, "Aquí también."));
                if (zone == Zone.EARS) wagTail();
            }
            if (pets % 3 == 1) {
                if (plugin.pack().has(p)) plugin.pack().sound(p, puppet.eyeLocation(), "lastseen:tibicena.purr", null, SoundCategory.NEUTRAL, 0.9, 1f);
                else plugin.ambient().play(p, puppet.eyeLocation(), "minecraft:entity.cat.purr", SoundCategory.NEUTRAL, 1.0, 0.5f);
            }
            if (pets % 5 == 0) plugin.ambient().play(p, puppet.eyeLocation(), "minecraft:entity.wolf.growl", SoundCategory.NEUTRAL, 0.25, 0.5f);
            boolean warped = pets % 7 == 3;   // uno se queda un segundo de más y se deforma
            int life = (visited ? 60 : 28) + (warped ? 30 : 0);
            plugin.puppets().heart(head().add(rand(0.35), 0.2, rand(0.35)), p, life, warped);
            hearts++;
            // mantener el gesto: empuja la cabeza contra tu mano, con la fuerza de algo mucho más grande
            if (streak >= 12 && !pushed) {
                pushed = true;
                narrate(p, "Empuja la cabeza contra tu mano, muy despacio, casi como un perro. Pero con la fuerza de algo mucho más grande.");
                Vector away = p.getLocation().toVector().subtract(puppet.location().toVector()).setY(0);
                if (away.lengthSquared() > 1.0E-4) p.setVelocity(p.getVelocity().add(away.normalize().multiply(0.35).setY(0.05)));
                later(30, () -> say(p, "…Más."));
            }
            if (streak >= 20 && p.isSneaking() && !sniffed) {
                sniffed = true;
                puppet.crouch(1f, 20);
                narrate(p, "Baja la cabeza hasta casi rozarte la cara. No te toca. Solo olfatea el aire cerca de ti.");
                later(40, () -> say(p, "Hueles… diferente cuando estás así."));
            }
            if (mode == Mode.PET_WAIT && pets >= petGoal) {
                mode = Mode.PETTING;
                puppet.eyes(false);
                narrate(p, "Cierra los ojos. Le sale un sonido grave de la garganta. No es exactamente un ronroneo: es más bajo, más profundo, y vibra un poco en el pecho.");
                burst(p, 3);
                later(40, () -> say(p, "Tu mano es… caliente."));
                later(70, () -> offer(p, List.of(opt("_gusta", "«¿Te gusta?»", () -> {
                    later(25, () -> say(p, "Sí."));
                    later(45, () -> offer(p, List.of(opt("_mucho", "«¿Mucho?»", () -> {
                        later(25, () -> narrate(p, "Asiente despacio."));
                        later(45, () -> say(p, "Más."));
                        later(55, () -> {
                            narrate(p, "Se agacha un poquito más.");
                            puppet.rotate(puppet.yaw(), 35f);
                            petGoal = pets + (int) num("pet-clicks", 6) + 2;
                        });
                    }))));
                }))));
            } else if (mode == Mode.PETTING && petGoal > 0 && pets >= petGoal) {
                petGoal = 0;
                say(p, zone == Zone.CHEST ? "No… pares." : "Por favor.");
                burst(p, 6);
                if (!flag(p, "guest-goodboy")) {
                    mark(p, "guest-goodboy");
                    achievement(p, "A GOOD BOY", "Que nadie se entere.");
                    addAttention(p, 2);
                }
                mark(p, "guest-pets");
                nice = true;
                if (attention(p) >= 10 && count(p, "guest-pets") >= 3 && !stayedToday(p)) {
                    later(60, () -> offer(p, List.of(
                            opt("quedarte", "«¿Quieres quedarte un rato?»", () -> stay(p)),
                            opt("_basta", "«Ya está, grandullón.»", () -> {
                                later(25, () -> say(p, "Nadie se queda."));
                                later(60, () -> farewell(p));
                            }))));
                } else {
                    if (!said(p, "nadie-se-queda")) {
                        mark(p, "guest-said:nadie-se-queda");
                        later(50, () -> say(p, "Nadie se queda."));
                    }
                    later(100, () -> farewell(p));
                }
            }
        }

        /** Atención 10: se sienta (torpe: las piernas son demasiado largas) y espera. */
        private void stay(Player p) {
            later(25, () -> say(p, "…Sí."));
            later(45, () -> {
                mode = Mode.STAY;
                stayT = 0;
                sitting = p.isSneaking();
                puppet.crouch(1f, 30);
                puppet.rotate(puppet.yaw(), 25f);
                narrate(p, "Se sienta de una forma torpe: las piernas son demasiado largas para eso. Te mira, esperando. (Siéntate a su lado: agáchate.)");
            });
        }

        private void stayTick(Player p, double dist) {
            stayT++;
            if (dist > 6) {
                narrate(p, "Te alejas. Él se levanta.");
                farewell(p);
                return;
            }
            if (!sitting) {
                if (stayT > 400) farewell(p);   // no te has sentado
                return;
            }
            if (stayT % 40 == 0) {
                if (plugin.pack().has(p)) plugin.pack().sound(p, puppet.eyeLocation(), "lastseen:tibicena.purr", null, SoundCategory.NEUTRAL, 0.8, 0.92f);
                else plugin.ambient().play(p, puppet.eyeLocation(), "minecraft:entity.cat.purr", SoundCategory.NEUTRAL, 1.0, 0.45f);
            }
            if (stayT == 120) {
                puppet.eyes(false);
                narrate(p, "Cierra los ojos. El sonido grave ya no para.");
            }
            if (stayT == (int) num("stay-ticks", 900)) say(p, "Si te quedas… no te haré daño.");
            if (stayT == (int) num("stay-ticks", 900) + 50) {
                say(p, "Esta noche.");
                rec(p).seen.put("guest-stayed-day", day(p) + 1);
                plugin.story().markDirty();
                if (!flag(p, "guest-stayed")) {
                    mark(p, "guest-stayed");
                    achievement(p, "ESTA NOCHE", "Te quedaste.");
                }
            }
            if (stayT > (int) num("stay-max-ticks", 2400) || !plugin.worldEvents().isNight(p.getWorld()) && stayT > 200) {
                narrate(p, "Abre los ojos de golpe y se levanta. Mira hacia donde va a salir el sol.");
                farewell(p);
            }
        }

        private int day(Player p) { return (int) (p.getWorld().getFullTime() / 24000L); }
        private boolean stayedToday(Player p) { return count(p, "guest-stayed-day") == day(p) + 1; }

        private void burst(Player p, int n) {
            for (int i = 0; i < n; i++) {
                int d = i * 4;
                later(d, () -> plugin.puppets().heart(head().add(rand(0.5), 0.3, rand(0.5)), p, visited ? 60 : 28, false));
            }
            hearts += n;
        }

        private double rand(double r) { return (ThreadLocalRandom.current().nextDouble() * 2 - 1) * r; }

        // --- despedida ---

        private void farewell(Player p) {
            if (mode == Mode.LEAVING || ended || queueOnlyFarewell) return;
            queueOnlyFarewell = true;
            options.clear();
            if (walker != null) {
                walker.cleanup();
                walker = null;
            }
            // como mucho +1 por día del mundo (si no, se farmea en una tarde)
            if (nice && count(p, "guest-nice-day") != day(p) + 1) {
                addAttention(p, 1);
                rec(p).seen.put("guest-nice-day", day(p) + 1);
            }
            puppet.eyes(true);
            puppet.crouch(0f, 20);
            int t = 25;
            if (visited && home != null) {   // antes de irse, se queda un segundo mirando tu cama
                Location bed = home.clone();
                later(15, () -> puppet.turnTowards(bed, 60f, true));
                later(40, () -> say(p, "Aquí hueles más fuerte."));
                t = 75;
            } else {
                later(25, () -> narrate(p, "Se levanta. Recupera su altura imposible."));
            }
            mode = Mode.TALK;   // mientras tanto no cuenta caricias
            later(t + 20, () -> {
                mode = Mode.LEAVING;
                Location me = puppet.location();
                Vector out = me.toVector().subtract(p.getLocation().toVector()).setY(0);
                if (out.lengthSquared() < 1.0E-4) out = new Vector(1, 0, 0);
                exit = me.clone().add(out.normalize().multiply(30));
                leaveT = 0;
            });
        }

        private boolean queueOnlyFarewell;

        /** 1.4.3: los logros del secreto solo los ve quien los consigue ("Que nadie se entere."). */
        private void achievement(Player p, String title, String desc) {
            p.sendMessage(plugin.lore().advancement(p.getName(), title, desc));
        }

        /** No le pegues. */
        private void betrayed(Player p) {
            if (ended) return;
            ended = true;
            options.clear();
            queue.clear();
            puppet.eyes(true);
            puppet.eyeLight(15);
            puppet.crouch(0f, 4);
            say(p, "No.");
            mark(p, "guest-hit");
            rec(p).seen.put("guest-hit-day", (int) (p.getWorld().getFullTime() / 24000L));
            addAttention(p, -3);
            puppet.thinOut(6);
            later(10, this::endNow);
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                Player q = player();
                if (q == null || !q.isOnline()) return;
                var e = plugin.encounters().get("tibicena");
                PlayerData d = plugin.dataOf(q);
                if (e != null && num("hit-makes-hostile", 1) > 0) e.start(q, d, true, "hostile");
            }, 80L);
        }

        // --- cada tick ---

        @Override
        protected boolean behave(Player p, boolean seen) {
            timer++;
            for (Object[] q : new ArrayList<>(queue)) {
                if ((int) q[0] <= timer) {
                    queue.remove(q);
                    ((Runnable) q[1]).run();
                }
            }
            if (gone()) return true;
            double dist = LocationUtils.flatDistance(p.getLocation(), puppet.location());
            if (hitbox != null && hitbox.isValid()) {
                hitbox.teleport(puppet.location());
                var at = hitbox.getLastAttack();
                if (at != null && at.getTimestamp() != lastAttack) {
                    lastAttack = at.getTimestamp();
                    if (petMode() && !weapon(p.getInventory().getItemInMainHand())) rough(p);
                    else if (mode != Mode.LEAVING) betrayed(p);
                    return true;
                }
            }
            if (ended) return true;
            switch (mode) {
                case APPROACH -> {
                    if (weapon(p.getInventory().getItemInMainHand())) {
                        leaveArmed(p);
                        return true;
                    }
                    if (dist <= num("talk-distance", 10)) {
                        walker.cleanup();
                        walker = null;
                        puppet.face(p.getEyeLocation());
                        mode = Mode.TALK;
                        opening(p);
                        return true;
                    }
                    Chaser.State st = walker.tick();
                    if (timer > 20 * 40 || st == Chaser.State.RETREAT || st == Chaser.State.DONE) {
                        // no llega: se queda donde está y habla desde ahí (si estás a tiro), o se va
                        if (walker != null) walker.cleanup();
                        walker = null;
                        if (dist < 26) {
                            mode = Mode.TALK;
                            opening(p);
                        } else farewell(p);
                    }
                }
                case TALK, PET_WAIT, PETTING -> {
                    if (mode == Mode.TALK || mode == Mode.PET_WAIT) puppet.turnTowards(p.getEyeLocation(), 3f, true);
                    if (mode == Mode.TALK && !options.isEmpty() && queue.isEmpty() && --gestureT <= 0) gesture(p);
                    // si está lejos para que llegues, se acerca él, despacio (agachado)
                    if (mode == Mode.PET_WAIT && dist > 2.9 && dist < 12) {
                        Location to = p.getLocation();
                        if (!puppet.step(to, 0.09, p.getEyeLocation())) farHint = false;
                    }
                    if (weapon(p.getInventory().getItemInMainHand())) {
                        leaveArmed(p);
                        return true;
                    }
                    if (mode == Mode.TALK && !queueOnlyFarewell && dist < num("personal-space", 2.6) && !warnedClose) {
                        warnedClose = true;
                        say(p, "Ya estás bastante cerca.");
                        Location back = puppet.location().add(puppet.location().toVector().subtract(p.getLocation().toVector()).setY(0).normalize().multiply(2));
                        puppet.step(back, 0.35, p.getEyeLocation());
                    }
                    if (dist > num("leave-distance", 24) && !queueOnlyFarewell) {
                        narrate(p, "Te mira irte.");
                        farewell(p);
                    }
                    idle++;
                    int limit = mode == Mode.PET_WAIT ? (int) num("pet-wait-ticks", 500) : (int) num("answer-ticks", 700);
                    if (idle > limit && queue.isEmpty() && !queueOnlyFarewell) {
                        idle = 0;
                        if (mode == Mode.PET_WAIT) say(p, "…¿Hoy no?");
                        farewell(p);
                    }
                }
                case STAY -> {
                    puppet.turnTowards(p.getEyeLocation(), 2f, true);
                    if (weapon(p.getInventory().getItemInMainHand())) {
                        leaveArmed(p);
                        return true;
                    }
                    stayTick(p, dist);
                }
                case WAITING -> {
                    if (!spoke && seen && dist < num("waiting.notice-distance", 8)) {
                        spoke = true;
                        puppet.rotate(puppet.yaw(), 0f);
                        puppet.turnTowards(p.getEyeLocation(), 40f, true);
                        narrate(p, "Levanta la cabeza.");
                        later(30, () -> say(p, "Caricias."));
                        later(45, () -> lower(p));
                        // esa noche, ya no vuelve
                        long untilMorning = (long) ((24000 - p.getWorld().getTime() % 24000) / 20.0 * 1000);
                        plugin.dataOf(p).cooldowns.put("tibicena", System.currentTimeMillis() + untilMorning);
                    }
                    if (!spoke && timer > 20 * 120) farewell(p);
                }
                case COMPANY -> {
                    if (!spoke && seen && totalSeen > 6) {
                        spoke = true;
                        puppet.turnTowards(p.getEyeLocation(), 40f, true);
                        later(15, () -> say(p, "Estabas solo."));
                        later(55, () -> say(p, "Ya no."));
                        later(85, () -> {
                            mode = Mode.TALK;
                            offer(p, firstOptions(p));
                        });
                    }
                    if (!spoke) puppet.face(p.getEyeLocation());
                    if (!spoke && timer > 20 * 30) {
                        mode = Mode.LEAVING;
                        exit = puppet.location();
                        leaveT = 60;
                    }
                }
                case VISIT -> visit(p, dist);
                case VISIT_IN -> visitInside(p, dist);
                case LEAVING -> {
                    leaveT++;
                    if (exit != null && leaveT < 80) {
                        if (!puppet.step(exit, 0.16, null)) puppet.thinOut(8);
                    }
                    if (leaveT == 50 && !thanked) {
                        thanked = true;
                        puppet.turnTowards(p.getEyeLocation(), 40f, true);
                        if (hearts > 0 || nice) say(p, "Gracias.");
                    }
                    if (leaveT == 80) puppet.thinOut(10);
                    if (leaveT > 92) endNow();
                }
            }
            return true;
        }

        private void leaveArmed(Player p) {
            say(p, "Eso no.");
            addAttention(p, -1);
            ended = true;
            queue.clear();
            options.clear();
            puppet.thinOut(8);
            later(10, this::endNow);
        }

        private boolean gone() { return mode == null; }

        // --- la visita ("A FRIENDLY VISIT") ---

        private int visitStep;

        private void visit(Player p, double dist) {
            if (visitStep == 0) {
                if (walker == null) {
                    walker = new Chaser(plugin, puppet, p, "tibicena", plugin.getConfig().getConfigurationSection("entities.tibicena.hostile"));
                    walker.setPassive(true);
                    walker.setSpeed(num("visit.speed", 0.1));
                }
                if (dist > num("visit.door-distance", 6)) {
                    Chaser.State st = walker.tick();
                    if (st == Chaser.State.RETREAT || st == Chaser.State.DONE) farewell(p);
                    return;
                }
                visitStep = 1;
                puppet.turnTowards(p.getEyeLocation(), 20f, true);
                say(p, "¿Puedo pasar?");
                offer(p, List.of(
                        opt("_pasa", "«Sí.»", () -> {
                            visitStep = 2;
                            mode = Mode.VISIT_IN;
                        }),
                        opt("_nopasa", "«No.»", () -> {
                            later(20, () -> say(p, "Vale."));
                            addAttention(p, -1);
                            later(40, () -> farewell(p));
                        })));
            }
        }

        private int inside;

        private void visitInside(Player p, double dist) {
            if (dist > 2.8 && inside == 0) {
                Chaser.State st = walker == null ? Chaser.State.DONE : walker.tick();
                if (st == Chaser.State.STARE && !warnedClose) {
                    warnedClose = true;
                    say(p, "La puerta.");
                }
                if (st == Chaser.State.RETREAT || st == Chaser.State.DONE) farewell(p);
                return;
            }
            inside++;
            if (inside == 1) {
                visited = true;
                narrate(p, "Entra. Se queda en una esquina, demasiado alto para el techo, con la cabeza un poco ladeada. Mira alrededor. No toca nada.");
                puppet.crouch(0.35f, 20);
            }
            if (inside > 1 && inside < 100 && inside % 20 == 0) puppet.rotate(puppet.yaw() + (inside % 40 == 0 ? 55f : -70f), 10f);
            if (inside == 110) {
                puppet.turnTowards(p.getEyeLocation(), 40f, true);
                say(p, "Bonito lugar.");
                List<Option> o = new ArrayList<>();
                o.add(opt("_gracias", "«Gracias.»", () -> {
                    later(40, () -> say(p, "El suyo también lo era."));
                    later(60, this::visitDone);
                    later(100, () -> farewell(p));
                }));
                o.add(opt("_caricias_casa", "«¿Caricias?»", () -> {
                    visitDone();
                    askPet(p, true);
                }));
                offer(p, o);
            }
            if (inside > 110 + (int) num("answer-ticks", 700) && mode == Mode.VISIT_IN) farewell(p);
        }

        private void visitDone() {
            Player p = player();
            if (p != null && !flag(p, "guest-visit")) {
                mark(p, "guest-visit");
                achievement(p, "A FRIENDLY VISIT", "Le dejaste pasar.");
            }
        }

        @Override
        protected void onEnd() {
            talking.remove(owner);
            if (walker != null) walker.cleanup();
            plugin.puppets().removeHitbox(hitbox);
            mode = null;
        }
    }
}
