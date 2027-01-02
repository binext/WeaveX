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
- 计数分支只存储 build.properties，LAST_BUILD_NUMBER 为已分配上限。旧方案止于 41。首次本地交付已占用 42，CI 首次分配 43。这些数字只记录迁移历史，后续接手不要重新初始化。请禁止强推和删除，允许 CI 写入。分支丢失应从备份及已交付最高号恢复，脚本不会自动重建。

## 换机、迁移与交接

### 接手时先核对，不取号

在仓库根目录运行下列命令。单分支克隆也要显式获取计数分支，不能只看本地同名分支。

```bash
git remote get-url origin
git fetch --tags origin refs/heads/build-counter:refs/remotes/origin/build-counter
git show origin/build-counter:build.properties
git log -3 --oneline origin/build-counter
git status -sb
```

确认 origin 指向 binext/WeaveX，远程地址中不能嵌入口令。如果输出包含凭据，不要转发。计数分支有独立根提交，不能合入源码分支。正常开发无需切换到计数分支。取号脚本读取远端最新提交并以它为父提交推送。并发冲突会重新读取并重试，推送成功才算取号成功。

| 字段 | 交接时的含义 |
| --- | --- |
| LAST_BUILD_NUMBER | 已分配或预留的最大编号，包括未发布和失败的构建 |
| RELEASE_FLOOR | 发布前已占用的下限。可能包含随后发布失败的编号，实际发布状态以 Releases 和 update.json 为准 |
| WEAVEX_BUILD_NUMBER | 单次构建的输入。切勿放入长期环境变量、共享配置或源码 |
| WEAVEX_UPDATE_CHANNEL | dev 或 stable。CI 显式设置，手动构建遇到 detached HEAD 时需核对渠道 |

先确认接手分支已包含新机制。尚未合入新机制的旧分支应从最新 dev 更新构建和发布脚本后再出包。不得单独在旧 master 上沿用提交计数发布。专项开发可以压缩提交。进入 master 前先确认正式版基础版本及标签未使用。

### 交接清单

1. 记录当前源码分支、提交哈希、计数分支最新哈希与两个字段、最后交付的 APK 文件名和 SHA-256、已发布标签及仍在执行的 CI。额外列出离线预留范围、已用编号和持有人，避免多人复用。
2. 重新配置 Git 身份、仓库写权限、JDK、Android SDK/NDK、Rust 与签名。签名密钥通过独立加密渠道交接。Git 凭据使用系统凭据管理器或仓库外的私有存储。不要打包工作区上级目录、凭据、未加密签名文件或含有授权信息的 Git 配置。
3. 在可信环境中备份计数历史。单独备份源码 ZIP 不包含独立计数分支。完成上面的 fetch 后可执行以下命令。

```bash
git bundle create ../weavex-counter.bundle refs/remotes/origin/build-counter
git bundle verify ../weavex-counter.bundle
```

4. 新机器第一次出包使用前述取号入口。用 Android Build Tools 验证签名及包信息，确认包名和证书与已安装版本一致，构建号更大。开发版名称末尾数字、括号内数字、更新元数据和标签后缀应相同。

```bash
apksigner verify --verbose --print-certs "$APK"
aapt dump badging "$APK" | head -1
sha256sum "$APK"
```

### 异常恢复

- 无权限、网络故障或并发重试耗尽时，先查远端日志。即使本地未收到成功响应，远端也可能已经占号。恢复后重新取号，不猜测、回退或复用编号。
- 若计数分支确实丢失，暂停所有本地和 CI 取号，确认仓库地址与权限。将备份读入独立本地恢复分支，先不推送。

```bash
git fetch ../weavex-counter.bundle refs/remotes/origin/build-counter:refs/heads/recover-counter
git show recover-counter:build.properties
```

- 对比备份、CI、所有离线预留记录、已发包和两个渠道的 update.json。用独立工作树修正恢复分支的 build.properties，保持原字段顺序。LAST_BUILD_NUMBER 至少覆盖全部已分配编号，RELEASE_FLOOR 至少覆盖已占用的最大发布号，且不能高于 LAST_BUILD_NUMBER。无法确认上限时先暂停交付，禁止从历史示例重建。
- 记录审查结果并提交修正。确认远端计数分支仍不存在后，用 `git push origin recover-counter:refs/heads/build-counter` 恢复，禁止强推。重新执行接手核对，再恢复取号和 CI。

### 涉及文件

取号及发布占号见 `.github/scripts/build_number.py`，本地入口见 `build-apk.sh`，APK 版本配置见 `app/build.gradle.kts`。CI 取号和包校验见 `.github/workflows/ci.yml`，发布元数据见 `.github/scripts/release_metadata.py`。修改命名规则时同时检查 `AppUpdater.kt` 的开发版后缀校验与升级条件。

## 分支与渠道

| 分支 | 渠道 | 版本示例 | Git 标签示例 |
| --- | --- | --- | --- |
| `master` | Stable（正式版） | `1.0.0` | `v1.0.0` |
| `dev` | Dev（测试版） | `1.1.1-dev.43` | `v1.1.1-dev.43` |
| 专项分支 | 本地测试 | `1.1.1-dev.43` | 不自动发布 |

示例仅用于说明命名规则，不代表实际已发布版本。专项从 dev 创建，验收后合并至 dev；正式发布前完成集成测试，再合并至 master。CI 在符合触发条件的 dev/master 推送中分别发布预发行版/正式版，专项分支不自动发布。

### 专项合入与历史保留

1. 在专项分支上按可独立审查、回退的功能或修复分组。将同一事项的零散修补收进对应提交，去掉已撤销的临时构建配置。保留各组中文标题及必要说明，不把整批压成一个提交。
2. 以最新远端 dev 为起点整理提交。若基线未变，用 `git diff --exit-code` 比较整理结果与验收版本，逐项核对预期差异。若 dev 已前进，先整合新增内容并复验受影响部分。
3. 经确认后将整理好的多个提交一次推送到 dev，优先快进，避免逐个触发构建。核实远端提交、文件树和发布状态后再决定是否清理专项分支。常规合入不改写已发布历史。
4. 正式发布时保留 dev 的分组提交历史，将通过集成验收的 dev 合入 master。发布标签始终指向实际出包提交，禁止为整理历史移动标签或复用构建号。

### 第七批更新日志基线

`v1.2.0-dev.85` 仍指向实际出包提交 `fa8e3a9`。第七批重排后的 dev 提交 `02c0cdb` 与它的文件树相同。若 dev 尚无更新的可达测试版标签，脚本会检查旧标签是否存在、重排提交是否在第一父链上、两者文件树是否相同。仅当旧标签已脱离当前历史且核对通过时，才以重排提交为日志起点，对外仍显示原标签。核对失败时沿用可达标签，正式版始终按正式标签比较。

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
