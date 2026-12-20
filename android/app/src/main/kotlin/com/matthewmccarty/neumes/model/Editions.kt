package com.matthewmccarty.neumes.model

import android.content.Context
import android.os.Build
import com.matthewmccarty.neumes.core.OfficeTradition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The bundled editions, their shared catalog, the Missals and the Kyriale, as files SQLite can open. The APK carries
 * them as assets (see app/build.gradle.kts); each is copied into the app's files the first time it is wanted after an
 * install or update, and read from there. Copies of an earlier install are removed.
 */
class Editions(private val context: Context) {
    private val mutex = Mutex()

    /** A folder of its own for each install, so an update never reads the files of the one before. */
    private val directory: File by lazy {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        val root = File(context.noBackupFilesDir, "editions")
        val current = File(root, "$version-${info.lastUpdateTime}")
        root.listFiles()?.filter { it != current }?.forEach { it.deleteRecursively() }
        current
    }

    /** An edition of the Office, beside the shared catalog it reads. */
    suspend fun office(tradition: OfficeTradition): File = file("${tradition.bundledResourceName}.sqlite", alongside = CATALOG)

    suspend fun missal(tradition: OfficeTradition): File = file("${tradition.missalResourceName}.sqlite")

    suspend fun kyriale(): File = file("kyriale.sqlite")

    private suspend fun file(name: String, alongside: String? = null): File = withContext(Dispatchers.IO) {
        mutex.withLock {
            alongside?.let { copied(it) }
            copied(name)
        }
    }

    private fun copied(name: String): File {
        val target = File(directory, name)
        if (target.isFile) return target
        directory.mkdirs()
        val partial = File(directory, "$name.partial")
        context.assets.open(name).use { input ->
            partial.outputStream().use { output -> input.copyTo(output, bufferSize = 256 * 1024) }
        }
        if (!partial.renameTo(target)) throw IOException("The bundled $name could not be made ready.")
        return target
    }

    private companion object {
        const val CATALOG = "office-resources.sqlite"
    }
}
