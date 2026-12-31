package dev.earpop.app.settings

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Visual treatment of the popup card surface. */
enum class CardStyle(
    val key: String,
    val label: String,
    val description: String,
) {
    SOLID("solid", "默认", "经典深灰纯色"),
    FROSTED("frosted", "磨砂", "半透明深色磨砂质感，柔光渐变"),
    GLASS("glass", "透明玻璃", "高透玻璃，细边高光"),
    ;

    companion object {
        fun fromKey(key: String?): CardStyle = entries.firstOrNull { it.key == key } ?: SOLID
    }
}

data class CardAppearance(
    val style: CardStyle = CardStyle.SOLID,
    val backgroundUri: String? = null,
)

/**
 * Process-wide card appearance, persisted in [SettingsStore]. When [backgroundUri] is set the
 * popup card shows that image / animated image (GIF / WebP) as its background (with a dark scrim
 * for legibility); otherwise the chosen [style] applies.
 */
object CardAppearanceStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val state = MutableStateFlow(CardAppearance())
    private var appContext: Context? = null

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (state.value != CardAppearance()) return
        scope.launch {
            runCatching {
                val style = CardStyle.fromKey(SettingsStore.cardStyle(app))
                val uri = SettingsStore.cardBackgroundUri(app)
                state.value = CardAppearance(style, uri)
            }
        }
    }

    fun setStyle(style: CardStyle) {
        state.update { it.copy(style = style) }
        val app = appContext ?: return
        scope.launch { runCatching { SettingsStore.setCardStyle(app, style.key) } }
    }

    fun setBackgroundUri(uri: String?) {
        state.update { it.copy(backgroundUri = uri?.takeIf { it.isNotBlank() }) }
        val app = appContext ?: return
        scope.launch { runCatching { SettingsStore.setCardBackgroundUri(app, uri?.takeIf { it.isNotBlank() }) } }
    }
}
