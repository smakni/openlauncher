package com.openlauncher.micdiag

/**
 * System properties, read through the `getprop` command (no permission needed).
 */
object Props {

    /** Named in the reverse of com.syu.ms (module/sound): the codec's mic tables. */
    val CODEC_KEYS = listOf("sys.lsec.dmicMono", "sys.lsec.dual_mic", "sys.lsec.clk_master")

    private val INTERESTING = listOf("mic", "codec", "audio", "lsec")

    private val LINE = Regex("""^\[(.*?)]: \[(.*)]$""")

    /** Every property, in getprop's order. Empty when getprop cannot run. */
    fun all(): Map<String, String> = runCatching {
        val p = ProcessBuilder("getprop").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        out.mapNotNull { LINE.find(it.trim())?.destructured?.let { (k, v) -> k to v } }.toMap()
    }.getOrDefault(emptyMap())

    /** The three codec keys (empty string when unset) followed by every mic/codec/audio/lsec key. */
    fun relevant(): LinkedHashMap<String, String> {
        val all = all()
        val result = LinkedHashMap<String, String>()
        CODEC_KEYS.forEach { result[it] = all[it] ?: single(it) }
        all.keys.sorted()
            .filter { k -> INTERESTING.any { k.contains(it, ignoreCase = true) } }
            .forEach { result[it] = all.getValue(it) }
        return result
    }

    private fun single(key: String): String = runCatching {
        val p = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        val v = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        v
    }.getOrDefault("")

    fun format(props: Map<String, String>): String =
        props.entries.joinToString("\n") { (k, v) -> "$k = ${v.ifEmpty { "(vide)" }}" }
}
