package pl.pelotasplus.centurion.data

import pl.pelotasplus.centurion.util.findCaseInsensitive

interface DataSource {
    fun read(name: String): ByteArray?
    fun list(): List<String>
}

sealed interface LoadResult {
    /** Keys are uppercase manifest names. */
    data class Ready(val files: Map<String, ByteArray>) : LoadResult
    data class Invalid(val missing: List<String>, val wrong: List<String>, val message: String) : LoadResult
}

object GameDataLoader {
    fun validate(source: DataSource, manifest: List<DataFileSpec> = GameDataManifest.required): LoadResult {
        val names = source.list()
        val files = mutableMapOf<String, ByteArray>()
        val missing = mutableListOf<String>()
        val wrong = mutableListOf<String>()
        for (spec in manifest) {
            val bytes = source.read(findCaseInsensitive(names, spec.name) ?: spec.name)
            when {
                bytes == null -> missing += spec.name
                bytes.size != spec.size || Sha256.hex(bytes) != spec.sha256.lowercase() -> wrong += spec.name
                else -> files[spec.name.uppercase()] = bytes
            }
        }
        if (missing.isEmpty() && wrong.isEmpty()) return LoadResult.Ready(files)
        missing.sort()
        wrong.sort()
        val message = buildString {
            appendLine("Centurion game data is missing or not the supported version.")
            if (missing.isNotEmpty()) appendLine("Missing: ${missing.joinToString()}")
            if (wrong.isNotEmpty()) appendLine("Wrong size or SHA-256: ${wrong.joinToString()}")
            append("Place the original GOG Centurion: Defender of Rome files in game-data/ or pass --data-dir <path>.")
        }
        return LoadResult.Invalid(missing, wrong, message)
    }
}
