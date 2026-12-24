package fr.ardoise.app.wear

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime

const val PATH_SUMMARY = "/ardoise/summary"
const val PATH_REFRESH = "/ardoise/refresh"
const val PATH_HOMEWORK_DONE = "/ardoise/hwdone"

data class WGrade(
    val subject: String, val code: String, val value: String, val outOf: Double, val on20: Double?,
    val title: String, val date: LocalDate?, val classAvg: Double?, val coef: Double, val type: String,
    val min: Double?, val max: Double?, val significant: Boolean,
)
data class WSubject(val name: String, val code: String, val avg: Double, val classAvg: Double?)
data class WHomework(val id: Int, val subject: String, val code: String, val due: LocalDate, val text: String, val test: Boolean, val done: Boolean)
data class WLesson(val subject: String, val code: String, val color: String, val start: LocalDateTime, val end: LocalDateTime, val room: String, val teacher: String, val cancelled: Boolean, val with: String = "")
data class WMessage(val from: String, val subject: String, val date: LocalDateTime?, val read: Boolean)
data class WEvent(val kind: String, val date: String, val reason: String, val justified: Boolean)

data class Summary(
    val updated: Long,
    val student: String,
    val className: String,
    val period: String,
    val general: Double?,
    val classGeneral: Double?,
    val subjects: List<WSubject>,
    val grades: List<WGrade>,
    val homework: List<WHomework>,
    val lessons: List<WLesson>,
    val messages: List<WMessage>,
    val unread: Int,
    val absences: Int,
    val unjustified: Int,
    val delays: Int,
    val sanctions: Int,
    val events: List<WEvent>,
    val palette: Int = 0,
    val icon: Int = 0,
    /** Christmas edition enabled on the phone. */
    val festive: Boolean = false,
) {
    /** The lesson running now, or the next one. */
    fun nextLesson(now: LocalDateTime = LocalDateTime.now()): WLesson? =
        lessons.filter { !it.cancelled }.firstOrNull { it.end.isAfter(now) }

    val todo: List<WHomework> get() = homework.filter { !it.done && !it.due.isBefore(LocalDate.now()) }

    companion object {
        private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
        private fun JSONObject.d(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null
        private fun date(s: String) = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
        private fun dt(s: String) = runCatching { LocalDateTime.parse(s.replace(' ', 'T').take(19)) }.getOrNull()

        fun parse(json: String): Summary? = runCatching {
            val o = JSONObject(json)
            Summary(
                updated = o.optLong("updated"),
                student = o.optString("student"),
                palette = o.optInt("palette", 0),
                icon = o.optInt("icon", 0),
                festive = o.optBoolean("festive", false),
                className = o.optString("class"),
                period = o.optString("period"),
                general = o.d("general"),
                classGeneral = o.d("classGeneral"),
                subjects = o.optJSONArray("subjects").objs().map { WSubject(it.optString("s"), it.optString("c"), it.optDouble("a"), it.d("k")) },
                grades = o.optJSONArray("grades").objs().map {
                    WGrade(
                        it.optString("s"), it.optString("c"), it.optString("v"), it.optDouble("o", 20.0), it.d("n"),
                        it.optString("t"), date(it.optString("d")), it.d("k"), it.optDouble("q", 1.0), it.optString("ty"),
                        it.d("mi"), it.d("ma"), it.optBoolean("sig", true),
                    )
                },
                homework = o.optJSONArray("homework").objs().mapNotNull {
                    WHomework(it.optInt("id"), it.optString("s"), it.optString("c"), date(it.optString("d")) ?: return@mapNotNull null, it.optString("t"), it.optBoolean("x"), it.optBoolean("f"))
                },
                lessons = o.optJSONArray("lessons").objs().mapNotNull {
                    WLesson(
                        it.optString("s"), it.optString("c"), it.optString("col"),
                        dt(it.optString("st")) ?: return@mapNotNull null, dt(it.optString("en")) ?: return@mapNotNull null,
                        it.optString("r"), it.optString("p"), it.optBoolean("x"), it.optString("w"),
                    )
                }.sortedBy { it.start },
                messages = o.optJSONArray("messages").objs().map { WMessage(it.optString("f"), it.optString("s"), dt(it.optString("d")), it.optBoolean("r")) },
                unread = o.optInt("unread"),
                absences = o.optInt("absences"),
                unjustified = o.optInt("unjustified"),
                delays = o.optInt("delays"),
                sanctions = o.optInt("sanctions"),
                events = o.optJSONArray("events").objs().map { WEvent(it.optString("k"), it.optString("d"), it.optString("m"), it.optBoolean("j")) },
            )
        }.getOrNull()
    }
}

/** Keeps the latest summary received from the phone (persisted for offline use). */
object SummaryStore {
    private val _summary = MutableStateFlow<Summary?>(null)
    val summary: StateFlow<Summary?> = _summary

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("summary", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (_summary.value == null) prefs(ctx).getString("json", null)?.let { _summary.value = Summary.parse(it) }
    }

    fun save(ctx: Context, json: String) {
        val s = Summary.parse(json) ?: return
        prefs(ctx).edit().putString("json", json).apply()
        _summary.value = s
        refreshSurfaces(ctx)
        applyIcon(ctx, s.icon)
    }

    /** Mirrors the launcher icon chosen on the phone (activity-aliases IconN). */
    private fun applyIcon(ctx: Context, index: Int) {
        val p = prefs(ctx)
        if (p.getInt("icon", 0) == index || index !in 0..15) return
        val pm = ctx.packageManager
        runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(ctx.packageName, "fr.ardoise.app.wear.Icon$index"),
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP,
            )
            (0..15).filter { it != index }.forEach {
                pm.setComponentEnabledSetting(
                    ComponentName(ctx.packageName, "fr.ardoise.app.wear.Icon$it"),
                    if (it == 0) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    android.content.pm.PackageManager.DONT_KILL_APP,
                )
            }
            p.edit().putInt("icon", index).apply()
        }
    }

    /** Tile and watch-face complications re-read the summary. */
    fun refreshSurfaces(ctx: Context) {
        runCatching { TileService.getUpdater(ctx).requestUpdate(ArdoiseTileService::class.java) }
        listOf(AverageComplicationService::class.java, NextLessonComplicationService::class.java).forEach { cls ->
            runCatching { ComplicationDataSourceUpdateRequester.create(ctx, ComponentName(ctx, cls)).requestUpdateAll() }
        }
    }

    /** Reads the current data item directly (used at launch). */
    suspend fun fetch(ctx: Context) {
        runCatching {
            val items = Wearable.getDataClient(ctx).getDataItems(Uri.parse("wear://*$PATH_SUMMARY")).await()
            items.forEach { item ->
                DataMapItem.fromDataItem(item).dataMap.getString("json")?.let { save(ctx, it) }
            }
            items.release()
        }
    }

    private suspend fun sendToPhone(ctx: Context, path: String, data: ByteArray): Boolean = runCatching {
        val nodes = Wearable.getNodeClient(ctx).connectedNodes.await()
        nodes.forEach { Wearable.getMessageClient(ctx).sendMessage(it.id, path, data).await() }
        nodes.isNotEmpty()
    }.getOrDefault(false)

    /** Asks the phone to reload everything from École Directe. Returns false when no phone is reachable. */
    suspend fun requestRefresh(ctx: Context): Boolean = sendToPhone(ctx, PATH_REFRESH, ByteArray(0))

    /** Optimistically ticks a homework and asks the phone to sync it with École Directe. */
    suspend fun setHomeworkDone(ctx: Context, id: Int, done: Boolean): Boolean {
        _summary.update { s -> s?.copy(homework = s.homework.map { if (it.id == id) it.copy(done = done) else it }) }
        val ok = sendToPhone(ctx, PATH_HOMEWORK_DONE, JSONObject().put("id", id).put("done", done).toString().toByteArray())
        if (!ok) _summary.update { s -> s?.copy(homework = s.homework.map { if (it.id == id) it.copy(done = !done) else it }) }
        return ok
    }

    fun onDataChanged(ctx: Context, events: DataEventBuffer) {
        events.forEach { e ->
            if (e.dataItem.uri.path == PATH_SUMMARY) {
                DataMapItem.fromDataItem(e.dataItem).dataMap.getString("json")?.let { save(ctx, it) }
            }
        }
    }
}

class SummaryListenerService : WearableListenerService() {
    override fun onDataChanged(dataEvents: DataEventBuffer) {
        SummaryStore.onDataChanged(applicationContext, dataEvents)
    }
}
