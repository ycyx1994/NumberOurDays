#!/usr/bin/env node
/**
 * Node page + storage smoke for WeChat mini program edit/storage flows (mock wx + Page, no WeChat IDE needed).
 * Covers:
 *  - repeatOn normalization for lowercase persisted repeatUnit ('none' -> off, not on)
 *  - strict integer interval validation (1.5 / NaN / 0 / >999 rejected; no silent coercion of 0 to 1)
 *  - canonical storage normalization (legacy fractional repeatInterval rescued, non-array storage safe)
 *  - cross-view invariant: records in load() == visible in home sortDisplays == exported in backup JSON
 */
const assert = require('node:assert/strict')
const path = require('node:path')

const root = path.resolve(__dirname, '..')
const storagePath = path.join(root, 'miniprogram/packageApp/storage/events.js')
const editPagePath = path.join(root, 'miniprogram/packageApp/pages/edit/edit.js')

const memory = Object.create(null)
const toasts = []
const navigatedUrls = []
let navigatedBack = 0
let failStorageWrites = false
let modalConfirm = true
let lastNavTitle = ''

global.wx = {
  getStorageSync(key) {
    return memory[key] !== undefined ? memory[key] : ''
  },
  setStorageSync(key, value) {
    if (failStorageWrites) {
      throw new Error('setStorageSync:fail quota exceeded')
    }
    memory[key] = String(value)
  },
  removeStorageSync(key) {
    delete memory[key]
  },
  navigateTo(opts) {
    if (opts && opts.url) navigatedUrls.push(opts.url)
  },
  navigateBack() {
    navigatedBack++
  },
  reLaunch() {},
  showToast(opts) {
    toasts.push(opts && opts.title)
  },
  showModal(opts) {
    if (modalConfirm && opts && typeof opts.success === 'function') {
      opts.success({ confirm: true })
    }
  },
  setNavigationBarTitle(opts) {
    lastNavTitle = opts && opts.title
  },
  getAccountInfoSync() {
    return { miniProgram: { version: global.__mockMiniVersion != null ? global.__mockMiniVersion : '1.1.1' } }
  },
  setClipboardData() {},
}
global.App = () => {}
global.getApp = () => ({})

const store = require(storagePath)
const adapter = require(path.join(root, 'miniprogram/packageApp/domain/adapter'))

function openEdit(query) {
  let def = null
  global.Page = (p) => {
    def = p
  }
  delete require.cache[editPagePath]
  require(editPagePath)
  assert.ok(def, 'edit.js must call Page({...})')
  const page = Object.assign({}, def)
  page.data = JSON.parse(JSON.stringify(def.data))
  page.setData = function setData(patch, cb) {
    Object.assign(this.data, patch)
    if (typeof cb === 'function') cb.call(this)
  }
  page.onLoad(query || {})
  return page
}

function resetStorage() {
  for (const k of Object.keys(memory)) delete memory[k]
}

// 1. Non-repeat event must show repeatOn=false and a non-NONE picker unit when reopened.
resetStorage()
const createPage = openEdit({})
createPage.onTitle({ detail: { value: '普通纪念日' } })
createPage.onDate({ detail: { value: '2027-05-01' } })
createPage.onSave()

assert.equal(store.load().length, 1)
assert.equal(store.load()[0].repeatUnit, 'none')
assert.equal(store.load()[0].repeatInterval, 1)
assert.equal(navigatedBack, 1)

const id1 = store.load()[0].id
const reopenPlain = openEdit({ id: id1 })
assert.equal(reopenPlain.data.repeatOn, false, 'repeatOn must be false for stored repeatUnit="none"')
assert.notEqual(reopenPlain.data.unit, 'NONE', 'unit must not be NONE while picker hidden')
assert.equal(reopenPlain.data.unitIndex, 1)
assert.equal(reopenPlain.data.missing, false)

// 2. Repeating event preserves unit & interval on reopen; toggle off/on keeps chosen unit.
store.upsert({
  id: 'w3', title: '三周一次', date: '2027-01-04', note: null, starred: false, starRank: null,
  repeatUnit: 'week', repeatInterval: 3, remindEnabled: false, remindHour: 8, remindMinute: 0,
  createdAt: 1, updatedAt: 1,
})
const reopenWeek = openEdit({ id: 'w3' })
assert.equal(reopenWeek.data.repeatOn, true)
assert.equal(reopenWeek.data.unit, 'WEEK')
assert.equal(reopenWeek.data.unitIndex, 2)
assert.equal(reopenWeek.data.interval, '3')
reopenWeek.onRepeat({ detail: { value: false } })
assert.equal(reopenWeek.data.repeatOn, false)
reopenWeek.onRepeat({ detail: { value: true } })
assert.equal(reopenWeek.data.unit, 'WEEK', 'toggle off/on must not lose selected unit')
reopenWeek.onSave()
assert.equal(store.getEvent('w3').repeatUnit, 'week')
assert.equal(store.getEvent('w3').repeatInterval, 3)

