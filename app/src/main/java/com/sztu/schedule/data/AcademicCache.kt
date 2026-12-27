package com.sztu.schedule.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executors

/** 成绩、考试按查询类型、学期长期保留。出现新一轮交互式教务登录时清空。仅由下方串行队列读写。 */
internal class AcademicCache(
    private val directory: File,
    private val seal: (String) -> String? = SecretStore::seal,
    private val open: (String) -> String? = SecretStore::open,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val memory = LinkedHashMap<String, String>(16, 0.75f, true)
    private fun key(kind: String, term: String): String {
        require(kind == "exams" || kind == "grades")
        require(term.isEmpty() || TERM.matches(term))
        return kind + "-" + term.ifEmpty { "default" }
    }

    private fun remember(key: String, raw: String) {
        memory[key] = raw
        if (memory.size > 16) memory.remove(memory.keys.first())
    }

    fun get(kind: String, term: String): JSONObject? {
        val key = key(kind,term)
        val file = File(directory,key)
        val raw = memory[key] ?: runCatching {
            if (!file.isFile || file.length() > 4_000_000L) return null
            open(file.readText())
        }.getOrNull() ?: return null
        val record = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (record.optString("key") != key || record.optLong("at") <= 0L) return null
        val data = record.optJSONObject("data") ?: return null
        if (data.optJSONArray(kind) == null || data.optJSONArray("terms") == null ||
            data.optBoolean("incomplete") || data.has("error") || data.optBoolean("cancelled")) return null
        remember(key,raw)
        return data.put("updatedAt",record.getLong("at")).put("cached",true)
    }

    fun put(kind: String, term: String, payload: JSONObject, at: Long = now()): Boolean {
        if (payload.optJSONArray(kind) == null || payload.optJSONArray("terms") == null ||
            payload.optBoolean("incomplete") || payload.has("error") || payload.optBoolean("cancelled")) return false
        val actual = payload.optString("activeTerm")
        if (actual.isNotEmpty() && !TERM.matches(actual)) return false
        if (term != actual && !(kind == "exams" && term.isEmpty() && actual.isNotEmpty())) return false
        var persisted = true
        // 没有本地课表时，考试入口使用学校默认学期。其结果也可由具体学期命中。
        val keys = mutableSetOf(term, actual)
        if (kind == "exams" && term.isNotEmpty() && get(kind,"")?.optString("activeTerm") == term) {
            keys += ""
        }
        for (id in keys) {
            val key = key(kind,id)
            val record = JSONObject().put("key",key).put("at",at)
                .put("data",payload).toString()
            remember(key,record)
            val file = File(directory,key)
            val temp = File(directory,key+".new")
            // 密钥库不可用时，只在本进程复用。
            val encrypted = runCatching { seal(record) }.getOrNull()
            if (encrypted.isNullOrBlank()) {
                persisted = false
                file.delete()
                continue
            }
            try {
                directory.mkdirs()
                temp.writeText(encrypted)
                Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Exception) {
                persisted = false
                temp.delete()
                file.delete()
            }
        }
        return persisted
    }

    fun clear() {
        memory.clear()
        directory.listFiles()?.forEach { if (it.isFile) it.delete() }
        check(!directory.exists() || directory.listFiles()?.none { it.isFile } == true)
    }

    companion object {
        private val TERM = Regex("20[0-9]{2}-20[0-9]{2}-[123]")
        private val io = Executors.newSingleThreadExecutor()
        private var shared: AcademicCache? = null

        fun enqueue(context: Context, task: (AcademicCache) -> Unit) {
            val app = context.applicationContext
            io.execute {
                val store = shared ?: AcademicCache(File(app.noBackupFilesDir,"academic-v1")).also { shared = it }
                task(store)
            }
        }

        fun clearAll(context: Context) = enqueue(context) { cache -> runCatching { cache.clear() } }
    }
}
