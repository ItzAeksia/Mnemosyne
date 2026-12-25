package io.github.itzaeksia.mnemosyne.data

import android.content.Context
import io.github.itzaeksia.mnemosyne.theme.Palette
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ReadingFont(val label: String) { PHONE("Phone font"), LITERATA("Literata"), ATKINSON("Atkinson Hyperlegible"), JETBRAINS("JetBrains Mono") }

data class Settings(
    /** Whether the first launch has been gone through. */
    val welcomed: Boolean = false,
    /** Photos as well as screenshots. */
    val photos: Boolean = true,
    /** Wait for the charger before a long scan. */
    val chargingOnly: Boolean = true,
    /** The person pressed pause. Nothing is scanned until they carry on. */
    val paused: Boolean = false,
    /** Albums left out, by Android's number for them. */
    val hiddenAlbums: Set<String> = emptySet(),
    /** The model the person chose, or null for words only. */
    val model: String? = null,
    /** The model search uses now. After a change, this stays the old one until the new one has seen everything. */
    val searching: String? = null,
    /** The person doesn't want to be told about models on the front page. */
    val noModel: Boolean = false,
    val lock: Boolean = false,
    /** Keeps the app's contents out of the recent apps view. */
    val hideRecents: Boolean = true,

    /** On: [day], always a light theme, and [night], always a dark one, follow the phone. Off: [single] all the time. */
    val followPhone: Boolean = true,
    val day: Palette = Palette.LIGHT,
    val night: Palette = Palette.NIGHT,
    val single: Palette = Palette.NIGHT,
    val font: ReadingFont = ReadingFont.PHONE,
    val textScale: Float = 1f,
) {
    fun palette(phoneIsDark: Boolean): Palette = if (!followPhone) single else if (phoneIsDark) night else day
}

/** Choices only. Nothing from anyone's pictures is kept here, so this file isn't encrypted. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val settings: StateFlow<Settings> = state

    @Synchronized
    fun change(edit: (Settings) -> Settings) {
        val new = edit(state.value)
        state.value = new
        prefs.edit()
            .putBoolean("welcomed", new.welcomed)
            .putBoolean("photos", new.photos)
            .putBoolean("chargingOnly", new.chargingOnly)
            .putBoolean("paused", new.paused)
            .putStringSet("hiddenAlbums", new.hiddenAlbums)
            .putString("model", new.model)
            .putString("searching", new.searching)
            .putBoolean("noModel", new.noModel)
            .putBoolean("lock", new.lock)
            .putBoolean("hideRecents", new.hideRecents)
            .putBoolean("followPhone", new.followPhone)
            .putString("day", new.day.name)
            .putString("night", new.night.name)
            .putString("single", new.single.name)
            .putString("font", new.font.name)
            .putFloat("textScale", new.textScale)
            .apply()
    }

    private fun load(): Settings {
        val base = Settings()
        return Settings(
            welcomed = prefs.getBoolean("welcomed", base.welcomed),
            photos = prefs.getBoolean("photos", base.photos),
            chargingOnly = prefs.getBoolean("chargingOnly", base.chargingOnly),
            paused = prefs.getBoolean("paused", base.paused),
            hiddenAlbums = prefs.getStringSet("hiddenAlbums", null)?.toSet() ?: base.hiddenAlbums,
            model = prefs.getString("model", null),
            searching = prefs.getString("searching", null),
            noModel = prefs.getBoolean("noModel", base.noModel),
            lock = prefs.getBoolean("lock", base.lock),
            hideRecents = prefs.getBoolean("hideRecents", base.hideRecents),
            followPhone = prefs.getBoolean("followPhone", base.followPhone),
            day = Palette.named(prefs.getString("day", null), base.day).takeIf { !it.dark } ?: base.day,
            night = Palette.named(prefs.getString("night", null), base.night).takeIf { it.dark } ?: base.night,
            single = Palette.named(prefs.getString("single", null), base.single),
            font = ReadingFont.entries.firstOrNull { it.name == prefs.getString("font", null) } ?: base.font,
            textScale = prefs.getFloat("textScale", base.textScale).coerceIn(0.8f, 1.6f),
        )
    }
}