// 3. Fractional / NaN / 0 / >999 intervals rejected with error message and NOT saved; valid integers saved.
const badInputs = ['1.5', 'abc', '', '0', '1000']
for (const bad of badInputs) {
  const beforeCount = store.load().length
  const beforeBacks = navigatedBack
  const page = openEdit({})
  page.onTitle({ detail: { value: '间隔校验' } })
  page.onDate({ detail: { value: '2027-02-01' } })
  page.onRepeat({ detail: { value: true } })
  page.onInterval({ detail: { value: bad } })
  page.onSave()
  assert.ok(page.data.error && page.data.error.length > 0, `expected error for interval="${bad}"`)
  assert.equal(store.load().length, beforeCount, `invalid interval "${bad}" must not write record`)
  assert.equal(navigatedBack, beforeBacks, 'invalid save must not navigateBack')
}

// Direct KMP JS validateForm also rejects fractional & NaN through adapter.
assert.equal(adapter.validateForm('x', '2027-02-01', 'day', 1.5), '重复间隔需为整数')
assert.equal(adapter.validateForm('x', '2027-02-01', 'day', NaN), '重复间隔需为整数')

// Valid integer saves and appears everywhere.
const goodPage = openEdit({})
goodPage.onTitle({ detail: { value: '每两天' } })
goodPage.onDate({ detail: { value: '2026-12-20' } })
goodPage.onRepeat({ detail: { value: true } })
goodPage.onInterval({ detail: { value: '2' } })
goodPage.onSave()
const savedGood = store.load().find((e) => e.title === '每两天')
assert.ok(savedGood)
assert.equal(savedGood.repeatInterval, 2)
assert.equal(savedGood.repeatUnit, 'day')
assert.ok(store.listDisplays().some((d) => d.id === savedGood.id), 'saved repeat must appear on home')
assert.ok(adapter.computeDisplay(savedGood), 'saved repeat must compute display')

// 4. Legacy poisoned storage (fractional repeatInterval written by old edit.js) is rescued into visible records.
memory['nod:events'] = JSON.stringify([
  {
    id: 'ghost1', title: '旧幽灵记录', date: '2027-03-01', note: '', starred: false, starRank: null,
    repeatUnit: 'week', repeatInterval: 1.5, remindEnabled: false, remindHour: 8, remindMinute: 0,
    createdAt: 1, updatedAt: 1,
  },
])
const rescued = store.load()
assert.equal(rescued.length, 1)
assert.equal(rescued[0].repeatInterval, 1, 'fractional legacy interval normalized to integer')
assert.ok(Number.isInteger(rescued[0].repeatInterval))
// Re-read raw storage untouched -> listDisplays must still include it (normalized on read), and export too.
assert.equal(store.listDisplays().length, store.load().length)
const exportObj = JSON.parse(store.exportJson())
assert.equal(exportObj.events.length, store.load().length)
assert.equal(exportObj.events[0].id, 'ghost1')

// 5. Non-array / corrupt storage values do not crash CRUD.
for (const badRaw of ['{}', '123', '"hello"', '{"broken', '']) {
  memory['nod:events'] = badRaw
  assert.ok(Array.isArray(store.load()))
  assert.doesNotThrow(() => store.getEvent('a'))
  assert.doesNotThrow(() => store.upsert({
    id: 'new_' + badRaw.length, title: '新', date: '2027-01-01', repeatUnit: 'none', repeatInterval: 1,
  }))
  assert.ok(Array.isArray(store.load()))
}

// 6. Editing a non-existent id never creates a new event.
const countBeforeMissing = store.load().length
const missingPage = openEdit({ id: 'does_not_exist_999' })
assert.equal(missingPage.data.missing, true)
missingPage.onTitle({ detail: { value: '试图保存' } })
missingPage.onSave()
assert.equal(store.load().length, countBeforeMissing)
assert.equal(missingPage.data.error, '事件不存在或已删除')

