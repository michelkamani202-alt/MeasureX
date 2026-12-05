package cm.measurex.domain

data class Detection(val name: String, val score: Double)

object Detections {
    /** Compte par catégorie, les plus nombreuses d'abord : « 2 × chien, 1 × personne ». */
    fun summary(list: List<Detection>): String =
        if (list.isEmpty()) "Aucun objet reconnu"
        else list.groupingBy { it.name }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .joinToString(", ") { "${it.value} × ${it.key}" }

    fun persons(list: List<Detection>) = list.count { it.name == "personne" }

    fun details(list: List<Detection>) = list.sortedByDescending { it.score }
        .joinToString("\n") { "${it.name} : score du modèle ${Math.round(it.score * 100)} %" }
}
