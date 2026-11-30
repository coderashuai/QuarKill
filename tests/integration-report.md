# 10.22.0.1195 集成验收

目标 `com.quark.browser` 10.22.0.1195，Build 261127124124，ARM64。对本机目标 APK 的 manifest、DEX、Flutter AOT 字符串和相关 UI 调用路径进行了静态检查。

## 独立控制清单

总开关默认开启。表中其余可操作开关默认关闭。已有布尔单项值优先，旧组合键仅用于首次迁移。面板有 24 个可操作开关和 2 个不可用说明。

| 分组 | 功能 | 配置键 | 处理路径 |
| --- | --- | --- | --- |
| 模块 | 总开关 | `enabled` | 在每项功能读取时先检查总开关 |
| 模块 | 详细调试日志 | `diagnostic` | 模块处理事件日志限频 |
| 首页 | 搜索框小插件 | `plus` | `AbsHomeSearchBar.getAiPickSpeaker(): View` |
| 首页 | 语音搜索 | `voice` | `AbsHomeSearchBar.getMVoiceContainer(): FrameLayout` |
| 首页 | 相机入口 | `camera` | `AbsHomeSearchBar.getMCameraContainer(): FrameLayout` |
| 首页 | AI 入口 | `ai` | `HomePage.getAiAgentTaskFloatPanel()` 和 `getChatGuideV2BubbleView()` |
| 首页 | 左滑进入 AI | `swipe` | `HomePage.dispatchTouchEvent(MotionEvent): boolean` |
| 首页 | 双模式指示点 | `dots` | `HomePage.getDualModeIndicator()` 的非桥接实现 |
| 首页 | 书城入口 | `novel` | `HomeToolbar.d(List, boolean)`、`LauncherGridAdapter.f(List): List`、`NovelToolbarItemView`、`MenuContentPanel.d(e[]): ViewGroup` |
| 首页 | 底栏网盘入口 | `cloud` | `HomePage.getNavigationView(): View` 和工具栏的精确项键 |
| 首页 | 首页模块过滤 | `home_modules` | `LauncherGridAdapter.f(List): List`，单独按已知导航标题匹配 |
| 我的 | 推广横幅 | `profile_ads` | CMS 精确键 `cms_user_center_bussiness_banner_config` |
| 我的 | 福利中心 | `profile_welfare` | Flutter AOT 中的独立 CMS 键 `cms_user_center_welfare_config`。桥接处理由 CMS Hook 提供，实际刷新待真机验证 |
| 我的 | 福利与农场组合 | `profile_welfare_farm` | CMS 精确键 `cms_user_center_welfare_farm_new_config` |
| 我的 | 我的小说入口 | `profile_novel` | CMS 精确键 `cms_quark_user_center_novel_card_enable` |
| 设置 | AI 任务 | `lock_ai_tasks` | `mv3.a.a(String, boolean): boolean` 与 `g(String, boolean): void`，仅匹配 AI 任务键 |
| 设置 | 截图工具 | `lock_screenshot_tools` | 同一读写入口，仅匹配截图工具键 |
| 设置 | 最近导航 | `lock_recent_navigation` | 同一读写入口，仅匹配最近导航键 |
| 设置 | 隐藏升级推荐 | `update` | `UpgradeController.lambda$onCreate$0(int, al3.c): void` |
| 阅读 | 夏日任务悬浮窗 | `summer_task` | `SummerVacationReadProgressView` 构造或附着 |
| 播放器 | 网盘流畅播提示 | `cloud_play_hint` | `PlayerCenterView.B(String): void` 和 `C(CloudEntryData): void`，仅隐藏对应提示视图 |
| 播放器 | 画质音效实验 | 不可用 | 源补丁依赖伪造会员或登录状态 |
| 安全 | 网址误拦截诊断 | `url_security_diagnostics` | `UrlScanManager.z(String, UrlScanInfo, a, boolean, boolean): void`，只读数值状态 |
| 安全 | 指定网站安全例外 | 不可用 | 未确认能可靠限定到指定域名的例外接口 |
| 广告 | 已知广告域名 | `ad_dns` | Java `InetAddress` 精确域名或 DNS 后缀边界 |
| 广告 | 网页广告 | `web_ads` | Android `WebViewClient` 的 HTTP(S) 子资源，排除主文档 |

个人中心 CMS 按已确认的 String 返回入口分别注册。配置读取异常时使用空快照，功能进入关闭状态，后续可重读恢复。控制面板保存后向夸克主进程发送配置通知，Hook 下一次执行读取新快照。独立开关关闭后停止后续处理，已被模块直接隐藏的视图尝试恢复。已经构建过的适配器列表、菜单或 Flutter 卡片需要应用重新创建。Android WebView 和 Java DNS 过滤的覆盖范围取决于目标进程实际使用的网络路径。

## 已执行检查

| 检查 | 结果 |
| --- | --- |
| JDK 17 / Gradle 8.10.2 编译和打包 | 本机通过 |
| Android Lint | 本机通过，存在警告 |
| 24 个开关键、默认值、独立保存及旧配置优先级 | JVM 配置测试及源码接线检查通过 |
| 总开关与配置变更 | 静态检查通过，真机未验证 |
| 配置持久化、跨进程读取 | 已检查 `SharedPreferences` 写入、Provider 批量读取、`ContentObserver` 通知路径，真机未验证 |
| Hook 签名、注册隔离 | 目标 APK 对照和静态检查，运行时注册和异常隔离未验证 |
| 安装、LSPosed 识别、夸克启动 | 真机未验证 |
| 普通网页、多个标签、播放器和逐项开关效果 | 真机未验证 |
| 关闭模块恢复夸克原有行为 | 真机未验证 |

本机 `adb devices -l` 未发现连接设备。APK 使用本机 Android 调试签名。覆盖安装旧 APK 要求与旧签名一致。
