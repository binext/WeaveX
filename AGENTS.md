# WeaveX — Agent Guide

## Build

```bash
./x build           # debug (uses same signing as release)
./x build --release # release (with optimization on)
# (./x is alias to `cargo xtask` which orchestrates the build process)
```

- JDK 21
- Rust native lib auto-compiles during build (targets: `app/src/main/rust/weavex-native`). Requires:
  Rust toolchain + Android NDK targets + NDK. `configureCargo` task auto-generates `.cargo/config.toml`
  from NDK.
- AGP 9, Gradle version catalog in `gradle/libs.versions.toml`

## Project Structure

- `app/` — main Android module, entrypoints, hooks, UI, native Rust lib
- `libs/common/annotation-scanner/` — KSP annotation processor (`@Feature` scanner)
- `libs/common/libxposed-api/` — compileOnly LibXposed API interface stubs (compileOnly since they are provided by user's Xposed framework)
- `libs/common/reflekt/` — in-tree reflection utility library
- `libs/common/stubs/` — compileOnly stubs for WeChat and Android hidden classes
- `buildSrc/` — custom Gradle tasks: `GenerateMethodHashesTask` (`IResolveDex` `resolveDex` method MD5 cache), `ConfigureCargoTask` (Rust NDK linker config)

## Entry Points & Architecture

- Xposed entry: `com.binext.weavex.loader.entry.lsp10x.Lsp10xUnifiedHookEntry` (libxposed 101 & 100) and legacy Xposed API (51+) entry: `com.binext.weavex.loader.entry.xp51.Xp51HookEntry`
- Unified flow: `UnifiedEntryPoint.entry()` → `StartupAgent.startup()` → `WeLauncher.init()`
- Hook items annotated with `@Feature(path, description)`, auto-discovered by KSP annotation scanner at compile time
- Base classes: `SwitchFeature` (toggle on/off), `ClickableFeature` (toggle on/off with onClick event), `ApiFeature` (always-on), `BaseFeature` (abstract base, do not use directly)
- DEX analysis via DexKit with `IResolveDex` interface; method resolve body MD5-hashed for cache (
  `GenerateMethodHashesTask`)
- DEX-resolved targets DSL: `val methodTarget by dexMethod()` `val classTarget by dexClass()` delegate → `methodTarget.hookBefore { ... }`, `val method: Method = methodTarget.method`, `val clazz = classTarget.clazz`
- UI: Jetpack Compose + Material 3, dialogs written using `showComposeDialog` and `AlertDialogContent`
- 新增或改造设置颜色输入框时复用 `WeColorField`。默认显示十六进制色值，保留透明度与旧色名兼容。打开、取消不得改写旧配置。
- 样式编辑页在固定操作栏提供 `SettingsReset`。确认时列明影响范围，只重置草稿，允许取消。预览使用当前草稿的字号、颜色和模板。即时开关、名单与独立保存的规则不纳入样式重置。
- Config: MMKV via `WePrefs`
- Logging: via `WeLogger`

## Key Conventions

- Package namespace: `com.binext.weavex`
- Min SDK 28, target SDK 37, compile SDK 37
- Target: WeChat `com.tencent.mm`; verify supported versions against HostInfo and actual device tests. Version info in `HostInfo`
- Process targeting via `TargetProcesses`: override `startup()` to check
  `TargetProcesses.isInMain` / `TargetProcesses.currentType`. Default: main process only.
- No unit tests — manual testing on real WeChat only
- NEVER wrap `hookBefore` and `hookAfter` in a `try-catch`/`runCatching` block. They should NOT fail. If they fail, then it's the module developer's problem.
- Use `WePrefs.Companion.prefOption` delegates to declare & use preference items easily.

## Naming Conventions

- 群聊: WeChat: chatroom; WeaveX: group/群组
- 朋友圈: WeChat: sns; WeaveX: moment

## Context you need

- WeChat decompiled sources: ~/coding/wechat_8074
- Decrypted WeChat main database: ./decrypted_wechat.db

## 提交与验收

- 提交作者使用 `binext`。标题采用 `类型(模块): 中文摘要`，例如 `fix(chat): 修正语音时长输入校验`。复杂改动在正文写明原因、兼容范围和验证情况。
- 从最新远端 dev 建专项分支。按独立功能或修复拆分提交，相关检查与文档随同提交。每完成一组可独立回退的改动，立即提交并同步到已授权的 GitHub 专项分支，核对远端提交和源码树，避免环境重启丢失改动。先同步再编译，编译修复另行提交。
- 区分静态检查、构建通过与真机验收。记录实际版本、主号或分身、覆盖或全新安装、已测项目和未测范围。
- 按 [VERSIONING.md](VERSIONING.md) 整理历史。专项验收后经确认再合入 dev，正式发布单独确认。

## CI

- GitHub Actions: builds on push to `dev` / `master`; day-to-day changes on dev
- Only dev publishes test pre-releases; master publishes stable releases. Specialty branches require acceptance before integration.

- Before signed builds or handoff, read [VERSIONING.md](VERSIONING.md). Use ./build-apk.sh for local delivery. Never derive versionCode from commit count, reset build-counter, or include Git credentials in handoff archives.
