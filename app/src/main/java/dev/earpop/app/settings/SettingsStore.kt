package dev.earpop.app.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.earpopDataStore: DataStore<Preferences> by preferencesDataStore(name = "earpop_settings")

/**
 * Local-only settings (DataStore): the display alias and the experimental BLE-scan toggle.
 * Neither value is ever written to the earbuds.
 */
object SettingsStore {
    private val ALIAS = stringPreferencesKey("alias")
    private val BLE_SCAN = booleanPreferencesKey("ble_scan_experimental")
    private val LISTENING = booleanPreferencesKey("listening_enabled")
    private val CARD_STYLE = stringPreferencesKey("card_style")
    private val CARD_BG_URI = stringPreferencesKey("card_bg_uri")
    private val GENERIC_HEADPHONES = stringPreferencesKey("generic_headphones")
    private val FREEBUDS_ADAPTED = booleanPreferencesKey("freebuds6i_adapted")

    suspend fun alias(context: Context): String? =
        context.earpopDataStore.data
            .first()[ALIAS]
            ?.takeIf { it.isNotBlank() }

    suspend fun setAlias(
        context: Context,
        value: String?,
    ) {
        context.earpopDataStore.edit { prefs ->
            if (value == null) prefs.remove(ALIAS) else prefs[ALIAS] = value
        }
    }

    suspend fun bleScanEnabled(context: Context): Boolean = context.earpopDataStore.data.first()[BLE_SCAN] ?: false

    suspend fun setBleScanEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context.earpopDataStore.edit { prefs -> prefs[BLE_SCAN] = enabled }
    }

    /**
     * Whether the user wants the connection listener running. Defaults to true so a freshly
     * installed app and system restarts resume listening; only the explicit "停止监听" button
     * turns it off.
     */
    suspend fun listeningEnabled(context: Context): Boolean = context.earpopDataStore.data.first()[LISTENING] ?: true

    suspend fun setListeningEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context.earpopDataStore.edit { prefs -> prefs[LISTENING] = enabled }
    }

    suspend fun cardStyle(context: Context): String? = context.earpopDataStore.data.first()[CARD_STYLE]

    suspend fun setCardStyle(
        context: Context,
        style: String,
    ) {
        context.earpopDataStore.edit { prefs -> prefs[CARD_STYLE] = style }
    }

    suspend fun cardBackgroundUri(context: Context): String? = context.earpopDataStore.data.first()[CARD_BG_URI]

    suspend fun setCardBackgroundUri(
        context: Context,
        uri: String?,
    ) {
        context.earpopDataStore.edit { prefs ->
            if (uri == null) prefs.remove(CARD_BG_URI) else prefs[CARD_BG_URI] = uri
        }
    }

    /** JSON array of generic (non-FreeBuds) headphones added automatically on connection. */
    suspend fun genericHeadphones(context: Context): String? = context.earpopDataStore.data.first()[GENERIC_HEADPHONES]

    suspend fun setGenericHeadphones(
        context: Context,
        json: String,
    ) {
        context.earpopDataStore.edit { prefs -> prefs[GENERIC_HEADPHONES] = json }
    }

    /** True once a HUAWEI FreeBuds 6i has actually been connected/adapted on this phone. */
    suspend fun freeBudsAdapted(context: Context): Boolean = context.earpopDataStore.data.first()[FREEBUDS_ADAPTED] ?: false

    suspend fun setFreeBudsAdapted(
        context: Context,
        value: Boolean,
    ) {
        context.earpopDataStore.edit { prefs -> prefs[FREEBUDS_ADAPTED] = value }
    }
}
