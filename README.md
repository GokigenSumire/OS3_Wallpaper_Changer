# Hyper Wallpaper Changer 壁纸切换器

面向 Android 的个人动态壁纸项目，支持图片、视频与动态照片来源管理、壁纸切换和实时画面调整，基于 Shimmer 修改。

## 当前源码与下载

截至2026-12-20，本仓库源码为主应用 **130／1.4.23-p11-press-shape**，正式包名 `personal.wallpaper.os3`；配套可选兼容模块保持 **100／1.1.25-independent-controls**。minSdk31／targetSdk37，Room10，无新增数据库迁移。

- [主应用已发布安装包与源码](https://github.com/GokigenSumire/OS3_Wallpaper_Changer/releases)
- [模块100独立发布](https://github.com/GokigenSumire/OS4_E1_Observer/releases/tag/100-1.1.25-independent-controls)
- [主130源码同步记录与验证边界](docs/验收/主130源码同步.md)

本次同步源代码和说明，未创建新Release或替换附件。130此前已交付安装测试；仓库源码版本与已发布下载版本应分别核对。

## 主119至130累计改进

- 图库图片／视频启停更清晰、卡片布局简化，保留历次图标方案，采用旋彩六叶玻璃图标。
- 图库2.5秒长按悬浮调序返工，触发震动并跟随手指；125／126设备失败记录保留，后续返工仍待目标机验收。
- 视频与动态照片的循环次数、声音和锁屏解锁后从头播放按桌面／锁屏独立；支持无限或有限次数、播完下一项及队列单项声音控制。
- 锁屏切换优先于播完切换和循环，手势保持最高优先级；定时与间隔按既定媒体切换规则协调。
- 图片与动态／视频独立智能适配，三种模糊填充、循环过渡、组合画面及单图额外复制1／2／3份，复用队列式图库选图。
- 播放队列／设置浮栏按胶囊轮廓遮罩，清空历史移至队列最底，方向点击展开选择。
- 四个播放顺序按钮固定一行，时间三排对齐；从其他模式切入时间默认图片／修改时间／新到旧，既有时间子选择保持。
- 130统一按钮背景与按压反馈的圆角，修复129灰色遮罩方形问题。

## 安装与验证边界

同正式包名和签名覆盖安装，保留来源、授权、历史及编辑配置；不要卸载、清数据或降级。主应用可独立使用，Root／LSPosed模块按需安装。锁屏编辑仍需系统正常认证。

2026-11-17的130同包验证记录：2495项Debug单元测试通过，lint 0错误／190警告，202项接线、231项反例、公共50夹具与29项候选门禁通过。签名、源码绑定和16KB对齐已核验。此处为已有验证记录，本次Git同步未重新运行Android构建。

130目标机、仪器运行及完整Release回归仍为NOT_RUN；129按压方形用户FAIL不迁移为130通过。LSPosed收录仅保留历史申请记录，本次未查询审核进展。

## 历史说明与构建资料

以下保留旧版记录，当前入口和验证边界以上方主130源码说明为准。

## 主要功能

- 管理图片、视频、内嵌动态照片和文件夹／子目录来源，支持顺序、随机和手动排序。
- 视频静音循环；动态照片可选循环、播放一次后回原照片或静态显示。
- 可分别设置锁屏后、解锁后从头播放，默认关闭。
- 双击下一张、三击上一张、两指双击进入编辑。
- 实时调整图片缩放、位置及显示方式，支持过渡效果和自动切换。
- 编辑工具支持纯预览、上下停靠和状态记忆，可设置切图保存／不保存／询问。
- 桌面与锁屏分别保存来源、播放状态和编辑设置。

## 当前源码与正式发布

| 组件 | 版本 | 使用条件 |
| --- | --- | --- |
| 主壁纸当前源码／Release | 105／1.3.7-p11-editor-swap | 可独立使用；快速编译验证与实机待验范围见[记录](docs/验收/P11-主105编辑器.md) |
| 主壁纸历史Release | 102／1.3.4-p11-header | 原已验收发布保留 |
| 主壁纸历史Release | 94／1.2.6-p10-input-priority | 原发布包与记录保留 |
| [可选兼容模块](https://github.com/GokigenSumire/OS4_E1_Observer) | 97／1.1.22-gesture-continuity | 需要Root及LSPosed，仅在设备需要兼容时安装 |

最低 Android 12（API31），targetSdk37；主要实测设备为小米17 Pro／Android16。不同系统的锁屏支持以实际验证为准。

版本说明与安装包见 [Releases](https://github.com/GokigenSumire/OS3_Wallpaper_Changer/releases)。当前发布[主105／模块97](https://github.com/GokigenSumire/OS3_Wallpaper_Changer/releases/tag/v1.3.7-p11-r105-m97)，变化和验证边界见[发布说明](docs/releases/主105-模块97.md)；[主102历史发布](https://github.com/GokigenSumire/OS3_Wallpaper_Changer/releases/tag/v1.3.4-p11-r102-m97)保留。[模块源码仓库](https://github.com/GokigenSumire/OS4_E1_Observer)与[模块97独立Release](https://github.com/GokigenSumire/OS4_E1_Observer/releases/tag/v1.1.22-p10-m97)继续提供原配套文件。

## 安装与使用

1. 安装主应用，在图库选择媒体来源，再通过播放页的系统壁纸入口应用到桌面或锁屏。
2. 从较早主包覆盖升级至主105，保留原数据与来源授权；已安装模块97可保留，首次加载模块按原流程正常重启。
3. 模块作用域保留“系统框架／Android”和“系统界面／SystemUI”。按需开启“原生锁屏业务输入”与“锁屏手势最高优先级”。

最高优先级下，系统动作可能与壁纸手势同时响应；进入锁屏图片编辑仍需系统正常解锁。升级请保留原数据和来源授权。

## 验证状态

主103编辑器已获用户汇总PASS；主104最终Debug／Release各2231项单测通过，lint均0错误／153警告，目标机尚未回传。当前主105只对调工具栏首尾按钮，按用户要求快速增量编译和定向验证；主105本轮全量双变体／lint／正式门禁及实机为NOT_RUN，完整范围见[验证记录](docs/验收/P11-主105编辑器.md)。原主102两批用户通过和发布记录保留，不迁移旧版成绩。

主94／模块97已获小米17 Pro用户反馈“测试基本符合预期”。主应用2136项、模块1324项单测通过；联合门禁340项及45＋10项有效定向通过。原完整反例695/696匹配，断言修正后的单项定向复验已通过，完整696项复验及最终候选绑定仍待完成。本次正式发布保留这两项核验债务，P10仍在进行，未逐项回传的用例不补记通过。

## 本地构建

使用JDK17、Android SDK37、Build Tools37.0.0；Gradle9.7.1和AGP9.4.1已固定。在本机`local.properties`配置SDK路径后执行：

```powershell
.\gradlew.bat :shimmer:testDebugUnitTest :shimmer:lintDebug :shimmer:assembleDebug
```

正式签名使用本机独立配置，不随源码提供。GitHub Actions自动构建及上传保持禁用；发布准备流程见[GitHub配置说明](.github/SETUP.md)。

## 来源与许可

基于[Shimmer](https://github.com/abdusco/shimmer)修改，原作者：Copyright (c) 2025 Abdussamet Kocak。保留原 [CC BY-NC-SA 4.0许可证](LICENSE) 和署名。

悬浮底栏等当前剩余来源已完成[逐段核对](docs/legal/来源与许可核对.md)，保留Apache示例、KernelSU参考及其他上游归属；原许可和历史说明见[第三方来源与许可](THIRD_PARTY_NOTICES.md)。兼容模块采用其自身GPL-3.0许可。
