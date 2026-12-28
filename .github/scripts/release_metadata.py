"""Generate channel-specific GitHub release assets from the checked-out commit."""
import json
import os
import re
import subprocess
from pathlib import Path


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def previous_tag(tags, channel, head):
    pattern = r"v[0-9]+\.[0-9]+\.[0-9]+-dev\.[0-9]+" if channel == "dev" else r"v[0-9]+\.[0-9]+\.[0-9]+"
    return next((tag for tag in tags if re.fullmatch(pattern, tag) and git("rev-parse", f"{tag}^{{commit}}") != head), None)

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
    offset = int(re.search(r'val weaveXVersionCodeOffset = ([0-9]+)', config)[1])
    base_version = re.search(r'val weaveXBaseVersion = "([0-9]+\.[0-9]+\.[0-9]+)"', config)[1]
    roots = git("rev-list", "--max-parents=0", "HEAD").splitlines()
    if len(roots) != 1:
        raise RuntimeError("WeaveX requires one independent root commit")
    baseline = roots[0]
    count = offset + int(git("rev-list", "--count", "HEAD"))
    version = f"{base_version}-dev.{count}" if channel == "dev" else base_version
    tag = f"v{version}"
    all_tags = git("tag", "--list").splitlines()
    if tag in all_tags and git("rev-parse", f"{tag}^{{commit}}") != head:
        raise RuntimeError(f"Tag {tag} already points to a different commit")
    # Reject versions older than an existing WeaveX release across either channel.
    for other in all_tags:
        if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+(?:-dev\.[0-9]+)?", other) or other == tag:
            continue
        other_head = git("rev-parse", f"{other}^{{commit}}")
        if subprocess.run(["git", "merge-base", "--is-ancestor", baseline, other_head]).returncode == 0:
            if count <= offset + int(git("rev-list", "--count", other_head)):
                raise RuntimeError(f"Build code must exceed previous release: {other}")
    merged = git("tag", "--merged", "HEAD", "--sort=-creatordate").splitlines()
    previous = previous_tag(merged, channel, head)
    # 首次正式发行也应列出独立开发基线之后的实际变更。
    if channel == "stable" and previous is None and baseline != head:
        previous = baseline
    title = f"WeaveX {version}" + (" 测试版" if channel == "dev" else " 正式版")
    label = "测试版（dev）" if channel == "dev" else "正式版（master）"
    changes = changelog(previous)
    artifacts = Path("artifacts")
    artifacts.mkdir(exist_ok=True)
    for apk in artifacts.glob("app-*-release.apk"):
        variant = apk.name.removeprefix("app-").removesuffix("-release.apk")
        apk.rename(artifacts / f"WeaveX-{version}-{variant}.apk")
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
