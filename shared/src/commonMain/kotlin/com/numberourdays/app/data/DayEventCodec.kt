package com.numberourdays.app.data

import com.numberourdays.app.domain.DateCalculator
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Context-free JSON codec so backup / migration logic is unit-testable on any target.
 * Schema is frozen (`schemaVersion = 1`).
 */
object DayEventCodec {
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    @Serializable
    internal data class DayEventDto(
        val id: String = "",
        val title: String = "",
        val date: String = "",
        val note: String? = null,
        val starred: Boolean = false,
        val starRank: Int? = null,
        val repeatUnit: String = "none",
        val repeatInterval: Int = 1,
        val remindEnabled: Boolean = false,
        // Migration default matches legacy org.json optInt("remindHour", 9)
        val remindHour: Int = 9,
        val remindMinute: Int = 0,
        // Legacy migrate filled missing timestamps with wall-clock now.
        val createdAt: Long = Clock.System.now().toEpochMilliseconds(),
        val updatedAt: Long = Clock.System.now().toEpochMilliseconds(),
    )

    private fun DayEvent.toDto() = DayEventDto(
        id = id,
        title = title,
        date = date,
        note = note,
        starred = starred,
        starRank = starRank,
        repeatUnit = repeatUnit.name.lowercase(),
        repeatInterval = repeatInterval,
        remindEnabled = remindEnabled,
        remindHour = remindHour,
        remindMinute = remindMinute,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun DayEventDto.toDomainOrNull(): DayEvent? {
        if (id.isEmpty() || title.isBlank() || !DateCalculator.isValidDate(date)) return null
        return DayEvent(
            id = id,
            title = title,
            date = date,
            note = note?.ifEmpty { null },
            starred = starred,
            starRank = starRank,
            repeatUnit = RepeatUnit.from(repeatUnit),
            // Clamp to domain contract 1..999 (matches validateForm) so imported huge intervals
            // cannot overflow LocalDate calculations or crash every screen on next launch.
            repeatInterval = repeatInterval.coerceIn(1, 999),
            remindEnabled = remindEnabled,
            remindHour = remindHour.coerceIn(0, 23),
            remindMinute = remindMinute.coerceIn(0, 59),
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    fun toJson(e: DayEvent): String = json.encodeToString(e.toDto())

    fun migrate(text: String?): DayEvent? {
        if (text.isNullOrBlank()) return null
        return runCatching {
            json.decodeFromString<DayEventDto>(text).toDomainOrNull()
        }.getOrNull()
    }

    fun migrate(obj: JsonObject?): DayEvent? {
        if (obj == null) return null
        return runCatching {
            json.decodeFromJsonElement(DayEventDto.serializer(), obj).toDomainOrNull()
        }.getOrNull()
    }

    /** Parse a bare JSON array of events (legacy prefs blob). */
    fun parseEventsArray(raw: String): List<DayEvent> {
        return runCatching {
            val arr = json.parseToJsonElement(raw).jsonArray
            arr.mapNotNull { migrate(it as? JsonObject) }
        }.getOrElse { emptyList() }
    }

    fun serialize(events: List<DayEvent>): String {
        val payload = buildJsonObject {
            put("app", "NumberOurDays")
            put("schemaVersion", 1)
            put("exportedAt", Clock.System.now().toEpochMilliseconds())
            put("events", buildJsonArray {
                events.forEach { add(json.parseToJsonElement(json.encodeToString(it.toDto()))) }
            })
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    fun parseBackup(text: String): Pair<List<DayEvent>, String?> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList<DayEvent>() to "内容为空"
        val root = try {
            json.parseToJsonElement(trimmed)
        } catch (_: Exception) {
            return emptyList<DayEvent>() to "不是合法 JSON"
        }
        if (root is JsonArray) {
            return emptyList<DayEvent>() to "备份格式不正确：不支持裸数组，需为含 events 的 JSON 对象"
        }
        val data = root as? JsonObject
            ?: return emptyList<DayEvent>() to "不是合法 JSON"
        val schemaVersion = data["schemaVersion"]?.jsonPrimitive?.intOrNull
        if (schemaVersion != null && schemaVersion > 1) {
            return emptyList<DayEvent>() to "不支持的新版本备份（schemaVersion=$schemaVersion）"
        }
        if (!data.containsKey("events")) {
            return emptyList<DayEvent>() to "缺少 events 数组"
        }
        val arr = data["events"] as? JsonArray
            ?: return emptyList<DayEvent>() to "events 字段不是数组"
        val events = mutableListOf<DayEvent>()
        var skipped = 0
        for (element in arr) {
            val e = migrate(element as? JsonObject)
            if (e != null) events.add(e)
            else skipped++
        }
        val note = if (skipped > 0) "跳过 $skipped 条无效" else null
        return events to note
    }

    /**
     * Merge by id, then by natural key (title+date+repeat) so re-importing a
     * backup or overlapping demo rows does not create duplicate cards.
     * When only the natural key matches, the winning row keeps the local id.
     * If an update renames a row onto ANOTHER surviving row's natural key (or frees a key another
     * row shares), colliding rows are folded together so the output never contains two rows
     * with the same natural key (and repeated imports stay idempotent).
     */
    fun merge(local: List<DayEvent>, incoming: List<DayEvent>): List<DayEvent> {
        fun naturalKey(e: DayEvent): String = listOf(
            e.title.trim(),
            e.date,
            e.repeatUnit.name,
            e.repeatInterval.toString(),
        ).joinToString("|")

        val result = LinkedHashMap<String, DayEvent>()
        local.forEach { l -> result[l.id] = l }

        incoming.forEach { r ->
            val targetKey = if (result.containsKey(r.id)) {
                r.id
            } else {
                val rKey = naturalKey(r)
                result.keys.firstOrNull { naturalKey(result.getValue(it)) == rKey }
            }

            if (targetKey == null) {
                result[r.id] = r
                return@forEach
            }

            val existing = result.getValue(targetKey)
            var candidate = if (r.updatedAt >= existing.updatedAt) r.copy(id = existing.id) else existing
            val newKey = naturalKey(candidate)

            // Fold any OTHER surviving entry that now shares the new natural key into this slot.
            var otherKey = result.keys.firstOrNull { k ->
                k != targetKey && naturalKey(result.getValue(k)) == newKey
            }
            while (otherKey != null) {
                val other = result.getValue(otherKey)
                candidate = if (other.updatedAt >= candidate.updatedAt) other.copy(id = existing.id) else candidate
                result.remove(otherKey)
                otherKey = result.keys.firstOrNull { k ->
                    k != targetKey && naturalKey(result.getValue(k)) == newKey
                }
            }
            // Preserve insertion position of targetKey (LinkedHashMap keeps order on value overwrite).
            result[targetKey] = candidate
        }
        return result.values.toList()
    }
}

/** Build a stable-ish local id without java.util.UUID. */
fun createEventId(now: Long = Clock.System.now().toEpochMilliseconds()): String {
    val ts = now.toString(36)
    val rand = kotlin.random.Random.nextLong(0, 1L shl 40).toString(36)
    return "e_${ts}_$rand"
}
