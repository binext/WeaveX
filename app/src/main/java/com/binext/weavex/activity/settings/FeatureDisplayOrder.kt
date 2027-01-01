package com.binext.weavex.activity.settings

import com.binext.weavex.features.core.BaseFeature
import java.text.Collator
import java.util.Locale

/** 只对可见项的副本排序。分类顺序由 FEATURE_CATEGORIES 决定，注册及开关执行顺序不变。 */
internal object FeatureDisplayOrder {
    data class Section(val title: String, val items: List<BaseFeature>)

    private data class Rank(val group: Int, val position: Int)
    private val last = Rank(Int.MAX_VALUE, Int.MAX_VALUE)
    private const val OTHER = "其他"

    private class Category {
        val titles = mutableListOf<String>()
        val ranks = mutableMapOf<String, Rank>()

        fun group(title: String, vararg names: String, unordered: List<String> = emptyList()) {
            val group = titles.size
            titles.add(title)
            names.forEachIndexed { index, name -> ranks[name] = Rank(group, index) }
            unordered.forEach { ranks[it] = Rank(group, Int.MAX_VALUE) }
        }
    }

    private fun category(block: Category.() -> Unit) = Category().apply(block)

    private val categories = mapOf(
        "聊天" to category {
            group("保护与过滤",
                "防撤回", "消息类型过滤屏蔽", "反安全消息",
                "安全消息发送", "禁用拍一拍",
            )
            group("消息显示",
                "显示消息详情", "消息时间增强", "Markdown 渲染",
                "修改文本消息显示", "合并消息显示", "禁用消息折叠",
                "隐藏消息头像", "消息进入动画", "快捷回底",
            )
            group("消息操作与菜单",
                "滑动消息快捷操作", "快捷清除引用", "一键撤回并重新编辑",
                "批量撤回", "消息复读", "消息截图",
                "消息长按菜单项合并展示", "移除消息菜单项",
            )
            group("会话管理",
                "对话归拢", "添加对话至归拢文件夹", "对话分组",
                "超级对话置顶", "禁用置顶聊天折叠",
            )
            group("输入与发送",
                "聊天输入栏增强", "聊天工具栏", "强制启用所有功能",
                "自定义输入框占位符文本", "禁用输入框快捷语音转文字", "禁止上传正在输入状态",
                "@所有人", "发送卡片消息", "伪造聊天记录消息",
            )
            group("回复与定时",
                "关键词自动回复", "AI 自动回复（独立接口）", "拍一拍自动回复",
                "长按智能回复", "定时发送消息",
            )
            group("转发与多选",
                "转发消息", "解除消息多选数量限制", "移除消息批量转发限制",
            )
        },
        "联系人" to category {
            group("资料与入口",
                "显示微信 ID", "显示添加时间", "自定义好友本地头像",
                "快捷打开朋友圈", "显示隐藏朋友设置项",
            )
            group("好友管理",
                "添加自动备注", "自动同意好友申请", "检测单向删除好友",
                "修改好友数量", "隐藏联系人",
            )
        },
        "群聊" to category {
            group("群聊显示",
                "群聊备注优先显示", "显示群成员身份", "移除群成员昵称控制字符",
                "解除群成员昵称长度限制", "限制群成员昵称长度",
            )
            group("成员信息",
                "查看群成员邀请者", "查看群成员消息历史", "显示群成员实名尾字",
                "爆破群成员实名首字",
            )
            group("消息与免打扰",
                "群内屏蔽指定成员", "加入群聊自动免打扰",
            )
            group("群管理与公告",
                "群聊管理", "群协管", "群管理命令",
                "群公告快捷发布",
            )
            group("入群与成员管理",
                "群成员变动提醒", "入群欢迎语", "进群自动移出",
                "关键词踢人", "群广告清理",
            )
            group("签到与统计",
                "群签到", "群邀请统计", "群活跃统计",
                "群成员导出",
            )
        },
        "朋友圈" to category {
            group("保护与过滤",
                "朋友圈防撤回", "朋友圈评论防撤回", "朋友圈关键词屏蔽",
                "拦截朋友圈广告",
            )
            group("通知与浏览",
                "通知提醒", "常驻互动消息入口", "朋友圈查询增强",
                "自动刷新", "点击空白处查看详情", "禁止自动播放视频",
                "单击不关闭视频播放器",
            )
            group("发布与转发",
                "上传原图", "朋友圈编辑界面返回逻辑优化", "自定义尾巴",
                "转发 & 一键转发", "自动转发", "消息转圈",
            )
            group("点赞与评论",
                "自动点赞", "自动评论", "伪集赞",
                "伪评论",
            )
            group("详情显示",
                "底部详细信息", "自定义底部详细信息",
            )
            group("数据管理",
                "朋友圈导出", "批量删除朋友圈",
            )
        },
        "红包与支付" to category {
            group("红包",
                "自动抢红包", "红包页面详情", "捡漏历史红包",
            )
            group("转账与支付",
                "自动接收转账", "指纹支付",
            )
            group("余额显示",
                "修改显示余额", "修改转账显示余额",
            )
        },
        "媒体与文件" to category {
            group("图片与视频",
                "半屏相册选择器", "自动启用发送原图", "自动勾选实况照片",
                "自动启用合并发送媒体", "移除媒体发送数量限制", "自动查看原图",
                "图片保存到本地", "自动缓存图片",
            )
            group("语音消息",
                "自动语音转文字", "语音消息播放逻辑优化", "语音面板",
                "发送语音文件", "语音保存到本地", "转发收藏语音",
                "语音批量转发", "伪装语音时长",
            )
            group("表情与贴纸",
                "表情面板", "保存到面板", "贴纸保存到本地",
                "表情消息以图片打开", "「添加的单个表情」管理器增强", "解除单个表情数量上限",
                "表情游戏控制", "拦截异常大小贴纸表情",
            )
            group("文件管理",
                "自动缓存文件", "文件下载到本地", "重定向文件下载路径",
                "解除风险文件拦截",
            )
        },
        "公众号与视频号" to category {
            group("公众号",
                "公众号去广告", "恢复旧版公众号列表", "允许公众号网页多开",
            )
            group("视频号",
                "下载媒体", "移除评论区广告", "禁用评论长度限制",
                "视频号崩溃防御",
            )
        },
        "小程序" to category {
            group("入口与启动",
                "禁止主页下滑进入最近页面", "跳过启动页面",
            )
            group("广告",
                "移除开屏广告", "移除嵌入广告", "移除视频广告",
                "跳过激励广告",
            )
            group("限制与调试",
                "去除菜单限制", "绕过防沉迷", "伪装宿主版本",
                "Eruda 调试面板",
            )
        },
        "音视频通话" to category {
            group("来电与通话",
                "屏蔽铃声", "音视频通话使用画中画", "移除通话时聊天限制",
                "虚拟视频通话",
            )
        },
        "通知" to category {
            group("通知设置",
                "通知进化", "通知免打扰", "消息语音播报",
            )
        },
        "界面美化" to category {
            group("主题",
                "主题", "主题商城", "四 Tab 主题背景",
            )
            group("首页与导航",
                "美化首页底部导航栏", "微信主页侧边栏", "主屏幕添加 FAB",
                "美化对话列表",
            )
            group("首页右上角菜单",
                "模块设置", "朋友圈消息入口", "清空未读",
                "一键隐藏对话", "显隐全部对话", "强行停止",
            )
            group("页面精简",
                "隐藏主页下滑「最近」页", "「发现」页面精简", "「我」页面精简",
                "隐藏其他设备横幅",
            )
            group("聊天界面",
                "自定义消息气泡", "悬浮输入框", "悬浮标题栏",
                "聊天页沉浸式透明状态栏",
            )
            group("全局外观",
                "圆角头像", "资料卡居中", "对话框窗口级背景模糊",
                "美化活动过渡动画", "DPI 修改",
            )
        },
        "个人资料" to category {
            group("个人信息",
                "设置微信昵称", "上传透明头像", "移除个性签名限制",
                "清空资料信息",
            )
        },
        "批量操作" to category {
            group("会话管理",
                "批量标为已读", "批量免打扰", "批量隐藏对话",
                "按类别批量清理会话", "批量删除聊天记录",
            )
            group("好友与公众号",
                "批量打标签", "批量删除好友", "公众号批量取关",
            )
            group("群发与导出",
                "群发消息", "通讯录导出", "导出聊天记录",
            )
        },
        "系统与隐私" to category {
            group("登录与应用隐藏",
                "自动批准设备登录", "隐藏模块应用",
            )
            group("存储与运行",
                "阻止微信清理模块数据", "清理缓存垃圾", "禁用存储空间不足检测",
                "禁用微信热更新", "省电模式",
            )
            group("界面与提醒",
                "禁止屏幕高亮度", "禁用「刚刚在看」提醒", "禁用「转发截图」提示",
                "预见性返回动画", "恢复旧版「我」界面卡包",
            )
            group("网页与扫码",
                "链接跳转系统打开方式", "强制启用 WebView 菜单", "禁用 WebView 安全警告",
                "去除文章广告", "二维码扫描记录", "移除二维码扫描限制",
            )
            group("设备与环境",
                "强制平板模式", "虚拟定位", "环境伪装",
                "阻止 Native 检测", "禁用微信进程状态检测器", "禁止微信检测 Xposed",
                "移除分享签名校验",
            )
            group("微信运动",
                "修改运动步数", "微信运动一键点赞",
            )
            group("实验与服务",
                "灰度测试管理器", "API + MCP 服务器",
            )
        },
        "调试" to category {
            group("诊断与日志",
                "复制调试信息", "重定向微信日志", "内存分析",
                "重置适配信息",
            )
            group("崩溃处理与测试",
                "崩溃拦截", "崩溃拦截 (Native)", "测试崩溃",
            )
            group("其他测试",
                "启动微信内部 URL", "发包调试", "测试",
            )
        },
        "密友功能" to category {
            group("名单与入口",
                "隐藏联系人", "主页会话隐藏", "通讯录隐藏",
                "搜索结果隐藏", "新的朋友隐藏", "未读角标隐藏",
                "群成员选择器隐藏",
            )
            group("收藏与动态",
                "收藏列表隐藏", "朋友圈隐藏", "朋友圈互动隐藏",
                "视频号互动隐藏",
            )
            group("访问与登录",
                "禁止进入聊天", "禁止查看资料", "拦截扫码登录",
            )
            group("通话与提醒",
                "音视频通话隐藏", "自动拒绝音视频通话", "自动免打扰",
                "密友消息震动", "微信团队汇总提醒",
            )
        },
    )

    // 仅按实际可见的成员生成分组。groupBy 保持首次出现顺序，空组自动省略。
    fun sections(category: String, items: List<BaseFeature>): List<Section> {
        val config = categories[category]
        return sort(category, items).groupBy { feature ->
            config?.ranks?.get(feature.name)?.let { config.titles[it.group] } ?: OTHER
        }.map { (title, members) -> Section(title, members) }
    }

    fun sort(category: String, items: List<BaseFeature>): List<BaseFeature> {
        if (items.size < 2) return items
        val ranks = categories[category]?.ranks.orEmpty()
        // Collator 仅在需要兜底时创建，避免不同线程共享可变实例。
        val chinese by lazy(LazyThreadSafetyMode.NONE) { Collator.getInstance(Locale.CHINA) }
        return items.sortedWith { a, b ->
            val left = ranks[a.name] ?: last
            val right = ranks[b.name] ?: last
            when {
                left.group != right.group -> left.group.compareTo(right.group)
                left.position != right.position -> left.position.compareTo(right.position)
                a.name == b.name -> 0 // 稳定排序保留原登记顺序
                else -> chinese.compare(a.name, b.name).takeIf { it != 0 } ?: a.name.compareTo(b.name)
            }
        }
    }
}
