package fr.ardoise.app.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

/**
 * Sends a compact summary of the selected student's data to the paired Wear OS watch
 * through the Wearable Data Layer. The watch never logs in itself.
 */
object WearSync {
    const val PATH_SUMMARY = "/ardoise/summary"
    const val PATH_REFRESH = "/ardoise/refresh"
    const val PATH_HOMEWORK_DONE = "/ardoise/hwdone"

    fun buildSummary(repo: Repository, account: Account, student: Student): JSONObject {
        val o = JSONObject()
        o.put("updated", System.currentTimeMillis())
        o.put("student", student.firstName.lowercase().replaceFirstChar(Char::titlecase))
        o.put("class", student.className)
        o.put("palette", repo.settings.load().let { if (it.dynamicColor) -1 else it.accent })
        o.put("icon", AppIcons.current(repo.context))
        o.put("festive", Festive.run { refresh(repo.context); active.value })

        repo.cached("grades_${student.id}")?.let { GradesData.parse(it) }?.let { data ->
            val period = Averages.currentPeriod(data)
            if (period != null) {
                val subjects = Averages.buildSubjects(period, data.grades)
                o.put("period", period.name)
                (period.officialGeneral ?: Averages.generalOf(subjects))?.let { o.put("general", it) }
                (period.classGeneral ?: Averages.general(subjects.map { it.classAvg to it.coef }))?.let { o.put("classGeneral", it) }
                o.put("subjects", JSONArray().apply {
                    subjects.filter { it.shownAvg != null }.forEach { s ->
                        put(JSONObject().put("s", s.name).put("c", s.code).put("a", s.shownAvg).apply { s.classAvg?.let { put("k", it) } })
                    }
                })
            }
            val periodGrades = if (period == null || period.annual) data.grades else data.grades.filter { it.periodCode == period.code }
            o.put("grades", JSONArray().apply {
                periodGrades.sortedByDescending { it.date }.take(120).forEach { g ->
                    put(
                        JSONObject().put("s", g.subjectName).put("c", g.subjectCode).put("v", g.display).put("o", g.outOf)
                            .put("t", g.title).put("d", g.date?.toString() ?: "").put("q", g.coef).put("ty", g.type)
                            .put("sig", g.significant)
                            .apply {
                                g.on20?.let { put("n", it) }; g.classAvg?.let { put("k", it) }
                                g.classMin?.let { put("mi", it) }; g.classMax?.let { put("ma", it) }
                            }
                    )
                }
            })
        }

        repo.cached("hw_${student.id}")?.let { Homework.parseList(it) }?.let { list ->
            val details = mutableMapOf<Int, (Homework) -> Homework>()
            list.map { it.due }.distinct().forEach { d ->
                repo.cached("hwday_${student.id}_$d")?.let { details.putAll(Homework.parseDay(it)) }
            }
            o.put("homework", JSONArray().apply {
                list.filter { !it.due.isBefore(LocalDate.now()) }.take(15).forEach { h0 ->
                    val h = details[h0.id]?.invoke(h0) ?: h0
                    put(
                        JSONObject().put("id", h.id).put("s", h.subject).put("c", h.subjectCode).put("d", h.due.toString())
                            .put("t", AiContext.stripHtml(h.html).take(700))
                            .put("x", h.isTest).put("f", h.done)
                    )
                }
            })
        }

        val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val lessons = listOf(monday, monday.plusWeeks(1)).flatMap { m ->
            repo.cached("tt_${student.id}_$m")?.let { Lesson.parseList(it) }.orEmpty()
        }.filter { !it.start.toLocalDate().isBefore(LocalDate.now()) }.take(60)
        val friends = runCatching { Friends.active(repo.context) }.getOrDefault(emptyList())
        o.put("lessons", JSONArray().apply {
            lessons.forEach { l ->
                put(
                    JSONObject().put("s", l.subject).put("c", l.subjectCode).put("col", l.color)
                        .put("st", l.start.toString()).put("en", l.end.toString())
                        .put("r", l.room).put("p", l.teacher).put("x", l.cancelled)
                        .put("w", Friends.commonWith(l, friends).joinToString(", ") { it.name })
                )
            }
        })

        repo.cached("msg_${student.id}")?.let { MessageItem.parseList(it) }?.let { msgs ->
            o.put("unread", msgs.count { !it.read })
            o.put("messages", JSONArray().apply {
                msgs.take(10).forEach { m ->
                    put(JSONObject().put("f", m.from).put("s", m.subject).put("d", m.date?.toString() ?: "").put("r", m.read))
                }
            })
        }

        repo.cached("vs_${student.id}")?.let { SchoolLife.parse(it) }?.let { life ->
            o.put("absences", life.absences.size)
            o.put("unjustified", life.absences.count { !it.justified })
            o.put("delays", life.delays.size)
            o.put("sanctions", life.sanctions.count { !it.positive })
            o.put("events", JSONArray().apply {
                life.events.take(8).forEach { e ->
                    put(JSONObject().put("k", e.kind).put("d", e.display.ifBlank { e.date?.toString() ?: "" }).put("m", e.reason).put("j", e.justified))
                }
            })
        }
        o.put("parent", account.isParent)
        return o
    }

