package cm.measurex.domain

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Random
import kotlin.math.*

class SpatialTest {
    private fun sample(p: V3, kind: HitKind = HitKind.PLAN, d: Double = 1.0) = Sample(p, kind, d)

    @Test fun stableSamplesGiveMedianDespiteOneOutlier() {
        val s = (0 until 14).map { sample(V3(1.0 + (it % 3 - 1) * 0.001, 0.0, -2.0)) } + sample(V3(3.0, 0.0, -2.0))
        val c = Sampling.settle(s)!!
        assertEquals(1.0, c.position.x, 0.0011)
        assertEquals(Reliability.BONNE, c.reliability())
    }

    @Test fun movingPhoneOrTooFewSamplesAreRejected() {
        assertNull(Sampling.settle((0 until 15).map { sample(V3(it * 0.02, 0.0, 0.0)) }))
        assertNull(Sampling.settle((0 until 5).map { sample(V3(0.0, 0.0, 0.0)) }))
    }

    @Test fun reliabilityDropsWithWeakSurfaceOrDistance() {
        fun r(kind: HitKind, d: Double) = Sampling.settle((0 until 15).map { sample(V3(0.0, 0.0, 0.0), kind, d) })!!.reliability()
        assertEquals(Reliability.MOYENNE, r(HitKind.PROFONDEUR, 1.0))
        assertEquals(Reliability.FAIBLE, r(HitKind.REPERE, 1.0))
        assertEquals(Reliability.FAIBLE, r(HitKind.PLAN, 6.0))
        assertEquals(Reliability.FAIBLE, Sampling.worst(listOf(Reliability.BONNE, Reliability.FAIBLE)))
    }

    @Test fun heightFromAimingRay() {
        val base = V3(0.0, -1.4, -2.0)
        val origin = V3(0.0, 0.0, 0.0)
        val top = V3(0.0, 0.6, -2.0)
        val h = Spatial.height(base, origin, top - origin)!!
        assertEquals(2.0, h.height, 1e-9)
        assertTrue(h.aligned)
        assertFalse(Spatial.height(base, origin, V3(0.5, 0.6, -2.0))!!.aligned)
        assertNull(Spatial.height(base, origin, V3(0.0, -1.0, -0.05)))
        assertNull(Spatial.height(base, origin, V3(0.0, 0.0, 1.0)))
    }

    @Test fun polygonOnFloorAndOnWall() {
        val floor = listOf(V3(0.0, 0.0, 0.0), V3(5.0, 0.0, 0.0), V3(5.0, 0.0, -3.0), V3(0.0, 0.0, -3.0))
        val r = Spatial.polygon(floor)!!
        assertEquals(15.0, r.area, 1e-9); assertEquals(16.0, r.perimeter, 1e-9)
        assertTrue(r.horizontal && r.flat && !r.crossed)
        assertEquals(15.0, Spatial.groundArea(floor), 1e-9)
        val wall = Spatial.polygon(listOf(V3(0.0, 0.0, 0.0), V3(2.0, 0.0, 0.0), V3(2.0, 2.5, 0.0), V3(0.0, 2.5, 0.0)))!!
        assertEquals(5.0, wall.area, 1e-9); assertFalse(wall.horizontal)
        assertTrue(Spatial.polygon(listOf(floor[0], floor[2], floor[1], floor[3]))!!.crossed)
        assertFalse(Spatial.polygon(listOf(floor[0], floor[1], V3(5.0, 1.0, -3.0), floor[3]))!!.flat)
    }

