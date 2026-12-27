package com.sztu.schedule.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AcademicCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val term = "2026-2027-1"
    private var clock = 1_800_000_000_000L
    // 用可逆测试替身验证序列化及读写边界，设备端使用 SecretStore。
    private fun store() = AcademicCache(tmp.root, { it.reversed() }, { it.reversed() }, { clock })
    private fun result(kind: String, id: String, text: String) = JSONObject()
        .put(kind,JSONArray().put(JSONObject().put("title",text)))
        .put("terms",JSONArray().put(term)).put("activeTerm",id)
    private fun title(cache: AcademicCache, kind: String, id: String) =
        cache.get(kind,id)?.getJSONArray(kind)?.getJSONObject(0)?.getString("title")

    @Test fun across_restarts_no_expiry_and_independent_semesters() {
        val c = store()
        assertNull(c.get("grades",""))
        val at = clock
        assertTrue(c.put("grades","",result("grades","","all grades")))
        assertTrue(c.put("grades",term,result("grades",term,"one term")))
        assertTrue(c.put("exams",term,result("exams",term,"one exam")))
        clock += 900L * 24 * 60 * 60 * 1000
        val cold = store()
        assertEquals("all grades",title(cold,"grades",""))
        assertEquals("one term",title(cold,"grades",term))
        assertEquals("one exam",title(cold,"exams",term))
        assertEquals(at,cold.get("grades","")?.getLong("updatedAt"))
        assertTrue(cold.get("grades","")!!.getBoolean("cached"))
        assertNull(cold.get("grades","2026-2027-2"))
        assertTrue(cold.put("grades","",result("grades","","updated")))
        assertEquals("updated",title(store(),"grades",""))
        assertEquals(clock,store().get("grades","")?.getLong("updatedAt"))
        assertEquals("one term",title(store(),"grades",term))
    }

    @Test fun default_exam_term_reflects_manual_update() {
        val c = store()
        c.put("exams","",result("exams",term,"original"))
        assertEquals("original",title(c,"exams",term))
        c.put("exams",term,result("exams",term,"new"))
        assertEquals("new",title(store(),"exams",""))
    }

    @Test fun empty_results_are_valid_but_failure_or_partial_does_not_overwrite() {
        val c = store()
        val payload = result("grades","","original")
        c.put("grades","",payload)
        for (bad in listOf(result("grades","","partial").put("incomplete",true),
            result("grades","","failure").put("error","timeout"),
            result("grades","","cancelled").put("cancelled",true),
            result("grades",term,"wrong term"),JSONObject())) {
            assertFalse(c.put("grades","",bad))
        }
        assertEquals("original",title(store(),"grades",""))
        assertTrue(c.put("exams",term,result("exams",term,"").put("exams",JSONArray())))
        assertEquals(0,store().get("exams",term)?.getJSONArray("exams")?.length())
    }

    @Test fun clear_purges_memory_and_files() {
        val c = store()
        c.put("grades","",result("grades","","all grades"))
        c.put("exams","",result("exams",term,"exam"))
        c.clear()
        assertNull(c.get("grades",""))
        assertNull(store().get("exams",term))
        assertTrue(tmp.root.listFiles()!!.isEmpty())
    }

    @Test fun no_plaintext_fallback_and_bad_records_are_cache_misses() {
        val c = AcademicCache(tmp.root,{ null }, { null },{clock})
        assertFalse(c.put("grades","",result("grades","","memory")))
        assertEquals("memory",title(c,"grades",""))
        assertTrue(tmp.root.listFiles()!!.isEmpty())
        val normal=store()
        normal.put("grades","",result("grades","","sensitive"))
        val f = tmp.root.listFiles()!!.single()
        assertFalse(f.readText().contains("sensitive"))
        f.writeText("corrupt")
        assertNull(store().get("grades",""))
    }
}
