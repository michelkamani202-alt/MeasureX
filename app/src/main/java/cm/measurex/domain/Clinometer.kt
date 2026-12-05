package cm.measurex.domain

/**
 * Estimation par inclinaison. Hypothèses : sol plat et horizontal, hauteur de la
 * caméra connue, objet vertical, pied de l'objet visible.
 */
object Clinometer {
    const val MIN_DEPRESSION_DEG = 3.0

    /** Élévation de l'axe de la caméra arrière à partir de la gravité (repère de l'appareil). */
    fun elevationDeg(gx: Double, gy: Double, gz: Double): Double? {
        val n = Math.sqrt(gx * gx + gy * gy + gz * gz)
        if (n < 1.0) return null
        return Math.toDegrees(Math.asin(Math.max(-1.0, Math.min(1.0, -gz / n))))
    }

    /** Distance horizontale jusqu'au pied de l'objet visé (angle négatif = vers le bas). */
    fun distance(cameraHeightM: Double, baseElevationDeg: Double): Double {
        require(cameraHeightM > 0) { "La hauteur du téléphone doit être positive." }
        require(baseElevationDeg <= -MIN_DEPRESSION_DEG) { "Visez le pied de l'objet, nettement sous l'horizon." }
        require(baseElevationDeg > -89.0) { "Reculez : vous visez presque à la verticale." }
        return cameraHeightM / Math.tan(Math.toRadians(-baseElevationDeg))
    }

    fun height(cameraHeightM: Double, distanceM: Double, topElevationDeg: Double): Double {
        require(topElevationDeg < 85.0) { "Reculez : le sommet est presque au-dessus de vous." }
        val h = cameraHeightM + distanceM * Math.tan(Math.toRadians(topElevationDeg))
        require(h > 0) { "Le sommet visé est sous le niveau du sol : recommencez." }
        return h
    }

    /** Intervalle de distance pour une erreur d'angle de ±[errorDeg]. */
    fun distanceRange(cameraHeightM: Double, baseElevationDeg: Double, errorDeg: Double = 1.0): Pair<Double, Double> {
        val near = Math.min(88.9, -baseElevationDeg + errorDeg)
        val far = Math.max(0.5, -baseElevationDeg - errorDeg)
        return cameraHeightM / Math.tan(Math.toRadians(near)) to cameraHeightM / Math.tan(Math.toRadians(far))
    }
}
