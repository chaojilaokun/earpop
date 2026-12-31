package dev.earpop.app.generic

import android.content.Context
import dev.earpop.app.R
import dev.earpop.app.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Form factor shown by the static artwork on generic (non-FreeBuds) headphone popups. */
enum class HeadphoneType(
    val label: String,
    val drawable: Int,
) {
    IN_EAR("入耳式", R.drawable.hp_in_ear),
    OVER_EAR("头戴式", R.drawable.hp_over_ear),
    CLIP("夹子式", R.drawable.hp_clip),
}

/**
 * One generic Bluetooth headphone seen by the listener. These devices only get the simple popup
 * (name + battery) and a small tile on the home page; they have no control panel.
 */
data class GenericHeadphone(
    val address: String,
    val name: String,
    val type: HeadphoneType,
    val battery: Int? = null,
    val connected: Boolean = false,
    val lastSeen: Long = 0L,
)

/** Best-effort form-factor guess from the Bluetooth name; anything unknown defaults to in-ear. */
fun classifyHeadphoneType(name: String): HeadphoneType {
    val n = name.lowercase()
    val clipKeys =
        listOf(
            "clip",
            "耳夹",
            "夹耳",
            "夹子",
            "freeclip",
            "earclip",
            "open ear",
            "open-ear",
            "openear",
        )
    if (clipKeys.any { n.contains(it) }) return HeadphoneType.CLIP
    val overKeys =
        listOf(
            "headphone",
            "head phone",
            "over-ear",
            "over ear",
            "on-ear",
            "on ear",
            "头戴",
            "耳罩",
            "大耳",
            "wh-",
            "airpods max",
            "studio",
            "quietcomfort",
            "momentum 4",
            "momentum4",
        )
    if (overKeys.any { n.contains(it) }) return HeadphoneType.OVER_EAR
    return HeadphoneType.IN_EAR
}

/**
 * Process-wide list of generic headphones, persisted as JSON in [SettingsStore]. Entries are
 * added automatically on connection and kept (with their last battery / type) so they show up as
 * small tiles on the home page.
 */
object GenericHeadphonesStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val devices = MutableStateFlow<List<GenericHeadphone>>(emptyList())
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val json = SettingsStore.genericHeadphones(app)
                if (!json.isNullOrBlank()) {
                    val loadedList = decode(json)
                    devices.update { current ->
                        val merged = LinkedHashMap<String, GenericHeadphone>()
                        loadedList.forEach { merged[it.address] = it }
                        // Entries added while the load was in flight win over the persisted copy.
                        current.forEach { merged[it.address] = it }
                        merged.values.toList()
                    }
                    runCatching { SettingsStore.setGenericHeadphones(app, encode(devices.value)) }
                }
            }
        }
    }

    fun onConnected(
        context: Context,
        address: String,
        name: String,
    ): GenericHeadphone {
        init(context)
        val existing = devices.value.firstOrNull { it.address == address }
        val device =
            GenericHeadphone(
                address = address,
                name = name,
                type = classifyHeadphoneType(name),
                battery = existing?.battery,
                connected = true,
                lastSeen = System.currentTimeMillis(),
            )
        update(context) { list -> list.filterNot { it.address == address } + device }
        return device
    }

    fun onDisconnected(
        context: Context,
        address: String,
    ) {
        update(context) { list ->
            if (list.none { it.address == address }) return@update list
            list.map { if (it.address == address) it.copy(connected = false) else it }
        }
    }

    fun onBattery(
        context: Context,
        address: String,
        percent: Int,
    ) {
        val pct = percent.coerceIn(0, 100)
        update(context) { list ->
            if (list.none { it.address == address }) return@update list
            list.map { if (it.address == address) it.copy(battery = pct, lastSeen = System.currentTimeMillis()) else it }
        }
    }

    fun remove(
        context: Context,
        address: String,
    ) {
        update(context) { list -> list.filterNot { it.address == address } }
    }

    private fun update(
        context: Context,
        transform: (List<GenericHeadphone>) -> List<GenericHeadphone>,
    ) {
        val next = transform(devices.value)
        devices.value = next
        val app = context.applicationContext
        scope.launch {
            // Persist the latest snapshot at execution time so an update racing with the initial
            // load cannot overwrite the merged list with a stale partial copy.
            runCatching { SettingsStore.setGenericHeadphones(app, encode(devices.value)) }
        }
    }

    private fun encode(list: List<GenericHeadphone>): String {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject()
                    .put("address", d.address)
                    .put("name", d.name)
                    .put("type", d.type.name)
                    .put("battery", d.battery ?: JSONObject.NULL)
                    .put("connected", d.connected)
                    .put("lastSeen", d.lastSeen),
            )
        }
        return arr.toString()
    }

    private fun decode(json: String): List<GenericHeadphone> {
        val arr = JSONArray(json)
        val out = ArrayList<GenericHeadphone>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val address = o.optString("address")
            if (address.isBlank()) continue
            val name = o.optString("name", "蓝牙耳机").ifBlank { "蓝牙耳机" }
            val type = runCatching { HeadphoneType.valueOf(o.optString("type")) }.getOrDefault(HeadphoneType.IN_EAR)
            val battery = if (o.isNull("battery")) null else o.optInt("battery").takeIf { it in 0..100 }
            out +=
                GenericHeadphone(
                    address = address,
                    name = name,
                    type = type,
                    battery = battery,
                    connected = o.optBoolean("connected", false),
                    lastSeen = o.optLong("lastSeen", 0L),
                )
        }
        return out
    }
}
