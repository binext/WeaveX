# 第八批 8B · 群成员变动提醒

2027-01-02 · 基线为 [dev.88 源码](https://github.com/binext/WeaveX/commit/dc3f2a11e4325bd60bedb85eb03b5e6e5a289db2)。[8A](phase8a-plan.md) 的两个表单已完成初测。已按确认方案撤下独立全屏导航，改用同一设置弹窗。dev.89 初测反馈整体效果尚可。下列交互调整在初测后提交，仍待真机复测。

## 改造前核对

- [功能入口](../../app/src/main/java/com/binext/weavex/features/items/contacts/GroupMemberChangeEntry.kt) 已去掉独立开关。[分类列表](../../app/src/main/java/com/binext/weavex/activity/settings/FeaturesPager.kt) 用 GroupNoticeState 展示退群、邀请详情、群内真实回复三种状态。读取失败有独立提示。沿用第七批结果。
- [群聊管理](../../app/src/main/java/com/binext/weavex/features/items/contacts/GroupChatManage.kt) 的总配置与单群入口会改本地提醒。退群与邀请详情共用范围，从全部群切为指定群会同时影响两者。保留已有的共享范围提示，后续核对单群入口是否需补充影响说明。不把本地范围复制到回复监听群。
- [原编辑页](https://github.com/binext/WeaveX/blob/dc3f2a11e4325bd60bedb85eb03b5e6e5a289db2/app/src/main/java/h/Hchat/ui/miuix/MiuixSettingsPageSections.kt#L6428) 的 GroupLeaveMonitorMiuixPage 已分为本地系统消息和群内自动回复。主页面保存写 41 项，其中监听群在选择器返回时也会立即写入。直接返回主页面不能撤销该次选择。模板、绑定、单群配置和删除操作也有各自的写入点。
- [运行逻辑](../../app/src/main/java/h/Hchat/hooks/items/groupleave/GroupLeaveMonitorRuntime.kt) 的 handleMemberReply 先检查真实回复开关和群是否在监听名单，再按模板或默认事件配置判断。绑定到已禁用模板的群不会自动沿用默认回复。删除模板解除绑定后可能重新采用默认规则。空监听名单不代表全部群。

## 实施结果

[设置入口与主草稿](../../app/src/main/java/com/binext/weavex/features/items/contacts/GroupNoticeEditor.kt) 使用 showSettingsDialog。主表、提醒样式、默认回复、发送参数、监听群管理、模板列表、批量绑定、模板和单群编辑复用 [SettingsListPanel](../../app/src/main/java/com/binext/weavex/ui/content/SettingsListPanel.kt)。沿用 8A 的标题、分组、输入框、操作栏、双层箭头与渐隐，列表按内容收缩。删除旧全屏页面及转场。弹窗逐级返回，主表草稿和各层列表位置由上层持有。

- [规则和模板](../../app/src/main/java/com/binext/weavex/features/items/contacts/GroupNoticeRules.kt) 的监听群与批量绑定按可见条目绘制。模板删除提示受影响的绑定数，单群删除增加确认。
- [输入与占位符](../../app/src/main/java/com/binext/weavex/ui/content/SettingsFields.kt) 使用统一输入框与紧凑占位符标签。链接颜色使用 WeColorField。保留 [媒体类型与顺序](../../app/src/main/java/com/binext/weavex/features/items/contacts/GroupNoticeMedia.kt)、文件选择桥、示例预览和原始变量。
- [群聊与收藏选择器](../../app/src/main/java/h/Hchat/ui/miuix/RulePickerPanel.kt) 在弹窗内共用选择、筛选与搜索逻辑。其他入口继续使用原容器。确认框、颜色选择、媒体预览和系统文件选择器仍按各自交互打开。
- [保存逻辑](../../app/src/main/java/com/binext/weavex/features/items/contacts/GroupNoticeDraft.kt) 对比 40 个主表字段，校验改动值并回读。发现同字段冲突时提示重新核对。主表不再重复提交监听群。名单兼容逗号和竖线，选群时保留尚未加载出的旧 ID。多键写入没有事务回滚保证。
- 继续复用已有引擎注册、存储、选择器和媒体接口。未修改监控、消息发送、备份键和特性 ID。第七批分类入口的真实状态摘要保留。

| 页面 | 操作与反馈 | 生效时机 |
|---|---|---|
| 本地系统消息 | 退群系统消息、进群邀请详情独立切换。说明只在本机显示，共享群范围。指定群显示数量，空名单明确提示 | 主页面保存 |
| 提醒消息样式 | 变量插入、两种示例预览、链接颜色。显示十六进制色值，未编辑不改原存储值 | 完成返回主页面草稿 |
| 群内自动回复 | 明示会向群内发送消息。监听群数量、个性化规则与默认进退群策略分开显示 | 总开关、默认内容及发送参数由主页面保存 |
| 选择监听群 | 选择变化时列出新增、移除和结果数量，明确立即生效。确认前不写，取消保持原名单。仅取消监听与删除群配置区分处理 | 单独确认，主页面不重复写入 |
| 模板、单群配置和批量绑定 | 保留各自保存入口，提示独立生效。已保存的内容不受主页面返回影响 | 子页面独立提交 |

单群绑定和方式选项沿用即时写入，取消主表不会回退。具体见[使用说明](../../docs/features/contacts/group-chat-manage.md)。

## 弹窗共用规则

以下规则适用于本轮两处编辑器。后续有同类需求的设置页复用现有组件。

- **固定提示**。在 SettingsListPanel 的标题下用 12 sp 文字和信息图标说明保存或返回的后果。提示随页面切换，正文滚动时保留。参数解释和示例仍放在对应字段旁。
- **逐级返回**。提醒消息样式、默认进群回复、默认退群回复和发送方式与延迟共用 [逐层草稿](../../app/src/main/java/com/binext/weavex/features/items/contacts/NoticeDetails.kt)。进入时记录当前值。「返回」放弃本层修改，「完成」将修改带回上一级，最终由主页面保存。独立保存的模板、名单、绑定与单群选项不纳入草稿还原。
- **占位符**。[SettingsTokenPicker](../../app/src/main/java/com/binext/weavex/ui/content/SettingsTokenPicker.kt) 在单模板框有六个以内的标签时全部展示，更多时先显示两行。多模板框默认折叠，同页仅展开一组。初始光标在末尾，点标签替换选区或按光标插入，连续点击顺序插入。标签与实际写入的变量分开维护。
- **预览**。[SettingsPreview](../../app/src/main/java/com/binext/weavex/ui/content/SettingsPreview.kt) 采用适配深浅色的中性背景、12 dp 圆角和内边距、1 dp 主题色描边（38% 不透明度）和 12 sp 半粗体主题色标题。消息时间按草稿字号分别展示深浅色示例，群提醒以 12 sp 居中展示并保留微信号链接颜色。

- **恢复默认**。dev.90 初测反馈整体良好，发现消息时间预览未采用配置字号与颜色。后续调整将两个模式同时展示。样式面板复用 SettingsReset，确认范围后仅修改草稿。复测时覆盖取消确认、返回、主页面取消、保存后重开及未启用模板。

## 检查结果

- dev.89 之后的改动通过 Kotlin 与 Compose 局部编译。逐项比对 dev.89 的 40 个主表配置键、对应字段与读取默认值，结果一致。JVM 隔离检查覆盖从编辑器提取的逐层草稿操作、标签显示数量、同页互斥展开、初始追加、连续插入及正反选区替换。未在设备上运行这些改动。

- 使用 JDK 21、缓存依赖和当前功能基类进行 Kotlin 与 Compose 局部编译。范围含弹窗、编辑页、规则、公共组件以及从共用文件取出的两个选择器函数。未完整编译原有大型宿主文件，未构建 APK。
- JVM 隔离偏好样例检查 13 项，覆盖未改动不写、旧名单、单独保存、外部冲突、颜色、延迟以及模拟写入失败。未操作真实群或发送消息。
- 静态对照原主页面 41 个写入键，确认 40 个草稿字段和独立监听群名单全部对应，原全屏路由无引用。功能声明快照 324 项，退役资产源码扫描通过。真机复测后再推进 [8C 自动抢红包](phase8c-plan.md)。

## 验收与回退

- 复测时，在提醒样式、默认回复、发送参数、模板和单群设置中滚到底部，核对标题下的提示与实际保存行为一致。由默认回复进入发送参数，分别试「返回」「完成」，再从默认回复返回，确认只恢复对应层级的修改。
- 在消息时间和群提醒中核对单框标签、多框切换、展开收起、选区替换和预览。检查窄屏、大字号、键盘弹出、深浅色下的边框、正文可读性和底部操作空间。
- 只用隔离偏好和模拟群数据检查回复路径，不在真实群触发发送。覆盖全部群、指定空名单、一个群、多个群，开关组合及返回、取消、重开。只改本地提醒时回复配置不得变化。
- 选群无变化不写。新增、取消监听、清空、放弃确认分别核对。监听群已保存后，主页面保存与返回都不得覆盖名单。检查旧模板、绑定和单群覆盖仍可读。
- 检查两个入口交替修改、写入失败、主号与分身隔离、深浅色、大字号、键盘、逐级返回和滚动位置。实测范围按构建编号另记。
- 若出现范围误扩、意外启用、旧值丢失或页面回退错位，暂停推广。按提交逆序回退相应页面和写入调整，保留第七批入口与状态修复。
