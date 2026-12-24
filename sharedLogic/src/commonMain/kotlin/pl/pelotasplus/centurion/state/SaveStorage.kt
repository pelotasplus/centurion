package pl.pelotasplus.centurion.state

/** Outcome of writing a save slot: separates `766C` (`A1B9` create -> `DS:5C72`) from `7688` (`9EC5` write -> `DS:5C51`). */
enum class SaveWriteResult {
    Ok,
    CreateFailed,
    WriteFailed,
}

/** Outcome of reading a save slot: `7748` (`9EA6` open -> `DS:5CB4`). */
sealed interface SaveReadResult {
    class Ok(val bytes: ByteArray) : SaveReadResult
    data object OpenFailed : SaveReadResult
}

/** Sidecar metadata stored alongside `<slot>.csv`, never inside the 1,780-byte `.csv`. */
data class SaveMeta(val debugModified: Boolean = false)

fun formatSaveMeta(meta: SaveMeta): String = "debugModified=${meta.debugModified}\n"

fun parseSaveMeta(text: String): SaveMeta {
    var debugModified = false
    for (rawLine in text.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        val eq = line.indexOf('=')
        if (eq < 0) continue
        val key = line.substring(0, eq).trim()
        val value = line.substring(eq + 1).trim()
        if (key == "debugModified") {
            debugModified = value == "true"
        }
    }
    return SaveMeta(debugModified = debugModified)
}

/** Host storage abstraction for the 9 canonical Centurion save slots (`0.csv`..`8.csv`). */
interface SaveStorage {
    /** Canonical slot indices in `0 until SLOTS`, sorted ascending. */
    fun listSlots(): List<Int>

    /** Returns a defensive copy in [SaveReadResult.Ok], or [SaveReadResult.OpenFailed] if absent/out-of-range/unreadable. */
    fun read(slot: Int): SaveReadResult

    /** Writes [bytes] (copied defensively in memory); out-of-range returns [SaveWriteResult.CreateFailed]. */
    fun write(slot: Int, bytes: ByteArray): SaveWriteResult

    fun readMeta(slot: Int): SaveMeta? = null

    /** `null` or `!meta.debugModified` removes sidecar metadata. */
    fun writeMeta(slot: Int, meta: SaveMeta?) {}

    companion object {
        const val SLOTS = 9
        const val VERSION_MAGIC = "10A\u0000"

        fun fileName(slot: Int): String = "$slot.csv"
        fun metaFileName(slot: Int): String = "$slot.csv.meta"

        /** Strict canonical filename match for slots `0..8` (Q-SAVE-03). */
        fun slotFromFileName(name: String): Int? =
            if (name.length == 5 && name[0] in '0'..'8' && name.substring(1).equals(".csv", ignoreCase = true)) {
                name[0] - '0'
            } else {
                null
            }
    }
}

/** In-memory [SaveStorage] with defensive copies and test failure hooks. */
class MemorySaveStorage(initial: Map<Int, ByteArray> = emptyMap()) : SaveStorage {
    private val slots = mutableMapOf<Int, ByteArray>()
    private val metas = mutableMapOf<Int, SaveMeta>()

    /** If non-null and `!= SaveWriteResult.Ok`, [write] returns this error without mutating stored bytes. */
    var writeFailure: SaveWriteResult? = null

    /** Slots for which [read] returns [SaveReadResult.OpenFailed]. */
    var readFailureSlots: Set<Int> = emptySet()

    init {
        for ((slot, bytes) in initial) {
            if (slot in 0 until SaveStorage.SLOTS) {
                slots[slot] = bytes.copyOf()
            }
        }
    }

    override fun listSlots(): List<Int> = slots.keys.sorted()

    override fun read(slot: Int): SaveReadResult {
        if (slot !in 0 until SaveStorage.SLOTS || slot in readFailureSlots) return SaveReadResult.OpenFailed
        val bytes = slots[slot] ?: return SaveReadResult.OpenFailed
        return SaveReadResult.Ok(bytes.copyOf())
    }

    override fun write(slot: Int, bytes: ByteArray): SaveWriteResult {
        if (slot !in 0 until SaveStorage.SLOTS) return SaveWriteResult.CreateFailed
        val failure = writeFailure
        if (failure != null && failure != SaveWriteResult.Ok) return failure
        slots[slot] = bytes.copyOf()
        return SaveWriteResult.Ok
    }

    override fun readMeta(slot: Int): SaveMeta? =
        if (slot in 0 until SaveStorage.SLOTS) metas[slot] else null

    override fun writeMeta(slot: Int, meta: SaveMeta?) {
        if (slot !in 0 until SaveStorage.SLOTS) return
        if (meta == null || !meta.debugModified) metas.remove(slot) else metas[slot] = meta
    }

    fun delete(slot: Int) {
        slots.remove(slot)
        metas.remove(slot)
    }
}
