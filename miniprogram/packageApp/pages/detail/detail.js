const store = require('../../storage/events')
const domain = require('../../domain/adapter')

Page({
  data: {
    id: '',
    event: null,
    display: null,
    unit: 'DAY',
    heroValue: 0,
    heroSuffix: '天',
    elapsedText: '',
    showElapsed: false,
  },
  onLoad(query) {
    this.setData({ id: query.id })
  },
  onShow() {
    this.refresh()
  },
  refresh() {
    const event = store.getEvent(this.data.id)
    if (!event) {
      this.setData({ event: null, display: null })
      return
    }
    const display = domain.computeDisplay(event, domain.today())
    this.setData({ event, display }, this.computeUnits)
  },
  computeUnits() {
    const { event, unit, display } = this.data
    if (!event) return
    const target = domain.targetDuration(event, unit)
    const elapsed = domain.elapsedDuration(event, unit)
    const heroValue = target && target.value != null ? target.value : (display ? display.days : 0)
    // Android DayCountHero: value + "unitLabel rest" e.g. 1 月 2 天
    const heroSuffix = target
      ? [target.unitLabel, target.rest].filter(Boolean).join(' ')
      : '天'
    const showElapsed = !!(elapsed && (elapsed.value !== 0 || elapsed.rest))
    const elapsedText = elapsed
      ? [`${elapsed.value} ${elapsed.unitLabel}`, elapsed.rest].filter(Boolean).join(' ')
      : ''
    this.setData({ heroValue, heroSuffix, elapsedText, showElapsed })
  },
  setUnit(e) {
    this.setData({ unit: e.currentTarget.dataset.unit }, this.computeUnits)
  },
  onEdit() {
    wx.navigateTo({ url: `/packageApp/pages/edit/edit?id=${encodeURIComponent(this.data.id)}` })
  },
  onDelete() {
    wx.showModal({
      title: '删除',
      content: '删除后无法恢复，确定删除这条纪念日吗？',
      confirmColor: '#D4553A',
      success: (res) => {
        if (!res.confirm) return
        try {
          store.remove(this.data.id)
        } catch (e) {
          if (wx.showToast) wx.showToast({ title: '删除失败，存储写入异常', icon: 'none' })
          return
        }
        wx.navigateBack()
      },
    })
  },
})
