package cm.measurex.domain

/** Un résultat de calcul en unités SI. */
data class Out(val label: String, val si: Double, val dim: Dimension)

/** [lengths] : les champs sont des longueurs. */
class Shape(val name: String, val fields: List<String>, val formula: String, val compute: (List<Double>) -> List<Out>)

object Calculators {
    private fun area(v: Double) = Out("Surface", v, Dimension.AREA)
    private fun per(v: Double) = Out("Périmètre", v, Dimension.LENGTH)
    private fun vol(v: Double) = Out("Volume", v, Dimension.VOLUME)

    private fun shape(name: String, fields: List<String>, formula: String, f: (List<Double>) -> List<Out>) =
        Shape(name, fields, formula) { v ->
            require(v.size == fields.size) { "Valeurs manquantes." }
            require(v.all { it > 0 && !it.isInfinite() }) { "Toutes les dimensions doivent être positives." }
            f(v)
        }

    val shapes: List<Shape> = listOf(
        shape("Rectangle (surface, mur, terrain)", listOf("Longueur", "Largeur"), "S = L × l ; P = 2 (L + l)") {
            listOf(area(it[0] * it[1]), per(2 * (it[0] + it[1])))
        },
        shape("Triangle (3 côtés)", listOf("Côté a", "Côté b", "Côté c"), "Formule de Héron ; P = a + b + c") {
            val (a, b, c) = it
            require(a + b > c && a + c > b && b + c > a) { "Ces trois côtés ne forment pas un triangle." }
            val s = (a + b + c) / 2
            listOf(area(Math.sqrt(s * (s - a) * (s - b) * (s - c))), per(a + b + c))
        },
        shape("Cercle", listOf("Rayon"), "S = π r² ; P = 2 π r") {
            listOf(area(Math.PI * it[0] * it[0]), per(2 * Math.PI * it[0]))
        },
        shape("Trapèze", listOf("Grande base", "Petite base", "Hauteur"), "S = (B + b) × h / 2") {
            listOf(area((it[0] + it[1]) * it[2] / 2))
        },
        shape("Pavé droit (boîte, pièce)", listOf("Longueur", "Largeur", "Hauteur"), "V = L × l × h ; murs = 2 (L + l) × h") {
            val (l, w, h) = it
            listOf(
                vol(l * w * h),
                Out("Surface des 4 murs", 2 * (l + w) * h, Dimension.AREA),
                Out("Surface au sol", l * w, Dimension.AREA),
                Out("Périmètre au sol", 2 * (l + w), Dimension.LENGTH)
            )
        },
        shape("Cylindre", listOf("Rayon", "Hauteur"), "V = π r² h") { listOf(vol(Math.PI * it[0] * it[0] * it[1])) },
        shape("Sphère", listOf("Rayon"), "V = 4/3 π r³ ; S = 4 π r²") {
            val r = it[0]
            listOf(vol(4.0 / 3 * Math.PI * r * r * r), area(4 * Math.PI * r * r))
        },
        shape("Cône", listOf("Rayon", "Hauteur"), "V = π r² h / 3") { listOf(vol(Math.PI * it[0] * it[0] * it[1] / 3)) },
        shape("Pyramide à base rectangle", listOf("Longueur", "Largeur", "Hauteur"), "V = L × l × h / 3") {
            listOf(vol(it[0] * it[1] * it[2] / 3))
        }
    )

    /** Litres de peinture. [coverage] : m² couverts par litre et par couche. */
    fun paintLiters(wallM2: Double, openingsM2: Double, coats: Int, coverage: Double, marginPct: Double): Double {
        require(wallM2 > 0) { "La surface doit être positive." }
        require(openingsM2 >= 0 && openingsM2 < wallM2) { "Les ouvertures doivent être inférieures à la surface." }
        require(coats in 1..10) { "Nombre de couches : de 1 à 10." }
        require(coverage > 0) { "Le rendement doit être positif." }
        require(marginPct in 0.0..100.0) { "Marge : de 0 à 100 %." }
        return (wallM2 - openingsM2) * coats / coverage * (1 + marginPct / 100)
    }

    /** Nombre de carreaux, arrondi à l'entier supérieur, marge de chutes comprise. */
    fun tileCount(areaM2: Double, tileLengthM: Double, tileWidthM: Double, wastePct: Double): Long {
        require(areaM2 > 0 && tileLengthM > 0 && tileWidthM > 0) { "Les dimensions doivent être positives." }
        require(wastePct in 0.0..100.0) { "Marge : de 0 à 100 %." }
        val exact = areaM2 / (tileLengthM * tileWidthM) * (1 + wastePct / 100)
        require(exact < 1e9) { "Résultat hors limites : vérifiez les unités." }
        return Math.ceil(exact - 1e-9).toLong()
    }
}
