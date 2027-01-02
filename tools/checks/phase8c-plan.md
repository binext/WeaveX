# 第八批 8C · 自动抢红包设置迁移

2027-01-02 · [dev.90](https://github.com/binext/WeaveX/actions/runs/53274251560) 反馈后继续实施。以下改动已在专项分支完成，尚未出包或真机验收。

## 页面与保存

- [红包编辑器](../../app/src/main/java/com/binext/weavex/features/items/payment/RedPacketEditor.kt) 与群成员变动提醒共用 [弹窗宿主](../../app/src/main/java/h/Hchat/ui/miuix/RuleSettingsDialog.kt)。保留原入口的引擎就绪检查。移除原红包全屏页和专用进退场动画。页面滚动时保留底栏与保存提示。
- [默认参数](../../app/src/main/java/com/binext/weavex/features/items/payment/RedPacketDraft.kt) 保留原主表的 32 个配置键。旧主表另有一个重复写入的铃声 URI，现仅在选定铃声后与模式一起写入。主表按改动提交，保留关联的回复兼容字段、通知回退文案和关键词设置。保存前比对原值，提交后回读。多键写入失败无法保证回滚。
- 分类与弹窗均使用 RedPacketSwitch.request。主表不写引擎开关和确认标记。即时选项、主表和规则的生效时机见[使用说明](../../docs/features/payment/auto-open-red-packets.md)。
- [模板和聊天规则](../../app/src/main/java/com/binext/weavex/features/items/payment/RedPacketRules.kt) 独立保存。锁内重新读取绑定，保留无关聊天的并发变化。目标聊天、删除影响范围、模板或默认模板 ID 变化时停止提交。未主动删除的失效模板保持原有异常状态。
- [选人和回复步骤](../../app/src/main/java/h/Hchat/ui/miuix/MiuixSettingsPagePages.kt) 在弹窗内逐层返回。红包回复编辑单条时，返回还原本次编辑前的步骤列表，完成只更新上层草稿。自动收款沿用原有页面。通知和回复子页可单独恢复文案默认值。

## 已完成检查

- 对照 dev.90 检查主表键集合、消息时间的八个配置键和默认值、群提醒三项恢复范围。功能登记快照 324 项，退役资产源码扫描通过。
- JVM 隔离样例提取草稿保存与规则合并函数，使用内存偏好和模拟编解码验证无改动、冲突、提交失败、回读不一致、即时设置隔离、明确关闭、失效模板及删除前绑定变化。未验证设备存储与真实编解码。
- 用缓存依赖进行 Kotlin 前端检查，已修复同名旧设置类造成的配置引用问题。现有导航宿主的 LocalNavigationEventDispatcherOwner 在本地缓存缺少 navigationevent-compose 时无法解析。项目已声明该依赖，本轮未改动这两处引用。尚未进行完整构建。

## 待验收

1. 用隔离配置检查两个总开关入口、取消开启、关闭后重开、主页面取消。只测试设置，不触发真实领取、转账、通知或群内发送。
2. 核对私聊与群聊延迟边界、随机区间倒置、旧名单、选择器取消、回复步骤新增与移动、收藏选择和多层返回。
3. 测试取消铃声选择、恢复文案、独立保存模板、删除影响数、失效模板、批量绑定、默认继承和新群保护并发写入。复查自动收款共用编辑器。
4. 核对深浅色、窄屏、大字号、键盘、返回手势与列表位置。复测 [8A](phase8a-plan.md) 的字号和颜色及 [8B](phase8b-plan.md) 的恢复默认。
5. 若出现意外开启、绑定扩大、旧值丢失或页面回退错位，暂停推广。按提交逆序撤回对应改动，保留第七批开关修复。
