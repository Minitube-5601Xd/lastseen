package me.josema.horror.puppet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * A* acotado sobre la rejilla de bloques. No depende de Bukkit (recibe un {@link Cells}),
 * así que se puede probar sin servidor.
 *
 * Una celda (x, y, z) es "pisable" si los pies y la cabeza caben y hay suelo firme debajo.
 * Movimientos: 8 direcciones en horizontal (diagonales solo si no corta esquinas), subir
 * 1 bloque, bajar hasta {@code maxDrop}. Nunca atraviesa bloques sólidos.
 */
public final class GridPath {

    /** Lo que el buscador necesita saber del mundo. */
    public interface Cells {
        /** ¿Se puede estar de pie con los pies en (x,y,z)? */
        boolean walkable(int x, int y, int z);
        /** ¿Ese bloque está libre para el cuerpo (aire, hierba...)? */
        boolean passable(int x, int y, int z);
        /** ¿Está cargado / se puede consultar? */
        boolean loaded(int x, int z);
    }

    /** Resultado de una búsqueda. {@code reason} explica el fallo. */
    public record Result(List<int[]> path, int explored, String reason) {
        public boolean found() { return path != null; }
    }

    private record Node(int x, int y, int z) {}

    private static final class Entry implements Comparable<Entry> {
        final Node n;
        final double f;

        Entry(Node n, double f) {
            this.n = n;
            this.f = f;
        }

        @Override public int compareTo(Entry o) { return Double.compare(f, o.f); }
    }

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private GridPath() {}

    /**
     * @param maxNodes  límite de nodos explorados (coste acotado)
     * @param maxDrop   caída máxima permitida
     * @param goalRange se acepta llegar a esta distancia del objetivo
     */
    public static Result find(Cells c, int sx, int sy, int sz, int gx, int gy, int gz, int maxNodes, int maxDrop, double goalRange) {
        if (!c.loaded(sx, sz)) return new Result(null, 0, "el origen está en un chunk sin cargar");
        if (!c.loaded(gx, gz)) return new Result(null, 0, "el objetivo está en un chunk sin cargar");
        Node start = snap(c, sx, sy, sz, maxDrop);
        if (start == null) return new Result(null, 0, "el origen no tiene suelo pisable");
        Node goal = snap(c, gx, gy, gz, 6);
        if (goal == null) return new Result(null, 0, "el objetivo no está sobre suelo pisable (¿vuela, nada o está sobre agua?)");

        PriorityQueue<Entry> open = new PriorityQueue<>();
        Map<Node, Node> parent = new HashMap<>();
        Map<Node, Double> g = new HashMap<>();
        g.put(start, 0.0);
        open.add(new Entry(start, h(start, goal)));
        int explored = 0;
        Node best = start;
        double bestH = h(start, goal);
        double range2 = goalRange * goalRange;
        while (!open.isEmpty()) {
            Node cur = open.poll().n;
            if (dist2(cur, goal) <= range2 && Math.abs(cur.y - goal.y) <= 1) return new Result(build(parent, cur), explored, null);
            if (++explored > maxNodes) {
                return new Result(null, explored, "ruta demasiado larga o laberíntica (" + maxNodes + " nodos; más cerca a "
                        + String.format(java.util.Locale.ROOT, "%.0f", Math.sqrt(bestH * bestH)) + " bloques)");
            }
            double gc = g.get(cur);
            for (int[] d : DIRS) {
                int nx = cur.x + d[0], nz = cur.z + d[1];
                if (!c.loaded(nx, nz)) continue;
                boolean diagonal = d[0] != 0 && d[1] != 0;
                if (diagonal && (!c.walkable(cur.x + d[0], cur.y, cur.z) || !c.walkable(cur.x, cur.y, cur.z + d[1]))) continue;
                Node next = null;
                double cost = diagonal ? 1.414 : 1.0;
                if (c.walkable(nx, cur.y, nz)) {
                    next = new Node(nx, cur.y, nz);
                } else if (!diagonal && c.walkable(nx, cur.y + 1, nz) && c.passable(cur.x, cur.y + 2, cur.z)) {
                    // subir un escalón: hace falta sitio para la cabeza al saltar
                    next = new Node(nx, cur.y + 1, nz);
                    cost += 0.6;
                } else if (!diagonal && c.passable(nx, cur.y, nz) && c.passable(nx, cur.y + 1, nz)) {
                    // bajar: la columna tiene que estar libre hasta el suelo de abajo
                    for (int drop = 1; drop <= maxDrop; drop++) {
                        if (c.walkable(nx, cur.y - drop, nz)) {
                            next = new Node(nx, cur.y - drop, nz);
                            cost += 0.3 * drop;
                            break;
                        }
                        if (!c.passable(nx, cur.y - drop, nz)) break; // algo sólido sin suelo pisable: no
                    }
                }
                if (next == null) continue;
                double ng = gc + cost;
                Double old = g.get(next);
                if (old != null && old <= ng) continue;
                g.put(next, ng);
                parent.put(next, cur);
                double hn = h(next, goal);
                if (hn < bestH) {
                    bestH = hn;
                    best = next;
                }
                open.add(new Entry(next, ng + hn));
            }
        }
        return new Result(null, explored, "no existe ruta (cerrado por paredes, puertas, agua o vacío; lo más cerca: "
                + String.format(java.util.Locale.ROOT, "%.0f", bestH) + " bloques en " + best.x + " " + best.y + " " + best.z + ")");
    }

