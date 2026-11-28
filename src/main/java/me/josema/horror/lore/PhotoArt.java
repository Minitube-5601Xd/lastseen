package me.josema.horror.lore;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Random;

/**
 * Las "fotos" de LASTSEEN (1.4.2), dibujadas a mano píxel a píxel en 128×128 (el tamaño de un mapa).
 * En el juego se ven como mapas en marcos o en cofres ({@link Photos}); en el PDF, las mismas imágenes.
 * Sin dependencias de Bukkit (solo java.awt sobre imágenes en memoria: funciona sin pantalla).
 *
 *  captura-0811     2016-11-08_18.41.22.png — la casa desde el camino; al fondo, entre los árboles, la figura
 *  camara-1911      DSC_0119.JPG — la entrada de la galería con flash; dos puntos claros donde no debería haber nada
 *  segunda-entrada  20-11-2016 — una abertura entre vegetación y roca. En el reverso: "Volvió conmigo."
 *  epilogo-2026     la última captura (F2): el camino con antorchas y, en el borde del bosque, la figura
 */
public final class PhotoArt {

    public static final int S = 128;

    public record Info(String key, String title, String caption, List<String> back) {}

    public static final List<Info> ALL = List.of(
            new Info("captura-0811", "2016-11-08_18.41.22.png",
                    "La casa de {proo} desde el camino. Al fondo, entre los árboles, una figura alta.",
                    List.of("captura del servidor", "8 de noviembre de 2016")),
            new Info("camara-1911", "DSC_0119.JPG",
                    "La entrada, con flash. Al fondo, a una altura que no encaja, dos puntos claros.",
                    List.of("cámara compacta", "19 de noviembre de 2016")),
            new Info("segunda-entrada", "20-11-2016",
                    "Una abertura entre tuneras, cañas y roca. No se distingue el interior.",
                    List.of("en el reverso:", "Volvió conmigo.")),
            new Info("epilogo-2026", "2026-11-26_23.58.07.png",
                    "El camino entre las dos casas. En el borde del bosque, la figura.",
                    List.of("la última captura", "26 de noviembre de 2026")));

    public static Info info(String key) {
        for (Info i : ALL) if (i.key().equals(key)) return i;
        return null;
    }

    public static BufferedImage image(String key) {
        BufferedImage im = new BufferedImage(S, S, BufferedImage.TYPE_INT_RGB);
        switch (key) {
            case "captura-0811" -> capture(im, new Random(811), false);
            case "camara-1911" -> camera(im, new Random(1911));
            case "segunda-entrada" -> secondOpening(im, new Random(2011));
            default -> capture(im, new Random(2026), true);
        }
        return im;
    }

    // ------------------------------------------------------------------
    //  Utilidades de dibujo
    // ------------------------------------------------------------------