    /** Matrices identiques à une caméra OpenGL : position [eye], inclinée de [pitch] vers le bas, tournée de [yaw]. */
    private fun camera(eye: V3, yaw: Double, pitch: Double): Triple<FloatArray, FloatArray, FloatArray> {
        val back = V3(sin(yaw) * cos(pitch), sin(pitch), cos(yaw) * cos(pitch))
        val right = V3(0.0, 1.0, 0.0).cross(back).normalized()
        val up = back.cross(right)
        fun f(v: Double) = v.toFloat()
        val pose = floatArrayOf(f(right.x), f(right.y), f(right.z), 0f, f(up.x), f(up.y), f(up.z), 0f,
            f(back.x), f(back.y), f(back.z), 0f, f(eye.x), f(eye.y), f(eye.z), 1f)
        val view = floatArrayOf(f(right.x), f(up.x), f(back.x), 0f, f(right.y), f(up.y), f(back.y), 0f,
            f(right.z), f(up.z), f(back.z), 0f, f(-right.dot(eye)), f(-up.dot(eye)), f(-back.dot(eye)), 1f)
        val proj = floatArrayOf(2f, 0f, 0f, 0f, 0f, 1.2f, 0f, 0f, 0.01f, -0.02f, -1.002f, -1f, 0f, 0f, -0.2f, 0f)
        return Triple(pose, view, proj)
    }

    @Test fun centerRayProjectsBackToScreenCenter() {
        val (_, view, proj) = camera(V3(1.0, 1.5, 2.0), 0.7, 0.4)
        val (o, d) = Spatial.centerRay(view, proj)
        assertEquals(1.0, o.x, 1e-5); assertEquals(1.5, o.y, 1e-5); assertEquals(2.0, o.z, 1e-5)
        val p = Spatial.project(o + d * 3.0, view, proj, 1000, 2000)!!
        assertEquals(500.0, p.x, 0.01); assertEquals(1000.0, p.y, 0.01)
        assertNull(Spatial.project(o - d * 3.0, view, proj, 1000, 2000))
    }

    /** Distance le long du rayon jusqu'à une boîte alignée posée en y = 0, ou jusqu'au support. */
    private fun cast(o: V3, d: V3, hx: Double, h: Double, hz: Double, yaw: Double): Double? {
        fun turn(v: V3) = V3(v.x * cos(yaw) - v.z * sin(yaw), v.y, v.x * sin(yaw) + v.z * cos(yaw))
        val a = turn(o); val b = turn(d)
        var t0 = -1e9; var t1 = 1e9
        for ((s, v, lim) in listOf(Triple(a.x, b.x, -hx to hx), Triple(a.y, b.y, 0.0 to h), Triple(a.z, b.z, -hz to hz))) {
            if (abs(v) < 1e-12) { if (s < lim.first || s > lim.second) { t0 = 1e9 }; continue }
            val u = (lim.first - s) / v; val w = (lim.second - s) / v
            t0 = max(t0, min(u, w)); t1 = min(t1, max(u, w))
        }
        if (t0 <= t1 && t0 > 0) return t0
        return if (d.y < 0) -o.y / d.y else null
    }

