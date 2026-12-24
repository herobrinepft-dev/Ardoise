package fr.ardoise.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

/**
 * Personal tasks ("Mes tâches"): things to do that are not in the École Directe homework
 * book (revise a chapter, bring the gym bag…). Stored only on this device, per profile.
 */
object Tasks {
    data class Task(
        val id: String,
        val title: String,
        val due: LocalDate,
        val subject: String,
        val done: Boolean,
        val important: Boolean,
        val createdAt: Long,
    )

    private val _list = MutableStateFlow<List<Task>>(emptyList())
    val list = _list.asStateFlow()
    private var loadedFor: String? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tasks" + Profiles.suffix(ctx), Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val sfx = Profiles.suffix(ctx)
        if (loadedFor == sfx) return
        loadedFor = sfx
        _list.value = runCatching {
            val arr = JSONArray(prefs(ctx).getString("items", "[]"))
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Task(
                    o.optString("id"), o.optString("t"), LocalDate.parse(o.optString("d")), o.optString("s"),
                    o.optBoolean("x"), o.optBoolean("i"), o.optLong("c"),
                )
            }
        }.getOrDefault(emptyList()).sortedWith(compareBy({ it.done }, { it.due }, { !it.important }))
    }

    private fun save(ctx: Context, items: List<Task>) {
        val sorted = items.sortedWith(compareBy({ it.done }, { it.due }, { !it.important }))
        _list.value = sorted
        val arr = JSONArray()
        sorted.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("t", it.title).put("d", it.due.toString()).put("s", it.subject)
                    .put("x", it.done).put("i", it.important).put("c", it.createdAt),
            )
        }
        prefs(ctx).edit().putString("items", arr.toString()).apply()
    }

    fun add(ctx: Context, title: String, due: LocalDate, subject: String, important: Boolean) {
        load(ctx)
        val t = title.trim().take(200)
        if (t.isEmpty()) return
        save(ctx, _list.value + Task(UUID.randomUUID().toString(), t, due, subject.trim().take(60), false, important, System.currentTimeMillis()))
    }

    fun update(ctx: Context, task: Task) {
        load(ctx)
        save(ctx, _list.value.map { if (it.id == task.id) task else it })
    }

    fun toggle(ctx: Context, id: String) {
        load(ctx)
        save(ctx, _list.value.map { if (it.id == id) it.copy(done = !it.done) else it })
    }

    fun remove(ctx: Context, id: String) {
        load(ctx)
        save(ctx, _list.value.filter { it.id != id })
    }

    /** Removes the tasks already done. */
    fun clearDone(ctx: Context) {
        load(ctx)
        save(ctx, _list.value.filter { !it.done })
    }

    fun pending(): List<Task> = _list.value.filter { !it.done }
}
