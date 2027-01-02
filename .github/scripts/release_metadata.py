"""Generate channel-specific GitHub release assets from the checked-out commit."""
import json
import os
import re
import subprocess
from pathlib import Path


# 第七批在出包后按功能拆分。保留真实标签，仅对更新日志映射等价提交。
DEV85_TAG = "v1.2.0-dev.85"
DEV85_REGROUPED = "02c0cdbeb37a3af32c29fdcf6b8bcc080b6fd894"


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def previous_tag(tags, channel, head):
    pattern = r"v[0-9]+\.[0-9]+\.[0-9]+-dev\.[0-9]+" if channel == "dev" else r"v[0-9]+\.[0-9]+\.[0-9]+"
    candidates = [tag for tag in tags if re.fullmatch(pattern, tag)]
    if channel == "dev":
        # 构建号单调递增，同秒创建的标签也能确定顺序。
        candidates.sort(key=lambda tag: int(tag.rsplit(".", 1)[1]), reverse=True)
    return next((tag for tag in candidates if git("rev-parse", f"{tag}^{{commit}}") != head), None)


def dev_baseline(previous, tags, merged):
    if (DEV85_TAG in tags and DEV85_TAG not in merged
            and (not previous or int(previous.rsplit(".", 1)[1]) < 85)
            and DEV85_REGROUPED in git("rev-list", "--first-parent", "HEAD").splitlines()
            and git("rev-parse", f"refs/tags/{DEV85_TAG}^{{tree}}") == git("rev-parse", f"{DEV85_REGROUPED}^{{tree}}")):
        return DEV85_TAG, DEV85_REGROUPED
    return previous, previous


def changelog(previous):
    if not previous:
        return "首次发布（暂无同渠道历史版本供比较）。\n"
    subjects = git("log", "--format=%s", f"{previous}..HEAD").splitlines()
    groups = [
        ("新增功能", r"^(feat|新增|添加|增加|实现)", []),
        ("修复问题", r"^(fix|修复|bug|解决|修)", []),
        ("优化改进", r"^(perf|refactor|style|优化|改善|重构|完善)", []),
        ("移除功能", r"^(remove|删除|移除|去掉)", []),
        ("其他变更", r".*", []),
    ]
    for subject in subjects:
        if subject:
            for _, pattern, items in groups:
                if re.match(pattern, subject, re.I):
                    items.append(subject)
                    break
    return "\n\n".join(f"### {title}\n" + "\n".join(f"- {item}" for item in items)
                       for title, _, items in groups if items) + "\n" if subjects else "无新的提交。\n"


def main():
    channel = os.environ["RELEASE_CHANNEL"]
    if channel not in ("stable", "dev"):
        raise ValueError(f"Invalid release channel: {channel}")
    head = git("rev-parse", "HEAD")
    config = Path("app/build.gradle.kts").read_text()
    base_version = re.search(r'val weaveXBaseVersion = "([0-9]+\.[0-9]+\.[0-9]+)"', config)[1]
    roots = git("rev-list", "--max-parents=0", "HEAD").splitlines()
    if len(roots) != 1:
        raise RuntimeError("WeaveX requires one independent root commit")
    baseline = roots[0]
    count = int(os.environ["APK_CODE"])
    version = os.environ["APK_VERSION"]
    expected = f"{base_version}-dev.{count}" if channel == "dev" else base_version
    if not 42 <= count <= 2_100_000_000 or version != expected:
        raise ValueError("APK version does not match channel and build number")
    if not Path(f"artifacts/WeaveX-{version}-standard-arm64-v8a.apk").is_file():
        raise FileNotFoundError("Missing versioned release APK")
    tag = f"v{version}"
    tags = git("tag", "--list").splitlines()
    if tag in tags:
        raise RuntimeError(f"Tag already published: {tag}")
    merged = git("tag", "--merged", "HEAD", "--sort=-creatordate").splitlines()
    previous = previous_tag(merged, channel, head)
    # 首次正式发行也应列出独立开发基线之后的实际变更。
    if channel == "stable" and previous is None and baseline != head:
        previous = baseline
    range_base = previous
    if channel == "dev":
        previous, range_base = dev_baseline(previous, tags, merged)
    title = f"WeaveX {version}" + (" 测试版" if channel == "dev" else " 正式版")
    label = "测试版（dev）" if channel == "dev" else "正式版（master）"
    changes = changelog(range_base)
    artifacts = Path("artifacts")
    artifacts.mkdir(exist_ok=True)
    (artifacts / "update.json").write_text(json.dumps({
        "versionCode": count, "versionName": version, "commit": git("rev-parse", "--short", "HEAD"),
        "channel": channel, "tag": tag
    }, ensure_ascii=False, indent=2) + "\n")
    (artifacts / "CHANGELOG.md").write_text(changes)
    (artifacts / "RELEASE_NOTES.md").write_text(
        f"## {title}\n\n{label}\n\n提交：`{head}`\n\n"
        f"比较基线：`{previous or '无'}`\n\n{changes}\n"
        "### 下载\n- 在 Assets 中选择对应的 APK（standard / arm64-v8a）。\n"
        "- APK 使用仓库固定签名；update.json 为构建版本元数据。\n")
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        output.write(f"tag={tag}\nname={title}\n")
    print(f"{tag}: base={previous or 'none'} commit={head}")


if __name__ == "__main__":
    main()
