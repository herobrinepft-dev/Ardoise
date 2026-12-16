package fr.ardoise.app.wear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun text(s: String): ComplicationText = PlainComplicationText.Builder(s).build()

private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
    ctx, 0, Intent(ctx, WearActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

private fun image(ctx: Context, res: Int) = MonochromaticImage.Builder(Icon.createWithResource(ctx, res)).build()

private fun fmt(v: Double): String = String.format(Locale.FRANCE, "%.1f", v).removeSuffix(",0")

/** General average, as a gauge (out of 20) or short text. */
class AverageComplicationService : SuspendingComplicationDataSourceService() {

    private fun build(type: ComplicationType, avg: Double?): ComplicationData {
        if (avg == null) return NoDataComplicationData()
        val desc = text("Moyenne générale ${fmt(avg)} sur 20")
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(avg.toFloat().coerceIn(0f, 20f), 0f, 20f, desc)
                .setText(text(fmt(avg)))
                .setTitle(text("Moy."))
                .setMonochromaticImage(image(this, R.drawable.ic_cplx_grade))
                .setTapAction(openApp(this))
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text(fmt(avg)), desc)
                .setTitle(text("Moy."))
                .setMonochromaticImage(image(this, R.drawable.ic_cplx_grade))
                .setTapAction(openApp(this))
                .build()
            else -> NoDataComplicationData()
        }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData = build(type, 15.4)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        SummaryStore.load(applicationContext)
        return build(request.complicationType, SummaryStore.summary.value?.general)
    }
}

/** The next (or current) lesson. */
class NextLessonComplicationService : SuspendingComplicationDataSourceService() {
    private val hm = DateTimeFormatter.ofPattern("HH:mm")

    private fun build(type: ComplicationType, lesson: WLesson?): ComplicationData {
        if (lesson == null) {
            return when (type) {
                ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text("—"), text("Aucun cours à venir"))
                    .setTitle(text("Cours")).setTapAction(openApp(this)).build()
                ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(text("Aucun cours à venir"), text("Aucun cours à venir"))
                    .setTapAction(openApp(this)).build()
                else -> NoDataComplicationData()
            }
        }
        val now = LocalDateTime.now()
        val live = !now.isBefore(lesson.start)
        val subject = lesson.subject.lowercase().replaceFirstChar { it.titlecase(Locale.FRANCE) }
        val short = subject.take(5).uppercase(Locale.FRANCE)
        val day = when (lesson.start.toLocalDate()) {
            LocalDate.now() -> ""
            LocalDate.now().plusDays(1) -> "Demain "
            else -> lesson.start.format(DateTimeFormatter.ofPattern("EEE ", Locale.FRANCE))
        }
        val desc = text("$subject à ${lesson.start.format(hm)}${if (lesson.room.isNotBlank()) ", salle ${lesson.room}" else ""}")
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text(if (live) "→${lesson.end.format(hm)}" else lesson.start.format(hm)), desc,
            )
                .setTitle(text(short))
                .setMonochromaticImage(image(this, R.drawable.ic_cplx_lesson))
                .setTapAction(openApp(this))
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text(
                    if (live) "$subject jusqu'à ${lesson.end.format(hm)}"
                    else "$day${lesson.start.format(hm)} · $subject"
                ),
                desc,
            )
                .setTitle(text(if (lesson.room.isNotBlank()) "Salle ${lesson.room}" else "Prochain cours"))
                .setMonochromaticImage(image(this, R.drawable.ic_cplx_lesson))
                .setTapAction(openApp(this))
                .build()
            else -> NoDataComplicationData()
        }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData = build(
        type,
        WLesson("Mathématiques", "MATHS", "", LocalDateTime.now().withHour(10).withMinute(0), LocalDateTime.now().withHour(10).withMinute(55), "A101", "", false),
    )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData {
        SummaryStore.load(applicationContext)
        return build(request.complicationType, SummaryStore.summary.value?.nextLesson())
    }
}