    private static int rgb(int r, int g, int b) {
        return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    private static void px(BufferedImage im, int x, int y, int c) {
        if (x >= 0 && y >= 0 && x < S && y < S) im.setRGB(x, y, c);
    }

    private static void rect(BufferedImage im, int x, int y, int w, int h, int c) {
        for (int i = x; i < x + w; i++) for (int j = y; j < y + h; j++) px(im, i, j, c);
    }

    private static int shade(int c, double f) {
        Color k = new Color(c);
        return rgb((int) (k.getRed() * f), (int) (k.getGreen() * f), (int) (k.getBlue() * f));
    }

    private static int mix(int a, int b, double t) {
        Color x = new Color(a), y = new Color(b);
        return rgb((int) (x.getRed() + (y.getRed() - x.getRed()) * t), (int) (x.getGreen() + (y.getGreen() - x.getGreen()) * t),
                (int) (x.getBlue() + (y.getBlue() - x.getBlue()) * t));
    }

    /** Un "bloque" con textura (ruido por píxel). */
    private static void block(BufferedImage im, Random r, int x, int y, int sz, int base, double noise) {
        for (int i = 0; i < sz; i++) for (int j = 0; j < sz; j++) px(im, x + i, y + j, shade(base, 1 - noise / 2 + r.nextDouble() * noise));
    }

    /** Dígitos y letras mínimas 3×5 (para la fecha de la cámara). */
    private static final String[] GLYPH = {
            "111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
            "111100111001111", "111100111101111", "111001010010010", "111101111101111", "111101111001111"};

    private static void text(BufferedImage im, int x, int y, String s, int c) {
        for (char ch : s.toCharArray()) {
            if (ch >= '0' && ch <= '9') {
                String g = GLYPH[ch - '0'];
                for (int i = 0; i < 15; i++) if (g.charAt(i) == '1') px(im, x + i % 3, y + i / 3, c);
            }
            x += 4;
        }
    }

    private static void vignette(BufferedImage im, double strength) {
        for (int x = 0; x < S; x++) for (int y = 0; y < S; y++) {
            double dx = (x - S / 2.0) / (S / 2.0), dy = (y - S / 2.0) / (S / 2.0);
            double f = 1 - strength * Math.min(1, (dx * dx + dy * dy) * 0.6);
            im.setRGB(x, y, shade(im.getRGB(x, y) & 0xFFFFFF, f));
        }
    }

    /** La figura: alta, estrecha, brazos que bajan demasiado, cabeza pequeña ladeada con hocico. */
    private static void figure(BufferedImage im, int x, int feet, int h, int c, boolean eyes) {
        int legH = (int) (h * 0.48), torso = (int) (h * 0.3), head = Math.max(2, h / 9);
        int hip = feet - legH, sh = hip - torso;
        for (int y = hip; y <= feet; y++) { px(im, x - 1, y, c); px(im, x + 1, y, c); }
        for (int y = sh; y <= hip; y++) { px(im, x, y, c); px(im, x - 1, y, c); }
        int armEnd = (int) (feet - h * 0.12);   // por debajo de las rodillas
        for (int y = sh; y <= armEnd; y++) { px(im, x - 2 - (y - sh) / 9, y, c); px(im, x + 2, y, c); }
        // cuello hacia delante, cabeza ladeada
        px(im, x, sh - 1, c);
        px(im, x + 1, sh - 2, c);
        rect(im, x + 1, sh - 2 - head, head, head, c);
        px(im, x + 1 + head, sh - 2 - head / 2, c);              // el hocico, apenas
        px(im, x + 1, sh - 3 - head, c);                          // los cuernos (un píxel)
        px(im, x + head, sh - 3 - head, c);
        if (eyes) { px(im, x + 2, sh - 2 - head + 1, 0xC8C0B0); px(im, x + head, sh - 2 - head + 1, 0xC8C0B0); }
    }

    private static void tree(BufferedImage im, Random r, int x, int ground, int h, int leaf, int trunk) {
        for (int y = ground - h; y <= ground; y++) { px(im, x, y, trunk); px(im, x + 1, y, shade(trunk, 0.85)); }
        int cy = ground - h, rad = 5 + r.nextInt(3);
        for (int i = -rad; i <= rad + 1; i++) for (int j = -rad; j <= rad / 2 + 2; j++) {
            if (i * i + j * j * 1.6 > rad * rad + r.nextInt(6)) continue;
            px(im, x + i, cy + j, shade(leaf, 0.75 + r.nextDouble() * 0.4));
        }
    }

    // ------------------------------------------------------------------
    //  Las fotos
    // ------------------------------------------------------------------

    /** Captura del juego: casa, camino, antorchas, bosque detrás… y la figura. */
    private static void capture(BufferedImage im, Random r, boolean night) {
        int skyTop = night ? rgb(14, 16, 34) : rgb(58, 62, 120), skyLow = night ? rgb(38, 40, 70) : rgb(214, 132, 92);
        int horizon = 62;
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) px(im, x, y, mix(skyTop, skyLow, Math.min(1, y / (double) horizon)));
        if (!night) rect(im, 96, 50, 6, 4, rgb(240, 200, 120));   // el sol cuadrado, bajándose
        else for (int i = 0; i < 25; i++) px(im, r.nextInt(S), r.nextInt(40), rgb(200, 200, 220));
        // colinas lejanas
        for (int x = 0; x < S; x++) {
            int hy = horizon - 4 + (int) (Math.sin(x / 13.0) * 3 + Math.sin(x / 5.0));
            for (int y = hy; y < horizon + 4; y++) px(im, x, y, night ? rgb(20, 30, 26) : rgb(70, 92, 70));
        }
        // bosque al fondo (y dentro de él, la figura)
        int forest = horizon + 2;
        int leaf = night ? rgb(18, 40, 20) : rgb(46, 92, 40), trunk = night ? rgb(30, 22, 14) : rgb(86, 64, 40);
        int figX = night ? 92 : 74;
        for (int i = 0; i < 16; i++) {
            int tx = 4 + i * 8 + r.nextInt(4);
            if (Math.abs(tx - figX) < 4) continue;
            tree(im, r, tx, forest + 8, 12 + r.nextInt(6), leaf, trunk);
        }
        // suelo: hierba en bloques
        int grass = night ? rgb(36, 62, 30) : rgb(92, 140, 60);
        for (int y = forest + 8; y < S; y += 4) for (int x = 0; x < S; x += 4) block(im, r, x, y, 4, shade(grass, 0.9 + (y - forest) / 300.0), 0.18);
        // la figura: entre los árboles, inmóvil, mirando hacia aquí (en la captura, detrás de la casa)
        figure(im, figX, forest + 8, night ? 30 : 22, rgb(6, 6, 8), false);
        if (!night) {
            // la casa de madera y piedra: base de piedra, paredes de tablones, tejado a medias
            int hx = 22, hy = 70, w = 40, h = 24;
            for (int x = hx; x < hx + w; x += 4) for (int y = hy; y < hy + h; y += 4) {
                boolean base = y >= hy + h - 8;
                block(im, r, x, y, 4, base ? rgb(120, 120, 118) : rgb(160, 122, 72), base ? 0.3 : 0.15);
            }
            for (int x = hx - 2; x < hx + w - 12; x += 4) block(im, r, x, hy - 4, 4, rgb(118, 84, 48), 0.2);   // tejado (le falta un trozo)
            rect(im, hx + 16, hy + 8, 6, 16, rgb(70, 48, 26));          // la puerta
            rect(im, hx + 6, hy + 6, 6, 5, rgb(150, 180, 200));         // ventana
            rect(im, hx + 30, hy + 6, 6, 5, rgb(30, 30, 40));           // la otra, sin cristal
            // la ampliación: media pared
            for (int x = hx + w; x < hx + w + 14; x += 4) block(im, r, x, hy + 12, 4, rgb(126, 126, 124), 0.3);
            // cartel sobre la puerta
            rect(im, hx + 14, hy + 2, 10, 4, rgb(184, 148, 92));
            // antorchas a los lados de la entrada
            rect(im, hx + 12, hy + 12, 1, 3, rgb(90, 70, 40)); px(im, hx + 12, hy + 11, rgb(255, 210, 90));
            rect(im, hx + 25, hy + 12, 1, 3, rgb(90, 70, 40)); px(im, hx + 25, hy + 11, rgb(255, 210, 90));
        }
        // el camino de tierra hacia la cámara (en perspectiva), con antorchas a intervalos irregulares
        int path = night ? rgb(70, 54, 34) : rgb(150, 116, 70);
        int topY = night ? forest + 10 : 94, far = night ? 70 : 41, near = night ? 52 : 70;
        int lastTorch = -100;
        for (int y = topY; y < S; y++) {
            double t = (y - topY) / (double) (S - topY);
            int cx = (int) (far + (near - far) * t + Math.sin(y / 6.0) * 2 * t);
            int half = 1 + (int) (t * 13);
            for (int x = cx - half; x <= cx + half; x++) px(im, x, y, shade(path, 0.85 + r.nextDouble() * 0.3));
            // 1.4.3: ninguna antorcha pegada a la puerta (en la captura del 8-11 había una de más)
            if (y - lastTorch > 7 + r.nextInt(9) && y > topY + (night ? 3 : 8)) {
                lastTorch = y;
                int tx = cx + (r.nextBoolean() ? half + 2 : -half - 2), th = 2 + (int) (t * 4);
                rect(im, tx, y - th, 1, th, rgb(90, 70, 40));
                // las lejanas, más pequeñas y más tenues (antes brillaban igual que las de cerca)
                int flame = t < 0.35 ? rgb(196, 150, 80) : rgb(255, 214, 96);
                px(im, tx, y - th - 1, flame);
                if (night) {
                    int rad = 1 + (int) Math.round(t * 2.5);
                    double strength = 0.08 + 0.16 * t;
                    for (int i = -rad; i <= rad; i++) for (int j = -rad; j <= rad; j++) {
                        int qx = tx + i, qy = y - th - 1 + j;
                        if (qx < 0 || qy < 0 || qx >= S || qy >= S || i * i + j * j > rad * rad || (i == 0 && j == 0)) continue;
                        px(im, qx, qy, mix(im.getRGB(qx, qy) & 0xFFFFFF, rgb(255, 196, 90), strength));
                    }
                }
            }
        }
        // HUD: punto de mira y barra rápida (es una captura del juego)
        px(im, 63, 63, 0xEEEEEE); px(im, 64, 63, 0xEEEEEE); px(im, 62, 63, 0xEEEEEE); px(im, 63, 62, 0xEEEEEE); px(im, 63, 64, 0xEEEEEE);
        for (int i = 0; i < 9; i++) {
            int x = 28 + i * 8;
            rect(im, x, 119, 8, 8, rgb(60, 60, 60));
            rect(im, x + 1, 120, 6, 6, i == 0 ? rgb(140, 140, 140) : rgb(100, 100, 100));
        }
        if (night) vignette(im, 0.35);
    }

