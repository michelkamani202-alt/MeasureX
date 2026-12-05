package cm.measurex.domain

import kotlin.math.*

/** Point ou vecteur 3D, en mètres. L'axe Y est la verticale (repère ARCore). */
data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Double) = V3(x * k, y * k, z * k)
    fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(dot(this))
    fun distance(o: V3) = (this - o).length()
    fun normalized(): V3 = length().let { if (it < 1e-12) this else this * (1 / it) }
}

/** Sur quoi le point visé s'est accroché, du plus sûr au moins sûr. */
enum class HitKind(val label: String) { PLAN("surface détectée"), PROFONDEUR("carte de profondeur"), REPERE("point isolé") }

enum class Reliability(val label: String) { BONNE("bonne"), MOYENNE("moyenne"), FAIBLE("faible") }

data class Sample(val position: V3, val kind: HitKind, val cameraDistance: Double)

/** Point retenu après plusieurs images : [spread] est la dispersion (répétabilité), pas la précision. */
data class Captured(val index: Int, val position: V3, val spread: Double, val distance: Double, val kind: HitKind) {
    fun reliability(): Reliability = when {
        kind == HitKind.REPERE || distance > 5.0 || distance < 0.2 -> Reliability.FAIBLE
        kind == HitKind.PLAN && distance <= 3.0 && spread <= 0.006 -> Reliability.BONNE
        else -> Reliability.MOYENNE
    }
}

object Sampling {
    /** Nombre d'images moyennées pour un point. */
    const val NEEDED = 15

    private fun median(v: List<Double>): Double {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    fun allowedSpread(distance: Double) = max(0.008, 0.008 * distance)

    /** Médiane des échantillons ; null s'ils sont trop peu nombreux ou trop dispersés (téléphone qui bouge). */
    fun settle(samples: List<Sample>): Captured? {
        if (samples.size < NEEDED * 2 / 3) return null
        val m = V3(median(samples.map { it.position.x }), median(samples.map { it.position.y }), median(samples.map { it.position.z }))
        val dev = samples.map { it.position.distance(m) }
        val spread = dev.sorted()[((dev.size - 1) * 0.8).toInt()]
        val distance = median(samples.map { it.cameraDistance })
        if (spread > allowedSpread(distance)) return null
        val best = dev.indices.minByOrNull { dev[it] }!!
        // Le type le moins sûr présent dans au moins un quart des images l'emporte.
        val kind = HitKind.values().reversed().firstOrNull { k -> samples.count { it.kind == k } * 4 >= samples.size }
            ?: samples[best].kind
        return Captured(best, samples[best].position, spread, distance, kind)
    }

    fun worst(list: List<Reliability>): Reliability = list.maxByOrNull { it.ordinal } ?: Reliability.FAIBLE
}

data class HeightResult(val height: Double, val miss: Double, val range: Double) {
    /** Faux si le rayon de visée passe loin de la verticale du point de base. */
    val aligned get() = miss <= max(0.05, 0.03 * range)
}

data class PolygonResult(val area: Double, val perimeter: Double, val flatness: Double, val horizontal: Boolean, val crossed: Boolean) {
    val flat get() = flatness <= max(0.04, 0.03 * sqrt(area))
}

object Spatial {
    /**
     * Hauteur par visée : point de la verticale passant par [base] le plus proche du rayon de la caméra.
     * Null si l'on vise presque à la verticale ou derrière soi.
     */
    fun height(base: V3, origin: V3, direction: V3): HeightResult? {
        val d = direction.normalized()
        val w = base - origin
        val denom = 1 - d.y * d.y
        if (denom < 0.06) return null
        val s = (d.dot(w) * d.y - w.y) / denom
        val t = d.dot(w) + s * d.y
        if (t <= 0) return null
        val onLine = base + V3(0.0, s, 0.0)
        return HeightResult(s, onLine.distance(origin + d * t), t)
    }

