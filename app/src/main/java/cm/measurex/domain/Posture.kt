package cm.measurex.domain

/** Point du corps estimé par le modèle, en pixels de l'image. */
data class Joint(val p: Pt, val visibility: Double)

/** 33 points BlazePose. « Gauche » et « droite » désignent les côtés de la personne. */
class Pose(val joints: List<Joint>, val width: Double, val height: Double) {
    init { require(joints.size == 33) { "33 points attendus" } }

    /** Rectangle [gauche, haut, droite, bas] des points visibles, ou null s'il n'y en a pas. */
    fun bounds(): DoubleArray? {
        val v = (0 until joints.size).mapNotNull { point(it) }
        if (v.isEmpty()) return null
        return doubleArrayOf(v.minOf { it.x }, v.minOf { it.y }, v.maxOf { it.x }, v.maxOf { it.y })
    }

    /** Le point, seulement s'il est jugé visible et situé dans l'image. */
    fun point(i: Int): Pt? = joints[i].takeIf { it.visibility >= 0.5 && it.p.x in 0.0..width && it.p.y in 0.0..height }?.p
}

enum class Facing { FRONT, SIDE, UNKNOWN }

object Posture {
    private const val SHOULDER_L = 11
    private const val SHOULDER_R = 12
    private const val ELBOW_L = 13
    private const val ELBOW_R = 14
    private const val WRIST_L = 15
    private const val WRIST_R = 16
    private const val HIP_L = 23
    private const val HIP_R = 24
    private const val KNEE_L = 25
    private const val KNEE_R = 26
    private const val ANKLE_L = 27
    private const val ANKLE_R = 28

    /** En dessous, un écart d'angle n'est pas distingué de l'incertitude du pointage automatique. */
    const val FLAT_DEGREES = 3.0
    private const val FRONT_RATIO = 0.5
    /** Plus strict pour les dimensions : une personne tournée paraît moins large. */
    private const val SIZE_RATIO = 0.6
    /** Longueurs minimales en pixels en dessous desquelles un angle ou une orientation n'a pas de sens. */
    private const val MIN_SEGMENT_PX = 60.0
    private const val MIN_TILT_PX = 40.0
    private const val POINT_ERROR_PX = 5.0
    private const val MAX_LEAN_FOR_SIZE = 10.0
    private const val STRAIGHT_KNEE = 165.0
    private const val MAX_LEAN = 60.0

    private fun middle(a: Pt, b: Pt) = Pt((a.x + b.x) / 2, (a.y + b.y) / 2)

    private fun widthToTorso(p: Pose): Double? {
        val sl = p.point(SHOULDER_L) ?: return null
        val sr = p.point(SHOULDER_R) ?: return null
        val hl = p.point(HIP_L) ?: return null
        val hr = p.point(HIP_R) ?: return null
        val torso = middle(sl, sr).distanceTo(middle(hl, hr))
        return if (torso < MIN_SEGMENT_PX) null else sl.distanceTo(sr) / torso
    }

    /** Vue de face (ou de dos) si les épaules paraissent larges par rapport au tronc. */
    fun facing(p: Pose): Facing {
        val r = widthToTorso(p) ?: return Facing.UNKNOWN
        return if (r >= FRONT_RATIO) Facing.FRONT else Facing.SIDE
    }

    private fun squareOn(p: Pose) = (widthToTorso(p) ?: 0.0) >= SIZE_RATIO

    /** Inclinaison (degrés, positive si le point gauche de la personne est plus haut) et largeur apparente en pixels. */
    private fun tilt(p: Pose, left: Int, right: Int): Pair<Double, Double>? {
        // Sans vue de face établie, deux points presque superposés donneraient un angle sans signification.
        if (facing(p) != Facing.FRONT) return null
        val l = p.point(left) ?: return null
        val r = p.point(right) ?: return null
        val dx = Math.abs(l.x - r.x)
        val dy = r.y - l.y
        // Au-delà de 45°, la ligne n'a pas de sens.
        if (dx < MIN_TILT_PX || dx <= Math.abs(dy)) return null
        return Math.toDegrees(Math.atan2(dy, dx)) to dx
    }

