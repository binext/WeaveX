package com.binext.weavex.features.api.core.models

interface IWeContact {
    val wxId: String
    val nickname: String
    val displayName: String
    val avatarUrl: String
    /** 备注名（好友备注 / 群备注，公众号等没有备注的实现返回空串）。 */
    val remarkName: String get() = ""
}

// 基础用户信息模型
data class WeContact(
    override val wxId: String,
    override val nickname: String,
    val customWxId: String,
    override val remarkName: String,
    val initialNickname: String,
    val nicknamePinyin: String,
    override val avatarUrl: String,
    val encryptedUsername: String,
    val type: Int
) : IWeContact {
    override val displayName: String
        get() = if (remarkName.isNotBlank()) "$remarkName ($nickname)" else nickname
}

/** 群聊可读名称与好友备注格式一致；没有群名时只显示备注，最后回退群 ID。 */
fun formatGroupDisplayName(nickname: String, remarkName: String, wxId: String): String = when {
    remarkName.isNotBlank() && nickname.isNotBlank() -> "$remarkName ($nickname)"
    remarkName.isNotBlank() -> remarkName
    nickname.isNotBlank() -> nickname
    else -> wxId
}

// 群聊信息模型
data class WeGroup(
    override val wxId: String,
    override val nickname: String,
    val nicknameShortPinyin: String,
    val nicknamePinyin: String,
    override val avatarUrl: String,
    override val remarkName: String = ""
) : IWeContact {
    override val displayName: String
        get() = formatGroupDisplayName(nickname, remarkName, wxId)
}

enum class OfficialAccountKind(val label: String) {
    SUBSCRIPTION("订阅号"), SERVICE("服务号"), UNKNOWN("类型未知");

    companion object {
        fun fromBizType(value: Any?): OfficialAccountKind = when (value?.toString()?.toIntOrNull()) {
            0 -> SUBSCRIPTION
            1 -> SERVICE
            else -> UNKNOWN
        }
    }
}

// 公众号信息模型
data class WeOfficialAccount(
    override val wxId: String,
    override val nickname: String,
    override val avatarUrl: String,
    val kind: OfficialAccountKind = OfficialAccountKind.UNKNOWN,
) : IWeContact {
    override val displayName: String
        get() = nickname
}

// 消息模型
data class WeMessage(
    val msgId: Long,
    val msgSvrId: Long,
    val talker: String,
    val content: String,
    val typeCode: Int,
    val createTime: Long,
    val isSend: Int
) {
    val type = MessageType.fromCode(typeCode)
}
