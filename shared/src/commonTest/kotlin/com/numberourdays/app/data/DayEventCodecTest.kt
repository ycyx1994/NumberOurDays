package com.numberourdays.app.data

import com.numberourdays.app.domain.DateCalculator
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DayEventCodecTest {

    private fun sampleEvent(
        id: String = "e1",
        title: String = "在一起",
        date: String = "2020-01-15",
        note: String? = "备注",
        starred: Boolean = true,
        starRank: Int? = 2,
        unit: RepeatUnit = RepeatUnit.YEAR,
        interval: Int = 1,
        remind: Boolean = true,
        updatedAt: Long = 1000L,
    ) = DayEvent(
        id = id,
        title = title,
        date = date,
        note = note,
        starred = starred,
        starRank = starRank,
        repeatUnit = unit,
        repeatInterval = interval,
        remindEnabled = remind,
        createdAt = 1L,
        updatedAt = updatedAt,
    )

    @Test
    fun defaultBackupFileName_usesBasicIsoDate() {
        val name = BackupNaming.defaultBackupFileName(LocalDate(2026, 9, 21))
        assertEquals("numberourdays-backup-20260921.json", name)
    }

    @Test
    fun serialize_then_parseBackup_roundTrip() {
        val original = listOf(
            sampleEvent(),
            sampleEvent(
                id = "e2",
                title = "考试",
                date = "2027-03-01",
                note = null,
                starred = false,
                starRank = null,
                unit = RepeatUnit.NONE,
                interval = 1,
                remind = false,
                updatedAt = 2000L,
            ),
        )
        val json = DayEventCodec.serialize(original)
        val (parsed, note) = DayEventCodec.parseBackup(json)
        assertNull(note)
        assertEquals(2, parsed.size)
        val a = parsed.first { it.id == "e1" }
        assertEquals("在一起", a.title)
        assertEquals("2020-01-15", a.date)
        assertEquals("备注", a.note)
        assertTrue(a.starred)
        assertEquals(2, a.starRank)
        assertEquals(RepeatUnit.YEAR, a.repeatUnit)
        assertEquals(1, a.repeatInterval)
        assertTrue(a.remindEnabled)
        assertEquals(1000L, a.updatedAt)
        assertEquals(1L, a.createdAt)
        val b = parsed.first { it.id == "e2" }
        assertNull(b.note)
        assertEquals(RepeatUnit.NONE, b.repeatUnit)
        assertEquals(2000L, b.updatedAt)
    }

    @Test
    fun parseBackup_skipsInvalidEntries() {
        val json = """
            {"app":"NumberOurDays","schemaVersion":1,"events":[
              {"id":"ok","title":"有效","date":"2024-06-01"},
              {"id":"bad","title":"","date":"2024-06-01"},
              {"id":"bad2","title":"无日期","date":"not-a-date"}
            ]}
        """.trimIndent()
        val (events, note) = DayEventCodec.parseBackup(json)
        assertEquals(1, events.size)
        assertEquals("ok", events[0].id)
        assertEquals("跳过 2 条无效", note)
    }

    @Test
    fun parseBackup_rejectsInvalidJson() {
        val (events, note) = DayEventCodec.parseBackup("not-json")
        assertTrue(events.isEmpty())
        assertEquals("不是合法 JSON", note)
    }

    @Test
    fun merge_prefersNewerUpdatedAtForSameId() {
        val local = listOf(sampleEvent(id = "a", title = "旧", updatedAt = 100L))
        val incoming = listOf(sampleEvent(id = "a", title = "新", updatedAt = 200L))
        val merged = DayEventCodec.merge(local, incoming)
        assertEquals(1, merged.size)
        assertEquals("新", merged[0].title)

        val olderIncoming = listOf(sampleEvent(id = "a", title = "更旧", updatedAt = 50L))
        val kept = DayEventCodec.merge(local, olderIncoming)
        assertEquals("旧", kept[0].title)
    }

    @Test
    fun merge_keepsLocalOnlyAndAppendsIncoming() {
        val local = listOf(sampleEvent(id = "local", title = "本地独有", updatedAt = 1L))
        val incoming = listOf(sampleEvent(id = "incoming", title = "导入新增", updatedAt = 1L))
        val merged = DayEventCodec.merge(local, incoming)
        assertEquals(2, merged.size)
        assertNotNull(merged.find { it.id == "local" })
        assertNotNull(merged.find { it.id == "incoming" })
    }

    @Test
    fun merge_sameNaturalKey_differentId_doesNotDuplicate() {
        val local = listOf(
            sampleEvent(id = "demo-weekend", title = "周末", date = "2026-09-26", updatedAt = 10L),
        )
        val incoming = listOf(
            sampleEvent(
                id = "backup-weekend",
                title = "周末",
                date = "2026-09-26",
                updatedAt = 20L,
                note = "来自备份",
            ),
        )
        val merged = DayEventCodec.merge(local, incoming)
        assertEquals(1, merged.size)
        assertEquals("demo-weekend", merged[0].id)
        assertEquals("来自备份", merged[0].note)
        assertEquals(20L, merged[0].updatedAt)
    }

    @Test
    fun merge_importTwice_staysSameSize() {
        val local = listOf(sampleEvent(id = "a", title = "在一起", updatedAt = 5L))
        val backup = listOf(sampleEvent(id = "b", title = "在一起", updatedAt = 5L))
        val once = DayEventCodec.merge(local, backup)
        val twice = DayEventCodec.merge(once, backup)
        assertEquals(1, once.size)
        assertEquals(1, twice.size)
    }

    @Test
    fun merge_sameIdContentChange_updatesNaturalKeyIndex() {
        val local = listOf(sampleEvent(id = "a", title = "旧标题", date = "2026-01-01", updatedAt = 10L))
        val renamed = listOf(sampleEvent(id = "a", title = "新标题", date = "2026-01-01", updatedAt = 20L))
        val afterRename = DayEventCodec.merge(local, renamed)
        assertEquals(1, afterRename.size)
        assertEquals("新标题", afterRename[0].title)

        // Incoming row with the NEW natural key but a different id must not duplicate.
        val sameNewKeyOtherId = listOf(
            sampleEvent(id = "other", title = "新标题", date = "2026-01-01", updatedAt = 30L),
        )
        val merged = DayEventCodec.merge(afterRename, sameNewKeyOtherId)
        assertEquals(1, merged.size)
        assertEquals("a", merged[0].id)
        assertEquals("新标题", merged[0].title)

        // Old natural key must no longer match the renamed event.
        val oldKeyOtherId = listOf(
            sampleEvent(id = "stale", title = "旧标题", date = "2026-01-01", updatedAt = 40L),
        )
        val withStale = DayEventCodec.merge(afterRename, oldKeyOtherId)
        assertEquals(2, withStale.size)
    }

    @Test
    fun missingTimestamps_defaultToWallClock() {
        val json = """{"id":"x","title":"t","date":"2026-01-01"}"""
        val (events, _) = DayEventCodec.parseBackup("""{"events":[$json]}""")
        assertEquals(1, events.size)
        assertTrue(events[0].createdAt > 0)
        assertTrue(events[0].updatedAt > 0)
    }

    @Test
    fun remindTime_defaultsWhenMissing() {
        val json = """{"id":"x","title":"t","date":"2026-01-01","remindEnabled":true}"""
        val (events, _) = DayEventCodec.parseBackup("""{"events":[$json]}""")
        assertEquals(1, events.size)
        assertEquals(9, events[0].remindHour)
        assertEquals(0, events[0].remindMinute)
    }

    @Test
    fun remindTime_roundTrip() {
        val e = sampleEvent(id = "r1", title = "提醒", date = "2026-09-21")
            .copy(remindEnabled = true, remindHour = 20, remindMinute = 0)
        val (parsed, _) = DayEventCodec.parseBackup(DayEventCodec.serialize(listOf(e)))
        assertEquals(20, parsed[0].remindHour)
        assertEquals(0, parsed[0].remindMinute)
    }

    @Test
    fun parseBackup_extremeRepeatIntervals_clampedAndNeverCrashComputeOrSort() {
        val json = """
            {"app":"NumberOurDays","schemaVersion":1,"events":[
              {"id":"hugeDay","title":"巨间隔天","date":"2020-01-01","repeatUnit":"day","repeatInterval":2147483647},
              {"id":"hugeYear","title":"巨间隔年","date":"2020-01-01","repeatUnit":"year","repeatInterval":2147483647},
              {"id":"hugeMonth","title":"巨间隔月","date":"2020-01-31","repeatUnit":"month","repeatInterval":2000000000},
              {"id":"zeroWeek","title":"零间隔","date":"2020-01-01","repeatUnit":"week","repeatInterval":0},
              {"id":"negDay","title":"负间隔","date":"2020-01-01","repeatUnit":"day","repeatInterval":-50}
            ]}
        """.trimIndent()
        val (events, note) = DayEventCodec.parseBackup(json)
        assertNull(note)
        assertEquals(5, events.size)
        assertEquals(
            listOf(999, 999, 999, 1, 1),
            events.map { it.repeatInterval },
        )

        // Every downstream read path that used to throw DateTimeException must now succeed.
        val ref = LocalDate(2026, 12, 22)
        val displays = events.map { DateCalculator.computeDisplay(it, ref) }
        val sorted = DateCalculator.sortEvents(displays)
        assertEquals(5, sorted.size)
        for (d in displays) {
            assertTrue(d.days >= 0)
            assertNotNull(d.nextDate)
            assertTrue(DateCalculator.isValidDate(d.nextDate))
        }

        // Persist round-trip must be stable (clamped intervals re-parse identically, no hidden poison).
        val (reParsed, reNote) = DayEventCodec.parseBackup(DayEventCodec.serialize(events))
        assertNull(reNote)
        assertEquals(events.map { it.repeatInterval }, reParsed.map { it.repeatInterval })
        assertEquals(5, reParsed.size)
    }

    @Test
    fun parseBackup_fractionalRepeatInterval_rejectedAsSkippedNotStored() {
        val json = """{"events":[{"id":"f","title":"小数","date":"2027-01-01","repeatUnit":"week","repeatInterval":1.5}]}"""
        val (events, note) = DayEventCodec.parseBackup(json)
        assertTrue(events.isEmpty())
        assertEquals("跳过 1 条无效", note)
    }

    @Test
    fun parseBackup_newerSchemaVersion_rejectedWithReason_currentOrMissingAccepted() {
        val futureJson = """{"schemaVersion":2,"events":[{"id":"f","title":"未来格式","date":"2027-01-01"}]}"""
        val (futureEvents, futureNote) = DayEventCodec.parseBackup(futureJson)
        assertTrue(futureEvents.isEmpty())
        assertTrue(!futureNote.isNullOrBlank())

        val v1Json = """{"schemaVersion":1,"events":[{"id":"ok","title":"v1","date":"2027-01-01"}]}"""
        assertEquals(1, DayEventCodec.parseBackup(v1Json).first.size)
        val noVersionJson = """{"events":[{"id":"ok2","title":"无版本字段","date":"2027-01-01"}]}"""
        assertEquals(1, DayEventCodec.parseBackup(noVersionJson).first.size)
    }

    @Test
    fun merge_renameOntoExistingNaturalKey_foldsIntoOneAndIsIdempotent() {
        val local = listOf(
            sampleEvent(id = "a", title = "苹果", date = "2026-01-01", updatedAt = 10L),
            sampleEvent(id = "b", title = "香蕉", date = "2026-02-02", updatedAt = 10L),
        )
        val renamed = listOf(
            sampleEvent(id = "b", title = "苹果", date = "2026-01-01", updatedAt = 20L, note = "最新"),
        )
        val merged = DayEventCodec.merge(local, renamed)
        assertEquals(1, merged.size)
        assertEquals("b", merged[0].id) // keeps canonical existing id
        assertEquals("苹果", merged[0].title)
        assertEquals(20L, merged[0].updatedAt)
        assertEquals("最新", merged[0].note)

        // Re-importing the exact same backup must not create duplicates.
        val twice = DayEventCodec.merge(merged, renamed)
        assertEquals(1, twice.size)

        // Also test when local-side natural key match collides with another row.
        val local2 = listOf(
            sampleEvent(id = "x", title = "跑步", date = "2026-04-01", unit = RepeatUnit.NONE, updatedAt = 5L),
            sampleEvent(id = "y", title = "游泳", date = "2026-04-02", unit = RepeatUnit.NONE, updatedAt = 5L),
        )
        // Incoming renames y's content onto x's natural key via a third id, matching by natural key.
        val incoming2 = listOf(
            sampleEvent(id = "z", title = "游泳", date = "2026-04-02", unit = RepeatUnit.NONE, updatedAt = 50L),
        )
        // First rename x -> 游泳 onto y's natural key (match by id x, newer -> x renamed to 游泳).
        val merged2 = DayEventCodec.merge(
            local2,
            listOf(sampleEvent(id = "x", title = "游泳", date = "2026-04-02", unit = RepeatUnit.NONE, updatedAt = 40L)),
        )
        assertEquals(1, merged2.size)
        assertEquals("x", merged2[0].id)
        assertEquals(40L, merged2[0].updatedAt)
        // incoming2 now matches remaining natural key and folds (still 1).
        assertEquals(1, DayEventCodec.merge(merged2, incoming2).size)
    }

    @Test
    fun merge_renameFreeingSharedNaturalKey_doesNotLoseIndexForOtherRow() {
        val d = "2026-05-01"
        val local = listOf(
            sampleEvent(id = "a", title = "同名", date = d, unit = RepeatUnit.NONE, updatedAt = 10L),
            sampleEvent(id = "b", title = "同名", date = d, unit = RepeatUnit.NONE, updatedAt = 10L),
        )
        val incoming = listOf(
            sampleEvent(id = "b", title = "改名", date = d, unit = RepeatUnit.NONE, updatedAt = 20L),
            sampleEvent(id = "c", title = "同名", date = d, unit = RepeatUnit.NONE, updatedAt = 30L),
        )
        val merged = DayEventCodec.merge(local, incoming)
        assertEquals(2, merged.size)
        assertEquals(1, merged.count { it.title == "同名" })
        assertEquals(1, merged.count { it.title == "改名" })
        val sameNamed = merged.first { it.title == "同名" }
        // Matched by natural key onto canonical id "a" (kept local id), content from newer incoming.
        assertEquals("a", sameNamed.id)
        assertEquals(30L, sameNamed.updatedAt)
    }

    @Test
    fun parseBackup_distinguishesSyntaxErrorFromShapeErrors() {
        assertEquals("不是合法 JSON", DayEventCodec.parseBackup("{broken").second)
        assertEquals("不是合法 JSON", DayEventCodec.parseBackup("not-json").second)
        assertEquals("备份格式不正确：不支持裸数组，需为含 events 的 JSON 对象", DayEventCodec.parseBackup("[{\"id\":\"a\"}]").second)
        assertEquals("不是合法 JSON", DayEventCodec.parseBackup("123").second)
        assertEquals("缺少 events 数组", DayEventCodec.parseBackup("{}").second)
        assertEquals("events 字段不是数组", DayEventCodec.parseBackup("{\"events\":{}}").second)
        assertEquals("events 字段不是数组", DayEventCodec.parseBackup("{\"events\":null}").second)
        // All produce empty list so UI guards never overwrite local data.
        assertTrue(DayEventCodec.parseBackup("{\"events\":{}}").first.isEmpty())
        assertTrue(DayEventCodec.parseBackup("[{\"id\":\"a\"}]").first.isEmpty())
    }

    @Test
    fun parseEventsArrayAndMerge_skipInvalidTitleOrDate_roundTripStable() {
        val dirty = """[{"id":"ok","title":"有效","date":"2026-09-01"},{"id":"badT","title":"","date":"2026-09-01"},{"id":"badD","title":"坏日期","date":"not-a-date"}]"""
        val parsedArr = DayEventCodec.parseEventsArray(dirty)
        assertEquals(1, parsedArr.size)
        assertEquals("ok", parsedArr[0].id)

        // merge incoming via codec-validated rows + serialize/parseBackup round-trip keeps exact same count.
        val merged = DayEventCodec.merge(parsedArr, parsedArr)
        val roundTrip = DayEventCodec.parseBackup(DayEventCodec.serialize(merged)).first
        assertEquals(parsedArr.map { it.id }, roundTrip.map { it.id })
    }
}