    fun shoulderTilt(p: Pose) = tilt(p, SHOULDER_L, SHOULDER_R)?.first
    fun hipTilt(p: Pose) = tilt(p, HIP_L, HIP_R)?.first

    /** Angle du tronc avec la verticale de la photo ; positif vers la droite de la photo. */
    fun trunkLean(p: Pose): Double? {
        val sl = p.point(SHOULDER_L) ?: return null
        val sr = p.point(SHOULDER_R) ?: return null
        val hl = p.point(HIP_L) ?: return null
        val hr = p.point(HIP_R) ?: return null
        val s = middle(sl, sr)
        val h = middle(hl, hr)
        if (s.distanceTo(h) < MIN_SEGMENT_PX) return null
        return Math.toDegrees(Math.atan2(s.x - h.x, h.y - s.y))
    }

    private fun angle(p: Pose, a: Int, b: Int, c: Int): Double? {
        val pa = p.point(a) ?: return null
        val pb = p.point(b) ?: return null
        val pc = p.point(c) ?: return null
        val ux = pa.x - pb.x
        val uy = pa.y - pb.y
        val vx = pc.x - pb.x
        val vy = pc.y - pb.y
        val n = Math.hypot(ux, uy) * Math.hypot(vx, vy)
        if (n <= 0) return null
        return Math.toDegrees(Math.acos(((ux * vx + uy * vy) / n).coerceIn(-1.0, 1.0)))
    }

    fun kneeAngle(p: Pose, left: Boolean) = if (left) angle(p, HIP_L, KNEE_L, ANKLE_L) else angle(p, HIP_R, KNEE_R, ANKLE_R)
    fun elbowAngle(p: Pose, left: Boolean) = if (left) angle(p, SHOULDER_L, ELBOW_L, WRIST_L) else angle(p, SHOULDER_R, ELBOW_R, WRIST_R)

    /** Tronc très loin de la verticale : personne couchée ou estimation aberrante. */
    fun unusual(p: Pose): Boolean = trunkLean(p).let { it != null && Math.abs(it) > MAX_LEAN }

    private fun degrees(v: Double) = Math.round(Math.abs(v)).toString() + "°"

    private fun tiltLine(name: String, t: Pair<Double, Double>): String {
        // Plus la ligne est courte sur la photo, moins un petit angle est distinguable.
        val flat = Math.max(FLAT_DEGREES, Math.ceil(Math.toDegrees(Math.atan(POINT_ERROR_PX / t.second))))
        return if (Math.abs(t.first) < flat) "$name : à peu près horizontales (écart inférieur à ${degrees(flat)})"
        else "$name : inclinées d'environ ${degrees(t.first)}, côté ${if (t.first > 0) "gauche" else "droit"} de la personne plus haut"
    }

    /** Description factuelle de la posture visible, sans jugement ni avis médical. */
    fun report(p: Pose): List<String> {
        val lines = ArrayList<String>()
        if (unusual(p)) return listOf("Corps couché, renversé ou points mal placés : angles non évalués.")
        val f = facing(p)
        if (f == Facing.SIDE) lines.add("Vue de profil ou de trois quarts : inclinaisons gauche/droite non évaluées.")
        if (f == Facing.UNKNOWN) lines.add("Épaules ou hanches non visibles, ou personne trop petite : inclinaisons non évaluées. Cadrez la personne en entier.")
        tilt(p, SHOULDER_L, SHOULDER_R)?.let { lines.add(tiltLine("Épaules", it)) }
        tilt(p, HIP_L, HIP_R)?.let { lines.add(tiltLine("Hanches", it)) }
        trunkLean(p)?.let {
            lines.add(if (Math.abs(it) < FLAT_DEGREES) "Tronc : à peu près vertical sur la photo"
            else "Tronc : penché d'environ ${degrees(it)} vers la ${if (it > 0) "droite" else "gauche"} de la photo")
        }
        for ((left, side) in listOf(true to "gauche", false to "droit")) kneeAngle(p, left)?.let { lines.add("Genou $side : angle apparent ${degrees(it)}") }
        for ((left, side) in listOf(true to "gauche", false to "droit")) elbowAngle(p, left)?.let { lines.add("Coude $side : angle apparent ${degrees(it)}") }
        return lines
    }

