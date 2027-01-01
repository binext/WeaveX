"""检查已退役脚本入口、市场端点和终端依赖。可附加 APK 路径做静态检查，不发网络请求。"""
from io import BytesIO
from pathlib import Path
import subprocess
import sys
import zipfile


markers = (
    "hchat.103.97.179.142.sslip.io", "hchat.103.189.141.120.sslip.io",
    "github.com/ujhhgtg/wekit/releases/download/extensions",
    "pluginmarketclient", "pluginmarketsettings", "scriptpluginruntime", "scriptpluginmanager",
    "pythonscriptssettingsactivity", "extensionssettingsactivity", "pythonscriptingfeature",
    "script_plugin_api.md", "plugin-market-server.zip", ".bshs", "bsh/interpreter",
    "bsh.interpreter", "com/termux/", "com.termux.", "libtermux.so", "loadtermux",
    "h/hchat/hooks/items/script/", "h.hchat.hooks.items.script.", "wekit/python/",
)
# 检查 DEX 中编译器和登记表的类描述符。生成的 FeaturesProvider 必须继续保留。
compiler_classes = ("FeatureCatalog", "FeaturesScanner", "FeaturesKspProvider",
                    "AgentToolScanner", "AgentToolKspProvider")
markers += tuple("lcom/binext/weavex/features/" + name.lower() + ";" for name in compiler_classes)
patterns = [(s, s.encode(), s.encode("utf-16le")) for s in markers]
issues = set()


def scan(name, data):
    data = name.lower().encode() + b"\0" + data.lower()
    for label, raw, wide in patterns:
        if raw in data or wide in data:
            issues.add((name, label))


def archive(name, file, nested=True):
    with zipfile.ZipFile(file) as package:
        for entry in package.infolist():
            if entry.is_dir():
                continue
            path = name + "!" + entry.filename
            data = package.read(entry)
            if nested and entry.filename.lower().endswith((".jar", ".aar")):
                archive(path, BytesIO(data), False)
            else:
                scan(path, data)


def check():
    paths = subprocess.check_output([
        "git", "ls-files", "-z", "--", "app/src", "app/libs", "app/build.gradle.kts",
        "app/proguard-rules.pro", "gradle/libs.versions.toml",
    ]).decode().split("\0")
    for path in filter(None, paths):
        if path.endswith((".jar", ".aar")):
            archive(path, path)
        else:
            scan(path, Path(path).read_bytes())
    main = Path("app/src/main")
    updater = (main / "java/com/binext/weavex/utils/AppUpdater.kt").read_text()
    if "api.github.com/repos/binext/WeaveX/releases" not in updater:
        raise SystemExit("需复核版本更新入口")
    loader = (main / "java/h/Hchat/loader/utils/NativeLibraryLoader.java").read_text()
    for method in ("loadDexKit", "loadSilkCodec", "loadCrashGuard"):
        if method not in loader:
            raise SystemExit("需复核原生加载入口 " + method)
    for artifact in sys.argv[1:]:
        with zipfile.ZipFile(artifact) as package:
            if not {"AndroidManifest.xml", "classes.dex"} <= set(package.namelist()):
                raise SystemExit("缺少 APK 清单或主 DEX")
        archive(artifact, artifact)
    if issues:
        for path, label in sorted(issues):
            print(path, label)
        raise SystemExit("请复核退役资产")
    print(f"Retired markers OK, {len(paths) - 1} tracked files, {len(sys.argv) - 1} APK(s)")


if __name__ == "__main__":
    check()
