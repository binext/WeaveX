# 第七批功能与导航回归检查

见[第七批验收记录](phase7-acceptance.md)，其中列出了已测范围与设备复测项。

[第八批 8A 设置试点](phase8a-plan.md)已完成首轮试用。dev.90 后修正字号与深浅色预览，待复测。

[第八批 8B 群成员变动提醒](phase8b-plan.md)dev.90 已收到反馈。两份提醒模板和链接颜色的恢复默认待复测。

[第八批 8C 自动抢红包](phase8c-plan.md)已迁入共用弹窗，完成隔离检查，待构建和真机验收。

## 维护约定

- 在 `libs/common/annotation-scanner` 的 `FeatureIds.kt` 中分配技术 ID，在 `FeatureCatalog.kt` 记录执行顺序、历史名称、历史类和当前实现。执行顺序独立于页面排序。退役的 ID、名称和类名保留在禁用集合中。
- 旧偏好仍依赖原名称。调整文案时避免直接改动注解中的历史键。变更实现类时单独检查缓存、注册与恢复路径，登记历史类本身不会迁移数据。
- 普通功能在 `FeatureDisplayOrder` 指定展示分组。AI 专属项在 `InternalFeatureGroups` 登记，并核对搜索和跳转。新增、删除或重排时要复核基线和下方断言。

## 源码与 JVM 检查

从仓库根目录执行，使用 JDK 21、与项目匹配的 Kotlin 编译器和 Python 3。输出仅写入临时目录。

```bash
set -eu
out=$(mktemp -d)
scanner=libs/common/annotation-scanner/src/main/java/com/binext/weavex/features
python3 tools/checks/feature_snapshot.py > "$out/features.tsv"
kotlinc "$scanner/core/FeatureIds.kt" "$scanner/FeatureCatalog.kt" \
  tools/checks/FeatureCatalogCheck.kt -include-runtime -d "$out/catalog.jar"
java -jar "$out/catalog.jar" "$out/features.tsv"
```

快照按 1.2.0 源码的直接父类和名称排序，只识别当前注解写法。对照 1.2.0 的 325 条声明移除已退役的 Python 项后，324 条的类名、历史键、分类和相对次序均相符。登记检查还覆盖空 ID、冲突、禁用键、缺项与多项。后续有意调整执行顺序时应改用经复核的期望顺序。

`NavigationCheck.kt` 需要已编译的 app 类目录和依赖。将 `APP_CLASSES` 指向对应变体的 Kotlin 类目录，`APP_CP` 包含该变体的 JVM 依赖、Android 类、资源类和注解模块。使用与主程序一致的编译产物。

```bash
kotlinc -jvm-target 21 -Xfriend-paths="$APP_CLASSES" -classpath "$APP_CLASSES:$APP_CP" \
  "$scanner/core/FeatureIds.kt" "$scanner/FeatureCatalog.kt" tools/checks/NavigationCheck.kt \
  -d "$out/navigation.jar"
java -cp "$out/navigation.jar:$APP_CLASSES:$APP_CP" \
  com.binext.weavex.activity.settings.NavigationCheckKt "$out/features.tsv"
```

导航检查用声明构造模拟条目，调用实际分类、排序和搜索函数。未按微信版本过滤时，260 个普通功能有 261 个展示位置、59 个分组。「隐藏联系人」跨两类共用同一 ID。另有 24 个 AI 专属项和 40 个内部项。检查还覆盖反向输入、未排位项目、旧分类词、总结搜索和密友过滤。实际可用性、描述匹配和页面交互需要在宿主内核对。

批量已读测试使用模拟名单。将 `COROUTINES_JAR` 指向项目对应的 kotlinx-coroutines-core-jvm JAR。

```bash
batch=app/src/main/java/com/binext/weavex/features/items/batch
kotlinc -classpath "$COROUTINES_JAR" "$batch/BatchContactLoader.kt" \
  tools/checks/BatchContactLoaderCheck.kt -include-runtime -d "$out/batch.jar"
java -cp "$out/batch.jar:$COROUTINES_JAR" \
  com.binext.weavex.features.items.batch.BatchContactLoaderCheckKt
```

## 离线复测

`SummaryDraftCheck.kt` 使用实际总结设置的草稿逻辑，不读取用户数据。在前述临时目录中执行。

```bash
chat=app/src/main/java/com/binext/weavex/features/items/chat
kotlinc "$chat/SummaryDraft.kt" tools/checks/SummaryDraftCheck.kt -include-runtime -d "$out/summary.jar"
java -jar "$out/summary.jar"
python3 tools/checks/retired_assets.py
```

可在最后一条命令后追加 APK 文件路径，检查清单、DEX 与归档条目中是否存在已知标记。请同时复核混淆映射、生成代码和实际请求。源码扫描只检查 Git 跟踪的应用源码、资源、本地依赖及指定构建文件。

## 整包与设备验收清单

签名包 84 已通过整包检查。主号和分身覆盖安装初测均未反馈异常，以下细项仍需分别核对。

- [x] 运行 KSP 和 APK 构建，检查生成的功能 ID 和执行顺序，确认安装包不携带已退役的脚本运行时及插件市场。
- [ ] 1.2.0 覆盖安装后在主号和分身分别核对旧开关、密友暂停与恢复、群提醒、红包授权和 AI 配置隔离。
- [ ] 在单页和多页模式核对 16 个分类、分组定位、双入口、返回栈以及自检统计。核对旧关键词与总结设置在总开关开、关时的跳转。
- [ ] 使用测试账号验证大名单加载、关闭、失败重试、切号与空选择。仅进入、选择和取消，不提交真实已读操作。
