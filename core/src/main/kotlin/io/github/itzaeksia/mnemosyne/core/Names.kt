package io.github.itzaeksia.mnemosyne.core

/** What can be told from a picture's file name. */
object Names {
    private val SHOT = Regex("""^screenshot[_ -]*\d{4}[_-]?\d{2}[_-]?\d{2}[_ -]*(?:at[_ -])?\d{2}[-_.]?\d{2}[-_.]?\d{2}(?:[-_]\d{1,3}(?=[_-]|$))?[_ -]+(.+)$""", RegexOption.IGNORE_CASE)
    private val COPY = Regex("""[ ~_-]*(?:\(\d+\)|~\d+|\bedited\b|\bcopy\b|[_-]\d+)$""", RegexOption.IGNORE_CASE)

    /** The app a screenshot was taken in, which Samsung and some others put at the end of its name. */
    fun appOf(name: String): String? {
        var app = SHOT.find(name.substringBeforeLast('.'))?.groupValues?.get(1)?.trim() ?: return null
        while (true) app = COPY.replace(app, "").trim().takeIf { it != app } ?: break
        // Some phones use the app's package, such as com.android.chrome.
        if (app.count { it == '.' } >= 2 && ' ' !in app) app = app.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        return app.takeIf { it.length in 2..40 && it.any(Char::isLetter) }
    }
}
