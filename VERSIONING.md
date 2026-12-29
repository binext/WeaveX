# WeaveX 版本与发布规则

## 版本号

WeaveX 使用语义化版本（SemVer），格式为 `主版本.次版本.修订版本`。基础版本由 `app/build.gradle.kts` 中的 `weaveXBaseVersion` 统一维护。

- 主版本：重大架构或不兼容变更。
- 次版本：新增功能及较大体验改进。
- 修订版本：问题修复与小幅优化。

Android 的 `versionCode` 由所有渠道共用的独立分支 `build-counter` 分配。开发版的 `dev.N` 与构建号 N 一致。正式版只展示基础版本名，仍使用更大的构建号。每次交付单独取号，失败跳号，禁止重复使用。压缩合并、变基及重复构建同一提交均不影响计数。

### 本地和 CI

- 配置好固定签名和原生库后，在仓库根目录执行 `./build-apk.sh`。它先向 origin 申请编号，再构建 standard release。需要 Git 写权限及提交身份。
- 对其他构建入口，先执行 `n=$(python3 .github/scripts/build_number.py) && WEAVEX_BUILD_NUMBER="$n" ./x build --release --flavor standard`。不要永久设置编号环境变量。
- 离线前可用 `python3 .github/scripts/build_number.py --count 3` 预留一段编号。按升序一次性使用，若设备已装更高编号，废弃剩余低号并重新申请。无编号的本地检查和 PR 使用 local 版本、编号 1，release 不签名。
- CI 从 APK 读取编号与名称，校验申请结果后生成更新元数据。发布前以全渠道共用的 RELEASE_FLOOR 拦截乱序发布。发布失败后重新运行整个工作流取新号。正式版标签不可复用。
- 计数分支只存储 build.properties，LAST_BUILD_NUMBER 为已分配上限。迁移时从 41 之后开始，首次本地交付占用 42。在首次推送 dev 前先推送已初始化的 build-counter。请禁止强推和删除，允许 CI 写入。分支丢失应从备份及已交付最高号恢复，脚本不会自动重建。

## 分支与渠道

| 分支 | 渠道 | 版本示例 | Git 标签示例 |
| --- | --- | --- | --- |
| `master` | Stable（正式版） | `1.0.0` | `v1.0.0` |
| `dev` | Dev（测试版） | `1.1.1-dev.43` | `v1.1.1-dev.43` |
| 专项分支 | 本地测试 | `1.1.1-dev.43` | 不自动发布 |

示例仅用于说明命名规则，不代表实际已发布版本。专项从 dev 创建，验收后合并至 dev；正式发布前完成集成测试，再合并至 master。CI 在符合触发条件的 dev/master 推送中分别发布预发行版/正式版，专项分支不自动发布。

## 发布产物

发行资源统一存放在 [GitHub Releases](https://github.com/binext/WeaveX/releases)。

| 文件 | 用途 |
| --- | --- |
| `WeaveX-<version>-<flavor>-<abi>.apk` | Android 安装包，例如 `WeaveX-1.0.0-standard-arm64-v8a.apk` |
| `update.json` | 模块更新元数据 |
| `CHANGELOG.md` | 版本更新记录 |

保留 Standard 和 Legacy 构建入口，正式发行仅提供包含正确 Native 库且通过签名校验的构建，当前 CI 发布 Standard / arm64-v8a。

## 更新与签名

- 应用包名固定为 `com.binext.weavex`，发行包使用固定签名证书。
- 更新器通过 `binext/WeaveX` 读取对应渠道的 SemVer 标签与 `update.json`，核对版本、构建号、渠道与 APK 类型。
- 正式版渠道仅接收稳定发行；测试版渠道接收 dev 预发行。不会自动降级；从测试渠道切换正式渠道后，需等待更高构建号的正式发行。
- GitHub Actions 使用固定证书核验，签名材料通过 `WEAVEX_KEYSTORE_FILE`、`WEAVEX_KEYSTORE_PASSWORD`、`WEAVEX_KEY_ALIAS`、`WEAVEX_KEY_PASSWORD` 环境变量或 Gradle 属性提供。禁止将签名文件及口令提交到仓库。

## 发布前检查

- 确认版本号及构建号符合递增规则，目标标签未占用。
- 在目标微信版本与设备上完成必要的功能回归验证。
- 确认 APK 包名、签名、架构、更新渠道及发布元数据正确。
- 更新说明与本次实际变更一致。

构建方法见 [开发指南](docs/development.md)。