// 7. Route id encoding: imported ids with & / = / # / spaces round-trip cleanly via query decode.
function instantiatePage(pagePath) {
  let def = null
  global.Page = (p) => {
    def = p
  }
  delete require.cache[pagePath]
  require(pagePath)
  const page = Object.assign({}, def)
  page.data = JSON.parse(JSON.stringify(def.data))
  page.setData = function setData(patch, cb) {
    Object.assign(this.data, patch)
    if (typeof cb === 'function') cb.call(this)
  }
  return page
}

function queryParam(url, key) {
  const q = url.split('?')[1] || ''
  const hit = q.split('&').find((kv) => kv.split('=')[0] === key)
  assert.ok(hit, `query param ${key} missing in ${url}`)
  return decodeURIComponent(hit.slice(key.length + 1))
}

const specialId = 'a&b=c #1 假期'
const indexPage = instantiatePage(path.join(root, 'miniprogram/packageApp/pages/index/index.js'))
indexPage.onOpen({ currentTarget: { dataset: { id: specialId } } })
assert.equal(queryParam(navigatedUrls[navigatedUrls.length - 1], 'id'), specialId)

store.upsert({
  id: specialId, title: '特殊id事件', date: '2027-06-01', note: null, starred: false, starRank: null,
  repeatUnit: 'none', repeatInterval: 1, remindEnabled: false, remindHour: 8, remindMinute: 0,
  createdAt: 1, updatedAt: 1,
})
const detailPage = instantiatePage(path.join(root, 'miniprogram/packageApp/pages/detail/detail.js'))
detailPage.onLoad({ id: specialId })
detailPage.onEdit()
assert.equal(queryParam(navigatedUrls[navigatedUrls.length - 1], 'id'), specialId)

// 8. Shared merge natural-key fold + schemaVersion guard on the JS bundle.
function mkEv(id, title, date, updatedAt) {
  return {
    id, title, date, note: null, starred: false, starRank: null,
    repeatUnit: 'none', repeatInterval: 1, remindEnabled: false, remindHour: 8, remindMinute: 0,
    createdAt: 1, updatedAt,
  }
}
const mergedFold = adapter.merge(
  [mkEv('a', '苹果', '2026-01-01', 10), mkEv('b', '香蕉', '2026-02-02', 10)],
  [mkEv('b', '苹果', '2026-01-01', 20)],
)
assert.equal(mergedFold.length, 1, 'merge must fold rename collision onto existing natural key')
const futureParsed = adapter.parseBackup('{"schemaVersion":2,"events":[{"id":"z","title":"未来","date":"2027-01-01"}]}')
assert.equal(futureParsed.events.length, 0, 'future schemaVersion must be rejected')
assert.ok(futureParsed.note && futureParsed.note.length > 0)

// 9. WeappDomain JSON exports never throw uncaught exceptions across JS boundary.
const sharedBundle = require(path.join(root, 'miniprogram/packageApp/libs/shared/NumberOurDays-shared.js'))
const WD = sharedBundle.com.numberourdays.app.weapp.WeappDomain
assert.doesNotThrow(() => WD.pickNearestJson('not json'))
assert.equal(WD.pickNearestJson('not json'), '')
const goodJson = JSON.stringify(mkEv('g1', 'g', '2026-01-01', 1))
assert.doesNotThrow(() => WD.targetDurationJson(goodJson, null, '2026-12-22'))
assert.doesNotThrow(() => WD.targetDurationJson('{"id":"x","title":"t","date":"2020-01-01","repeatUnit":"day","repeatInterval":2147483647}', 'DAY', '2026-12-22'))

// 10. Star toggle via index page onToggleStar + catchtap in WXML + starRank cleared on unstar.
const fs = require('node:fs')
const indexWxml = fs.readFileSync(path.join(root, 'miniprogram/packageApp/pages/index/index.wxml'), 'utf8')
assert.ok(indexWxml.includes('catchtap="onToggleStar"'), 'star icon must use catchtap to stop row navigation')
store.clearAll()
store.upsert(mkEv('s1', '普通A', '2027-09-01', 1))
store.upsert(mkEv('s2', '置顶B', '2027-12-01', 1))
const homePage = instantiatePage(path.join(root, 'miniprogram/packageApp/pages/index/index.js'))
homePage.refresh()
homePage.onToggleStar({ currentTarget: { dataset: { id: 's2' } } })
assert.equal(store.getEvent('s2').starred, true)
assert.ok(Number.isInteger(store.getEvent('s2').starRank) && store.getEvent('s2').starRank > 0)
assert.equal(homePage.data.displays[0].id, 's2', 'starred event sorts first on home')
homePage.onToggleStar({ currentTarget: { dataset: { id: 's2' } } })
assert.equal(store.getEvent('s2').starred, false)
assert.equal(store.getEvent('s2').starRank, null, 'unstar must clear starRank to null')

