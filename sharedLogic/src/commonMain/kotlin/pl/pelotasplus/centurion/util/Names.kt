package pl.pelotasplus.centurion.util

/** The entry of [names] equal to [wanted] ignoring case, or null. */
fun findCaseInsensitive(names: List<String>, wanted: String): String? =
    names.firstOrNull { it.equals(wanted, ignoreCase = true) }