    /** Arrondi à 5 cm : ni le modèle ni le pointage ne justifient le centimètre. */
    private fun checked(m: Double, min: Double, max: Double) =
        "environ " + Math.round(m * 20) * 5 + " cm" + if (m < min || m > max) " (valeur peu plausible : vérifiez la référence)" else ""

    fun heightLine(metres: Double) = "Taille (d'après vos 2 points) : " + checked(metres, 0.4, 2.4)

    /** Les deux points « tête » et « sol » encadrent-ils bien la personne choisie ? Les pieds doivent être visibles. */
    fun enclosesPerson(p: Pose, a: Pt, b: Pt): Boolean {
        val box = p.bounds() ?: return false
        val sl = p.point(SHOULDER_L) ?: return false
        val sr = p.point(SHOULDER_R) ?: return false
        val feet = listOfNotNull(p.point(ANKLE_L), p.point(ANKLE_R))
        if (feet.isEmpty()) return false
        val top = if (a.y < b.y) a else b
        val ground = if (a.y < b.y) b else a
        val ankle = feet.maxOf { it.y }
        val shoulders = middle(sl, sr).y
        val body = ankle - shoulders
        val margin = Math.max(box[2] - box[0], 1.0) / 2
        return body > 0 && top.y < shoulders - 0.1 * body && ground.y > ankle - 0.05 * body && ground.y < ankle + 0.25 * body &&
            listOf(top, ground).all { it.x >= box[0] - margin && it.x <= box[2] + margin }
    }

    /** Écart entre les points d'épaule en mètres, ou null si la pose ne le permet pas. */
    fun shoulderWidth(p: Pose, pxPerM: Double): Double? {
        require(pxPerM > 0)
        val lean = trunkLean(p) ?: return null
        if (!squareOn(p) || Math.abs(lean) > MAX_LEAN_FOR_SIZE) return null
        return p.point(SHOULDER_L)!!.distanceTo(p.point(SHOULDER_R)!!) / pxPerM
    }
    /** Longueur hanche → genou → cheville en mètres (moyenne des jambes tendues et visibles). */
    fun legLength(p: Pose, pxPerM: Double): Double? {
        require(pxPerM > 0)
        if (!squareOn(p)) return null
        val legs = listOf(Triple(HIP_L, KNEE_L, ANKLE_L), Triple(HIP_R, KNEE_R, ANKLE_R)).mapNotNull { (h, k, a) ->
            val bend = angle(p, h, k, a)
            if (bend == null || bend < STRAIGHT_KNEE) null
            else (p.point(h)!!.distanceTo(p.point(k)!!) + p.point(k)!!.distanceTo(p.point(a)!!)) / pxPerM
        }
        return if (legs.isEmpty()) null else legs.sum() / legs.size
    }

    /** @param heightPx distance entre le sommet de la tête et le sol, placée par l'utilisateur (null sinon). */
    fun dimensions(p: Pose, pxPerM: Double, heightPx: Double?): List<String> {
        if (unusual(p)) return listOf("Dimensions non estimées : position du corps inexploitable.")
        val lines = ArrayList<String>()
        if (heightPx != null && heightPx > 0) lines.add(heightLine(heightPx / pxPerM))
        val s = shoulderWidth(p, pxPerM)
        lines.add("Écart entre les points d'épaule : " + (if (s == null) "non estimé (personne bien de face, droite, épaules et hanches visibles)" else checked(s, 0.15, 0.6) + ", davantage si la personne est un peu tournée"))
        val l = legLength(p, pxPerM)
        lines.add("Jambe, de la hanche à la cheville : " + (if (l == null) "non estimée (de face, jambe tendue et entièrement visible)" else checked(l, 0.25, 1.3)))
        return lines
    }
}
