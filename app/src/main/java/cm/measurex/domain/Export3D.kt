package cm.measurex.domain

import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.floor

/** Maillage de triangles ; sommets à plat (x, y, z), en mètres. */
class Mesh(val vertices: FloatArray, val triangles: IntArray)

object Export3D {
    private fun f(v: Double) = String.format(Locale.US, "%.5f", v)

    /**
     * Surface des cubes occupés par le nuage : fidèle aux points, sans inventer les faces jamais vues.
     * Le résultat a un aspect « en blocs ».
     */
    fun voxelMesh(points: List<V3>, size: Double): Mesh {
        val occupied = HashSet<Voxel>()
        for (p in points) occupied.add(Voxel(floor(p.x / size).toInt(), floor(p.y / size).toInt(), floor(p.z / size).toInt()))
        val index = HashMap<Voxel, Int>()
        val vertices = ArrayList<Float>()
        val triangles = ArrayList<Int>()
        fun vertex(x: Int, y: Int, z: Int) = index.getOrPut(Voxel(x, y, z)) {
            vertices.add((x * size).toFloat()); vertices.add((y * size).toFloat()); vertices.add((z * size).toFloat())
            index.size
        }
        // Chaque face : direction voisine puis quatre coins, sens direct vu de l'extérieur.
        val faces = arrayOf(
            intArrayOf(1, 0, 0, 1, 0, 0, 1, 1, 0, 1, 1, 1, 1, 0, 1),
            intArrayOf(-1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1, 0),
            intArrayOf(0, 1, 0, 0, 1, 0, 0, 1, 1, 1, 1, 1, 1, 1, 0),
            intArrayOf(0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1),
            intArrayOf(0, 0, 1, 0, 0, 1, 1, 0, 1, 1, 1, 1, 0, 1, 1),
            intArrayOf(0, 0, -1, 0, 0, 0, 0, 1, 0, 1, 1, 0, 1, 0, 0))
        for (v in occupied) for (face in faces) {
            if (Voxel(v.x + face[0], v.y + face[1], v.z + face[2]) in occupied) continue
            val q = IntArray(4) { vertex(v.x + face[3 + it * 3], v.y + face[4 + it * 3], v.z + face[5 + it * 3]) }
            for (i in intArrayOf(0, 1, 2, 0, 2, 3)) triangles.add(q[i])
        }
        return Mesh(vertices.toFloatArray(), triangles.toIntArray())
    }

    fun ply(points: List<V3>, out: OutputStream) {
        val w = out.bufferedWriter(Charsets.US_ASCII)
        w.write("ply\nformat ascii 1.0\ncomment MEASUREX AI, unite metre, Y vertical\nelement vertex ${points.size}\n" +
            "property float x\nproperty float y\nproperty float z\nend_header\n")
        for (p in points) w.write("${f(p.x)} ${f(p.y)} ${f(p.z)}\n")
        w.flush()
    }

    /** Relit un nuage écrit par [ply]. */
    fun readPly(text: Sequence<String>): List<V3> {
        val out = ArrayList<V3>()
        var body = false
        for (line in text) {
            if (!body) { body = line.trim() == "end_header"; continue }
            val p = line.trim().split(' ')
            if (p.size >= 3) out.add(V3(p[0].toDouble(), p[1].toDouble(), p[2].toDouble()))
        }
        return out
    }

    fun obj(m: Mesh, out: OutputStream) {
        val w = out.bufferedWriter(Charsets.US_ASCII)
        w.write("# MEASUREX AI, unite metre, Y vertical\n")
        for (i in m.vertices.indices step 3) w.write("v ${f(m.vertices[i].toDouble())} ${f(m.vertices[i + 1].toDouble())} ${f(m.vertices[i + 2].toDouble())}\n")
        for (i in m.triangles.indices step 3) w.write("f ${m.triangles[i] + 1} ${m.triangles[i + 1] + 1} ${m.triangles[i + 2] + 1}\n")
        w.flush()
    }

    /** STL binaire en millimètres et Z vertical, comme l'attendent les logiciels d'impression 3D. */
    fun stl(m: Mesh, out: OutputStream) {
        val count = m.triangles.size / 3
        val b = ByteBuffer.allocate(84 + count * 50).order(ByteOrder.LITTLE_ENDIAN)
        b.put("MEASUREX AI (mm)".toByteArray(Charsets.US_ASCII))
        b.position(80)
        b.putInt(count)
        fun v(i: Int) = V3(m.vertices[i * 3] * 1000.0, -m.vertices[i * 3 + 2] * 1000.0, m.vertices[i * 3 + 1] * 1000.0)
        for (t in 0 until count) {
            val a = v(m.triangles[t * 3]); val c = v(m.triangles[t * 3 + 1]); val d = v(m.triangles[t * 3 + 2])
            val n = (c - a).cross(d - a).normalized()
            for (p in arrayOf(n, a, c, d)) { b.putFloat(p.x.toFloat()); b.putFloat(p.y.toFloat()); b.putFloat(p.z.toFloat()) }
            b.putShort(0)
        }
        out.write(b.array())
        out.flush()
    }

    /** glTF 2.0 binaire. */
    fun glb(m: Mesh, out: OutputStream) {
        require(m.triangles.isNotEmpty()) { "Maillage vide" }
        val vBytes = m.vertices.size * 4
        val iBytes = m.triangles.size * 4
        val lo = FloatArray(3) { a -> (a until m.vertices.size step 3).minOf { m.vertices[it] } }
        val hi = FloatArray(3) { a -> (a until m.vertices.size step 3).maxOf { m.vertices[it] } }
        var json = """{"asset":{"version":"2.0","generator":"MEASUREX AI"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],""" +
            """"meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1}]}],""" +
            """"buffers":[{"byteLength":${vBytes + iBytes}}],""" +
            """"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":$vBytes,"target":34962},{"buffer":0,"byteOffset":$vBytes,"byteLength":$iBytes,"target":34963}],""" +
            """"accessors":[{"bufferView":0,"componentType":5126,"count":${m.vertices.size / 3},"type":"VEC3","min":[${lo.joinToString(",")}],"max":[${hi.joinToString(",")}]},""" +
            """{"bufferView":1,"componentType":5125,"count":${m.triangles.size},"type":"SCALAR"}]}"""
        while (json.length % 4 != 0) json += " "
        val j = json.toByteArray(Charsets.US_ASCII)
        val total = 12 + 8 + j.size + 8 + vBytes + iBytes
        val b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x46546C67); b.putInt(2); b.putInt(total)
        b.putInt(j.size); b.putInt(0x4E4F534A); b.put(j)
        b.putInt(vBytes + iBytes); b.putInt(0x004E4942)
        for (v in m.vertices) b.putFloat(v)
        for (i in m.triangles) b.putInt(i)
        out.write(b.array())
        out.flush()
    }
}