// Hero tag labels match kind semantics, not raw countdown label.
store.upsert(mkEv('past1', '过去的事', '2020-01-01', 1))
const heroHome = instantiatePage(path.join(root, 'miniprogram/packageApp/pages/index/index.js'))
heroHome.refresh()
const elapsedSlide = heroHome.data.slides.find((s) => s.kind === 'ELAPSED')
assert.ok(elapsedSlide && elapsedSlide.heroTag === '下一个 · 已过', `unexpected heroTag ${elapsedSlide && elapsedSlide.heroTag}`)

// Edit navigation bar title distinguishes Add vs Edit.
openEdit({})
assert.equal(lastNavTitle, '添加')
openEdit({ id: 's1' })
assert.equal(lastNavTitle, '编辑')

// 11. Quota exceeded / storage write failures are surfaced to user and never pretend success or navigate away.
resetStorage()
store.upsert(mkEv('keep1', '保留项', '2027-05-01', 1))
failStorageWrites = true
try {
  // Edit page save
  const ep = openEdit({})
  ep.onTitle({ detail: { value: '写不进' } })
  ep.onDate({ detail: { value: '2027-07-01' } })
  const beforeBacks = navigatedBack
  ep.onSave()
  assert.ok(ep.data.error && ep.data.error.includes('存储'), `expected storage error text, got ${ep.data.error}`)
  assert.equal(navigatedBack, beforeBacks, 'failed edit save must NOT navigateBack')

  // Detail page delete
  const dp = instantiatePage(path.join(root, 'miniprogram/packageApp/pages/detail/detail.js'))
  dp.onLoad({ id: 'keep1' })
  dp.onShow()
  const beforeDelBacks = navigatedBack
  dp.onDelete()
  assert.equal(navigatedBack, beforeDelBacks, 'failed delete must NOT navigateBack')
  assert.ok(toasts.some((t) => String(t).includes('删除失败')), 'delete failure must show toast')

  // Settings import & clear
  const sp = instantiatePage(path.join(root, 'miniprogram/packageApp/pages/settings/settings.js'))
  sp.setData({ pasteText: '{"schemaVersion":1,"events":[{"id":"n1","title":"导入","date":"2027-08-01"}]}' })
  sp.applyImport(sp.data.pasteText, true)
  assert.ok(sp.data.message && sp.data.message.includes('存储'), 'settings import shows storage failure message')
  assert.ok(sp.data.pasteText && sp.data.pasteText.length > 0, 'failed import must keep pasteText for retry')
  sp.onClear()
  assert.ok(sp.data.message && sp.data.message.includes('存储'), 'settings clear shows failure message')
  // home unit setting failure also caught
  sp.onHomeUnit({ detail: { value: 1 } })
  assert.ok(sp.data.message && sp.data.message.includes('保存失败'), 'home unit write failure caught')
} finally {
  failStorageWrites = false
}
// Original data untouched by failed operations.
assert.ok(store.getEvent('keep1') !== null, 'failed writes must not corrupt existing stored data')

// 12. About section: real mini program version display with 开发版 fallback and WXML bindings.
const settingsPath = path.join(root, 'miniprogram/packageApp/pages/settings/settings.js')
global.Page = () => {}
delete require.cache[settingsPath]
const settingsExports = require(settingsPath)
assert.equal(settingsExports.formatWeappVersion('1.1.1'), '1.1.1')
assert.equal(settingsExports.formatWeappVersion('  '), '开发版')
assert.equal(settingsExports.formatWeappVersion(null), '开发版')

global.__mockMiniVersion = '1.1.1'
const spAbout = instantiatePage(settingsPath)
spAbout.onLoad()
assert.equal(spAbout.data.appVersion, '1.1.1')

global.__mockMiniVersion = ''
const spDevAbout = instantiatePage(settingsPath)
spDevAbout.onLoad()
assert.equal(spDevAbout.data.appVersion, '开发版')
global.__mockMiniVersion = null

const settingsWxml = fs.readFileSync(path.join(root, 'miniprogram/packageApp/pages/settings/settings.wxml'), 'utf8')
assert.ok(settingsWxml.includes('关于'), 'settings WXML must include 关于 section')
assert.ok(settingsWxml.includes('{{appVersion}}'), 'settings WXML must bind appVersion')

console.log('weapp page smoke ok — all edit/storage/route/star/quota/merge/about/bundle checks passed')
