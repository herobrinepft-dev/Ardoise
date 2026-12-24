package fr.ardoise.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Canteen cards (and any other school badge with a barcode: CDI, bus, gym…), kept only on this
 * device, per profile. The card École Directe shares (CANTINE_BARCODE module) is added on its own.
 */
object CanteenCards {
    enum class Format(val label: String, val zxing: BarcodeFormat, val hint: String) {
        CODE_128("Code 128", BarcodeFormat.CODE_128, "Le plus courant sur les cartes de self"),
        CODE_39("Code 39", BarcodeFormat.CODE_39, "Chiffres, majuscules et quelques symboles"),
        EAN_13("EAN-13", BarcodeFormat.EAN_13, "12 ou 13 chiffres"),
        QR("QR code", BarcodeFormat.QR_CODE, "Carré, pour les cartes récentes"),
        ;

        val is2D get() = this == QR

        companion object {
            fun of(f: BarcodeFormat): Format? = entries.firstOrNull { it.zxing == f }
                ?: when (f) { BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.ITF, BarcodeFormat.CODABAR, BarcodeFormat.CODE_93 -> CODE_128; else -> null }
        }
    }

    data class Card(
        val id: String,
        val name: String,
        val number: String,
        val format: Format,
        val color: Int,
        val holder: String = "",
        val note: String = "",
        val balance: String = "",
        val favorite: Boolean = false,
        /** Number that came from École Directe (the card is then kept in sync, not deletable for good). */
        val fromSchool: Boolean = false,
        val createdAt: Long = System.currentTimeMillis(),
    )

    /** Card colours (index stored), from classic school tones to bright ones. */
    val Colors: List<Long> = listOf(
        0xFF4F46E5, 0xFF0EA5E9, 0xFF10B981, 0xFFF59E0B, 0xFFEF4444, 0xFFEC4899, 0xFF8B5CF6, 0xFF14B8A6, 0xFF334155, 0xFFB45309,
    )

    private val _list = MutableStateFlow<List<Card>>(emptyList())
    val list = _list.asStateFlow()
    private var loadedFor: String? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("canteen" + Profiles.suffix(ctx), Context.MODE_PRIVATE)

    private fun sorted(items: List<Card>) = items.sortedWith(compareBy({ !it.favorite }, { it.createdAt }))

    fun load(ctx: Context) {
        val sfx = Profiles.suffix(ctx)
        if (loadedFor == sfx) return
        loadedFor = sfx
        _list.value = runCatching {
            JSONArray(prefs(ctx).getString("cards", "[]")).objects().map { o ->
                Card(
                    id = o.optString("id"), name = o.optString("n"), number = o.optString("v"),
                    format = runCatching { Format.valueOf(o.optString("f")) }.getOrDefault(Format.CODE_128),
                    color = o.optInt("c"), holder = o.optString("h"), note = o.optString("o"), balance = o.optString("b"),
                    favorite = o.optBoolean("fav"), fromSchool = o.optBoolean("ed"), createdAt = o.optLong("t"),
                )
            }
        }.getOrDefault(emptyList()).let(::sorted)
    }

