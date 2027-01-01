package com.binext.weavex.activity.settings

import com.binext.weavex.features.core.FeatureIds as Id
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

        fun group(title: String, vararg ids: String) {
            val group = titles.size
            titles.add(title)
            ids.forEachIndexed { index, id ->
                check(ranks.put(id, Rank(group, index)) == null) { "重复展示 $id" }
            }
        }
    }

    private fun category(block: Category.() -> Unit) = Category().apply(block)

    private val categories = mapOf(
        FeatureCategory.CHAT.title to category {
            group("保护与过滤",
                Id.AntiMessageRecall, Id.MessageFilterShield, Id.AntiSecMsg,
                Id.SendSecMsg, Id.DisablePat,
            )
            group("消息显示",
                Id.DisplayMessageDetails, Id.MessageTimeEnhancements, Id.MarkdownRendering,
                Id.ModifyTextMessageDisplay, Id.MergeMessagesIntoGroups, Id.DisableMessageCollapsing,
                Id.HideMessagesAvatars, Id.MessageEntranceAnimation, Id.QuickBackToBottom,
            )
            group("消息操作与菜单",
                Id.SwipeMessageOperations, Id.QuickRemoveQuote, Id.QuickRevokeAndEdit,
                Id.BatchRevoke, Id.RepeatMessages, Id.MessageScreenshot,
                Id.MergeChatMessageContextMenuItems, Id.RemoveChatMessageContextMenuItems,
            )
            group("会话管理",
                Id.ConversationAggregation, Id.AddToAggregationFolder, Id.ConversationGrouping,
                Id.SuperConversationPinning, Id.DisablePinnedChatsCollapsing,
            )
            group("输入与发送",
                Id.ChatInputBarEnhancements, Id.ChatToolbar, Id.ForceEnableAllTools,
                Id.CustomChatInputBarPlaceholderText, Id.DisableSpeechToTextButton, Id.DisableTypingStatusUploading,
                Id.MentionMembers, Id.SendCardMessage, Id.FabricateChatHistoryMessage,
            )
            group("回复与定时",
                Id.KeywordAutoReply, Id.AIAutoReply, Id.NudgeAutoReply,
                Id.SmartLongPressReply, Id.ScheduledMessage,
            )
            group("转发与多选",
                Id.ForwardMessages, Id.RemoveMessageSelectionLimit, Id.RemoveMessageBatchForwardLimit,
            )
        },
        FeatureCategory.CONTACTS.title to category {
            group("资料与入口",
                Id.ShowWxIdInContactDetails, Id.ShowFriendAddedTime, Id.CustomLocalFriendAvatars,
                Id.QuickOpenMoments, Id.DisplayHiddenContactSettings,
            )
            group("好友管理",
                Id.AutoRemarkNewFriends, Id.AutoAcceptFriendRequests, Id.DetectDeletedFriends,
                Id.ModifyFriendsCount, Id.HideContacts,
            )
        },
        FeatureCategory.GROUPS.title to category {
            group("群聊显示",
                Id.GroupRemarkTitle, Id.DisplayGroupMemberRoles, Id.RemoveGroupMemberNicknameControlCharacters,
                Id.RemoveGroupMemberNicknameLengthLimit, Id.LimitGroupMemberNicknameLength,
            )
            group("成员信息",
                Id.DisplayGroupMemberInviter, Id.DisplayGroupMemberMessages, Id.DisplayGroupMemberRealNamesLastChar,
                Id.BruteForceGroupMemberRealNamesFirstChar,
            )
            group("消息与免打扰",
                Id.GroupMemberBlock, Id.AutoDndAfterJoinGroup,
            )
            group("群管理与公告",
                Id.GroupChatManage, Id.GroupModerators, Id.GroupAdminCommand,
                Id.GroupNoticePublisher,
            )
            group("入群与成员管理",
                Id.GroupMemberChangeEntry, Id.GroupWelcomeMessage, Id.GroupAutoKick,
                Id.KeywordKickMember, Id.GroupAdKick,
            )
            group("签到与统计",
                Id.GroupCheckIn, Id.GroupInviteStats, Id.GroupStats,
                Id.GroupMemberExport,
            )
        },
        FeatureCategory.MOMENTS.title to category {
            group("保护与过滤",
                Id.AntiMomentsDelete, Id.AntiMomentCommentsDelete, Id.MomentsKeywordFilter,
                Id.RemoveMomentsAds,
            )
            group("通知与浏览",
                Id.MomentsNotification, Id.AlwaysShowInteractionEntry, Id.EnhanceQuery,
                Id.AutoRefresh, Id.OpenDetailsOnItemClick, Id.DisableVideosAutoPlay,
                Id.NoCloseVideoPlayerOnClick,
            )
            group("发布与转发",
                Id.NoCompressUploadedImages, Id.MomentsEditorBackOptimization, Id.CustomSourceApp,
                Id.RepostMoments, Id.AutoRepostMoments, Id.ForwardMessagesToMoments,
            )
            group("点赞与评论",
                Id.AutoLikeMoments, Id.AutoCommentMoments, Id.FakeMomentsLikes,
                Id.FakeMomentsComments,
            )
            group("详情显示",
                Id.DisplayDetails, Id.CustomDetails,
            )
            group("数据管理",
                Id.MomentsExport, Id.BatchDeleteMoments,
            )
        },
        FeatureCategory.PAYMENT.title to category {
            group("红包",
                Id.AutoOpenRedPackets, Id.DisplayRedPacketDetails, Id.OpenHistoryRedPackets,
            )
            group("转账与支付",
                Id.AutoAcceptTransfers, Id.FingerprintPay,
            )
            group("余额显示",
                Id.ModifyWalletBalanceDisplay, Id.ModifyTransferWalletBalanceDisplay,
            )
        },
        FeatureCategory.MEDIA.title to category {
            group("图片与视频",
                Id.HalfScreenAlbumPicker, Id.AutoEnableNoCompressOnSendMedia, Id.AutoSelectLivePhotoOnSend,
                Id.AutoEnableSendAsMediaGroup, Id.RemoveSendMediaCountLimit, Id.AutoViewOriginalMedia,
                Id.DownloadImagesToLocalStorage, Id.AutoCacheImages,
            )
            group("语音消息",
                Id.AutoSpeechToText, Id.VoiceMessagePlaybackOptimization, Id.VoicePanel,
                Id.SendVoiceFile, Id.SaveVoicesToLocalStorage, Id.ForwardFavoriteVoices,
                Id.VoiceBatchForward, Id.FakeVoiceDuration,
            )
            group("表情与贴纸",
                Id.StickerPanel, Id.SaveToPanel, Id.SaveStickersToLocalStorage,
                Id.ViewStickerAsImage, Id.StickersManagerEnhancements, Id.UnlockCustomEmojiLimit,
                Id.EmojiGameControl, Id.BlockAbnormalSizeStickers,
            )
            group("文件管理",
                Id.AutoCacheFiles, Id.DownloadFilesToLocalStorage, Id.RedirectDownloadPath,
                Id.BypassRiskFileBlocking,
            )
        },
        FeatureCategory.CHANNELS.title to category {
            group("公众号",
                Id.RemoveOfficialAccountAds, Id.UseLegacyOfficialAccountsView, Id.UseMultiWebViewForOfficialAccounts,
            )
            group("视频号",
                Id.DownloadMedia, Id.RemoveCommentAds, Id.DisableCommentSizeLimit,
                Id.FinderLayoutGuard,
            )
        },
        FeatureCategory.MINI_PROGRAMS.title to category {
            group("入口与启动",
                Id.DisableMainPagePullDown, Id.SkipSplash,
            )
            group("广告",
                Id.RemoveSplashAds, Id.RemoveEmbeddedAds, Id.RemoveVideoAds,
                Id.SkipRewardedAds,
            )
            group("限制与调试",
                Id.RemoveMenuLimits, Id.BypassUnderageGamingLimit, Id.SpoofHostVersion,
                Id.ErudaConsole,
            )
        },
        FeatureCategory.NOTIFICATIONS.title to category {
            group("通知设置",
                Id.NotificationsEvolved, Id.NotifyQuiet, Id.TtsAnnounce,
            )
            group("来电与通话",
                Id.BlockVoipRingtone, Id.PipVoip, Id.RemoveLimitsDuringCalls,
                Id.VirtualVoipVideo,
            )
        },
        FeatureCategory.APPEARANCE.title to category {
            group("主题",
                Id.Themes, Id.ThemeStore, Id.TabTheme,
            )
            group("首页与导航",
                Id.ReplaceNavigationBar, Id.HomeSidePanelFeature, Id.AddMainScreenFab,
                Id.BeautifyConversationList,
            )
            group("首页右上角菜单",
                Id.ModuleSettings, Id.OpenMomentsMessages, Id.MarkAllAsRead,
                Id.QuickHideConversations, Id.ToggleAllConversationsVisibility, Id.KillHostProcess,
            )
            group("页面精简",
                Id.HideHomeScreenSwipeDownPage, Id.HideDiscoverTabPageItems, Id.HideMeTabPageItems,
                Id.HideOtherDevicesBanner,
            )
            group("聊天界面",
                Id.CustomMessageBubbles, Id.FloatingChatFooter, Id.FloatingChatHeader,
                Id.ImmersiveStatusBar,
            )
            group("全局外观",
                Id.RoundAvatars, Id.CenterProfileCard, Id.ApplyDialogBackgroundBlur,
                Id.BeautifyActivityTransitionAnimation, Id.CustomDpi,
            )
        },
        FeatureCategory.PROFILE.title to category {
            group("个人信息",
                Id.SetProfileNickname, Id.UploadTransparentAvatars, Id.RemoveSignatureLimits,
                Id.ClearProfileDetails,
            )
        },
        FeatureCategory.BATCH.title to category {
            group("会话管理",
                Id.BatchMarkAsRead, Id.BatchMuteConversations, Id.BatchHideConversations,
                Id.BatchClearConversationsByCategory, Id.BatchDeleteChatHistory,
            )
            group("好友与公众号",
                Id.BatchAddLabel, Id.BatchDeleteFriends, Id.BatchUnsubscribeOfficialAccounts,
            )
            group("群发与导出",
                Id.MassSendMessage, Id.ContactExport, Id.ExportChatHistory,
            )
        },
        FeatureCategory.SYSTEM.title to category {
            group("登录与应用隐藏",
                Id.AutoApproveDeviceLogin, Id.HideModuleFromAppList,
            )
            group("存储与运行",
                Id.PreventModuleDataDeletion, Id.AutoCleanCache, Id.DisableLowAvailableStorageDetection,
                Id.DisableHostHotUpdates, Id.PowerSaver,
            )
            group("界面与提醒",
                Id.DisableHighBrightness, Id.DisableResumeWatchingToast, Id.DisableShareScreenshotToast,
                Id.PredictiveBackGestures, Id.UseLegacyWalletViewInMePage,
            )
            group("网页与扫码",
                Id.LinkExternalAppJump, Id.EnableWebViewFeatures, Id.DisableWebViewSafetyWarnings,
                Id.RemoveArticleAds, Id.QrCodeRecord, Id.RemoveQrCodeScanLimit,
            )
            group("设备与环境",
                Id.ForceTabletMode, Id.FakeLocation, Id.SpoofEnvironment,
                Id.NativeAntiDetection, Id.NerfBackgroundProcessChecker, Id.PreventXposedDetection,
                Id.RemoveExternalAppSharingSignatureVerify,
            )
            group("微信运动",
                Id.ModifySportsStepCount, Id.SportLikeAll,
            )
            group("实验与服务",
                Id.FeatureFlagManager, Id.ApiServer,
            )
        },
        FeatureCategory.DEBUG.title to category {
            group("诊断与日志",
                Id.CopyWeChatDebugInfo, Id.RedirectHostLogs, Id.ProfileMemory,
                Id.ResetDexCache,
            )
            group("崩溃处理与测试",
                Id.CrashInterceptor, Id.NativeCrashInterceptor, Id.TriggerCrash,
            )
            group("其他测试",
                Id.LaunchInternalUrls, Id.SendPacket, Id.Experiments,
            )
        },
        FeatureCategory.HIDDEN.title to category {
            group("名单与入口",
                Id.HideContacts, Id.HideConversationSurface, Id.HideContactListSurface,
                Id.HideSearchSurface, Id.HideNewFriendsSurface, Id.HideUnreadSurface,
                Id.HideGroupMemberSurface,
            )
            group("收藏与动态",
                Id.HideFavoriteSurface, Id.HideMomentsSurface, Id.HideMomentsInlineSurface,
                Id.HideFinderLikeSurface,
            )
            group("访问与登录",
                Id.BlockHiddenChatSurface, Id.BlockHiddenProfileSurface, Id.BlockQrLogin,
            )
            group("通话与提醒",
                Id.HideVoipSurface, Id.AutoRejectVoipSurface, Id.MuteHiddenSurface,
                Id.VibrateHiddenSurface, Id.TeamSummarySurface,
            )
        },
    )

    // 仅按实际可见的成员生成分组。groupBy 保持首次出现顺序，空组自动省略。
    fun sections(category: String, items: List<BaseFeature>): List<Section> {
        val config = categories[category]
        return sort(category, items).groupBy { feature ->
            config?.ranks?.get(feature.technicalId)?.let { config.titles[it.group] } ?: OTHER
        }.map { (title, members) -> Section(title, members) }
    }

    fun sort(category: String, items: List<BaseFeature>): List<BaseFeature> {
        if (items.size < 2) return items
        val ranks = categories[category]?.ranks.orEmpty()
        // Collator 仅在需要兜底时创建，避免不同线程共享可变实例。
        val chinese by lazy(LazyThreadSafetyMode.NONE) { Collator.getInstance(Locale.CHINA) }
        return items.sortedWith { a, b ->
            val left = ranks[a.technicalId] ?: last
            val right = ranks[b.technicalId] ?: last
            when {
                left.group != right.group -> left.group.compareTo(right.group)
                left.position != right.position -> left.position.compareTo(right.position)
                a.technicalId == b.technicalId -> 0 // 稳定排序保留原登记顺序
                else -> chinese.compare(a.name, b.name).takeIf { it != 0 } ?: a.name.compareTo(b.name)
            }
        }
    }
}
