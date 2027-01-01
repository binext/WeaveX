<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="112" alt="WeaveX" />

  <h1>WeaveX</h1>

  <p>在原有体验上，织入新的能力。</p>

  <p><a href="https://github.com/binext/WeaveX/releases"><img alt="GitHub Releases" src="https://img.shields.io/github/v/release/binext/WeaveX?label=Release&color=3281e5"></a> <img alt="Android" src="https://img.shields.io/badge/Android-12%2B%20recommended-3281e5"> <a href="LICENSE"><img alt="GPL-3.0" src="https://img.shields.io/badge/License-GPL--3.0-3281e5"></a></p>

  <p><a href="https://github.com/binext/WeaveX/releases">版本下载</a> · <a href="docs/README.md">使用文档</a> · <a href="https://github.com/binext/WeaveX/issues">问题反馈</a></p>
</div>

## 项目简介

WeaveX 是由 [BiNExt](https://github.com/binext) 独立维护的 Android 微信增强模块，基于 Xposed / LSPosed 框架，为微信提供更丰富的交互体验、个性化外观与日常管理工具。

项目注重功能的实用性、界面的一致性和运行的稳定性。各项功能按类别组织，可根据个人习惯独立启用和配置。

## 主要功能

| 分类 | 功能亮点 |
| --- | --- |
| 聊天与消息 | 防撤回、会话归拢与分组、消息时间增强、定时发送、输入栏菜单增强 |
| 外观与交互 | 自定义会话列表、未读标记、消息气泡、悬浮标题栏与输入框、液态玻璃、主题商城 |
| 朋友圈 | 防撤回、互动设置、显示与媒体体验优化 |
| 媒体与文件 | 自动查看原图、实况照片、图片与视频预览、语音、表情、文件管理 |
| 联系人与群聊 | 联系人管理、群成员变化提醒、群聊备注优先显示 |
| 通知与效率 | 通知增强、消息语音播报、通知免打扰、批量操作 |
| 扩展与诊断 | 脚本插件、模块自检、运行日志、适配信息管理 |

更多功能请查阅 [完整功能目录](docs/SUMMARY.md)。具体功能是否可用取决于微信版本、系统环境及模块配置。

## 兼容性

| 项目 | 建议与支持范围 |
| --- | --- |
| Android | 推荐 Android 12 及以上；源码最低 API 28，较旧系统的兼容性以实际运行情况为准 |
| 微信 | 推荐国内版 8.0.77–8.0.81；8.0.69–8.0.76 为维护范围 |
| Hook 框架 | 推荐 LSPosed，提供 Standard 与 Legacy 两种源码构建入口 |
| 发布架构 | arm64-v8a（Standard） |

详细适配范围见 [快速开始](docs/getting-started.md)。

## 安装与使用

1. 在 [GitHub Releases](https://github.com/binext/WeaveX/releases) 选择所需版本并下载安装包。
2. 在 LSPosed 中启用 WeaveX，并勾选微信作用域。使用应用分身时，分别核对相应用户空间的模块启用状态。
3. 重启微信，通过微信设置或模块应用进入 WeaveX 设置。
4. 按需开启功能；遇到异常时，可查看模块日志或使用模块自检。

| 发布渠道 | 适用场景 |
| --- | --- |
| 正式版（Stable） | 经过验收的正式发行，适合日常使用 |
| 测试版（Dev） | 提前体验新功能及修复，可能存在尚未解决的问题 |

版本可用性以 Releases 页面为准。模块设置内可选择更新渠道并检查更新。

## 使用文档

- [快速开始与兼容性](docs/getting-started.md) · [安装指南](docs/installation.md)
- [配置指南](docs/configuration.md) · [模块设置说明](docs/module-settings.md)
- [完整功能目录](docs/SUMMARY.md) · [脚本 API](docs/script-api.md)
- [1.2.0 更新说明](docs/releases/1.2.0.md)
- [常见问题](docs/faq.md) · [问题反馈指南](docs/bug-report-guide.md) · [建议反馈指南](docs/feature-request-guide.md)

## 开发与发布

| 分支 | 用途 |
| --- | --- |
| `master` | 默认分支，正式发布与稳定基线 |
| `dev` | 日常开发、集成与测试版本 |
| `feat/*`、`fix/*`、`perf/*`、`test/*` | 功能、修复、优化与测试专项，从 dev 创建 |

专项验收后合并至 dev，通过集成测试后再发布正式版本。本地构建使用 JDK 21、Android SDK / NDK 与 Rust 工具链，支持项目构建入口 `./x build --release`。

详见 [开发指南](docs/development.md) 与 [版本发布规则](VERSIONING.md)。

## 许可与致谢

本项目采用 [GPL-3.0](LICENSE) 开源许可。感谢 [WeKit](https://github.com/Ujhhgtg/WeKit)、[WCX](https://github.com/Johnny520/wcx)、[Hchat-alt-entry](https://github.com/ljh520134/Hchat-alt-entry)、[zhiyou](https://github.com/AARCNoa/zhiyou) 等开源项目及其贡献者提供的技术基础与灵感。更多鸣谢见 [使用文档](docs/README.md#致谢)。

本项目与腾讯及微信官方无隶属关系。请在获得授权、合法合规的场景中使用，并妥善备份重要数据。
