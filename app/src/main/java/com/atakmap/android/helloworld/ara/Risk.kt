package com.atakmap.android.helloworld.ara

data class Risk(
    val id: String,
    val title: String,
    val kind: Kind,
    val severity: Severity,
    val lat: Double,
    val lon: Double,
    val age: String
) {
    enum class Kind { FIRE, DROWN, RADIATION, CHEMICAL, OTHER }
    enum class Severity { LOW, MED, HIGH }
}
