package io.github.itzaeksia.mnemosyne

import android.app.Application
import io.github.itzaeksia.mnemosyne.data.IndexHolder
import io.github.itzaeksia.mnemosyne.data.SettingsStore
import io.github.itzaeksia.mnemosyne.gallery.Gallery
import io.github.itzaeksia.mnemosyne.model.Finder
import io.github.itzaeksia.mnemosyne.model.ModelStore
import io.github.itzaeksia.mnemosyne.scan.Scanner
import io.github.itzaeksia.mnemosyne.security.AndroidKeystoreKeyWrapper
import io.github.itzaeksia.mnemosyne.security.DatabaseKeyStore
import java.io.File

/** Everything that outlives a screen. */
class MnemosyneApp : Application() {
    val settings by lazy { SettingsStore(this) }
    val holder by lazy { IndexHolder(this, DatabaseKeyStore(File(noBackupFilesDir, "keys"), AndroidKeystoreKeyWrapper("mnemosyne.master.v1"))) }
    val gallery by lazy { Gallery(this) }
    val models by lazy { ModelStore(this) }
    val scanner by lazy { Scanner(this, holder, gallery, settings, models) }
    val finder by lazy { Finder(holder, models) }
}
