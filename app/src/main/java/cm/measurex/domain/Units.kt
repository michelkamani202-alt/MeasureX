package cm.measurex.domain

import java.util.Locale

/** Unités de longueur. Toutes les valeurs internes sont en mètres. */
enum class LengthUnit(val symbol: String, val label: String, val meters: Double) {
    MM("mm", "millimètres", 0.001),
    CM("cm", "centimètres", 0.01),
    M("m", "mètres", 1.0),
    IN("in", "pouces", 0.0254),
    FT("ft", "pieds", 0.3048);

    fun toMeters(v: Double) = v * meters
    fun fromMeters(m: Double) = m / meters
}

/** Dimension physique d'un résultat. */
enum class Dimension(val power: Int) {
    NONE(0), LENGTH(1), AREA(2), VOLUME(3);

    fun symbol(u: LengthUnit) = when (this) {
        NONE -> ""
        LENGTH -> u.symbol
        AREA -> u.symbol + "²"
        VOLUME -> u.symbol + "³"
    }

    fun fromSi(si: Double, u: LengthUnit): Double {
        var v = si
        repeat(power) { v /= u.meters }
        return v
    }

    fun toSi(v: Double, u: LengthUnit): Double {
        var s = v
        repeat(power) { s *= u.meters }
        return s
    }
}

object Format {
    /** 4 chiffres significatifs au plus pour les petites valeurs, sans fausse précision. */
    fun number(v: Double): String {
        val a = Math.abs(v)
        val decimals = when {
            a == 0.0 -> 0
            a >= 1000 -> 0
            a >= 100 -> 1
            a >= 1 -> 2
            else -> Math.min(8, 2 - Math.floor(Math.log10(a)).toInt())
        }
        var s = String.format(Locale.FRANCE, "%.${decimals}f", v)
        if (s.contains(',')) s = s.trimEnd('0').trimEnd(',')
        return s
    }

    fun value(si: Double, dim: Dimension, unit: LengthUnit): String =
        (number(dim.fromSi(si, unit)) + " " + dim.symbol(unit)).trim()

    /** Accepte la virgule ou le point. Renvoie null si le texte n'est pas un nombre fini. */
    fun parse(text: String): Double? {
        val t = text.trim().replace(" ", "").replace(" ", "").replace(" ", "").replace(',', '.')
        val v = t.toDoubleOrNull() ?: return null
        return if (v.isNaN() || v.isInfinite()) null else v
    }
}

/** Nature d'un résultat, toujours affichée à l'utilisateur. */
enum class Nature(val label: String) {
    MESURE("Mesure"),
    ESTIMATION("Estimation"),
    SAISIE("Calcul sur valeurs saisies")
}
