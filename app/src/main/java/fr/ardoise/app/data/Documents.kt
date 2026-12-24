package fr.ardoise.app.data

import org.json.JSONObject
import java.time.LocalDate

/** Sections of the École Directe « Documents » page (keys of the API response). */
enum class DocCategory(val key: String, val label: String, val emoji: String) {
    BULLETIN("notes", "Bulletins", "📊"),
    VIE_SCOLAIRE("viescolaire", "Vie scolaire", "🏫"),
    ADMIN("administratifs", "Documents administratifs", "📁"),
    INSCRIPTION("inscriptions", "Inscriptions", "📝"),
    ENTREPRISE("entreprises", "Stages et entreprises", "💼"),
    FACTURE("factures", "Factures", "🧾"),
}

data class SchoolDoc(
    val id: Int,
    val title: String,
    val date: LocalDate?,
    /** École Directe file type, sent back when downloading (« Note », « Doc »…). */
    val type: String,
    val category: DocCategory,
    /** School year, e.g. « 2025-2026 ». */
    val year: String,
    /** True for a previous school year (served from the archives). */
    val archive: Boolean,
    val studentId: Int,
    val signatureRequested: Boolean,
) {
    val key get() = "$studentId|$year|${category.key}|$id"
}

object SchoolDocs {
    fun parse(root: JSONObject, year: String, archive: Boolean, studentId: Int): List<SchoolDoc> {
        val d = root.optJSONObject("data") ?: return emptyList()
        return DocCategory.entries.flatMap { c ->
            d.optJSONArray(c.key).objects().mapNotNull { o ->
                val id = o.optInt("id", -1)
                if (id < 0) return@mapNotNull null
                // Family accounts get every child's documents: keep the selected one's (0 = whole family).
                val owner = o.optInt("idEleve", 0)
                if (owner != 0 && owner != studentId) return@mapNotNull null
                SchoolDoc(
                    id = id,
                    title = o.str("libelle").trim().ifBlank { c.label },
                    date = runCatching { LocalDate.parse(o.str("date").take(10)) }.getOrNull(),
                    type = o.str("type").ifBlank { if (c == DocCategory.BULLETIN) "Note" else "Doc" },
                    category = c,
                    year = year,
                    archive = archive,
                    studentId = studentId,
                    signatureRequested = o.optBoolean("signatureDemandee"),
                )
            }
        }.sortedWith(compareBy<SchoolDoc> { it.category.ordinal }.thenByDescending { it.date ?: LocalDate.MIN })
    }

    /** The current school year followed by the previous ones, most recent first. */
    fun years(current: String, past: Int = 5): List<String> {
        val start = current.substringBefore('-').toIntOrNull() ?: return listOf(current)
        return listOf(current) + (1..past).map { "${start - it}-${start - it + 1}" }
    }

    /** File kind from its first bytes (École Directe does not always say). */
    fun mime(bytes: ByteArray): String = when {
        bytes.size >= 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'D'.code.toByte() -> "application/pdf"
        bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "image/png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "image/jpeg"
        else -> "application/octet-stream"
    }

    fun extension(mime: String) = when (mime) {
        "application/pdf" -> "pdf"; "image/png" -> "png"; "image/jpeg" -> "jpg"; else -> "bin"
    }
}
