package com.openlauncher.app.syu

/**
 * One payload from the service: every update, and every `get()` reply, carries
 * the same three arrays. Kept whole rather than reduced to the first int,
 * because Bluetooth names and ID3 tags travel in [strings].
 */
data class SyuValue(
    val ints: List<Int> = emptyList(),
    val floats: List<Float> = emptyList(),
    val strings: List<String> = emptyList(),
    val atMs: Long = System.currentTimeMillis()
) {
    val int: Int? get() = ints.firstOrNull()
    val string: String? get() = strings.firstOrNull()
    val isEmpty: Boolean get() = ints.isEmpty() && floats.isEmpty() && strings.isEmpty()

    /** Same payload, whatever the time it arrived. */
    fun sameAs(other: SyuValue?): Boolean =
        other != null && ints == other.ints && floats == other.floats && strings == other.strings

    fun describe(): String = buildString {
        if (isEmpty) { append("(vide)"); return@buildString }
        if (ints.isNotEmpty()) append("ints=").append(ints.joinToString(","))
        if (floats.isNotEmpty()) {
            if (isNotEmpty()) append(' ')
            append("floats=").append(floats.joinToString(","))
        }
        if (strings.isNotEmpty()) {
            if (isNotEmpty()) append(' ')
            append("strs=").append(strings.joinToString(",") { "\"$it\"" })
        }
    }

    companion object {
        fun of(ints: IntArray?, floats: FloatArray?, strings: Array<String>?) = SyuValue(
            ints = ints?.toList().orEmpty(),
            floats = floats?.toList().orEmpty(),
            strings = strings?.filterNotNull().orEmpty()
        )
    }
}

/** Receives updates for the ids of one subscription, on a binder thread. */
fun interface SyuListener {
    fun onUpdate(module: Int, id: Int, value: SyuValue)
}
