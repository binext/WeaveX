"""从当前源码提取登记快照，按 1.2.0 的直接父类与名称规则排序。仅支持本仓现有注解写法。"""
import re
from pathlib import Path

src = Path("app/src/main/java/com/binext/weavex")
constants = dict(re.findall(
    r'const val (SURFACE_\w+) = ("[^"]+")',
    (src / "features/items/contacts/HideContacts.kt").read_text(encoding="utf-8"),
))
rows = []
for file in src.rglob("*.kt"):
    text = file.read_text(encoding="utf-8")
    annotations = re.split(r"^\s*@Feature\(", text, flags=re.M)[1:]
    if not annotations:
        continue
    package = re.search(r"^package (\S+)", text, re.M)[1]
    for annotation in annotations:
        item = re.search(r"^object\s+(\w+)\s*:\s*([^\n{]*)", annotation, re.M)
        if not item:
            raise ValueError(f"{file} 中的功能声明需要人工核实")
        header = annotation[:item.start()].split("description =")[0]
        header = re.sub(r"HideContacts\.(SURFACE_\w+)", lambda m: constants[m[1]], header)
        name = re.search(r'name\s*=\s*"([^"]+)"', header)[1]
        categories = re.search(r"categories\s*=\s*\[([^\]]*)\]", header)[1]
        labels = re.findall(r'"([^"]+)"', categories)
        if not labels or re.sub(r'"[^"]+"|[\s,]', "", categories):
            raise ValueError(f"{file} 中的分类无法解析")
        parent = item[2]
        rank = 0 if "SwitchFeature(" in parent else 1 if "ClickableFeature(" in parent else 2
        rows.append((rank, name, package + "." + item[1], labels))

for _, name, qualified, labels in sorted(rows):
    print(qualified, name, ",".join(labels), sep="\t")
