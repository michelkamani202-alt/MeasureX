package cm.measurex.domain

data class Pt(val x: Double, val y: Double) {
    fun distanceTo(o: Pt) = Math.hypot(x - o.x, y - o.y)
}

/** Transforme un point de la photo (pixels) en point du plan réel (mètres). */
fun interface PlaneMapper {
    fun map(p: Pt): Pt
}

object PlaneMeasure {
    /** Référence à 2 points : suppose la photo prise bien en face du plan mesuré. */
    fun scale(a: Pt, b: Pt, realMeters: Double): PlaneMapper {
        require(realMeters > 0) { "La longueur de référence doit être positive." }
        val px = a.distanceTo(b)
        require(px >= 1.0) { "Les deux points de référence sont confondus." }
        val k = realMeters / px
        return PlaneMapper { Pt(it.x * k, it.y * k) }
    }

    /**
     * Référence rectangulaire : 4 coins donnés dans l'ordre haut-gauche, haut-droit,
     * bas-droit, bas-gauche. Corrige la perspective (homographie).
     */
    fun rectangle(corners: List<Pt>, widthM: Double, heightM: Double): PlaneMapper {
        require(corners.size == 4) { "Il faut exactement 4 coins." }
        require(widthM > 0 && heightM > 0) { "Les dimensions de la référence doivent être positives." }
        require(isConvex(corners)) { "Les coins ne forment pas un quadrilatère valide. Touchez-les dans l'ordre." }
        val real = listOf(Pt(0.0, 0.0), Pt(widthM, 0.0), Pt(widthM, heightM), Pt(0.0, heightM))
        val rows = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val (x, y) = corners[i]
            val (u, v) = real[i]
            rows[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            rows[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        val h = solve(rows)
        val refSign = Math.signum(h[6] * corners[0].x + h[7] * corners[0].y + 1.0)
        return PlaneMapper { p ->
            val w = h[6] * p.x + h[7] * p.y + 1.0
            require(Math.abs(w) > 1e-9 && Math.signum(w) == refSign) { "Point situé au-delà de l'horizon du plan." }
            Pt((h[0] * p.x + h[1] * p.y + h[2]) / w, (h[3] * p.x + h[4] * p.y + h[5]) / w)
        }
    }

    fun isConvex(q: List<Pt>): Boolean {
        var sign = 0.0
        for (i in q.indices) {
            val a = q[i]
            val b = q[(i + 1) % q.size]
            val c = q[(i + 2) % q.size]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (Math.abs(cross) < 1e-6) return false
            if (sign == 0.0) sign = Math.signum(cross) else if (Math.signum(cross) != sign) return false
        }
        return true
    }

    /** Élimination de Gauss avec pivot partiel sur une matrice augmentée n x (n+1). */
    private fun solve(m: Array<DoubleArray>): DoubleArray {
        val n = m.size
        for (c in 0 until n) {
            var p = c
            for (r in c + 1 until n) if (Math.abs(m[r][c]) > Math.abs(m[p][c])) p = r
            require(Math.abs(m[p][c]) > 1e-12) { "Référence dégénérée : écartez davantage les points." }
            val t = m[c]; m[c] = m[p]; m[p] = t
            for (r in 0 until n) {
                if (r == c) continue
                val f = m[r][c] / m[c][c]
                for (k in c..n) m[r][k] -= f * m[c][k]
            }
        }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }

    fun length(points: List<Pt>): Double {
        var s = 0.0
        for (i in 1 until points.size) s += points[i - 1].distanceTo(points[i])
        return s
    }

    fun perimeter(points: List<Pt>) = length(points) + points.last().distanceTo(points.first())

    /** Aire d'un polygone simple (formule du lacet). */
    fun area(points: List<Pt>): Double {
        var s = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            s += a.x * b.y - b.x * a.y
        }
        return Math.abs(s) / 2
    }

    /** Vrai si deux côtés non voisins du contour se croisent. */
    fun selfIntersects(p: List<Pt>): Boolean {
        val n = p.size
        fun o(a: Pt, b: Pt, c: Pt) = Math.signum((b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x))
        for (i in 0 until n) for (j in i + 1 until n) {
            if (j == i + 1 || (i == 0 && j == n - 1)) continue
            val a = p[i]; val b = p[(i + 1) % n]; val c = p[j]; val d = p[(j + 1) % n]
            if (o(a, b, c) * o(a, b, d) < 0 && o(c, d, a) * o(c, d, b) < 0) return true
        }
        return false
    }

    /**
     * Sensibilité d'un résultat à une erreur de pointage : chaque point est déplacé
     * de [errorPx] dans les deux axes, les effets sont combinés quadratiquement.
     * Ce n'est PAS la précision totale de la mesure. Renvoie null si instable.
     */
    fun sensitivity(points: List<Pt>, errorPx: Double, compute: (List<Pt>) -> Double): Double? {
        return try {
            val base = compute(points)
            var sum = 0.0
            for (i in points.indices) for ((dx, dy) in listOf(errorPx to 0.0, 0.0 to errorPx)) {
                var worst = 0.0
                for (s in listOf(1.0, -1.0)) {
                    val moved = points.toMutableList()
                    moved[i] = Pt(points[i].x + s * dx, points[i].y + s * dy)
                    worst = Math.max(worst, Math.abs(compute(moved) - base))
                }
                sum += worst * worst
            }
            Math.sqrt(sum)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
