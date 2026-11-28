package me.josema.horror.world;

import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.block.data.BlockData;
import java.lang.reflect.Proxy;
import java.util.*;

public class StructTest {
    static int fails = 0;
    static void check(String n, boolean ok) { System.out.println((ok ? "ok   " : "FAIL ") + n); if (!ok) fails++; }

    static BlockData fake(String s) {
        return (BlockData) Proxy.newProxyInstance(StructTest.class.getClassLoader(), new Class<?>[]{BlockData.class}, (pr, m, a) -> switch (m.getName()) {
            case "getAsString" -> s;
            case "toString" -> s;
            case "hashCode" -> s.hashCode();
            case "equals" -> a[0] instanceof BlockData b && b.getAsString().equals(s);
            default -> null;
        });
    }

    static Map<String, String> fin(List<StructureSystem.Op> ops) {
        Map<String, String> m = new HashMap<>();
        for (StructureSystem.Op o : ops) m.put(o.dx() + "," + o.dy() + "," + o.dz(), o.data().getAsString());
        return m;
    }

    static boolean is(Map<String, String> m, int x, int y, int z, String what) {
        String v = m.get(x + "," + y + "," + z);
        return v != null && v.contains(what);
    }

    public static void main(String[] a) {
        Server srv = (Server) Proxy.newProxyInstance(StructTest.class.getClassLoader(), new Class<?>[]{Server.class}, (pr, m, args) -> switch (m.getName()) {
            case "createBlockData" -> fake(args[0] instanceof org.bukkit.Material mat ? "minecraft:" + mat.name().toLowerCase() : String.valueOf(args[0]));
            case "getLogger" -> java.util.logging.Logger.getLogger("t");
            case "getName" -> "t";
            case "getVersion", "getBukkitVersion" -> "1";
            default -> null;
        });
        try { var f = Bukkit.class.getDeclaredField("server"); f.setAccessible(true); f.set(null, srv); } catch (Exception e) { throw new RuntimeException(e); }
        // casa de Abel
        var ab = fin(StructureSystem.abelHouse());
        boolean in = true;
        for (String k : ab.keySet()) { String[] p = k.split(","); int x = Integer.parseInt(p[0]), z = Integer.parseInt(p[2]); in &= x >= 0 && x < StructureSystem.ABEL_W && z >= 0 && z < StructureSystem.ABEL_D; }
        check("casa de Abel dentro de su huella", in);
        check("atril (PARA CUANDO VUELVAS) donde lo busca el código", is(ab, 4, 1, 3, "lectern"));
        check("cofre de Abel", is(ab, 5, 1, 5, "chest"));
        check("cartel sobre la puerta", is(ab, 3, 3, 0, "wall_sign") && is(ab, 3, 3, 1, "planks"));
        check("puerta", is(ab, 3, 1, 1, "door") && is(ab, 3, 2, 1, "door"));
        check("la lámpara de Juanma junto a la puerta", is(ab, 4, 1, 0, "lantern"));
        check("flores en la entrada y en la terraza", is(ab, 1, 1, 0, "poppy") && is(ab, 7, 1, 3, "potted"));
        check("ventana al paisaje", is(ab, 0, 2, 4, "glass_pane"));
        check("cama", is(ab, 1, 1, 5, "bed") && is(ab, 1, 1, 6, "bed"));
        check("techo entero", is(ab, 3, 4, 4, "slab"));
        check("se puede salir a la terraza", is(ab, 6, 1, 4, "air") && is(ab, 6, 2, 4, "air"));
        check("1.4.3: sin escalón en la terraza", !is(ab, 7, 1, 4, "stairs") && ab.values().stream().noneMatch(v -> v.contains("stairs")));
        check("1.4.3: sin almacén a medias (fondo 8)", StructureSystem.ABEL_D == 8);
        // el puesto
        var po = fin(StructureSystem.post());
        check("puesto: atril, cofre y cartel", is(po, 2, 1, 3, "lectern") && is(po, 3, 1, 3, "chest") && is(po, 2, 1, 0, "sign"));
        check("puesto: techo de lana", is(po, 2, 3, 2, "wool"));
        // el refugio
        var sh = fin(StructureSystem.shelter());
        check("refugio: cofre, entrada y cartel", is(sh, 2, 1, 2, "chest") && is(sh, 1, 1, 0, "air") && is(sh, 1, 1, -1, "sign"));
        check("refugio: antorcha en la pared", is(sh, 1, 2, 2, "wall_torch") && sh.get("1,2,3") != null && !sh.get("1,2,3").contains("air"));
        // la habitación de abajo
        int hz = StructureSystem.HZ, hy = StructureSystem.HIDDEN_Y;
        var hr = fin(StructureSystem.hiddenRoom(hz));
        check("1.4.3: sin bloques oscuros en el suelo de abajo", !is(hr, 2, hy, hz + 2, "black") && !is(hr, 2, hy, hz + 3, "blackstone") && !is(hr, 1, hy, hz + 5, "coal"));
        check("el cartel de espaldas sigue (ABEL NO SALIÓ)", is(hr, 5, hy, hz + 3, "oak_sign"));
        // la estatua (rediseñada)
        var stt = fin(StructureSystem.statue());
        boolean inS = true;
        for (String k : stt.keySet()) { String[] p = k.split(","); int x = Integer.parseInt(p[0]), z = Integer.parseInt(p[2]); inS &= x >= 0 && x < 5 && z >= 0 && z < 7; }
        check("estatua dentro de 5x7", inS);
        check("estatua: cuernos", is(stt, 1, 13, 1, "blackstone_wall") && is(stt, 3, 14, 2, "blackstone_wall"));
        check("estatua: hocico y cabeza", is(stt, 2, 12, 0, "slab") && is(stt, 2, 12, 1, "black_concrete"));
        check("estatua: cola", is(stt, 2, 3, 6, "black_wool"));
        check("estatua: cofre donde lo busca el código", is(stt, 0, 1, 6, "chest"));
        check("estatua: el brazo largo baja por debajo de la cadera", is(stt, 0, 3, 2, "coal"));
        check("cofre de las capturas, junto a la escalera de mano (al otro lado)", is(hr, 3, hy, hz + 5, "chest") && !is(hr, 5, hy, hz + 5, "chest"));
        check("la escalera sigue libre", is(hr, 4, hy, hz + 5, "ladder") && is(hr, 4, hy + 1, hz + 5, "ladder"));
        check("los carteles siguen en su sitio", is(hr, 1, hy + 1, hz + 1, "wall_sign") && is(hr, 1, hy + 1, hz + 3, "wall_sign") && is(hr, 5, hy, hz + 3, "sign"));
        // la galería
        var ga = fin(StructureSystem.gallery());
        int F = StructureSystem.GALLERY_FLOOR, E = StructureSystem.GALLERY_END;
        check("galería: cofre bajo el cartel del final", is(ga, 2, F + 1, E - 1, "chest") && is(ga, 2, F + 2, E - 1, "wall_sign"));
        check("galería: cartel LOS LLANETES en la entrada y fecha en el dintel", is(ga, 4, 1, 0, "sign") && is(ga, 2, 3, 0, "wall_sign"));
        boolean wet = true;
        for (int z = 1 - F; z < E - 1; z++) { int fy = z == 1 - F ? F : F; wet &= is(ga, 2, F + 1, z, "water") || is(ga, 2, F + 1, z, "cobblestone"); }
        check("galería: agua continua desde el último escalón hasta el cofre", wet);
        check("galería: la placa sigue encerrada", is(ga, 2, F + 1, E + 2, "pressure_plate"));
        // direcciones del cartel
        org.bukkit.Location o = new org.bukkit.Location(null, 0, 64, 0);
        check("dirección corta (cabe en un cartel)", StructureSystem.direction(o, new org.bukkit.Location(null, 40, 64, -50)).equals("N-E 64"));
        check("dirección al lado", StructureSystem.direction(o, new org.bukkit.Location(null, 3, 64, 2)).startsWith("aquí"));
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
    }
}
