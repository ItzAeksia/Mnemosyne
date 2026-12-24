package io.github.itzaeksia.mnemosyne.test

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.content.ContentUris
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.itzaeksia.mnemosyne.core.Models
import java.util.concurrent.Executors

/** One page, top to bottom: pictures, models, run, find, results. */
class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var engine: Engine? = null
    private var running = false
    private var target: Row? = null

    private lateinit var page: LinearLayout
    private lateinit var pictures: TextView
    private lateinit var choose: Button
    private lateinit var models: LinearLayout
    private lateinit var addFiles: Button
    private lateinit var progress: TextView
    private lateinit var bar: ProgressBar
    private lateinit var start: Button
    private lateinit var goes: TextView
    private lateinit var picture: ImageView
    private lateinit var typed: EditText
    private lateinit var answer: TextView
    private lateinit var findButtons: List<Button>
    private lateinit var results: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(INDIGO)
            addView(page)
            setOnApplyWindowInsetsListener { _, insets ->
                val side = dp(16)
                if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout()).let { page.setPadding(side + it.left, side + it.top, side + it.right, side + it.bottom) }
                else @Suppress("DEPRECATION") page.setPadding(side, side + insets.systemWindowInsetTop, side, side + insets.systemWindowInsetBottom)
                insets
            }
        })
        page.addView(text("Mnemosyne test", 28f, Color.WHITE, bold = true))
        page.addView(text("A throwaway app. It has no internet access, so your pictures and their words stay on this phone. Only numbers go on the results page.", 15f, SOFT))

        card("1. Pictures") {
            pictures = add(text("", 15f, SOFT))
            choose = add(button("Choose 200 for me") { askForPictures() })
        }
        card("2. Models (optional)") {
            add(text("Needed for searching by what a picture shows. Each download opens in your browser. When they've finished, press Add files and pick them all.", 15f, SOFT))
            models = add(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL })
            addFiles = add(button("Add files") {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), FILES)
            })
        }
        card("3. Run") {
            add(text("Plug in or not, either is fine. Keep this app open. The screen stays on. If you stop, it carries on from the same place.", 15f, SOFT))
            progress = add(text("", 15f, Color.WHITE))
            bar = add(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { progressTintList = ColorStateList.valueOf(PINK) })
            start = add(button("Start") { if (running) { engine?.stop = true; progress.text = "Stopping after this picture" } else run() })
        }
        card("4. Find 20 pictures") {
            add(text("Look at the picture, then type what you'd search for to find it. Press the button that fits. Skip any that wouldn't make sense.", 15f, SOFT))
            goes = add(text("", 15f, Color.WHITE))
            picture = add(ImageView(context).apply { adjustViewBounds = true; maxHeight = dp(360); scaleType = ImageView.ScaleType.FIT_CENTER; contentDescription = "The picture to find" })
            typed = add(EditText(context).apply { hint = "What would you type?"; setHintTextColor(SOFT); setTextColor(Color.WHITE); backgroundTintList = ColorStateList.valueOf(BLUE); textSize = 17f; isSingleLine = true })
            findButtons = listOf(add(button("I typed words that are in it") { go(false) }), add(button("I typed what it shows") { go(true) }), add(button("Skip", quiet = true) { next() }))
            answer = add(text("", 15f, PINK))
        }
        card("5. Results") {
            results = add(text("", 13f, Color.WHITE).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) })
            add(button("Copy results") {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Results", results.text))
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
            })
            add(button("Delete everything", quiet = true) {
                AlertDialog.Builder(context).setTitle("Delete everything?").setMessage("This clears the results and the models inside this app. Your pictures aren't touched.")
                    .setPositiveButton("Delete") { _, _ -> work({ it.deleteEverything() }) { target = null; refresh() } }.setNegativeButton("Keep", null).show()
            })
        }
        work({ }) { refresh() }
    }

    override fun onDestroy() {
        engine?.stop = true
        val old = engine
        worker.execute { old?.store?.close() }
        worker.shutdown()
        super.onDestroy()
    }

    /** Does [slow] in the background, then [after] on screen. */
    private fun <T> work(slow: (Engine) -> T, after: (T) -> Unit) {
        if (worker.isShutdown) return
        worker.execute {
            try {
                val e = engine ?: Engine(applicationContext).also { engine = it }
                val done = slow(e)
                runOnUiThread { if (!isDestroyed) after(done) }
            } catch (e: Exception) {
                runOnUiThread { if (!isDestroyed) { running = false; progress.text = "Something went wrong: ${e.javaClass.simpleName}. ${e.message.orEmpty().take(200)}"; buttons() } }
            }
        }
    }

    private class Now(val shots: Int, val photos: Int, val read: Int, val all: Int, val have: List<Pair<String, Boolean>>, val goes: Int, val results: String)

    private fun refresh() = work({ e ->
        val count = { where: String -> e.store.number("SELECT COUNT(*) FROM pics WHERE $where").toInt() }
        Now(count("shot = 1"), count("shot = 0"), count("readMs IS NOT NULL OR failed IS NOT NULL"), count("1"),
            Models.all.flatMap { kind -> kind.files.map { it.link to e.file(kind, it.part).exists() } }, e.store.number("SELECT COUNT(DISTINCT pic) FROM goes").toInt(), e.results())
    }) { now ->
        pictures.text = if (now.all == 0) "None chosen yet. It takes a random mix from your whole gallery. To pick them yourself, choose \"Select photos\" when your phone asks." else "${now.shots} screenshots and ${now.photos} photos chosen"
        choose.text = if (now.all == 0) "Choose 200 for me" else "Choose again"
        showModels(now.have.toMap())
        if (!running) {
            progress.text = when { now.all == 0 -> "Choose some pictures first"; now.read < now.all -> "${now.read} of ${now.all} read"; else -> "All read. Start again after adding a model." }
            bar.max = maxOf(1, now.all); bar.progress = now.read
        }
        goes.text = "${now.goes} of 20 done"
        results.text = now.results
        buttons(now.all > 0, now.read > 0)
        if (now.read > 0 && target == null && !running) next()
        if (now.read == 0) { picture.setImageDrawable(null) }
    }

    private var hasPictures = false
    private var hasRead = false
    private fun buttons(pictures: Boolean = hasPictures, read: Boolean = hasRead) {
        hasPictures = pictures; hasRead = read
        enable(choose, !running); enable(addFiles, !running); enable(start, pictures)
        start.text = if (running) "Stop" else "Start"
        findButtons.forEach { enable(it, read && !running) }
        typed.isEnabled = read && !running
    }

    private fun enable(button: Button, on: Boolean) { button.isEnabled = on; button.alpha = if (on) 1f else 0.4f }

    private fun showModels(have: Map<String, Boolean>) {
        models.removeAllViews()
        val about = mapOf("small" to "102 MB. English. The one to try first", "standard" to "382 MB. Many languages", "tiny" to "24 MB. Expected to be weaker", "backup" to "164 MB. Faster than Small")
        for (kind in Models.all) {
            models.addView(text(kind.name, 17f, Color.WHITE, bold = true).apply { setPadding(0, dp(10), 0, 0) })
            models.addView(text(about.getValue(kind.id), 14f, SOFT))
            kind.files.forEachIndexed { i, file ->
                if (have[file.link] == true) models.addView(text("✓ File ${i + 1} added", 15f, BLUE))
                else models.addView(button("Download file ${i + 1} of ${kind.files.size}", quiet = true) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(file.link + "?download=true"))) } catch (e: android.content.ActivityNotFoundException) { Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show() }
                })
            }
        }
    }

    // ---- Choosing pictures ----

    private fun permissions() = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun askForPictures() {
        if (hasRead) AlertDialog.Builder(this).setTitle("Start again?").setMessage("Choosing new pictures clears the results so far.").setPositiveButton("Start again") { _, _ -> ask() }.setNegativeButton("Keep", null).show()
        else ask()
    }

    private fun ask() = if (checkSelfPermission(permissions()[0]) == PackageManager.PERMISSION_GRANTED) pick() else requestPermissions(permissions(), PICTURES)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode != PICTURES) return
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) pick() else pictures.text = "The test needs to see your pictures. You can allow it in your phone's settings for this app."
    }

    private fun pick() {
        pictures.text = "Choosing"
        target = null
        work({ e -> e.gallery.mix().also { if (it.isNotEmpty()) e.store.choose(it) }.size }) { found ->
            if (found == 0) pictures.text = "No pictures found" else refresh()
        }
    }

    // ---- Adding models ----

    @Deprecated("Fine for one page")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != FILES || resultCode != RESULT_OK || data == null) return
        val clip = data.clipData
        val files = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOfNotNull(data.data)
        progress.text = "Checking ${files.size} files"
        running = true
        buttons()
        work({ e -> files.map { file -> try { e.bringIn(file) } catch (x: java.io.IOException) { "Couldn't copy a file. Is the phone full?" } } }) { said ->
            running = false
            AlertDialog.Builder(this).setTitle("Files").setMessage(said.joinToString("\n")).setPositiveButton("OK", null).show()
            refresh()
        }
    }

    // ---- Running ----

    private fun run() {
        running = true
        buttons()
        progress.text = "Starting"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        work({ e ->
            e.run { what, at, of -> runOnUiThread { progress.text = if (of > 0) "$what: ${at + 1} of $of" else what; bar.max = maxOf(1, of); bar.progress = at } }
        }) {
            running = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            refresh()
        }
    }

    // ---- Finding ----

    private fun next() {
        typed.setText("")
        work({ e ->
            val row = e.store.pics("readMs IS NOT NULL AND id NOT IN (SELECT pic FROM goes)").randomOrNull()
            row to row?.let { try { e.gallery.open(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it.id), 1400) } catch (x: java.io.IOException) { null } }
        }) { (row, bitmap) -> target = row; picture.setImageBitmap(bitmap) }
    }

    private fun go(shows: Boolean) {
        val pic = target ?: return
        val words = typed.text.toString().trim()
        if (words.isEmpty()) { answer.text = "Type something first"; return }
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(typed.windowToken, 0)
        answer.text = "Searching"
        findButtons.forEach { enable(it, false) }
        work({ it.find(pic.id, words, shows) }) { places ->
            answer.text = if (places.isEmpty()) "Add a model and press Start first, then this will work" else places.entries.joinToString("\n") { (way, place) ->
                (if (way == "text") "Words" else Models.all.first { it.id == way }.name) + if (place == 0) ": not found" else ": number $place in the results"
            }
            buttons()
            if (places.isNotEmpty()) { target = null; refresh() }
        }
    }

    // ---- Looks ----

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()

    private fun text(words: String, size: Float, colour: Int, bold: Boolean = false) = TextView(this).apply {
        text = words; textSize = size; setTextColor(colour); setLineSpacing(0f, 1.15f); setPadding(0, dp(4), 0, dp(4))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(words: String, quiet: Boolean = false, press: () -> Unit) = Button(this).apply {
        text = words; textSize = 16f; isAllCaps = false; minHeight = dp(48); setTextColor(if (quiet) SOFT else Color.WHITE); stateListAnimator = null
        background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); if (quiet) setStroke(dp(1), PURPLE) else setColor(PURPLE) }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        gravity = Gravity.CENTER
        setOnClickListener { press() }
    }

    private fun card(title: String, fill: LinearLayout.() -> Unit) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(PANEL) }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) }
        }
        card.addView(text(title, 20f, Color.WHITE, bold = true))
        card.fill()
        page.addView(card)
    }

    private fun <V : View> LinearLayout.add(view: V): V = view.also { addView(it) }

    private companion object {
        const val PICTURES = 1
        const val FILES = 2
        val INDIGO = Color.rgb(15, 12, 36)
        val PANEL = Color.rgb(30, 25, 62)
        val PURPLE = Color.rgb(113, 70, 220)
        val BLUE = Color.rgb(110, 168, 255)
        val PINK = Color.rgb(255, 110, 190)
        val SOFT = Color.rgb(200, 194, 226)
    }
}