    suspend fun push(context: Context, repo: Repository, account: Account, student: Student) {
        runCatching {
            val req = PutDataMapRequest.create(PATH_SUMMARY).apply {
                dataMap.putString("json", buildSummary(repo, account, student).toString())
                dataMap.putLong("ts", System.currentTimeMillis())
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(req).await()
        }
    }

    /** Is at least one watch with the app paired? Cheap check to avoid useless work. */
    suspend fun hasWatch(context: Context): Boolean = runCatching {
        Wearable.getNodeClient(context).connectedNodes.await().isNotEmpty()
    }.getOrDefault(false)
}

/** Refresh requested from the watch: log in, reload everything, push the summary. */
class WearRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = Repository(applicationContext)
        val outcome = runCatching { repo.autoLogin() }.getOrNull()
        val account = (outcome as? LoginOutcome.LoggedIn)?.account ?: return Result.success()
        val student = account.students.getOrNull(repo.settings.selectedStudent) ?: account.students.firstOrNull()
            ?: return Result.success()
        if (!outcome.offline) {
            runCatching { repo.grades(student) }
            runCatching { repo.homework(student) }
            runCatching { repo.messages(student) }
            runCatching { repo.schoolLife(student) }
            val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            runCatching { repo.timetable(student, monday) }
            runCatching { repo.timetable(student, monday.plusWeeks(1)) }
        }
        WearSync.push(applicationContext, repo, account, student)
        return Result.success()
    }
}

/** Homework ticked on the watch: forward it to École Directe, then push the new state back. */
class WearHomeworkWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getInt("id", -1)
        val done = inputData.getBoolean("done", true)
        if (id < 0) return Result.success()
        val repo = Repository(applicationContext)
        val outcome = runCatching { repo.autoLogin() }.getOrNull() as? LoginOutcome.LoggedIn ?: return Result.retry()
        if (outcome.offline) return Result.retry()
        val account = outcome.account
        val student = account.students.getOrNull(repo.settings.selectedStudent) ?: account.students.firstOrNull()
            ?: return Result.success()
        return try {
            repo.setHomeworkDone(student, id, done)
            runCatching { repo.homework(student) }
            WearSync.push(applicationContext, repo, account, student)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}

class WearListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val wm = WorkManager.getInstance(applicationContext)
        when (event.path) {
            WearSync.PATH_REFRESH -> wm.enqueue(OneTimeWorkRequestBuilder<WearRefreshWorker>().build())
            WearSync.PATH_HOMEWORK_DONE -> {
                val json = runCatching { JSONObject(String(event.data, Charsets.UTF_8)) }.getOrNull() ?: return
                wm.enqueue(
                    OneTimeWorkRequestBuilder<WearHomeworkWorker>()
                        .setInputData(androidx.work.workDataOf("id" to json.optInt("id", -1), "done" to json.optBoolean("done", true)))
                        .build()
                )
            }
        }
    }
}