    /** Foto con flash de la cámara compacta: la boca de la galería y la oscuridad. */
    private static void camera(BufferedImage im, Random r) {
        for (int x = 0; x < S; x++) for (int y = 0; y < S; y++) {
            double dx = (x - 64) / 64.0, dy = (y - 70) / 64.0;
            double light = Math.max(0, 1.15 - Math.sqrt(dx * dx + dy * dy) * 1.25);   // el flash cae rápido
            int rock = mix(rgb(52, 46, 40), rgb(150, 138, 120), light);
            px(im, x, y, shade(rock, 0.8 + r.nextDouble() * 0.35));
        }
        // la abertura: un arco bajo y estrecho
        for (int y = 40; y < 118; y++) {
            int half = (int) (16 * Math.sqrt(Math.max(0, 1 - Math.pow((y - 118) / 78.0, 2))));
            for (int x = 64 - half; x <= 64 + half; x++) {
                double depth = Math.min(1, (y - 40) / 40.0) * (1 - Math.abs(x - 64) / (double) (half + 1));
                px(im, x, y, shade(rgb(28, 24, 22), 1 - depth * 0.95));
            }
        }
        // el suelo de tierra que baja hacia dentro
        for (int y = 104; y < S; y++) for (int x = 30; x < 98; x++) {
            if (Math.abs(x - 64) > (y - 92) * 1.6) continue;
            px(im, x, y, shade(rgb(110, 86, 60), 0.6 + r.nextDouble() * 0.4));
        }
        // raíces
        for (int k = 0; k < 7; k++) {
            int x = 34 + r.nextInt(60), y = 20 + r.nextInt(24);
            for (int i = 0; i < 22; i++) {
                px(im, x, y, rgb(70, 50, 34));
                x += r.nextInt(3) - 1;
                y++;
            }
        }
        // gotas brillantes (el flash en la roca mojada)
        for (int i = 0; i < 40; i++) {
            int x = 20 + r.nextInt(88), y = 20 + r.nextInt(90);
            if (Math.abs(x - 64) < 14 && y > 50) continue;
            px(im, x, y, rgb(220, 220, 210));
        }
        // dentro, donde ya no llega la luz: dos puntos claros, demasiado arriba
        px(im, 61, 58, rgb(214, 206, 186));
        px(im, 66, 59, rgb(204, 196, 176));
        vignette(im, 0.55);
        text(im, 82, 118, "19112016", rgb(255, 140, 40));
    }

