package fr.ardoise.app.wear

import androidx.concurrent.futures.ResolvableFuture
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.CircularProgressIndicator
import androidx.wear.protolayout.material.ProgressIndicatorColors
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.EdgeContentLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Glanceable tile: average as an arc around the screen, next lesson and homework in the middle. */
class ArdoiseTileService : TileService() {

    private val primary = 0xFFB4B4FF.toInt()
    private val track = 0xFF2A2848.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val muted = 0xFFC4C2E0.toInt()

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        SummaryStore.load(applicationContext)
        val s = SummaryStore.summary.value
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion("2")
            .setFreshnessIntervalMillis(10 * 60 * 1000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(requestParams.deviceConfiguration, s)))
            .build()
        return ResolvableFuture.create<TileBuilders.Tile>().also { it.set(tile) }
    }

    @Deprecated("Kept for older tile renderers")
    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        ResolvableFuture.create<ResourceBuilders.Resources>().also {
            it.set(ResourceBuilders.Resources.Builder().setVersion("2").build())
        }

    private fun text(s: String, typo: Int, color: Int = white, lines: Int = 1) =
        Text.Builder(this, s).setTypography(typo).setColor(argb(color)).setMaxLines(lines).build()

    private fun spacer(h: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(h)).build()

    private fun fmt(v: Double?): String =
        if (v == null) "—" else String.format(Locale.FRANCE, "%.2f", v).trimEnd('0').trimEnd(',')

    private fun layout(device: DeviceParameters, s: Summary?): LayoutElementBuilders.LayoutElement {
        val open = ModifiersBuilders.Clickable.Builder()
            .setId("open")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(packageName)
                        .setClassName(WearActivity::class.java.name)
                        .build()
                ).build()
            ).build()

        val hm = DateTimeFormatter.ofPattern("HH:mm")
        val content = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        if (s == null) {
            content.addContent(text("Ouvrez Ardoise", Typography.TYPOGRAPHY_TITLE3))
            content.addContent(text("sur votre téléphone", Typography.TYPOGRAPHY_CAPTION1, muted))
        } else {
            val now = LocalDateTime.now()
            val next = s.nextLesson(now)
            if (next != null) {
                val label = when {
                    !now.isBefore(next.start) -> "EN COURS · ${next.end.format(hm)}"
                    next.start.toLocalDate() == LocalDate.now() -> {
                        val min = java.time.Duration.between(now, next.start).toMinutes()
                        if (min < 60) "DANS $min MIN" else "À ${next.start.format(hm)}"
                    }
                    next.start.toLocalDate() == LocalDate.now().plusDays(1) -> "DEMAIN · ${next.start.format(hm)}"
                    else -> next.start.format(DateTimeFormatter.ofPattern("EEE d · HH:mm", Locale.FRANCE)).uppercase(Locale.FRANCE)
                }
                content.addContent(text(label, Typography.TYPOGRAPHY_CAPTION2, primary))
                content.addContent(text(next.subject.lowercase().replaceFirstChar { it.titlecase(Locale.FRANCE) }, Typography.TYPOGRAPHY_TITLE3, white, 2))
                if (next.room.isNotBlank()) content.addContent(text("Salle ${next.room}", Typography.TYPOGRAPHY_CAPTION2, muted))
            } else {
                content.addContent(text("Pas de cours à venir", Typography.TYPOGRAPHY_BODY1))
            }
            content.addContent(spacer(4f))
            val todo = s.todo.size
            content.addContent(
                text(
                    if (todo == 0) "Devoirs : tout est fait" else "$todo devoir${if (todo > 1) "s" else ""} à faire",
                    Typography.TYPOGRAPHY_CAPTION1, if (todo == 0) 0xFF7DE3C8.toInt() else 0xFFFFC266.toInt(),
                )
            )
        }

        val progress = ((s?.general ?: 0.0) / 20.0).toFloat().coerceIn(0f, 1f)
        val layout = EdgeContentLayout.Builder(device)
            .setResponsiveContentInsetEnabled(true)
            .setEdgeContent(
                CircularProgressIndicator.Builder()
                    .setProgress(progress)
                    .setCircularProgressIndicatorColors(ProgressIndicatorColors(argb(primary), argb(track)))
                    .build()
            )
            .setPrimaryLabelTextContent(text(if (s?.general != null) "Moy. ${fmt(s.general)}" else "Ardoise", Typography.TYPOGRAPHY_CAPTION1, primary))
            .setContent(content.build())
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(open).build())
            .addContent(layout)
            .build()
    }
}
