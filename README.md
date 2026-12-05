# 记一笔 · 改造清单（Apple 风格重做）

工程：`/storage/emulated/0/DSH/ledger-app`
包名：`com.dsh.ledger` · minSdk 21 · targetSdk 36 · 编译 SDK 用设备上的 framework 资源

技能落点：`apple-ui-designer`。它不是 CSS 清单，所以下面每条都按「iOS HIG 的哪条原则 → 落到本工程哪个具体控件/数值」写，而不是「加个投影、加个圆角」。

---

## 一、改造清单（页面 × 原则 × 具体落地）

### 1. 全局基元 `ui/Ui.java` → 品牌一致性来自「一套语义色 + 一套字阶」

| 原则 | 落地 |
|---|---|
| 用系统语义色而不是自定义品牌色 | `BG=#F2F2F7`（systemGroupedBackground）、`CARD=#FFFFFF`、`TEXT=#000000`、`SUB=#8A8A8E`、`TERTIARY=#C7C7CC`、`SEPARATOR=#E3E3E8` |
| 强调色只有一个，且少用 | `TINT=#007AFF`（systemBlue）只出现在：分段控件滑块外的主按钮、选中 tab、统计比例条、文字光标 |
| 颜色不单独承载信息 | 红 `#FF3B30` / 绿 `#34C759` 只用于金额，且金额同时带 `+ / −` 号；渠道同时有品牌色圆点 **和** 中文名 |
| 数字等宽，避免跳动 | `Ui.mono()` 给 `Typeface.MONOSPACE`，用于金额、合计、占比、图表刻度 |
| 点击区 ≥48dp | `Ui.MIN_TOUCH=48f`，所有行高 `ROW_H=44f` 但外层 padding 补到 48；tab 项占满 56dp |

### 2. 顶部大标题 `ui/LargeTitleHeader.java`（新建）→ iOS 的 large title 折叠

- 44dp 导航栏 + 0.5dp 发丝线 + 52dp 大标题区，总高 96dp。
- 内容滚动 0→24dp 时，导航栏标题从 `alpha 0` 交叉淡入，大标题同时淡出；`Ui.onScroll` 的阈值按 dp 换算，不做像素硬编码。
- 导航栏背景随滚动先透明后变白，避免滚动内容从标题底下穿过去时出现「脏字」。

### 3. 记一笔 `ui/EntryPage.java` → iOS 设置式表单

| 改动 | 为什么 |
|---|---|
| 收支类型从两个并排按钮改为 `SegmentedControl`（34dp 高、白色滑块、9pt 圆角、0.5dp 描边） | iOS 的二元选择就是 segmented control，靠滑块而不是靠两块色块 |
| 金额 44sp Bold 等宽，`¥` 34sp 三级灰贴在左边 | 金额是这一页唯一的主角，字阶要拉开；`¥` 退到三级灰，不抢数字 |
| 渠道、分类都改成「分组列表 + 对勾行」，行高 48dp | iOS 用列表 + 勾号表达单选，不用彩色卡片堆叠；分类 12 项挤在 4 列网格里本来就难扫 |
| 时间行右侧带 `›` 雪维龙 | 承诺「点进去还有东西」，这是 iOS 列表右箭头的语义 |
| 备注放在「详情」分组最后一行，右对齐 | 右对齐是 iOS 表单的固定读法：左标签、右值 |
| 主按钮 50dp 高、`TINT` 底、12pt 圆角 | iOS 的 filled button：通栏、圆角 12、无描边、无渐变 |
| 编辑态额外出现 `systemRed` 的「删除这笔记录」 | 破坏性操作单独一行、纯文字、不带填充 |

### 4. 明细 `ui/DetailPage.java` → 分组列表 + 按天分组