    private fun save(ctx: Context, items: List<Card>) {
        val s = sorted(items)
        _list.value = s
        val arr = JSONArray()
        s.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("n", it.name).put("v", it.number).put("f", it.format.name).put("c", it.color)
                    .put("h", it.holder).put("o", it.note).put("b", it.balance).put("fav", it.favorite).put("ed", it.fromSchool).put("t", it.createdAt),
            )
        }
        prefs(ctx).edit().putString("cards", arr.toString()).apply()
    }

    fun find(id: String) = _list.value.firstOrNull { it.id == id }

    fun upsert(ctx: Context, card: Card) {
        load(ctx)
        val clean = card.copy(name = card.name.trim().take(40).ifBlank { "Carte de cantine" }, number = card.number.trim().take(120),
            holder = card.holder.trim().take(60), note = card.note.trim().take(200), balance = card.balance.trim().take(20))
        var items = _list.value.filter { it.id != clean.id } + clean
        if (clean.favorite) items = items.map { if (it.id != clean.id) it.copy(favorite = false) else it }
        save(ctx, items)
    }

    fun remove(ctx: Context, id: String) {
        load(ctx)
        val card = find(id) ?: return
        // Remember a removed school card so it is not added back at the next sync.
        if (card.fromSchool) prefs(ctx).edit().putStringSet("dismissed", dismissed(ctx) + card.number).apply()
        save(ctx, _list.value.filter { it.id != id })
    }

    fun setFavorite(ctx: Context, id: String) {
        load(ctx)
        save(ctx, _list.value.map { it.copy(favorite = it.id == id && !it.favorite) })
    }

    private fun dismissed(ctx: Context) = prefs(ctx).getStringSet("dismissed", emptySet()).orEmpty()

    /** Adds the canteen card École Directe shares for this student, once. */
    fun syncSchoolBadge(ctx: Context, student: Student) {
        load(ctx)
        val number = student.badge.trim()
        if (number.isEmpty() || number in dismissed(ctx) || _list.value.any { it.number == number }) return
        upsert(
            ctx,
            Card(
                UUID.randomUUID().toString(), "Carte de cantine", number, Format.CODE_128, 0,
                holder = student.fullName, note = "Ajoutée depuis École Directe", favorite = _list.value.none { it.favorite }, fromSchool = true,
            ),
        )
    }

    fun newId() = UUID.randomUUID().toString()

    // ---------- Barcodes ----------

    /** Why a number cannot be drawn in this format, or null when it is fine. */
    fun problem(number: String, format: Format): String? {
        val n = number.trim()
        if (n.isEmpty()) return "Indique le numéro de la carte."
        val rule = when (format) {
            Format.EAN_13 -> if (!n.all(Char::isDigit) || n.length !in 12..13) "Un code EAN-13 contient 12 ou 13 chiffres." else null
            Format.CODE_39 -> if (!n.uppercase().all { (it.isLetterOrDigit() && it.code < 128) || it in " -.$/+%" }) "Le Code 39 n'accepte que chiffres, lettres sans accent et - . $ / + %." else null
            Format.CODE_128 -> if (n.any { it.code !in 32..126 }) "Le Code 128 n'accepte pas les accents ni les emojis." else null
            Format.QR -> null
        }
        if (rule != null) return rule
        return if (runCatching { encode(n, format, 400, 200) }.isSuccess) null else "Ce numéro ne peut pas être dessiné en ${format.label}."
    }

    /** Draws the barcode in black on white, sized to the requested pixels (no quiet-zone tricks needed by readers). */
    fun encode(number: String, format: Format, width: Int, height: Int): Bitmap {
        val value = if (format == Format.CODE_39) number.trim().uppercase() else number.trim()
        val hints = mapOf(EncodeHintType.MARGIN to if (format.is2D) 1 else 8, EncodeHintType.CHARACTER_SET to "UTF-8")
        val m = MultiFormatWriter().encode(value, format.zxing, width, height, hints)
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) {
            val row = y * m.width
            for (x in 0 until m.width) px[row + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        }
        return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
    }

    data class Scan(val number: String, val format: Format)

    /** Reads a barcode from a photo of the card (no camera permission needed: the photo picker is used). */
    fun decode(bitmap: Bitmap): Scan? {
        // Large photos are scaled down: readers work better and faster around 1600 px.
        val scale = (1600f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(
                BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8,
                BarcodeFormat.UPC_A, BarcodeFormat.ITF, BarcodeFormat.CODABAR, BarcodeFormat.QR_CODE,
            ),
        )
        val reader = MultiFormatReader()
        fun read(b: Bitmap) = runCatching {
            val px = IntArray(b.width * b.height)
            b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
            reader.decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))), hints)
        }.getOrNull()
        // Photos of a card held upright: try turned by a quarter too.
        val rotated by lazy { Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(90f) }, true) }
        val result = read(bmp) ?: read(rotated) ?: return null
        return Scan(result.text, Format.of(result.barcodeFormat) ?: Format.CODE_128)
    }
}
