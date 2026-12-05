package cm.measurex.domain

import kotlin.math.*

object Depth {
    /**
     * Convertit une image de profondeur (mm) en points du monde, comme l'exemple officiel ARCore « raw depth ».
     * [fx], [fy], [cx], [cy] sont ramenés à la taille de l'image ; [pose] est la matrice caméra → monde (colonnes).
     */
    fun toPoints(
        depth: ShortArray, confidence: ByteArray, width: Int, height: Int,
        fx: Double, fy: Double, cx: Double, cy: Double, pose: FloatArray,
        minConfidence: Int, maxDepth: Double, step: Int, out: (V3) -> Unit
    ) {
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val i = y * width + x
                val mm = depth[i].toInt() and 0xffff
                if (mm != 0 && (confidence[i].toInt() and 0xff) >= minConfidence) {
                    val d = mm / 1000.0
                    if (d <= maxDepth) {
                        val px = d * (x - cx) / fx
                        val py = d * (cy - y) / fy
                        val pz = -d
                        out(V3(
                            pose[0] * px + pose[4] * py + pose[8] * pz + pose[12],
                            pose[1] * px + pose[5] * py + pose[9] * pz + pose[13],
                            pose[2] * px + pose[6] * py + pose[10] * pz + pose[14]))
                    }
                }
                x += step
            }
            y += step
        }
    }
}

data class Voxel(val x: Int, val y: Int, val z: Int)

data class BoxSize(val length: Double, val width: Double, val height: Double, val corners: List<Pt>) {
    val boxVolume get() = length * width * height
    fun text(unit: LengthUnit) = listOf(length, width, height).joinToString(" × ") {
        Format.number(unit.fromMeters(it))
    } + " " + unit.symbol
}

/**
 * Nuage de points d'un objet, en coordonnées relatives au point de pose (y = 0 sur le support),
 * regroupés par cubes de côté [size]. Un cube n'est retenu que s'il a été vu sur plusieurs images.
 */
class Cloud(val size: Double, val radius: Double) {
    private class Cell { var x = 0.0; var y = 0.0; var z = 0.0; var n = 0; var frames = 0; var last = -1 }
    private val cells = HashMap<Voxel, Cell>()
    private val sectors = BooleanArray(SECTORS)
    var frame = 0
        private set

    /** Tranche ignorée au-dessus du support : le bruit de profondeur y confond support et objet. */
    val margin = max(0.02, 2 * size)
    val count get() = cells.size

    fun contains(p: V3) = p.y > margin && p.y < 3.0 && p.x * p.x + p.z * p.z <= radius * radius

    fun add(p: V3) {
        if (!contains(p) || (cells.size >= MAX_CELLS && !cells.containsKey(voxel(p)))) return
        val c = cells.getOrPut(voxel(p)) { Cell() }
        c.x += p.x; c.y += p.y; c.z += p.z; c.n++
        if (c.last != frame) { c.last = frame; c.frames++ }
    }

    /** À appeler après chaque image de profondeur, avec la position de la caméra (relative). */
    fun endFrame(camera: V3) {
        val a = atan2(camera.x, camera.z)
        sectors[(((a + PI) / (2 * PI) * SECTORS).toInt()).coerceIn(0, SECTORS - 1)] = true
        frame++
    }

    /** Part du tour de l'objet parcourue, de 0 à 1. */
    fun coverage() = sectors.count { it }.toDouble() / SECTORS

    fun voxel(p: V3) = Voxel(floor(p.x / size).toInt(), floor(p.y / size).toInt(), floor(p.z / size).toInt())

    /** Quelques points pour l'affichage pendant la capture. */
    fun preview(limit: Int): List<V3> {
        val step = max(1, cells.size / limit)
        val out = ArrayList<V3>(limit + 1)
        var i = 0
        for (c in cells.values) { if (i++ % step == 0 && c.frames >= 2) out.add(V3(c.x / c.n, c.y / c.n, c.z / c.n)) }
        return out
    }

    /** Nombre d'images exigé pour garder un cube : les cubes dus au bruit sont vus bien moins souvent. */
    private fun required(): Int {
        if (cells.isEmpty()) return 3
        val seen = cells.values.map { it.frames }.sorted()
        return max(3, seen[((seen.size - 1) * 0.9).toInt()] / 4)
    }

    /** Points confirmés appartenant au plus gros bloc d'un seul tenant. */
    fun result(minFrames: Int = required()): List<V3> {
        val kept = HashMap<Voxel, V3>()
        for ((k, c) in cells) if (c.frames >= minFrames) kept[k] = V3(c.x / c.n, c.y / c.n, c.z / c.n)
        var best: List<V3> = emptyList()
        val seen = HashSet<Voxel>()
        for (start in kept.keys) {
            if (!seen.add(start)) continue
            val group = ArrayList<V3>()
            val todo = ArrayDeque<Voxel>()
            todo.add(start)
            while (todo.isNotEmpty()) {
                val v = todo.removeLast()
                group.add(kept.getValue(v))
                for (dx in -2..2) for (dy in -2..2) for (dz in -2..2) {
                    val n = Voxel(v.x + dx, v.y + dy, v.z + dz)
                    if (kept.containsKey(n) && seen.add(n)) todo.add(n)
                }
            }
            if (group.size > best.size) best = group
        }
        return best
    }

    companion object {
        const val SECTORS = 12
        const val MAX_CELLS = 60000
        fun voxelSize(radius: Double) = max(0.006, radius / 60)
    }
}

object Boxes {
    /** Boîte englobante verticale la plus serrée au sol ; la hauteur part du support (y = 0). */
    fun measure(points: List<V3>): BoxSize? {
        if (points.size < 20) return null
        val hull = hull(points.map { Pt(it.x, it.z) })
        if (hull.size < 3) return null
        var best: BoxSize? = null
        var bestArea = Double.MAX_VALUE
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len < 1e-9) continue
            val ux = (b.x - a.x) / len
            val uy = (b.y - a.y) / len
            var u0 = Double.MAX_VALUE; var u1 = -Double.MAX_VALUE; var v0 = Double.MAX_VALUE; var v1 = -Double.MAX_VALUE
            for (p in hull) {
                val u = p.x * ux + p.y * uy
                val v = -p.x * uy + p.y * ux
                u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v)
            }
            val area = (u1 - u0) * (v1 - v0)
            if (area < bestArea) {
                bestArea = area
                val corners = listOf(u0 to v0, u1 to v0, u1 to v1, u0 to v1).map { (u, v) -> Pt(u * ux - v * uy, u * uy + v * ux) }
                val heights = points.map { it.y }.sorted()
                val top = heights[((heights.size - 1) * 0.995).toInt()]
                best = BoxSize(max(u1 - u0, v1 - v0), min(u1 - u0, v1 - v0), top, corners)
            }
        }
        return best
    }

    /** Enveloppe convexe (chaîne monotone). */
    fun hull(points: List<Pt>): List<Pt> {
        val s = points.sortedWith(compareBy<Pt>({ it.x }, { it.y })).distinct()
        if (s.size < 3) return s
        fun turn(o: Pt, a: Pt, b: Pt) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        fun half(list: List<Pt>): MutableList<Pt> {
            val h = ArrayList<Pt>()
            for (p in list) {
                while (h.size >= 2 && turn(h[h.size - 2], h[h.size - 1], p) <= 0) h.removeAt(h.size - 1)
                h.add(p)
            }
            h.removeAt(h.size - 1)
            return h
        }
        return half(s) + half(s.asReversed())
    }
}