| 改动 | 为什么 |
|---|---|
| 合计卡片三列（支出 / 收入 / 结余），20sp 等宽，结余为负用红 + `−` | 一行看完全月，比堆三个数字块省眼 |
| 筛选从两个下拉改成两行「渠道 / 分类」，右侧灰值 + `›` | 与 iOS 设置页「通用 > 关于本机」同构，点开是 `AlertDialog` 单选 |
| 选中的渠道在行首加 7dp 品牌色圆点 | 渠道身份靠形状 + 文字，圆点只是辅助 |
| 流水按天分组，组头 13sp「12月05日 周六 · 支 ¥86.00 收 ¥0.00」 | iOS 的 section header 语义：小号灰字 + 当日小计 |
| 行内：左侧 17sp 分类 + 第二行 13sp「渠道 · 时间 · 备注」，右侧 17sp 等宽金额 | iOS 列表行的信息密度：主信息 17pt、副信息 13pt 灰 |
| 支出金额带 `−`（U+2212 减号，不是连字符） | 视觉上比 ASCII `-` 宽且居中，数字对齐更稳 |
| 空态分「本月无记录 / 筛选后无记录」两种 | 空态文案说清是「没数据」还是「筛没了」 |

### 5. 统计 `ui/StatsPage.java` → 总览 / 渠道 / 分类 / 趋势 四段

| 改动 | 为什么 |
|---|---|
| 三列总览（同明细的等宽数字体系） | 两页数字长得一样，用户不用重新学 |
| 渠道对比：品牌色圆点 + 占比 % + 支/收 + 8dp 比例条 | 渠道只有两个，比例条比饼图省地方也更准 |
| 支出分类前 12：名称 + 44dp 占比 + 金额 + 5dp `TINT` 比例条 | 排行用条形，不用环形图；条形端点从左往右读 |
| 近 6 月柱图 `MonthChartView`（140dp 高） | 只看趋势，不给每根柱子标数字 |
| 比例条 `Ui.growBar`：420ms、从 `pivotX=0` 长出来，逐条延迟 35–60ms | 动效只做「数据出现」这一件事，可被打断，且系统关动画时直接到位 |

### 6. 底部 Tab `ui/TabBar.java`（新建）→ UIKit UITabBar 的形态

| 改动 | 为什么 |
|---|---|
| 56dp 白底 + 顶部 0.5dp 发丝线，**无投影** | iOS tab bar 只有一根线；投影会把 bar 和内容割成两层 |
| 22dp 自绘符号 + 10sp 标签，图标上、文字下 | 没有图标资源（不引依赖），所以用极简几何符号：硬币 / 三条流水 / 三根柱 |
| 选中态只换颜色（`TINT` / `SUB`），**不做缩放与位移** | 高频操作，动效是干扰；这条也是原需求里明确写的 |
| 每项 `layout_weight=1` 占满 56dp | 点击区远大于 48dp |

### 7. 图表 `ui/MonthChartView.java` → 只留基线，不画网格

- 支出 `TINT`、收入 `GREEN`，柱宽 `min(14dp, groupW*0.20)`，柱顶 3dp 圆角、柱底补矩形贴齐基线。
- 只有一条基线（0.5dp `SEPARATOR`），没有水平参考线、没有数字 Y 轴。
- 刻度 11sp 等宽灰字，只在底部出现。
- **不做入场逐帧插值**：柱高是功能性信息，数字不做表演。

### 8. 装配 `MainActivity.java` + `res/values/styles.xml`

- 单 Activity + FrameLayout 容器 + TabBar，切页 220ms 淡入 + 6dp 位移（`Ui.enter`），切回同一页不重建，滚动位置保留。
- API 30+ 用 `WindowInsets.Type.systemBars() | ime()`，低版本回落到 `status_bar_height / navigation_bar_height`。
- 主题：`windowBackground=#F2F2F7`（避免首帧闪白）、`colorAccent=#007AFF`（让框架自带的 DatePicker/TimePicker/AlertDialog 自动带上强调色）、状态栏与导航栏都白 + `windowLightStatusBar/NavigationBar=true`。

### 9. 动效总表（全部可被系统动画开关一键关掉）