    /** De día, nublado: roca, vegetación y una abertura medio tapada. */
    private static void secondOpening(BufferedImage im, Random r) {
        for (int x = 0; x < S; x++) for (int y = 0; y < S; y++) {
            int c = y < 30 ? mix(rgb(196, 200, 204), rgb(168, 172, 176), y / 30.0)
                    : shade(rgb(112, 104, 94), 0.75 + r.nextDouble() * 0.4);   // roca
            px(im, x, y, c);
        }
        // estratos de la roca
        for (int k = 0; k < 6; k++) {
            int y0 = 36 + k * 13 + r.nextInt(5);
            for (int x = 0; x < S; x++) px(im, x, y0 + (int) (Math.sin(x / 9.0 + k) * 2), rgb(84, 76, 68));
        }
        // la abertura, oscura, a la izquierda del centro
        for (int y = 64; y < 100; y++) for (int x = 40; x < 70; x++) {
            double e = Math.pow((x - 55) / 15.0, 2) + Math.pow((y - 86) / 20.0, 2);
            if (e < 1) px(im, x, y, shade(rgb(18, 16, 14), 0.8 + r.nextDouble() * 0.3));
        }
        // vegetación: zarzas y hierba que tapan media abertura y el pie de la roca
        for (int i = 0; i < 2600; i++) {
            int x = r.nextInt(S), y = 70 + (int) (Math.pow(r.nextDouble(), 0.6) * 58);
            if (x > 40 && x < 56 && y < 92 && r.nextDouble() < 0.8) continue;   // deja ver solo un trozo
            int g = r.nextInt(4);
            int c = g == 0 ? rgb(46, 74, 34) : g == 1 ? rgb(70, 104, 48) : g == 2 ? rgb(92, 120, 56) : rgb(60, 66, 40);
            px(im, x, y, c);
        }
        // cañas secas a la derecha (el barranquillo) y un par de tuneras abajo: discretas, casi del color
        // de la roca, medio tapadas por la maleza. Que se intuyan, no que tapen la foto.
        for (int k = 0; k < 7; k++) {
            int x0 = 104 + k * 3 + r.nextInt(2), top = 52 + r.nextInt(26);
            for (int y = top; y < S; y++) {
                if (r.nextDouble() < 0.12) continue;                       // se pierden entre las hojas
                int base = (y + k) % 11 == 0 ? rgb(112, 102, 74) : rgb(146, 134, 98);
                int x = x0 + (y - top) / 46;
                px(im, x, y, mix(im.getRGB(x, y) & 0xFFFFFF, shade(base, 0.9 + r.nextDouble() * 0.2), 0.88));
            }
        }
        int[][] pads = {{18, 110, 5, 7}, {27, 104, 4, 6}, {12, 101, 4, 5}};
        for (int[] pd : pads) for (int x = -pd[2]; x <= pd[2]; x++) for (int y = -pd[3]; y <= pd[3]; y++) {
            double e = (x * x) / (double) (pd[2] * pd[2]) + (y * y) / (double) (pd[3] * pd[3]);
            if (e > 1 || r.nextDouble() < 0.1) continue;
            int c = shade(e > 0.7 ? rgb(56, 70, 48) : rgb(90, 108, 76), 0.88 + r.nextDouble() * 0.2);   // verde gris de tunera
            int qx = pd[0] + x, qy = pd[1] + y;
            if (qx < 0 || qy < 0 || qx >= S || qy >= S) continue;
            px(im, qx, qy, mix(im.getRGB(qx, qy) & 0xFFFFFF, c, 0.92));
        }
        for (int i = 0; i < 300; i++) px(im, r.nextInt(S), 30 + r.nextInt(10), rgb(80, 110, 60));
        vignette(im, 0.3);
        text(im, 82, 118, "20112016", rgb(255, 140, 40));
    }
}