    /** Baja (o sube 1) hasta encontrar una celda pisable en la columna. */
    private static Node snap(Cells c, int x, int y, int z, int maxDown) {
        if (c.walkable(x, y, z)) return new Node(x, y, z);
        if (c.walkable(x, y + 1, z)) return new Node(x, y + 1, z);
        for (int d = 1; d <= maxDown; d++) if (c.walkable(x, y - d, z)) return new Node(x, y - d, z);
        return null;
    }

    private static double h(Node a, Node b) { return Math.sqrt(dist2(a, b) + (a.y - b.y) * (a.y - b.y)); }

    private static double dist2(Node a, Node b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    private static List<int[]> build(Map<Node, Node> parent, Node end) {
        List<int[]> out = new ArrayList<>();
        for (Node n = end; n != null; n = parent.get(n)) out.add(new int[]{n.x, n.y, n.z});
        Collections.reverse(out);
        return out;
    }

    /**
     * 1.4.2 — Acorta la ruta: si desde un punto se puede ir EN LÍNEA RECTA a otro más adelante (misma
     * altura, todo el pasillo transitable, con margen a los lados para no cortar esquinas), se saltan
     * los de en medio. Así la figura no va en zigzag de centro de bloque en centro de bloque.
     */
    public static List<int[]> smooth(Cells c, List<int[]> path, int maxSkip) {
        if (path == null || path.size() <= 2) return path;
        List<int[]> out = new ArrayList<>();
        out.add(path.get(0));
        int i = 0, last = path.size() - 1;
        while (i < last) {
            int j = Math.min(last, i + Math.max(2, maxSkip));
            for (; j > i + 1; j--) {
                if (sameLevel(path, i, j) && straight(c, path.get(i), path.get(j))) break;
            }
            out.add(path.get(j));
            i = j;
        }
        return out;
    }

    private static boolean sameLevel(List<int[]> p, int i, int j) {
        int y = p.get(i)[1];
        for (int k = i + 1; k <= j; k++) if (p.get(k)[1] != y) return false;
        return true;
    }

    private static boolean straight(Cells c, int[] a, int[] b) {
        double ax = a[0] + 0.5, az = a[2] + 0.5, bx = b[0] + 0.5, bz = b[2] + 0.5;
        double dx = bx - ax, dz = bz - az, len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-6) return true;
        double px = -dz / len * 0.3, pz = dx / len * 0.3;   // margen a cada lado
        int y = a[1];
        for (double t = 0; t <= len; t += 0.25) {
            double x = ax + dx * t / len, z = az + dz * t / len;
            for (int side = -1; side <= 1; side++) {
                int cx = (int) Math.floor(x + px * side), cz = (int) Math.floor(z + pz * side);
                if (!c.walkable(cx, y, cz)) return false;
            }
        }
        return true;
    }
}