    /** Surface et périmètre d'un contour de points 3D à peu près coplanaires. */
    fun polygon(points: List<V3>): PolygonResult? {
        if (points.size < 3) return null
        var n = V3(0.0, 0.0, 0.0)
        var perimeter = 0.0
        val c = points.reduce { a, b -> a + b } * (1.0 / points.size)
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            n += (a - c).cross(b - c)
            perimeter += a.distance(b)
        }
        val area = n.length() / 2
        // Contour croisé : la somme s'annule, le plan est alors donné par le plus grand triangle.
        var widest = V3(0.0, 0.0, 0.0)
        for (i in points.indices) for (j in i + 1 until points.size) {
            val t = (points[i] - c).cross(points[j] - c)
            if (t.length() > widest.length()) widest = t
        }
        val unit = if (n.length() > widest.length() / 2) n.normalized() else widest.normalized()
        val flatness = points.maxOf { abs((it - c).dot(unit)) }
        val u = (if (abs(unit.y) < 0.9) V3(0.0, 1.0, 0.0) else V3(1.0, 0.0, 0.0)).cross(unit).normalized()
        val v = unit.cross(u)
        val flatPoints = points.map { Pt((it - c).dot(u), (it - c).dot(v)) }
        return PolygonResult(area, perimeter, flatness, abs(unit.y) >= 0.97, PlaneMeasure.selfIntersects(flatPoints))
    }

    /** Aire de la projection du contour sur le sol, pour un volume « base × hauteur ». */
    fun groundArea(points: List<V3>): Double {
        var s = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            s += a.x * b.z - b.x * a.z
        }
        return abs(s) / 2
    }

    /** Projette un point du monde à l'écran avec les matrices OpenGL (colonnes). Null s'il est derrière. */
    fun project(p: V3, view: FloatArray, proj: FloatArray, width: Int, height: Int): Pt? {
        val e = apply(view, p.x, p.y, p.z, 1.0)
        val c = apply(proj, e[0], e[1], e[2], e[3])
        if (c[3] <= 1e-6) return null
        return Pt((c[0] / c[3] + 1) / 2 * width, (1 - c[1] / c[3]) / 2 * height)
    }

    /** Rayon (origine, direction) passant par le centre de l'écran. */
    fun centerRay(view: FloatArray, proj: FloatArray): Pair<V3, V3> {
        val ex = proj[8].toDouble() / proj[0]
        val ey = proj[9].toDouble() / proj[5]
        // La matrice de vue est rigide : son inverse est la transposée de la rotation.
        fun back(x: Double, y: Double, z: Double) = V3(
            view[0] * x + view[1] * y + view[2] * z,
            view[4] * x + view[5] * y + view[6] * z,
            view[8] * x + view[9] * y + view[10] * z)
        val origin = back(-view[12].toDouble(), -view[13].toDouble(), -view[14].toDouble())
        return origin to back(ex, ey, -1.0).normalized()
    }

    private fun apply(m: FloatArray, x: Double, y: Double, z: Double, w: Double) =
        DoubleArray(4) { r -> m[r] * x + m[r + 4] * y + m[r + 8] * z + m[r + 12] * w }
}

/** Contrôles de précision faits par l'utilisateur contre une longueur connue : la seule précision affichée. */
object Accuracy {
    /** Erreur relative signée, en pour cent. */
    fun error(measured: Double, truth: Double) = (measured - truth) / truth * 100

    fun summary(errors: List<Double>): String {
        if (errors.isEmpty()) return "Aucun contrôle effectué : la précision sur ce téléphone n'est pas connue."
        val a = errors.map { abs(it) }.sorted()
        val med = if (a.size % 2 == 1) a[a.size / 2] else (a[a.size / 2 - 1] + a[a.size / 2]) / 2
        return "${errors.size} contrôle(s) sur ce téléphone : écart médian ${Format.number(med)} %, " +
            "écart le plus grand ${Format.number(a.last())} %."
    }
}
