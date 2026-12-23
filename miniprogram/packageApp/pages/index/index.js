const store = require('../../storage/events')
const domain = require('../../domain/adapter')

// Match Android next_prefix / HomeScreen tag labels ("下一个 · 倒数" etc.).
function heroTagFor(s) {
  const tag = s.kind === 'REPEAT' && s.repeatLabel
    ? s.repeatLabel
    : s.kind === 'COUNTDOWN'
      ? '倒数'
      : s.kind === 'ELAPSED'
        ? '已过'
        : s.kind === 'TODAY'
          ? '今天'
          : (s.repeatLabel || '重复')
  return `下一个 · ${tag}`
}

Page({
  data: {
    displays: [],
    slides: [],
    current: 0,
    heroValue: 0,
    heroSuffix: '天',
    today: '',
    holiday: null,
  },
  onShow() {
    this.refresh()
  },
  refresh() {
    const today = domain.today()
    const displays = store.listDisplays()
    // carousel order: pickNearest first, then the rest (Android carouselList)
    const nearest = domain.pickNearest(displays)
    const baseSlides = nearest
      ? [nearest].concat(displays.filter((d) => d.id !== nearest.id))
      : displays
    const slides = baseSlides.map((s) => Object.assign({}, s, { heroTag: heroTagFor(s) }))
    const holiday = domain.holidayCountdown(today)
    this.setData({ today, displays, slides, holiday, current: 0 }, () => this.applyUnit())
  },
  applyUnit() {
    const { slides, current } = this.data
    const unit = wx.getStorageSync('nod:home_unit') || 'DAY'
    const slide = slides[current]
    if (!slide) {
      this.setData({ heroValue: 0, heroSuffix: '天' })
      return
    }
    const event = store.getEvent(slide.id)
    if (!event) {
      this.setData({ heroValue: slide.days, heroSuffix: '天' })
      return
    }
    const dur = domain.targetDuration(event, unit)
    if (!dur) {
      this.setData({ heroValue: slide.days, heroSuffix: '天' })
      return
    }
    const suffix = [dur.unitLabel, dur.rest].filter(Boolean).join(' ')
    this.setData({ heroValue: dur.value, heroSuffix: suffix || '天' })
  },
  onSwiperChange(e) {
    this.setData({ current: e.detail.current }, this.applyUnit)
  },
  onAdd() {
    wx.navigateTo({ url: '/packageApp/pages/edit/edit' })
  },
  onOpen(e) {
    const { id } = e.currentTarget.dataset
    wx.navigateTo({ url: `/packageApp/pages/detail/detail?id=${encodeURIComponent(id)}` })
  },
  onToggleStar(e) {
    const { id } = e.currentTarget.dataset
    try {
      store.toggleStar(id)
      this.refresh()
    } catch (err) {
      if (wx.showToast) wx.showToast({ title: '星标保存失败', icon: 'none' })
    }
  },
  onSettings() {
    wx.navigateTo({ url: '/packageApp/pages/settings/settings' })
  },
  onHolidays() {
    wx.navigateTo({ url: '/packageApp/pages/holiday/holiday' })
  },
})
