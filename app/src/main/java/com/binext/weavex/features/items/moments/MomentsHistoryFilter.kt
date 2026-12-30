package com.binext.weavex.features.items.moments

internal object MomentsHistoryFilter {
    val interactionTabs = listOf("全部", "点赞", "评论", "跳过点赞", "跳过评论", "进行中", "失败", "取消点赞", "跳过取消点赞")
    val notificationTabs = listOf("全部", "动态", "点赞", "评论", "未提醒")

    fun display(status: String) = when (status) {
        "观察到新评论", "观察到新点赞", "已入库" -> "本机已入库"
        "已提交" -> "待确认"
        else -> status
    }

    fun confirmed(status: String) = status in setOf("服务端已确认", "观察到新点赞", "观察到新评论", "已取消点赞", "已入库", "成功")

    fun matches(tab: String, action: String, status: String, interaction: Boolean): Boolean {
        if (tab == "全部") return true
        if (interaction) return when (tab) {
            "跳过点赞", "跳过评论", "跳过取消点赞" -> status == "跳过" && action == tab.removePrefix("跳过")
            "失败" -> status == "失败"
            "进行中" -> status == "等待执行" || status == "已提交" || status == "结果未知"
            else -> action == tab && confirmed(status)
        }
        return when (tab) {
            "动态" -> "动态" in action && ("发布" in action || action == "好友删除动态")
            "未提醒" -> status !in setOf("已提交系统通知", "已请求铃声", "已请求振动", "已请求铃声和振动")
            else -> tab in action
        }
    }
}
