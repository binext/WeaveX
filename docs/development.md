# 开发

## 1. 克隆仓库

```bash
git clone https://github.com/binext/WeaveX.git --recursive
cd WeaveX
git switch dev
```

## 2. 安装系统依赖

安装 JDK 21、Android SDK、项目指定的 NDK 和 Rust stable 工具链，并正确设置 Android SDK 环境变量。

### A. Arch Linux

```bash
# 确保已在 /etc/pacman.conf 中启用 multilib 软件源
yay -Syu lib32-glibc rustup
rustup toolchain install stable
rustup default stable
rustup target add x86_64-linux-android aarch64-linux-android armv7-linux-androideabi i686-linux-android
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "ndk;$(grep '^ndk' ./gradle/libs.versions.toml | sed 's/.*= "\(.*\)"/\1/')"
```

### B. Debian 系

```bash
sudo apt update -y && sudo apt full-upgrade -y
sudo apt install gcc-multilib rustup
rustup toolchain install stable
rustup default stable
rustup target add x86_64-linux-android aarch64-linux-android armv7-linux-androideabi i686-linux-android
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "ndk;$(grep '^ndk' ./gradle/libs.versions.toml | sed 's/.*= "\(.*\)"/\1/')"
```

### C. Windows

建议使用 WSL2 或 Linux 环境，并按上述说明配置 Android SDK、NDK 和 Rust。

## 3. 构建

构建期间会自动编译 Rust 原生库, 无须手动编译

交付带固定签名的测试包请使用 `./build-apk.sh` 自动取号。以下无编号命令仅用于编译检查，详见 [构建编号](../VERSIONING.md)。

### 变体 (Flavor)

模块提供两个入口点变体, 通过 `entrypoint` flavor 维度区分:

- **standard**: 包含现代 libxposed api 入口点 (`entry/lxp/*` 与 `META-INF/xposed/*`), 框架会优先使用 libxposed 加载. 大多数用户应使用此变体.
- **legacy**: 移除了 libxposed 入口点与相关元数据, 使框架自动回退到传统 de.robv xposed api (`Xp51HookEntry` + `assets/xposed_init`). 供设备或框架对 libxposed 兼容性差的用户使用.

两个变体共用同一份 `applicationId` 与除入口点外的所有代码资源, 由 Gradle 的 flavor source set 机制自动分离, 无须手动删除文件.

```bash
# 单独构建某个变体
./x build --release --flavor standard
./x build --release --flavor legacy

# 构建 release 变体
./x build --release
```

产物按 `变体/构建类型` 分目录输出:

```none
app/build/outputs/apk/standard/release/app-standard-arm64-v8a-release.apk
app/build/outputs/apk/legacy/release/app-legacy-arm64-v8a-release.apk
```

## 4. 安装

```bash
# standard 变体
./x run --release --flavor standard

# legacy 变体
./x run --release --flavor legacy

# 可选: 应用基准配置 (Baseline Profile)
adb shell cmd package compile -m speed-profile com.binext.weavex
```

## 5. 发布

正式构建需使用固定签名。签名环境变量、版本命名与发布流程见 [版本发布规则](../VERSIONING.md)。