| 场景 | 参数 |
|---|---|
| 按下按钮/行 | `scale 0.97`，下压 140ms，回弹 200ms，`PathInterpolator(0.23, 1, 0.32, 1)` |
| 页面进场 | `alpha 0→1` + `translationY 6dp→0`，220ms |
| 分段控件滑块 | `translationX` 200ms，同曲线 |
| 比例条增长 | `scaleX 0→ratio`，420ms，`pivotX=0`，逐条延迟 |
| 合计数字变化 | 交叉淡入 160ms（不滚动、不逐位跳） |
| 系统 `ANIMATOR_DURATION_SCALE == 0` | `Ui.animationsOff()` 为真，上面全部直接终态 |

---

## 二、样式资源新结构

```
res/
├── drawable/ic_launcher.png          192×192 圆角蓝底 + 三条白账目线（未改）
└── values/
    ├── strings.xml                   仅 app_name = 记一笔（未改）
    └── styles.xml                    重写：AppTheme 语义色 + 系统控件强调色
```

颜色没有走 `colors.xml`，全部是 `Ui.java` 里的 `int` 常量——因为这些色要在 `Canvas` 自绘（图表、圆点、发丝线）和 `GradientDrawable` 之间共用，走资源反而要多一层 `getColor` 且 API 21 上还得用旧接口。

---

## 三、运行方式

本机只有 `$HOME/android.jar`（纯 class 桩，**不含 resources.arsc**），所以资源链接必须指向设备上的 `/system/framework/framework-res.apk`；这是 `build.sh` 里最关键的一行。

```bash
cd /storage/emulated/0/DSH/ledger-app
bash build.sh
# → ledger.apk + dist/记一笔-1.0.N.apk
```

`build.sh` 做的事：版本号自增 → `aapt2 compile` → `aapt2 link -I /system/framework/framework-res.apk` → `javac -bootclasspath $HOME/android.jar` → `d8 --min-api 21` → `zipalign 4` → `apksigner sign`（首次自动用 `keytool` 生成 `ledger.keystore`）→ `apksigner verify --print-certs` → 归档到 `dist/`。

### 版本号

**每次构建自动 +1**，不再手改：

| 机制 | 说明 |
|---|---|
| `version.txt` | 只存 `1.0.N` 这一个计数，构建成功后写回 |
| `versionCode` | 取 `N`，单调递增 —— 这样覆盖安装不会被系统拒 |
| `versionName` | `主.次.N`，默认 `1.0.N` |
| 发次版本 | `MAJOR=1 MINOR=1 bash build.sh` → `1.1.N` |
| 不涨号重编 | `NO_BUMP=1 bash build.sh`（排错时反复编译用，避免把计数刷上去） |
| 归档 | 每次成功构建自动复制一份 `dist/记一笔-<versionName>.apk` |

装机：

```bash
adb install -r ledger.apk
# 或设备上：设置 → 应用 → DSH → 安装未知应用 → 允许
```

---

## 四、目录结构

```
ledger-app/
├── build.sh                    一键构建（含签名与校验）
├── ledger.keystore             首次构建自动生成，口令 ledger123，alias ledger
├── ledger.apk                  构建产物（最新一版）
├── version.txt                 版本计数，构建自动 +1
├── dist/                       每版归档 dist/记一笔-<versionName>.apk
├── tools/gen_icon.js           纯 node 手写 PNG 生成器（4× 超采样）
├── tools/testparse.mjs         用真实微信/支付宝账单离线核对解析结果（不进 APK）
└── app/src/main/
    ├── AndroidManifest.xml
    ├── java/com/dsh/ledger/
    │   ├── MainActivity.java        四页装配 + insets + 回调 + 导入流程
    │   ├── data/                    Cats / Db / Tx（均未改）
    │   ├── util/                    Dates / Money（未改）
    │   │                            Importer 入口与格式识别
    │   │                            AlipayBillImporter 支付宝 CSV
    │   │                            WechatBillImporter 微信 XLSX
    │   │                            LegacyBillImporter 旧模板格式
    │   └── ui/                      Ui / BasePage / LargeTitleHeader /
    │                                SegmentedControl / EntryPage / DetailPage /
    │                                StatsPage / MinePage（我的，新建）/ MonthChartView / TabBar
    └── res/                         Manifest 引用的唯一资源目录
```

