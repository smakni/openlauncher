package com.openlauncher.app.syu.client

import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * BT (module 2): the head unit's own Bluetooth radio (blink module on
 * /dev/BT_serial: HFP, A2DP, PBAP) — not the car's factory phone, which this
 * client cannot see (that one shows up, if at all, on the CANBUS module).
 *
 * State comes from `update()` pushes; commands go through [SyuBridge.cmd], which
 * lets module 2 through. Every command here is meant to follow a user's tap.
 *
 * What is established and what is not: the codes are the vendor's FinalBt. The
 * payload of the list events (paired devices, search results, phone book, call
 * log) is not documented anywhere we have — no decompiled com.syu.bt — so they
 * are parsed loosely (a MAC address or a phone number is recognised wherever it
 * sits) and the raw payloads are kept in [rawLists] so the screen can show them
 * for a photo. Same for the arguments of C_KEY, C_CONNECT_DEVICE and C_HFP.
 */
class BtClient(bridge: SyuBridge) :
    SyuModuleClient<BtClient.State>(bridge, SyuModule.BT, State()) {

    data class Device(val name: String, val address: String)

    data class Contact(val name: String, val number: String)

    /** [kind] is the first int of the U_RECORD payload when there is one; meaning to be confirmed. */
    data class CallRecord(val name: String, val number: String, val kind: Int?, val time: String?)

    data class State(
        /** U_PHONE_STATE (9): FinalBt.PHONE_* values. */
        val phoneState: Int? = null,
        /** U_HFP (18): where call audio goes; values to be confirmed on the car. */
        val hfp: Int? = null,
        /** U_A2DP_SINK_STATE (34): FinalBt.A2DP_* values. */
        val a2dpState: Int? = null,
        /** U_PBAP_STATE (29): FinalBt.PBAP_* values. */
        val pbapState: Int? = null,
        val powerOn: Boolean? = null,
        /** U_PHONE_NAME (7): the connected phone's name. */
        val phoneName: String? = null,
        /** U_PHONE_NUMBER (8): the number of the call in progress. */
        val phoneNumber: String? = null,
        val phoneAddress: String? = null,
        val localName: String? = null,
        val localAddress: String? = null,
        val pinCode: String? = null,
        val id3Title: String? = null,
        val id3Artist: String? = null,
        val id3Album: String? = null,
        /** U_BTAV_PLAY_STATE (13): 1 while playing. */
        val playState: Int? = null,
        val totalTimeMs: Int? = null,
        val playTimeMs: Int? = null,
        val micMuted: Boolean? = null,
        /** U_MIC_LEVEL (32), raw. */
        val micLevel: Int? = null,
        val autoAnswer: Boolean? = null,
        /** U_TALK_TIME (12), raw (seconds on the units seen so far). */
        val talkTime: Int? = null,
        val pairResult: Int? = null,
        val paired: List<Device> = emptyList(),
        val found: List<Device> = emptyList(),
        val contacts: List<Contact> = emptyList(),
        val records: List<CallRecord> = emptyList()
    ) {
        val phoneConnected: Boolean?
            get() = phoneState?.let { it >= FinalBt.PHONE_CONNECTED && it != FinalBt.PHONE_PAIR }

        /** A call is dialling, ringing or in progress. */
        val inCall: Boolean
            get() = phoneState == FinalBt.PHONE_DIAL || phoneState == FinalBt.PHONE_RING ||
                phoneState == FinalBt.PHONE_TALK || phoneState == FinalBt.PHONE_CONSOLIDATED

        val ringing: Boolean get() = phoneState == FinalBt.PHONE_RING

        val a2dpConnected: Boolean get() = a2dpState == FinalBt.A2DP_CONNECTED
        val playing: Boolean get() = playState == 1
    }

    private val _rawLists = MutableStateFlow<List<Pair<Int, SyuValue>>>(emptyList())
    /** The last payloads of the list events (5, 22, 24, 25, 35), newest last, for the screen. */
    val rawLists: StateFlow<List<Pair<Int, SyuValue>>> = _rawLists

    override fun ids(): Collection<Int> = IDS

    override fun reduce(state: State, id: Int, value: SyuValue): State {
        if (id in LIST_IDS) _rawLists.update { (it + (id to value)).takeLast(RAW_LIST_KEEP) }
        return when (id) {
            FinalBt.U_PHONE_STATE -> value.int?.let { state.copy(phoneState = it) } ?: state
            FinalBt.U_HFP -> value.int?.let { state.copy(hfp = it) } ?: state
            FinalBt.U_A2DP_SINK_STATE -> value.int?.let { state.copy(a2dpState = it) } ?: state
            FinalBt.U_PBAP_STATE -> value.int?.let { state.copy(pbapState = it) } ?: state
            FinalBt.U_BT_POWER_ON -> value.flag()?.let { state.copy(powerOn = it) } ?: state
            FinalBt.U_BTAV_PLAY_STATE -> value.int?.let { state.copy(playState = it) } ?: state
            FinalBt.U_BTAV_TOTAL_TIME -> value.int?.let { state.copy(totalTimeMs = it) } ?: state
            FinalBt.U_BTAV_PLAY_TIME -> value.int?.let { state.copy(playTimeMs = it) } ?: state
            FinalBt.U_BT_MIC_MUTE -> value.flag()?.let { state.copy(micMuted = it) } ?: state
            FinalBt.U_MIC_LEVEL -> value.int?.let { state.copy(micLevel = it) } ?: state
            FinalBt.U_AUTOPICK -> value.flag()?.let { state.copy(autoAnswer = it) } ?: state
            FinalBt.U_TALK_TIME -> value.int?.let { state.copy(talkTime = it) } ?: state
            FinalBt.U_PAIR_RESULT -> value.int?.let { state.copy(pairResult = it) } ?: state
            FinalBt.U_PHONE_NAME -> state.copy(phoneName = value.string)
            FinalBt.U_PHONE_NUMBER -> state.copy(phoneNumber = value.string)
            FinalBt.U_PHONE_MAC_ADDR -> state.copy(phoneAddress = value.string)
            FinalBt.U_LOCAL_NAME -> state.copy(localName = value.string)
            FinalBt.U_LOCAL_MAC_ADDR -> state.copy(localAddress = value.string)
            FinalBt.U_PIN_CODE -> state.copy(pinCode = value.string ?: value.int?.toString())
            FinalBt.U_BTAV_ID3_TITLE -> state.copy(id3Title = value.string)
            FinalBt.U_BTAV_ID3_ARTIST -> state.copy(id3Artist = value.string)
            FinalBt.U_BTAV_ID3_ALBUM -> state.copy(id3Album = value.string)
            FinalBt.U_PAIR_LIST -> state.copy(paired = mergeDevices(state.paired, value))
            FinalBt.U_SEARCH_LIST -> state.copy(found = mergeDevices(state.found, value))
            FinalBt.U_BOOK -> state.copy(contacts = mergeContacts(state.contacts, value))
            FinalBt.U_RECORD -> state.copy(records = mergeRecords(state.records, value))
            else -> state
        }
    }

    // ── Commands (module 2, through SyuBridge.cmd) ────────────────────────────

    private fun send(code: Int, ints: IntArray = IntArray(0), strings: Array<String> = emptyArray()) =
        bridge.cmd(SyuModule.BT, code, ints, strings)

    /** C_DIAL with the number in strs[0]. Spaces and dashes are dropped. */
    fun dial(number: String): SyuBridge.CmdOutcome {
        val clean = number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (clean.isEmpty()) return SyuBridge.CmdOutcome.Refused("numéro vide")
        return send(FinalBt.C_DIAL, strings = arrayOf(clean))
    }

    fun redial() = send(FinalBt.C_REDIAL)

    /** C_KEY during a call: ints[0] = 0–9, 10 for '*', 11 for '#' (to be confirmed on the car). */
    fun key(c: Char): SyuBridge.CmdOutcome {
        val code = when (c) {
            in '0'..'9' -> c - '0'
            '*' -> 10
            '#' -> 11
            else -> return SyuBridge.CmdOutcome.Refused("touche inconnue")
        }
        return send(FinalBt.C_KEY, intArrayOf(code))
    }

    /** Answers a ringing call (C_PICKUP 9). */
    fun answer() = send(FinalBt.C_PICKUP)

    /** Ends the call (C_HANG 10). */
    fun hangUp() = send(FinalBt.C_HANG)

    /** Declines a ringing call (C_REJECT_RING 11). */
    fun reject() = send(FinalBt.C_REJECT_RING)

    /** Microphone mute during a call (C_BT_MIC_MUTE 50, ints[0] 1 = muted). */
    fun setMicMuted(muted: Boolean) = send(FinalBt.C_BT_MIC_MUTE, intArrayOf(if (muted) 1 else 0))

    /** Moves call audio between the head unit and the phone (C_HFP 14, no argument: a toggle). */
    fun toggleCallAudio() = send(FinalBt.C_HFP)

    fun setAutoAnswer(on: Boolean) = send(FinalBt.C_AUTOPICK, intArrayOf(if (on) 1 else 0))

    /** C_MIC_VOL 22: microphone gain of the BT module, raw value. */
    fun setMicVolume(value: Int) = send(FinalBt.C_MIC_VOL, intArrayOf(value))

    /** C_MIC_LEVEL 23: microphone level, raw value. */
    fun setMicLevel(value: Int) = send(FinalBt.C_MIC_LEVEL, intArrayOf(value))

    /** Asks for the paired list again (C_QUERY_PAIR 5). */
    fun queryPaired() = send(FinalBt.C_QUERY_PAIR)

    /** Starts a search for phones (C_DISCOVER 20); results arrive on U_SEARCH_LIST. */
    fun discover(): SyuBridge.CmdOutcome {
        updateState { it.copy(found = emptyList()) }
        return send(FinalBt.C_DISCOVER)
    }

    /**
     * C_CONNECT_DEVICE 24. The argument format is not documented: the address goes
     * in strs[0] and the position in the list in ints[0], so whichever the module
     * reads, it has it.
     */
    fun connect(device: Device, index: Int) =
        send(FinalBt.C_CONNECT_DEVICE, intArrayOf(index), arrayOf(device.address))

    /** Drops the current phone link (C_LINK_CUT 13). */
    fun disconnect() = send(FinalBt.C_LINK_CUT)

    /** Downloads the phone book (C_DOWNLOAD_BOOK 26, PBAP). Entries arrive on U_BOOK. */
    fun downloadContacts(): SyuBridge.CmdOutcome {
        updateState { it.copy(contacts = emptyList()) }
        return send(FinalBt.C_DOWNLOAD_BOOK)
    }

    /** Downloads the call log: dialled, received and missed (C_BT_*_RECORD 35–37). */
    fun downloadCallLog(): SyuBridge.CmdOutcome {
        updateState { it.copy(records = emptyList()) }
        send(FinalBt.C_BT_DIAL_RECORD)
        send(FinalBt.C_BT_RING_RECORD)
        return send(FinalBt.C_BT_HANG_RECORD)
    }

    fun musicPlayPause() = send(FinalBt.C_BTAV_PLAYPAUSE)
    fun musicNext() = send(FinalBt.C_BTAV_NEXT)
    fun musicPrev() = send(FinalBt.C_BTAV_PREV)

    companion object {
        private const val RAW_LIST_KEEP = 30

        val LIST_IDS = setOf(
            FinalBt.U_PAIR_LIST, FinalBt.U_SEARCH_LIST, FinalBt.U_BOOK,
            FinalBt.U_PAIR_RESULT, FinalBt.U_RECORD
        )

        val IDS = listOf(
            FinalBt.U_BTAV_ID3_TITLE, FinalBt.U_BTAV_ID3_ARTIST, FinalBt.U_BTAV_TOTAL_TIME,
            FinalBt.U_PAIR_LIST, FinalBt.U_PHONE_MAC_ADDR, FinalBt.U_PHONE_NAME,
            FinalBt.U_PHONE_NUMBER, FinalBt.U_PHONE_STATE, FinalBt.U_TALK_TIME,
            FinalBt.U_BTAV_PLAY_STATE, FinalBt.U_LOCAL_MAC_ADDR, FinalBt.U_LOCAL_NAME,
            FinalBt.U_PIN_CODE, FinalBt.U_HFP, FinalBt.U_AUTOPICK, FinalBt.U_BOOK,
            FinalBt.U_SEARCH_LIST, FinalBt.U_PAIR_RESULT, FinalBt.U_BTAV_ID3_ALBUM,
            FinalBt.U_BTAV_PLAY_TIME, FinalBt.U_PBAP_STATE, FinalBt.U_BT_POWER_ON,
            FinalBt.U_MIC_LEVEL, FinalBt.U_A2DP_SINK_STATE, FinalBt.U_RECORD,
            FinalBt.U_BT_MIC_MUTE
        )

        private val MAC = Regex("([0-9A-Fa-f]{2}[:-]?){5}[0-9A-Fa-f]{2}")
        private val NUMBER = Regex("^\\+?[0-9 ()*#.-]{3,}$")

        fun isNumber(s: String) = NUMBER.matches(s.trim()) && s.count { it.isDigit() } >= 3

        /** Devices from one payload: a MAC address wherever it is, the text around it as the name. */
        fun parseDevices(value: SyuValue): List<Device> {
            val out = mutableListOf<Device>()
            var pendingName: String? = null
            value.strings.forEach { raw ->
                raw.split('\n', '\t', '|').map { it.trim() }.filter { it.isNotEmpty() }.forEach { part ->
                    val mac = MAC.find(part)?.value
                    if (mac != null) {
                        val rest = part.replace(mac, "").trim(' ', ',', ';', '-', ':')
                        out += Device(rest.ifEmpty { pendingName ?: mac }, mac.uppercase())
                        pendingName = null
                    } else {
                        // A name followed later by its address, or a name alone.
                        pendingName?.let { out += Device(it, "") }
                        pendingName = part
                    }
                }
            }
            pendingName?.let { out += Device(it, "") }
            return out
        }

        /** Name/number pairs from one payload: a number is recognised, the text before it is its name. */
        fun parseContacts(value: SyuValue): List<Contact> {
            val out = mutableListOf<Contact>()
            var pendingName: String? = null
            value.strings.flatMap { it.split('\n', '\t', '|') }.map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { part ->
                    if (isNumber(part)) {
                        out += Contact(pendingName ?: part, part)
                        pendingName = null
                    } else {
                        pendingName = part
                    }
                }
            return out
        }

        internal fun mergeDevices(old: List<Device>, value: SyuValue): List<Device> {
            if (value.isEmpty) return emptyList()
            val fresh = parseDevices(value)
            if (fresh.isEmpty()) return old
            val byKey = LinkedHashMap<String, Device>()
            (old + fresh).forEach { d -> byKey[d.address.ifEmpty { d.name }] = d }
            return byKey.values.toList()
        }

        internal fun mergeContacts(old: List<Contact>, value: SyuValue): List<Contact> {
            val fresh = parseContacts(value)
            if (fresh.isEmpty()) return old
            val byNumber = LinkedHashMap<String, Contact>()
            (old + fresh).forEach { c -> byNumber[c.number.filter { it.isDigit() || it == '+' } + "|" + c.name] = c }
            return byNumber.values.sortedBy { it.name.lowercase() }
        }

        internal fun mergeRecords(old: List<CallRecord>, value: SyuValue): List<CallRecord> {
            val kind = value.int
            val time = value.strings.firstOrNull { s -> s.count { it.isDigit() } >= 6 && !isNumber(s) }
            val fresh = parseContacts(value).map { CallRecord(it.name, it.number, kind, time) }
            if (fresh.isEmpty()) return old
            return (fresh + old).distinct().take(MAX_RECORDS)
        }

        private const val MAX_RECORDS = 100
    }
}
