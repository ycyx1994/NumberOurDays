# NumberOurDays 微信小程序

AppID 与旧 Taro 项目一致：`wxea507de2dccbf14a`。

## 构建

在仓库根目录执行：

```bash
./scripts/build-weapp-shared.sh
# 编译 :shared (Kotlin/JS) → 拷贝并压缩到 miniprogram/packageApp/libs/shared/（terser 版本锁定，失败即报错退出）
```

`@js-joda/core.js` shim 与 `format-util.js` 由脚本维护在 `miniprogram/packageApp/libs/shared/` 下，无需手动 npm install 到小程序目录。

用微信开发者工具打开**仓库根目录**（根 `project.config.json` 的 `miniprogramRoot` 指向 `miniprogram/`）。本机私有 IDE 配置 `project.private.config.json` 不应提交。

## Node 冒烟测试（无需微信开发者工具）

```bash
node scripts/weapp-smoke.js       # KMP JS adapter + codec/validate/排序/假日等纯函数回归
node scripts/weapp-page-smoke.js  # mock wx + Page 实测编辑页/存储规范化/路由编码/备份往返不变量
```

## 分包结构

- 主包：`app.js` / `app.json` / `app.wxss` + `pages/entry/`（极薄启动，`wx.reLaunch` 直达分包首页）
- 分包 `packageApp/`：
  - `packageApp/pages/index|detail|edit|settings|holiday` — 首页 / 详情 / 编辑 / 设置 / 法定假日页
  - `packageApp/domain/adapter.js` — KMP JS `WeappDomain` 封装（页面只依赖这一层）
  - `packageApp/storage/events.js` — `wx.setStorageSync` + `DayEventCodec` schema v1 备份导入导出与规范化
  - `packageApp/libs/shared/` — `:shared` Kotlin/JS 构建产物（CommonJS + 压缩）

日期、重复、备份与排序算法一律走 `:shared`（`WeappDomain`），不要在页面 JS 里重写。