---

## 五、已改 / 未改文件清单

**改（UI 层）**

| 文件 | 动作 |
|---|---|
| `ui/Ui.java` | 全量重写为 iOS 语义色 + 字阶 + 动效基元 |
| `ui/LargeTitleHeader.java` | 重写（大标题折叠） |
| `ui/SegmentedControl.java` | 重写（白色滑块） |
| `ui/EntryPage.java` | 重写（列表式表单） |
| `ui/DetailPage.java` | 重写（分组 + 按天） |
| `ui/StatsPage.java` | 重写（四段式） |
| `ui/MonthChartView.java` | 重写（只留基线） |
| `ui/TabBar.java` | **新建** |
| `MainActivity.java` | 重写装配（路由与回调语义不变） |
| `res/values/styles.xml` | 重写 |
| `ui/MinePage.java` | **新建**：第四页「我的」，导入入口 + 账本概况 |

**没动（数据与持久化）**

| 文件 | 状态 |
|---|---|
| `data/Db.java` | 一字未改：库名 `ledger.db`、版本 1、表 `tx` 的字段与三个索引、`insert/update/delete/get/count/list/sum/sumByChannel/sumByCategory/monthlyTotals` 签名全部原样 |
| `data/Tx.java` | 未改 |
| `data/Cats.java` | 未改：渠道仍是 `wechat` / `alipay` 两套独立 key，支出 12 类、收入 7 类不变 |
| `util/Money.java` | 未改：金额仍以「分」存 `long` |
| `util/Dates.java` | **只新增** 一个 `shortYM(int offset)` 给明细页月份标题用，原有 `monthStart/monthEnd/monthLabel/ymd/dayLabel/full/hm` 未动 |
| `res/drawable/ic_launcher.png` | 未改 |
| `res/values/strings.xml` | 未改 |

数据库版本、表结构、字段语义三者都没变，所以**旧版本装过的记录升级后仍读得到**，不需要迁移。

---

## 五之二、导入账单（v1.0.11 起）

入口在「我的」页的「导入」，不再挂在「记一笔」的导航栏右侧——录入页是"刚付完钱马上记一笔"的高频路径，导航栏上放批量入口容易误触。

### 支持的两份真实导出格式

| 来源 | 文件形态 | 读取方式 |
|---|---|---|
| 微信支付 | `.xlsx`（ZIP + OOXML） | `WechatBillImporter`：ZipInputStream 取 `xl/worksheets/sheet1.xml` 与 `xl/sharedStrings.xml`，JDK 自带 SAX 解析；单元格按 `r="A18"` 属性换算列号，不按出现顺序数 |
| 支付宝 | `.csv`（GBK 或 UTF-8） | `AlipayBillImporter`：先探编码（UTF-8 BOM / 纯 ASCII 直接 UTF-8，解码失败退 GB18030），再造 RFC4180 分词 |

### 支付宝 CSV 的实际结构（按附件实测）

- 前 22 行是导出信息与特别提示（账户、起止时间、收支笔数与合计、8 条提示），第 23 行是回单分隔线，**第 24 行才是表头**：`交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注,`
- 代码不靠固定行号：在**前 200 行内**找同时含「交易时间」「金额」「收/支」的那一行当表头，找不到就按"不是账单"处理
- 数据行里订单号、商家单号后面各带一个制表符，行尾还有一个空列 —— 分词器把逗号和制表符都当分隔符，多余空段自动吃掉
- 「不计收支」的行（余额宝自动转入、充值）不入账，计入"跳过"

### 微信 XLSX 的实际结构（按附件实测）

- 39 行：1–17 行是标题、昵称、起止时间、导出类型、汇总、说明与分隔线，**第 18 行是表头**：`交易时间｜交易类型｜交易对方｜商品｜收/支｜金额(元)｜支付方式｜当前状态｜交易单号｜商户单号｜备注`
- **A 列是 Excel 日期序列号**（`46361.36597222222`），不是字符串。换算基准取 `1899-12-30`，小数部分 × 86400000 取整得当天时间，最后抹掉浮点噪声
- **F 列是数字**（`79` 即 79.00 元），带 `¥#,##0.00` 显示格式
- 「收/支」不是 支出/收入 的行（中性交易）不入账

