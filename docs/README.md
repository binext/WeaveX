# WeaveX 使用文档

WeaveX 是一款面向 Android 微信的增强模块，由 [BiNExt](https://github.com/binext) 独立维护。通过 Xposed / LSPosed 加载，提供聊天、界面、联系人、朋友圈、通知及效率工具等功能。各功能可按需启用。

请先阅读 [快速开始](getting-started.md) 和 [安装指南](installation.md)，再按需查看功能说明。实际支持情况以设备、微信版本与模块设置为准。

## 特色功能

### 聊天

- **防撤回**：两种展示样式二选一 —— 新版「原消息半透明 + 文本 / 图标徽标」，或旧版「插入一条系统提示」（提示内容与时间格式可自定义）；支持把历史遗留的旧版系统提示一键迁移为新样式
- **AI 自动回复 / 关键词自动回复 / 长按智能回复**：可指定触发条件与生效群聊；长按智能回复默认跟随统一 AI 接口配置，AI 工作台入口支持双击 / 长按消息菜单两种方式切换
- **对话分组 / 对话归拢 / 超级对话置顶**：主页 Tab 分类、多个对话收进文件夹
- **定时发送（图片 / 视频支持一次多选，同一任务到点连续发送多条） / 群发消息 / 转发消息 / 批量撤回 / 消息复读**
- **消息过滤屏蔽、群内屏蔽指定成员**
- **Markdown 消息渲染、合并消息显示、消息进入动画、悬浮标题栏 / 输入框（外观可选跟随微信 / Telegram 浅色 / Telegram 深色 / 液态玻璃）、沉浸式状态栏**
- **群聊备注优先显示**：会话列表里群聊优先显示你设置的群备注，没设备注照常显示群名
- **消息截图**支持长按消息生成图片。

### 媒体与文件

- 自动查看原图、实况照片、半屏相册、图片与文件缓存和保存
- 语音转文字、语音批量转发、表情面板与文件管理

### 界面与主题

- 主题商城 / 四 Tab 主题背景
- 微信主页侧边栏（内置面板或负一屏）
- 美化对话列表、首页底部导航栏、主屏幕 FAB、自定义消息气泡、对话框背景模糊

### 联系人与朋友圈

- 隐藏联系人（会话 / 通讯录 / 搜索 / 朋友圈 / 通话等隐藏面全覆盖）
- 检测单向删除好友、自动同意好友申请、添加自动备注
- **群聊管理**：群设置页入口，按群配置进退群提醒、邀请人显示、关键词踢人；进群自动移出、群广告清理、群签到、群活跃统计、群成员导出
- 朋友圈防撤回、自动点赞、一键转发、拦截广告、伪集赞、朋友圈导出（Markdown / JSON）

### 红包、支付与批量操作

- 自动抢红包、抢红包金额统计、捡漏历史红包、指纹支付、自动接收转账
- 批量删除好友 / 聊天记录、批量打标签、批量免打扰、批量隐藏对话、群发消息、导出聊天记录（TXT / CSV / JSON / HTML）、导出通讯录

### AI 助手与通知

- [AI 助手](features/ai/README.md) 提供好友档案、群组、总结、说明和设置。原「实验室」入口已移到功能页。
- **通知与通话**包含[通知设置](features/notifications/README.md)和[来电与通话](features/voip/README.md)，可配置通知免打扰、消息语音播报、铃声和画中画。

### 系统、安全与自动化

- 反 Xposed 检测、Native 反检测、环境伪装、隐藏模块应用
- 虚拟定位、修改运动步数、强制平板模式、DPI 修改、灰度测试管理器
- **模块诊断**支持功能自检、故障定位和常见问题排查。
- **API 服务器**：启动 MCP 与 REST API 服务器，可让外部程序与 AI 访问微信能力

## 导航

- [🚀 快速开始](getting-started.md)
- [📥 安装指南](installation.md)
- [⚙️ 配置指南](configuration.md)
- [🔧 模块设置说明](module-settings.md)
- [📚 功能目录](SUMMARY.md)
- [❓ 常见问题](faq.md)
- [🛠 开发指南](development.md)

## 项目与反馈

- [项目仓库](https://github.com/binext/WeaveX)
- [版本下载](https://github.com/binext/WeaveX/releases)
- [1.2.0 更新说明](releases/1.2.0.md)
- [问题与建议](https://github.com/binext/WeaveX/issues)
- [版本发布规则](../VERSIONING.md)

## 致谢

[WCX](https://github.com/Johnny520/wcx)

[WeKit](https://github.com/Ujhhgtg/WeKit)

[WAuxiliary](https://github.com/HdShare/WAuxiliary_Public)

[NewMiko](https://github.com/dartcv/NewMiko/blob/archives/)

[QAuxiliary](https://github.com/cinit/QAuxiliary)

[FingerprintPay](https://github.com/eritpchy/FingerprintPay)

[WADN](https://github.com/Johnny520/wauxv_deobf_new) [WAD](https://github.com/Johnny520/wauxv_deobf)

[AARCNoa/zhiyou](https://github.com/AARCNoa/zhiyou)（AI 好友档案 / 群聊总结的早期实现参考自该项目）
