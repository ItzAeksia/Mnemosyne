package io.github.itzaeksia.mnemosyne.model

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import io.github.itzaeksia.mnemosyne.core.MeaningModel
import io.github.itzaeksia.mnemosyne.core.ModelKind
import io.github.itzaeksia.mnemosyne.core.Models
import io.github.itzaeksia.mnemosyne.core.Part
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

sealed interface Arrival {
    class Added(val kind: ModelKind) : Arrival
    /** It's a real model, but this phone can't run it properly. */
    class WrongPhone(val kind: ModelKind) : Arrival
    data object NotAModel : Arrival
    data object Incomplete : Arrival
    data object NoRoom : Arrival
}

/** Keeps the models people have downloaded. Each comes as one file, holding the parts it's made of. */
class ModelStore(private val context: Context) {
    private val folder = File(context.noBackupFilesDir, "models")
    private val rough = File(folder, "arriving")

    fun file(kind: ModelKind, part: Part) = File(folder, "${kind.id}-$part")
    fun has(kind: ModelKind) = kind.files.all { file(kind, it.part).exists() }
    fun canRun(kind: ModelKind) = !kind.armOnly || Build.SUPPORTED_ABIS.firstOrNull().orEmpty().startsWith("arm")

    /** The model with this name, if it's here and ready to use. */
    fun ready(id: String?): ModelKind? = Models.named(id)?.takeIf { has(it) && canRun(it) }

    /** Phones with little memory do one thing at a time, which is slower but doesn't get the app closed. */
    val tight: Boolean by lazy {
        val memory = ActivityManager.MemoryInfo()
        val manager = context.getSystemService(ActivityManager::class.java)
        manager.getMemoryInfo(memory)
        manager.isLowRamDevice || memory.totalMem < 4_500_000_000
    }

    fun open(kind: ModelKind) = MeaningModel(kind, if (tight) 2 else 4) { file(kind, it) }

    fun forget(kind: ModelKind) = kind.files.forEach { file(kind, it.part).delete() }

    /**
     * Copies a downloaded model in. Every part is checked against the code it's known by, so a broken download or
     * a changed file is never used, whatever it's called. Nothing already here is touched until it's all right.
     */
    fun bringIn(uri: Uri, say: (Float) -> Unit = {}): Arrival {
        rough.deleteRecursively()
        rough.mkdirs()
        var kind: ModelKind? = null
        val arrived = mutableSetOf<Part>()
        try {
            val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            if (size > 0 && folder.usableSpace < size + SPARE) return Arrival.NoRoom
            val stream = context.contentResolver.openInputStream(uri) ?: return Arrival.NotAModel
            ZipInputStream(stream.buffered(1 shl 16)).use { zip ->
                var copied = 0L
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val owner = Models.all.firstOrNull { k -> k.files.any { "${k.id}-${it.part}" == entry.name } } ?: continue
                    if (!canRun(owner)) return Arrival.WrongPhone(owner)
                    if (kind != null && kind != owner) return Arrival.Incomplete
                    kind = owner
                    val wanted = owner.files.first { "${owner.id}-${it.part}" == entry.name }
                    val hash = MessageDigest.getInstance("SHA-256")
                    File(rough, entry.name).outputStream().use { out ->
                        val buffer = ByteArray(1 shl 18)
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            hash.update(buffer, 0, n)
                            out.write(buffer, 0, n)
                            copied += n
                            if (size > 0) say((copied / size.toFloat()).coerceAtMost(1f))
                        }
                    }
                    if (hash.digest().joinToString("") { "%02x".format(it) } != wanted.sha256) return Arrival.Incomplete
                    arrived += wanted.part
                }
            }
            val whole = kind ?: return Arrival.NotAModel
            if (whole.files.any { it.part !in arrived }) return Arrival.Incomplete
            for (part in arrived) {
                val to = file(whole, part)
                to.delete()
                if (!File(rough, "${whole.id}-$part").renameTo(to)) return Arrival.NoRoom
            }
            return Arrival.Added(whole)
        } catch (e: ZipException) {
            return if (kind == null) Arrival.NotAModel else Arrival.Incomplete
        } catch (e: java.io.EOFException) {
            return Arrival.Incomplete
        } catch (e: IOException) {
            return if (folder.usableSpace < SPARE) Arrival.NoRoom else Arrival.Incomplete
        } catch (e: SecurityException) {
            return Arrival.NotAModel
        } finally {
            rough.deleteRecursively()
        }
    }

    companion object {
        private const val SPARE = 50_000_000L

        fun link(kind: ModelKind) = "https://github.com/ItzAeksia/Mnemosyne/releases/download/models-1/Mnemosyne-${kind.name}.model"
    }
}
