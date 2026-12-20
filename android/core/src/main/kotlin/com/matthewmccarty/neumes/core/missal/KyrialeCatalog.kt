package com.matthewmccarty.neumes.core.missal

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import com.matthewmccarty.neumes.core.ChantScore
import com.matthewmccarty.neumes.core.ContentJson
import com.matthewmccarty.neumes.core.ContentPayloadCodec
import com.matthewmccarty.neumes.core.ContentRepositoryException
import java.io.File

/**
 * The Kyriale's settings of the Ordinary, which search offers for each part of it (`kyrialeCatalog.ts`): every Kyrie,
 * Gloria, Credo, Sanctus, Agnus Dei and dismissal the book gives, the eighteen Masses, the Credos, the chants ad
 * libitum and the Mass for the dead, each named as the book numbers it ("Kyrie IV"). Both editions read one catalog.
 *
 * The catalog is read whole as it opens and its database closed; it may then be read from any thread.
 */
class KyrialeCatalog(databaseFile: File) {
    /** A setting of a part of the Ordinary. */
    data class Setting(
        val part: OrdinaryPart,
        /** The name of its Mass or of its trope, and the other Masses that sing it ("Cum jubilo · also of Mass X"). */
        val note: String?,
        /** Its chant, its incipit the setting's name. */
        val score: ChantScore,
    )

    private class Row(val part: OrdinaryPart, val note: String?, val payload: ByteArray)

    /** The rows in the catalog's order, their scores still compressed: a part's are read when it is asked for. */
    private val rows: List<Row>

    /** The parts it has settings for. */
    val parts: Set<OrdinaryPart>

    init {
        if (!databaseFile.isFile) throw ContentRepositoryException.DatabaseUnavailable("The bundled Kyriale is missing.")
        val connection = try {
            BundledSQLiteDriver().open(databaseFile.path, SQLITE_OPEN_READONLY)
        } catch (error: Exception) {
            throw ContentRepositoryException.DatabaseUnavailable(error.message ?: "SQLite could not open ${databaseFile.name}.")
        }
        try {
            val manifest = connection.prepare("SELECT value FROM meta WHERE key = 'manifest'").use {
                if (!it.step() || it.isNull(0)) throw ContentRepositoryException.InvalidContent("The Kyriale has no manifest.")
                ContentJson.parseObject(it.getText(0).toByteArray(), "The Kyriale's manifest")
            }
            val schema = with(ContentJson) { manifest.int("schema", "The Kyriale's manifest") }
            if (schema != SCHEMA) {
                throw ContentRepositoryException.InvalidContent("The Kyriale has schema $schema; this app reads $SCHEMA.")
            }
            rows = connection.prepare("SELECT part, note, score FROM settings ORDER BY position").use { statement ->
                val rows = ArrayList<Row>()
                while (statement.step()) {
                    val part = if (statement.isNull(0)) null else OrdinaryPart.fromRaw(statement.getText(0))
                    if (part == null || statement.isNull(2)) {
                        throw ContentRepositoryException.InvalidContent("A setting of the Kyriale is malformed.")
                    }
                    rows += Row(part, if (statement.isNull(1)) null else statement.getText(1), statement.getBlob(2))
                }
                rows
            }
            parts = rows.mapTo(LinkedHashSet()) { it.part }
        } finally {
            connection.close()
        }
    }

    /** The settings of a part, in the book's order. */
    fun settings(of: OrdinaryPart): List<Setting> = rows.filter { it.part == of }.map { row ->
        Setting(
            part = row.part,
            note = row.note,
            score = ContentJson.chantScore(
                ContentJson.parseObject(ContentPayloadCodec.decode(row.payload), "A setting of the Kyriale"),
            ),
        )
    }

    /** Every setting, part by part: for the notation validator. */
    fun allSettings(): List<Setting> = OrdinaryPart.entries.flatMap { settings(it) }

    companion object {
        /** The schema this reader knows. */
        const val SCHEMA = 1

        /** The catalog's name among the bundled resources, beside the Missals. */
        const val RESOURCE_NAME = "kyriale"
    }
}
