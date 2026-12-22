const store = require('../../storage/events')
const domain = require('../../domain/adapter')

const UNITS = [
  { v: 'NONE', label: '不重复' },
  { v: 'DAY', label: '天' },
  { v: 'WEEK', label: '周' },
  { v: 'MONTH', label: '月' },
  { v: 'YEAR', label: '年' },
]

Page({
  data: {
    id: '',
    title: '',
    date: '',
    note: '',
    repeatOn: false,
    unit: 'DAY',
    interval: '1',
    units: UNITS.map((u) => u.label),
    unitIndex: 1,
    error: '',
    missing: false,
  },
  onLoad(query) {
    const today = domain.today()
    if (wx.setNavigationBarTitle) {
      wx.setNavigationBarTitle({ title: query && query.id ? '编辑' : '添加' })
    }
    if (query && query.id) {
      const e = store.getEvent(query.id)
      if (e) {
        // Persisted repeatUnit is lowercase ('none', 'week', ...); normalize once to uppercase.
        const ru = String(e.repeatUnit || 'none').toUpperCase()
        const isRepeat = ru !== 'NONE' && UNITS.some((u) => u.v === ru)
        const pickedUnit = isRepeat ? ru : 'DAY'
        const unitIndex = Math.max(0, UNITS.findIndex((u) => u.v === pickedUnit))
        this.setData({
          id: e.id,
          title: e.title,
          date: e.date,
          note: e.note || '',
          repeatOn: isRepeat,
          unit: pickedUnit,
          interval: e.repeatInterval != null ? String(e.repeatInterval) : '1',
          unitIndex,
          error: '',
          missing: false,
        })
        return
      }
      this.setData({ missing: true, error: '事件不存在或已删除' })
      return
    }
    this.setData({ date: today, unit: 'DAY', unitIndex: 1, interval: '1', repeatOn: false, missing: false, error: '' })
  },
  onTitle(e) {
    this.setData({ title: e.detail.value })
  },
  onDate(e) {
    this.setData({ date: e.detail.value })
  },
  onNote(e) {
    this.setData({ note: e.detail.value })
  },
  onRepeat(e) {
    // Keep the chosen unit so toggling off and back on doesn't lose it; onSave ignores unit when off.
    this.setData({ repeatOn: !!e.detail.value })
  },
  onUnit(e) {
    const idx = Number(e.detail.value)
    this.setData({ unitIndex: idx, unit: UNITS[idx].v })
  },
  onInterval(e) {
    // Keep raw input text so decimals/empty values are not silently coerced to 1 before validation.
    this.setData({ interval: e.detail.value })
  },
  onSave() {
    if (this.data.missing) {
      this.setData({ error: '事件不存在或已删除' })
      return
    }
    const { title, date, unit, interval, note, id, repeatOn } = this.data
    let parsedInterval = 1
    if (repeatOn) {
      const raw = String(interval == null ? '' : interval).trim()
      if (!/^\d+$/.test(raw)) {
        this.setData({ error: '重复间隔需为 1-999 的整数' })
        return
      }
      parsedInterval = Number(raw)
    }
    const err = domain.validateForm(title, date, repeatOn ? unit : 'NONE', repeatOn ? parsedInterval : 1)
    if (err) {
      this.setData({ error: err })
      return
    }
    const now = Date.now()
    const existing = id ? store.getEvent(id) : null
    const event = {
      id: (existing && existing.id) || store.createId(),
      title: title.trim(),
      date,
      note: note && note.trim() ? note.trim() : null,
      starred: (existing && existing.starred) || false,
      starRank: (existing && existing.starRank) || null,
      repeatUnit: (repeatOn ? unit : 'NONE').toLowerCase(),
      repeatInterval: repeatOn ? parsedInterval : 1,
      remindEnabled: (existing && existing.remindEnabled) || false,
      remindHour: existing && existing.remindHour != null ? existing.remindHour : 8,
      remindMinute: existing && existing.remindMinute != null ? existing.remindMinute : 0,
      createdAt: (existing && existing.createdAt) || now,
      updatedAt: now,
    }
    try {
      store.upsert(event)
    } catch (e) {
      this.setData({ error: (e && e.message) || '保存失败，请重试' })
      return
    }
    wx.navigateBack()
  },
})
