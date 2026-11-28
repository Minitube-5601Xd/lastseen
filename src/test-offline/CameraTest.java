package me.josema.horror.world;

import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;
import org.bukkit.util.Vector;
import java.lang.reflect.Proxy;
import java.util.*;

public class CameraTest {
    static Map<Material, BlockData> cache = new HashMap<>();
    static BlockData bd(Material m, int rgb) {
        return cache.computeIfAbsent(m, k -> (BlockData) Proxy.newProxyInstance(CameraTest.class.getClassLoader(), new Class<?>[]{BlockData.class}, (pr, me, a) -> switch (me.getName()) {
            case "getMaterial" -> m;
            case "getMapColor" -> org.bukkit.Color.fromRGB(rgb);
            case "hashCode" -> m.hashCode();
            case "equals" -> pr == a[0];
            case "toString" -> m.name();
            default -> null;
        }));
    }
    static Material at(int x, int y, int z) {
        int g = 64 + (int) (Math.sin(x / 9.0) * 2 + Math.cos(z / 11.0) * 2);
        // árboles
        int tx = Math.floorMod(x, 9), tz = Math.floorMod(z, 11);
        boolean trunk = tx == 4 && tz == 5 && z > 20;
        if (trunk && y > g && y <= g + 5) return Material.OAK_LOG;
        if (z > 20 && Math.abs(tx - 4) <= 2 && Math.abs(tz - 5) <= 2 && y >= g + 4 && y <= g + 7 && (Math.abs(tx-4)+Math.abs(tz-5) < 4)) return Material.OAK_LEAVES;
        // camino
        if (y == g && Math.abs(x) <= 1 && z > 0) return Material.DIRT_PATH;
        if (y == g) return Material.GRASS_BLOCK;
        if (y < g) return Material.DIRT;
        return Material.AIR;
    }
    public static void main(String[] args) throws Exception {
        Map<Long, ChunkSnapshot> chunks = new HashMap<>();
        for (int cx = -5; cx <= 5; cx++) for (int cz = -2; cz <= 6; cz++) {
            final int fcx = cx, fcz = cz;
            ChunkSnapshot cs = (ChunkSnapshot) Proxy.newProxyInstance(CameraTest.class.getClassLoader(), new Class<?>[]{ChunkSnapshot.class}, (pr, me, a) -> switch (me.getName()) {
                case "getBlockData" -> { int x = fcx * 16 + (int) a[0], y = (int) a[1], z = fcz * 16 + (int) a[2];
                    Material m = at(x, y, z);
                    int c = switch (m.name()) { case "OAK_LOG" -> 0x6B5233; case "OAK_LEAVES" -> 0x3C6E26; case "DIRT_PATH" -> 0x977A4C; case "GRASS_BLOCK" -> 0x7FB238; case "DIRT" -> 0x976D4D; default -> 0; };
                    yield bd(m, c); }
                case "getHighestBlockYAt" -> { int x = fcx * 16 + (int) a[0], z = fcz * 16 + (int) a[1]; int y = 80; while (y > 0 && at(x, y, z) == Material.AIR) y--; yield y; }
                case "getBlockSkyLight" -> { int x = fcx * 16 + (int) a[0], y = (int) a[1], z = fcz * 16 + (int) a[2]; yield at(x, y + 1, z) == Material.AIR && at(x,y+2,z)==Material.AIR ? 15 : 9; }
                case "getBlockEmittedLight" -> 0;
                default -> null;
            });
            chunks.put(((long) cx << 32) ^ (cz & 0xFFFFFFFFL), cs);
        }
        int fails = 0;
        for (long time : new long[]{6000, 12500, 18000}) {
            Vector eye = new Vector(0.5, 67.6, 0.5);
            Vector fwd = new Vector(0, -0.08, 1).normalize();
            Vector right = fwd.clone().crossProduct(new Vector(0, 1, 0)).normalize();
            Vector up = right.clone().crossProduct(fwd).normalize();
            // 1.4.4: cuerpos delante — un jugador, una vaca, un cerdo, un creeper y la Tibicena (sus piezas de verdad)
            java.util.List<PhotoBodies.Box> bodies = new java.util.ArrayList<>();
            int g8 = 64 + (int) (Math.sin(-2 / 9.0) * 2 + Math.cos(8 / 11.0) * 2);
            PhotoBodies.creature(bodies, "PLAYER", "Ale", -2.5, g8 + 1, 8.5, 180f, 0.6, 1.8, false, false);
            PhotoBodies.creature(bodies, "COW", "", 3.5, g8 + 1, 11.5, 90f, 0.9, 1.4, false, false);
            PhotoBodies.creature(bodies, "PIG", "", -5.5, g8 + 1, 14.5, 200f, 0.9, 0.9, false, false);
            PhotoBodies.creature(bodies, "CREEPER", "", 6.5, g8 + 1, 18.5, 160f, 0.6, 1.7, false, false);
            var plan = me.josema.horror.puppet.Forms.tibicena(me.josema.horror.puppet.Silhouette.Proportions.tibicena(3.9f));
            var tt = plan.pose(new me.josema.horror.puppet.Silhouette.Pose(0, 0, 180f, 0, 0f, 1f, 0f, true, true, 1f, 0f, 0));
            for (int k = 0; k < tt.length; k++) {
                var t = tt[k];
                if (t == null) continue;
                int col = k >= 13 ? 0xB0301E : k >= 8 && k <= 11 ? 0x1C1A1A : 0x141416;
                var bx = PhotoBodies.display(0.5, 65 + (int)(Math.sin(0.5/9.0)*2+Math.cos(24/11.0)*2), 24.5, 0f, 0f,
                        new float[]{t.getTranslation().x, t.getTranslation().y, t.getTranslation().z},
                        new float[]{t.getLeftRotation().x, t.getLeftRotation().y, t.getLeftRotation().z, t.getLeftRotation().w},
                        new float[]{t.getScale().x, t.getScale().y, t.getScale().z},
                        new float[]{t.getRightRotation().x, t.getRightRotation().y, t.getRightRotation().z, t.getRightRotation().w}, col, k >= 13);
                if (bx != null) bodies.add(bx);
            }
            Camera.Shot s = new Camera.Shot(UUID.randomUUID(), "w", eye, fwd, right, up, Math.tan(Math.toRadians(35)), chunks, -64, 320, time, false,
                    time == 18000 ? new Vector(2.5, 65 + (int)(Math.sin(2/9.0)*2+Math.cos(30/11.0)*2), 30.5) : null, time == 18000, 7, bodies);
            long t0 = System.nanoTime();
            var im = Camera.render(s, 56);
            System.out.println("t=" + time + " render ms " + (System.nanoTime() - t0) / 1e6 + " · cajas " + bodies.size());
            // ¿se ve el jugador? (el píxel donde cae su torso, de su color de camiseta aproximado, no hierba)
            Camera.Shot empty = new Camera.Shot(UUID.randomUUID(), "w", eye, fwd, right, up, Math.tan(Math.toRadians(35)), chunks, -64, 320, time, false, null, false, 7, null);
            var im0 = Camera.render(empty, 56);
            int diff = 0;
            for (int x = 0; x < 128; x++) for (int y = 0; y < 128; y++) if (im.getRGB(x, y) != im0.getRGB(x, y)) diff++;
            boolean ok = diff > 150;
            System.out.println((ok ? "ok   " : "FAIL ") + "salen los cuerpos (" + diff + " píxeles distintos)");
            if (!ok) fails++;
            var big = new java.awt.image.BufferedImage(384, 384, 1);
            for (int x = 0; x < 384; x++) for (int y = 0; y < 384; y++) big.setRGB(x, y, im.getRGB(x / 3, y / 3));
            javax.imageio.ImageIO.write(big, "png", new java.io.File("/home/claude/photos/cam-" + time + ".png"));
        }
        // la inversa de la matriz es de verdad la inversa
        double[] m = PhotoBodies.mul(PhotoBodies.quat(0.1, 0.7, 0.2, 0.68), PhotoBodies.diag(0.3, 2, 0.5));
        double[] id = PhotoBodies.mul(m, PhotoBodies.inverse(m));
        boolean idOk = Math.abs(id[0] - 1) < 1e-9 && Math.abs(id[4] - 1) < 1e-9 && Math.abs(id[8] - 1) < 1e-9 && Math.abs(id[1]) < 1e-9 && Math.abs(id[5]) < 1e-9;
        System.out.println((idOk ? "ok   " : "FAIL ") + "matriz inversa");
        if (!idOk) fails++;
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