### 字段映射到现有 Tx

| 账单字段 | Tx 字段 | 处理 |
|---|---|---|
| 交易时间 | `occurredAt` | 明细到秒；Excel 序列号按 1899-12-30 基准换算 |
| 收/支 | `type` | 支出→`expense`，收入→`income`，中性/不计收支→跳过 |
| 金额 | `amountCents` | 去 `¥`、`,`、`元`，按分存 `long` |
| 交易类型 / 交易分类 | `category` | 关键词映射到现有 12 类支出 / 7 类收入（餐饮美食→food、日用百货→daily、教育培训→study…），认不出落 `other` / `other_in` |
| 来源 | `channel` | 微信账单→`wechat`，支付宝账单→`alipay`，仍是两个独立渠道 |
| 交易对方 + 商品说明 + 备注 | `note` | 拼接、去 `/` 与 `-`、截 40 字 |

### 与手动记录的一致性

导入走的是**同一条 `Db.insert(Tx)`**，字段一模一样的写进去，所以明细的按天分组、渠道/分类筛选、统计的三段汇总与近 6 个月柱图，对导入记录和手打记录不做任何区分，也没有"来源"标记字段——库里完全同构。`data/Db.java` 一个字符都没改。

### 离线核对

`tools/testparse.mjs` 在 node 里把同一套分词与列映射复算一遍，用附件两份真实账单跑：

```
支付宝 表头行号 = 24
支付宝 结果：入账 121 笔（支出 121 / 收入 0），不计收支 2 行，问题行 0，支出合计 ¥950.95
微信 表头行 = 18
微信 结果：入账 23 笔（支出 16 / 收入 7），中性/无收支 0 行，问题行 0，支出合计 ¥1091.54
```

两组数字与文件自带汇总（支付宝"支出 121 笔 950.95 元"、微信"收入 7 笔 281.18 元 / 支出 16 笔 1091.54 元"）逐项对得上。

### 导入去重（v1.0.21 起）

同一份账单导两次不会变成两笔。判定用一条稳定指纹：

```
指纹 = 时间(取到分钟) + 金额(分) + 收支 + 分类 + 备注
```

- 指纹集合在导入开始时由 `Db.list(null, null, null, null)` 读一次全表装填，随后每写入一行就登记一次；
  所以「库里已有」和「本文件里前面刚写过」两种重复都能挡住。
- `util/Dedup.java` 只读不写：不新增列、不加唯一索引、`db` 的库名与表结构一个字符都没动，去重完全活在解析侧。
- **时间为啥只取到分钟**：导出的 CSV 写的是 `yyyy-MM-dd HH:mm`（账单本身没有秒），再导回来秒被抹成 0；
  指纹若用毫秒，"自己导出的文件再导回来"会被判成全新记录，往返验证就永远对不上。
- 结果提示改成「新增 N 笔 / 跳过 M 笔（其中重复 K 笔）」，重复与解析失败分开记账。

### 离线往返核对（`tools/testexport.mjs`）

node 里按导出写法生成 CSV、再按导入规则解析回来，比对两侧指纹：

```
OK   #1 ¥4.49    note="味畅力椰子水450ML"
OK   #2 ¥79.00   note=""
OK   #3 ¥281.18  note="元旦红包"
OK   #4 ¥33.50   note="luckin coffee, 大杯"     ← 备注含逗号，被双引号包住
OK   #5 ¥0.05    note="他说\"贵\""              ← 备注含引号，内部引号翻倍
OK   #6 ¥1234.56 note="四位数金额"              ← 金额不带千分位
往返指纹全部一致
抽样时间：源 11:05:49 → 文件 11:05 → 解析 11:05:00
```

---

## 五之三、导出 CSV（v1.0.21 起）

「我的 → 账单导入与导出 → 导出」走系统 `ACTION_CREATE_DOCUMENT`，自己选保存位置，默认文件名 `记一笔-YYYYMMDD.csv`。

