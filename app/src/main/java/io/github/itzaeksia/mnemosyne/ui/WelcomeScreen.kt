package io.github.itzaeksia.mnemosyne.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.theme.LocalShades

const val WELCOME_STEPS = 4

/** The first launch: what it does, what to read, and how private to be. */
@Composable
fun WelcomeScreen(
    step: Int,
    settings: Settings,
    access: Access,
    refused: Boolean,
    canLock: Boolean,
    onStep: (Int) -> Unit,
    onChange: ((Settings) -> Settings) -> Unit,
    onAllow: () -> Unit,
    model: @Composable () -> Unit,
    hasModel: Boolean,
    onLock: (Boolean) -> Unit,
    onDone: () -> Unit,
) {
    val shades = LocalShades.current
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth().semantics { contentDescription = "Step ${step + 1} of $WELCOME_STEPS" }, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            for (i in 0 until WELCOME_STEPS) Box(Modifier.height(6.dp).width(if (i == step) 28.dp else 12.dp).clip(CircleShape).background(if (i <= step) shades.main else shades.line))
        }
        AnimatedContent(step, Modifier.weight(1f), label = "welcome") { shown ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                when (shown) {
                    0 -> {
                        LookingGlass(Modifier.size(170.dp))
                        Title("Find any picture")
                        About("Search your screenshots and photos by what they show, or by the words on them.")
                        Promise(Glyph.LOCK, "It has no permission to use the internet. Your pictures and their words never leave this phone.")
                    }
                    1 -> {
                        Title("What should it read?")
                        Choice(Glyph.SHOT, "Screenshots only", "Quicker, and where most words are", !settings.photos) { onChange { it.copy(photos = false) } }
                        Choice(Glyph.PHOTO, "Photos too", "Finds signs, labels, letters and receipts as well", settings.photos) { onChange { it.copy(photos = true) } }
                        About(
                            when {
                                access == Access.ALL -> "Mnemosyne can see your pictures."
                                access == Access.SOME -> "Mnemosyne can see the pictures you chose."
                                refused -> "Mnemosyne can't do anything without seeing your pictures. If your phone doesn't ask again, allow it in your phone's settings."
                                else -> "Your phone will ask you to allow this next."
                            },
                        )
                    }
                    2 -> {
                        Title("Find by what it shows")
                        About("Search for \"passport\" or \"dog on a beach\". This needs a model, which your browser downloads once.")
                        model()
                    }
                    else -> {
                        Title("Keep it private")
                        About("What it reads is encrypted. A lock also stops anyone holding your phone from searching your pictures.")
                        Card {
                            if (canLock) SwitchRow("Lock Mnemosyne", "Asks for your fingerprint, face or screen lock", settings.lock, onLock)
                            else Text("To use a lock, first set a screen lock in your phone's settings.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
                        }
                        Promise(Glyph.CHARGE, "The first read can take hours, so it waits for your charger. You can start it sooner.")
                    }
                }
            }
        }
        val next = when {
            step == 1 && access == Access.NONE -> "Allow"
            step == WELCOME_STEPS - 1 -> "Start"
            step == 2 && !hasModel -> "Not now"
            else -> "Next"
        }
        BigButton(next, Modifier.fillMaxWidth()) {
            when {
                step == 1 && access == Access.NONE -> onAllow()
                step == WELCOME_STEPS - 1 -> onDone()
                else -> onStep(step + 1)
            }
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.semantics { heading() }, color = LocalShades.current.text, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)

@Composable
private fun About(text: String) = Text(text, color = LocalShades.current.muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)

@Composable
private fun Promise(glyph: Glyph, text: String) {
    val shades = LocalShades.current
    Row(Modifier.fillMaxWidth().clip(CardShape).background(shades.surface).padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        GlyphIcon(glyph, shades.pop)
        Text(text, Modifier.weight(1f), color = shades.text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Choice(glyph: Glyph, title: String, about: String, on: Boolean, onClick: () -> Unit) {
    val shades = LocalShades.current
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(shades.surface).border(if (on) 2.dp else 1.dp, if (on) shades.main else shades.line, CardShape)
            .selectable(on, role = Role.RadioButton, onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GlyphIcon(glyph, if (on) shades.main else shades.muted, size = 28.dp)
        Column(Modifier.weight(1f)) {
            Text(title, color = shades.text, style = MaterialTheme.typography.titleMedium)
            Text(about, color = shades.muted, style = MaterialTheme.typography.bodyMedium)
        }
        if (on) GlyphIcon(Glyph.CHECK, shades.main, size = 22.dp)
    }
}