    /** Scan simulé d'une boîte 40 × 25 × 30 cm : profondeur bruitée, caméra qui tourne autour. */
    private fun scanBox(noise: Double): Cloud {
        val cloud = Cloud(Cloud.voxelSize(0.5), 0.5)
        val w = 160; val h = 90
        val fx = 130.0; val random = Random(7)
        for (i in 0 until 36) {
            val yaw = i * 2 * PI / 36
            val eye = V3(sin(yaw) * 0.9, 0.8, cos(yaw) * 0.9)
            val (pose, _, _) = camera(eye, yaw, atan2(0.65, 0.9))
            val depth = ShortArray(w * h); val conf = ByteArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val local = V3((x - w / 2.0) / fx, (h / 2.0 - y) / fx, -1.0)
                val dir = V3(
                    pose[0] * local.x + pose[4] * local.y + pose[8] * local.z,
                    pose[1] * local.x + pose[5] * local.y + pose[9] * local.z,
                    pose[2] * local.x + pose[6] * local.y + pose[10] * local.z)
                val t = cast(eye, dir, 0.20, 0.30, 0.125, 0.5) ?: continue
                depth[y * w + x] = ((t + random.nextGaussian() * noise) * 1000).roundToInt().toShort()
                conf[y * w + x] = 200.toByte()
            }
            Depth.toPoints(depth, conf, w, h, fx, fx, w / 2.0, h / 2.0, pose, 128, 3.0, 1) { cloud.add(it) }
            cloud.endFrame(eye)
        }
        return cloud
    }

    @Test fun simulatedScanRecoversBoxDimensions() {
        val cloud = scanBox(0.0)
        val box = Boxes.measure(cloud.result())!!
        assertEquals(0.40, box.length, 0.015)
        assertEquals(0.25, box.width, 0.015)
        assertEquals(0.30, box.height, 0.012)
        assertEquals(1.0, cloud.coverage(), 1e-9)
    }

    @Test fun simulatedScanWithNoiseStaysReasonable() {
        val box = Boxes.measure(scanBox(0.004).result())!!
        assertEquals(0.40, box.length, 0.035)
        assertEquals(0.25, box.width, 0.035)
        assertEquals(0.30, box.height, 0.025)
    }

    @Test fun supportNoiseDoesNotInflateTheFootprint() {
        val box = Boxes.measure(scanBox(0.008).result())!!
        assertEquals(0.40, box.length, 0.05)
        assertEquals(0.25, box.width, 0.05)
        assertEquals(0.30, box.height, 0.035)
    }

    @Test fun lowConfidenceAndFarPointsAreIgnored() {
        val identity = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        var n = 0
        Depth.toPoints(shortArrayOf(1000, 1000, 5000, 0), byteArrayOf(-1, 10, -1, -1), 2, 2, 1.0, 1.0, 0.0, 0.0, identity, 128, 3.0, 1) { n++ }
        assertEquals(1, n)
    }

    @Test fun isolatedNoiseIsNotPartOfResult() {
        val c = Cloud(0.01, 0.5)
        repeat(4) {
            for (i in 0..9) for (j in 0..9) c.add(V3(i * 0.01 + 0.005, 0.105, j * 0.01 + 0.005))
            c.add(V3(0.4, 0.4, 0.2)); c.add(V3(0.0, 0.005, 0.0)); c.add(V3(2.0, 0.1, 0.0))
            c.endFrame(V3(0.0, 1.0, 1.0))
        }
        assertEquals(100, c.result().size)
        assertNull(Boxes.measure(listOf(V3(0.0, 0.0, 0.0))))
    }

    @Test fun meshOfOneVoxelIsAClosedCube() {
        val m = Export3D.voxelMesh(listOf(V3(0.05, 0.05, 0.05)), 0.1)
        assertEquals(8, m.vertices.size / 3); assertEquals(12, m.triangles.size / 3)
        var volume = 0.0
        fun v(i: Int) = V3(m.vertices[i * 3].toDouble(), m.vertices[i * 3 + 1].toDouble(), m.vertices[i * 3 + 2].toDouble())
        for (t in m.triangles.indices step 3) volume += v(m.triangles[t]).dot(v(m.triangles[t + 1]).cross(v(m.triangles[t + 2]))) / 6
        assertEquals(0.001, volume, 1e-8)
        assertEquals(20, Export3D.voxelMesh(listOf(V3(0.05, 0.05, 0.05), V3(0.15, 0.05, 0.05)), 0.1).triangles.size / 3)
    }

    @Test fun plyRoundTripAndBinarySizes() {
        val points = listOf(V3(0.1, 0.2, -0.3), V3(1.5, 0.0, 2.0))
        val out = ByteArrayOutputStream()
        Export3D.ply(points, out)
        assertEquals(points, Export3D.readPly(out.toString("US-ASCII").lineSequence()))
        val m = Export3D.voxelMesh(points, 0.1)
        val stl = ByteArrayOutputStream().also { Export3D.stl(m, it) }
        assertEquals(84 + m.triangles.size / 3 * 50, stl.size())
        val glb = ByteArrayOutputStream().also { Export3D.glb(m, it) }.toByteArray()
        assertEquals("glTF", String(glb, 0, 4))
        assertEquals(0, glb.size % 4)
    }

    @Test fun accuracySummaryOnlyReportsRealChecks() {
        assertTrue(Accuracy.summary(emptyList()).startsWith("Aucun contrôle"))
        assertEquals(2.0, Accuracy.error(1.02, 1.0), 1e-9)
        assertTrue(Accuracy.summary(listOf(1.0, -3.0, 2.0)).contains("écart médian 2 %"))
    }
}
