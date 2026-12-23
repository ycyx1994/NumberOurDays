const domain = require('../domain/adapter')
const KEY = 'nod:events'
const VALID_UNITS = ['none', 'day', 'week', 'month', 'year']
const STORAGE_WRITE_FAIL_MSG = '本地存储空间不足或写入失败，请先导出备份后清理存储'

function intOr(v, fallback) {
  const n = Number(v)
  return Number.isFinite(n) ? Math.trunc(n) : fallback
}

function clamp(n, min, max) {
  return Math.min(max, Math.max(min, n))
}

// Normalize a record to the exact shape DayEventCodec / DayEventDto decodes (integer Int fields,
// valid repeatUnit, null/empty note normalization). This prevents fractional values like repeatInterval=1.5
// from being written raw and later silently dropped by codec-backed home/detail/export paths.
function normalizeEvent(e) {
  if (!e || typeof e !== 'object' || Array.isArray(e)) return null
  const id = e.id == null ? '' : String(e.id)
  const date = e.date == null ? '' : String(e.date)
  if (!id || !date) return null
  const rawUnit = String(e.repeatUnit || 'none').toLowerCase()
  const now = Date.now()
  return {
    id,
    title: e.title == null ? '' : String(e.title),
    date,
    note: e.note != null && String(e.note) !== '' ? String(e.note) : null,
    starred: !!e.starred,
    starRank: e.starRank == null ? null : intOr(e.starRank, null),
    repeatUnit: VALID_UNITS.indexOf(rawUnit) >= 0 ? rawUnit : 'none',
    repeatInterval: clamp(intOr(e.repeatInterval, 1), 1, 999),
    remindEnabled: !!e.remindEnabled,
    remindHour: clamp(intOr(e.remindHour, 9), 0, 23),
    remindMinute: clamp(intOr(e.remindMinute, 0), 0, 59),
    createdAt: intOr(e.createdAt, now),
    updatedAt: intOr(e.updatedAt, now),
  }
}

function cleanList(list) {
  if (!Array.isArray(list)) return []
  const out = []
  for (const item of list) {
    const normalized = normalizeEvent(item)
    if (normalized) out.push(normalized)
  }
  return out
}

function load() {
  try {
    const raw = wx.getStorageSync(KEY)
    if (!raw) return []
    const parsed = Array.isArray(raw) ? raw : JSON.parse(raw)
    return cleanList(parsed)
  } catch (e) {
    return []
  }
}

function save(events) {
  const clean = cleanList(events)
  try {
    wx.setStorageSync(KEY, JSON.stringify(clean))
  } catch (e) {
    throw new Error(STORAGE_WRITE_FAIL_MSG)
  }
  return clean
}

function listDisplays() {
  return domain.sortDisplays(load(), domain.today())
}

function getEvent(id) {
  return load().find((e) => e.id === id) || null
}

function upsert(event) {
  const events = load()
  const clean = normalizeEvent(event)
  if (!clean) return events
  const i = events.findIndex((e) => e.id === clean.id)
  if (i >= 0) events[i] = clean
  else events.push(clean)
  return save(events)
}

function toggleStar(id) {
  const events = load()
  const i = events.findIndex((e) => e.id === id)
  if (i < 0) return events
  const current = events[i]
  let starred = false
  let starRank = null
  if (!current.starred) {
    starred = true
    const ranks = events
      .filter((e) => e.starred && Number.isInteger(e.starRank))
      .map((e) => e.starRank)
    starRank = (ranks.length ? Math.max.apply(null, ranks) : 0) + 1
  }
  const now = Date.now()
  const updated = Object.assign({}, current, {
    starred,
    starRank,
    updatedAt: now,
  })
  events[i] = updated
  return save(events)
}

function remove(id) {
  save(load().filter((e) => e.id !== id))
}

function createId() {
  return domain.createId()
}

function exportJson() {
  return domain.serialize(load())
}

function importJson(text, replace) {
  const { events: incoming, note } = domain.parseBackup(text)
  if (!incoming.length) {
    return { ok: false, message: note || '备份中没有有效纪念日' }
  }
  const noteSuffix = note ? `，${note}` : ''
  if (replace) {
    save(incoming)
    return { ok: true, message: `已覆盖导入 ${incoming.length} 条${noteSuffix}`, count: incoming.length }
  }
  const merged = domain.merge(load(), incoming)
  save(merged)
  return { ok: true, message: `已合并导入，当前共 ${merged.length} 条${noteSuffix}`, count: merged.length }
}

function clearAll() {
  save([])
}

module.exports = {
  load,
  save,
  listDisplays,
  getEvent,
  upsert,
  toggleStar,
  remove,
  createId,
  exportJson,
  importJson,
  clearAll,
}
