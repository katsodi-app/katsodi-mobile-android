package watch.katsodi.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import watch.katsodi.app.data.bundled.BundledData
import watch.katsodi.app.data.bundled.Language
import watch.katsodi.app.domain.Taste
import java.time.LocalDate
import java.time.ZoneOffset

enum class Backdrop { Adaptive, Theme }

enum class ResourceMode { Auto, Standard, Low }

/** Every setting saves at once (spec §7.14). */
data class Settings(
    /** obsidian, ember, aurora, violet, paper, or "system". */
    val theme: String = SYSTEM_THEME,
    val backdrop: Backdrop = Backdrop.Adaptive,
    /** null: follow the device language (Russian when it is Russian, else English). */
    val language: Language? = null,
    val resourceMode: ResourceMode = ResourceMode.Auto,
    /** Interface size, percent: 85–130, default 100. */
    val interfaceScale: Int = 100,
    /** Chat text size, percent: 85–140. */
    val chatScale: Int = 100,
    /** "For you" may learn from rooms and fandoms opened here (off until allowed). */
    val personalize: Boolean = false,
    /** Bot messages hidden in room chats (only on this device). */
    val hideBotMessages: Boolean = false,
) {
    companion object {
        const val SYSTEM_THEME = "system"
        val SCALE_RANGE = 85..130
        val CHAT_SCALE_RANGE = 85..140

        /** Values read from disk are checked like any other input. */
        fun sanitize(
            theme: String?,
            backdrop: String?,
            language: String?,
            resourceMode: String?,
            interfaceScale: Int?,
            chatScale: Int?,
            personalize: Boolean? = null,
            hideBotMessages: Boolean? = null,
        ) = Settings(
            theme = theme?.takeIf { it == SYSTEM_THEME || it in BundledData.PALETTES } ?: SYSTEM_THEME,
            backdrop = Backdrop.entries.firstOrNull { it.name == backdrop } ?: Backdrop.Adaptive,
            language = Language.entries.firstOrNull { it.code == language },
            resourceMode = ResourceMode.entries.firstOrNull { it.name == resourceMode } ?: ResourceMode.Auto,
            interfaceScale = (interfaceScale ?: 100).coerceIn(SCALE_RANGE),
            chatScale = (chatScale ?: 100).coerceIn(CHAT_SCALE_RANGE),
            personalize = personalize == true,
            hideBotMessages = hideBotMessages == true,
        )
    }
}

class Preferences(context: Context, private val scope: CoroutineScope) {
    // File work stays off the main thread; [scope] only shares the state.
    private val io = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val store: DataStore<androidx.datastore.preferences.core.Preferences> =
        PreferenceDataStoreFactory.create(scope = io) { context.preferencesDataStoreFile("settings") }

    val settings: StateFlow<Settings> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { p ->
            Settings.sanitize(p[THEME], p[BACKDROP], p[LANGUAGE], p[RESOURCES], p[SCALE], p[CHAT_SCALE], p[PERSONALIZE], p[HIDE_BOTS])
        }
        .stateIn(scope, SharingStarted.Eagerly, Settings())

    fun setTheme(theme: String) = edit { it[THEME] = theme }
    fun setBackdrop(backdrop: Backdrop) = edit { it[BACKDROP] = backdrop.name }
    fun setLanguage(language: Language?) = edit {
        if (language == null) {
            it.remove(LANGUAGE)
        } else {
            it[LANGUAGE] = language.code
        }
    }
    fun setResourceMode(mode: ResourceMode) = edit { it[RESOURCES] = mode.name }
    fun setInterfaceScale(percent: Int) = edit { it[SCALE] = percent.coerceIn(Settings.SCALE_RANGE) }
    fun setChatScale(percent: Int) = edit { it[CHAT_SCALE] = percent.coerceIn(Settings.CHAT_SCALE_RANGE) }
    fun setHideBotMessages(on: Boolean) = edit { it[HIDE_BOTS] = on }

    /** Turning personalization off forgets what this device recorded. */
    fun setPersonalize(on: Boolean) = edit {
        it[PERSONALIZE] = on
        if (!on) it.remove(TASTE)
    }

    /** Remembers an opened room or fandom page, only while personalization is on. */
    fun recordVisit(roomId: String? = null, fandomId: String? = null, url: String? = null, format: String? = null) = edit {
        if (it[PERSONALIZE] != true) return@edit
        val today = LocalDate.now(ZoneOffset.UTC)
        val taste = Taste.parse(it[TASTE]) ?: Taste(today)
        it[TASTE] = taste.add(today, roomId, fandomId, url, format).toJson().toString()
    }

    /** The device record for POST /recommendations, or null when off or empty. */
    suspend fun taste(): Taste? = runCatching {
        val p = store.data.first()
        if (p[PERSONALIZE] == true) Taste.parse(p[TASTE]) else null
    }.getOrNull()

    /** "Everyone their own" music rooms: the track this device plays, per room (never sent anywhere). */
    suspend fun ownTrack(roomId: String): watch.katsodi.app.domain.OwnTrack? = runCatching {
        watch.katsodi.app.domain.OwnMusic.decode(store.data.first()[OWN_TRACKS])[roomId]
    }.getOrNull()

    fun setOwnTrack(roomId: String, track: watch.katsodi.app.domain.OwnTrack?) = edit {
        it[OWN_TRACKS] = watch.katsodi.app.domain.OwnMusic.encode(watch.katsodi.app.domain.OwnMusic.decode(it[OWN_TRACKS]), roomId, track)
    }

    private fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        io.launch { store.edit { block(it) } }
    }

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val BACKDROP = stringPreferencesKey("backdrop")
        val LANGUAGE = stringPreferencesKey("language")
        val RESOURCES = stringPreferencesKey("resourceMode")
        val SCALE = intPreferencesKey("interfaceScale")
        val CHAT_SCALE = intPreferencesKey("chatScale")
        val PERSONALIZE = booleanPreferencesKey("personalize")
        val HIDE_BOTS = booleanPreferencesKey("hideBotMessages")
        val TASTE = stringPreferencesKey("taste")
        val OWN_TRACKS = stringPreferencesKey("ownTracks")
    }
}
