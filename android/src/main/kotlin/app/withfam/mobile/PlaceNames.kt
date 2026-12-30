package app.withfam.mobile

private val streetNumber = Regex("""(?i)(?:no\.?\s*|#\s*)?\d+[a-z]?(?:\s*[-/]\s*[a-z0-9]+)*""")

internal fun isStreetNumber(value: String) = value.isBlank() || streetNumber.matches(value.trim())

internal fun cleanPlaceAddress(address: String) = address.split(',')
    .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.joinToString(", ")

internal fun placeResultTitle(query: String, feature: String, address: String, resolved: String?): String {
    val parts = listOfNotNull(resolved, address).flatMap { it.split(',') }.map { it.trim() }
    val words = query.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length >= 3 }
    // Use a name actually returned at this pin, never label an unrelated result with the query.
    if (words.isNotEmpty()) {
        parts.firstOrNull { part -> words.all { part.contains(it, ignoreCase = true) } }?.let { return it }
    }
    if (!isStreetNumber(feature)) return feature
    val street = address.split(',').map { it.trim() }.firstOrNull { !isStreetNumber(it) }
    return listOfNotNull(feature.ifBlank { null }, street).joinToString(", ").ifBlank { address }
}

private val placeSeparator = Regex("""[^\p{L}\p{N}]+""")

private fun placeWords(value: String) = value.lowercase().split(placeSeparator)
    .filter { it.isNotEmpty() }
    .map { when (it) {
        "rd" -> "road"
        "hospitals" -> "hospital"
        else -> it
    } }

// A locality can outrank the landmark in the provider response. Try the name
// separately only when none of the returned names start with the requested words.
internal fun landmarkRetry(query: String, candidates: List<PlaceCandidate>): String? {
    val parts = query.trim().split(Regex("""\s+"""))
    if (parts.size < 3 || parts.first().none(Char::isLetter)) return null
    val stem = parts.take(2).joinToString(" ")
    val prefix = placeWords(stem)
    return stem.takeUnless { candidates.any { placeWords(it.title).take(prefix.size) == prefix } }
}

internal fun rankPlaces(query: String, candidates: List<PlaceCandidate>): List<PlaceCandidate> {
    val words = placeWords(query)
    return candidates.distinctBy { Triple(it.title.lowercase(), it.lat, it.lon) }
        .sortedByDescending { candidate ->
            val name = placeWords(candidate.title)
            val address = placeWords(candidate.subtitle)
            val prefix = words.zip(name).takeWhile { (q, n) -> q == n }.size
            // Keep provider order for ties, especially for partial input.
            prefix * 5 + words.sumOf { word ->
                when (word) {
                    in name -> 3
                    in address -> 2
                    else -> 0
                }.toLong()
            } + if (prefix == name.size && prefix > 0) 2 else 0
        }
}