列序刻意与导入模板一致，**导出的文件能被自己的导入器原样读回去**，这就是往返闭环：

```
日期,时间,收支,金额,分类,渠道,备注
2026-12-05,11:05,支出,4.49,日用百货,支付宝,味畅力椰子水450ML
```

- 时间用 `yyyy-MM-dd` + `HH:mm`（`util/Dates` 现有格式），金额统一写成 `12.34` 的纯小数，不带千分位与货币符号；
- 备注含逗号 / 引号 / 换行时按 RFC 4180 加双引号并翻倍内部引号（换行折成空格，保证一行一条）；
- 文件写 UTF-8 BOM：不带 BOM 的 UTF-8 CSV 在 Excel 里打开是乱码，自家导入器识别 BOM 后照常解析；
- 导出的是**整本账**（含所有历史月份），不是"当前这一月"——它是备份与迁移用的；分类 / 渠道写的是中文显示名，
  导回来由 `LegacyBillImporter` 的中文名匹配还原成同一个 key。

导出在后台线程读全表后一次写出，完成弹「已导出 N 笔到 文件名」，失败弹对话框给原因。

---

## 六、验收对照

| 验收项 | 状态 |
|---|---|
| APK 能编译签名成功 | ✅ 74,225 字节（1.0.21），`cn=DSH Ledger`，证书 SHA-256 `d67600d2…ebd3bf`，V1+V2+V3 通过 |
| 界面呈现统一字阶 / 层级 / 克制动效 | ✅ 代码层已落地（字阶 34/20/17/13/11，语义色，动效三条） |
| 导入去重（同一份账单导两次不翻倍） | ✅ 离线已验证：`tools/testexport.mjs` 6/6 指纹往返一致；真机文件选择未实测 |
| 导出 CSV → 再导入逐笔吻合 | ✅ 离线已验证（同上）；真机写存储未实测 |
| 录入 → 持久化 → 重启仍在 | ⏳ **未实测**：见下 |
| 明细与统计正确体现 | ⏳ **未实测**：见下，但代码路径与改造前一致（`Db` 未动、回调语义未动） |

**装机实测卡在两处，都只能由你在手机上点：**

1. 无障碍服务未启用 —— 所有 `scr dump` / 截图返回 `503 accessibility service not enabled`，我没法读屏、没法点；
2. 安装未知应用权限未开 —— `POST /dev/packages {"op":"install"}` 返回 `install permission not granted`。

开启 **设置 → 应用 → DSH → 安装未知应用** 后，我可以直接装并跑完整验收（录一笔微信支出 → 杀进程重启 → 核对明细与统计）。

---

## 七、已知取舍

- **符号而非图标**：不引任何图标库，tab 与渠道用自绘几何符号 + 文字。形状只承担记忆，意义由文字给。
- **图标仍是旧的蓝底版本**：`ic_launcher.png` 还是改造前那版。要不要换成 Apple 风格的白色底 + 单色线条图标，等你一句话。
- **数据量假设**：查询仍在 UI 线程同步跑（`Db` 未动）。几百条量级无感，上千条再谈异步。
- **没做的**：多币种、账户体系、预算、云同步。这些都不在「只做记账」的范围内。
- **导出不带筛选**：导的是整本账。真要"导出这个月"，先在明细页筛出结果再导是后续可加的事，本轮不做。
- **去重的时间粒度是分钟**：导出/导入链路里秒本来就丢，取分钟是唯一能让往返对齐的口径；
  代价是同一天同一分钟、金额类型分类备注全同的两笔会被视作一笔——真实记账里那通常就是重复录入。
- **负数金额的模板行有个老问题**（本轮发现，未动）：`Money.parseCents("-28.50")` 会算成 `-2750` 而不是 `-2850`，
  于是 `LegacyBillImporter` 把这类行判成"金额无法识别"跳过。导出写的是正数 + 收支列，不受影响；
  真要修就得动 `util/Money.java`（`yuan` 段带负号时的符号处理），超出「不改 util 逻辑」的边界，留给你点头。
