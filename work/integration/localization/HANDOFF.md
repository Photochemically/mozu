# 简体中文补译交接

2026-12-15。首批混沌诞生、维度门、地牢浮现，第二批寂静装备、沉浸工程、神秘遗物。模块 `localization_zh_cn` 默认启用。第三批复核后共 14 份资源、1,792 条补丁，其中本批 21 条补缺、3 条原译修正。另 35 条草稿保留在译源供审查，不随包安装。2026-12-18 接入 JEI 后：神化 `text.apotheosis.gems_returned` 从草稿改为发布，补丁升至 1,793、草稿降至 34；JEI 自身 3 个按键名由 `jei_information` 模块单独补译（不入 localization_zh_cn）。详见[实际分类](COVERAGE.md)、[术语](TERMS.md)和[指纹回执](coverage-report.json)。

<a id="next-zh"></a>
## 近期优先 · 隔离实例补译交付与剩余英文

2026-12-22。L12 单人合测收到可见英文反馈。隔离实例选择 `zh_cn`，按 `coverage-report.json` 核对 17 份模组原件的 SHA-256 均匹配。对照构建模块逐路径检查，`localization_zh_cn` 的 14 份语言资源（1,793 条）及 `jei_information` 的 1 份按键资源（3 条）均未在本次隔离实例目标位置找到。桥接自带简中与联动包的通用补译分别交付。文件缺失不等于每条都显示英文，日志也不能代替界面核验。

1. 下次隔离更新优先检查生成清单、15 份语言文件及实际加载顺序。按原有构建器输出核对键和值，备份同名文件，保留其他脚本和资源。先处理未部署，再排查被覆盖或未被界面读取的译文。
2. 优先核对玩家可见的物品、实体、效果、JEI 检索及按键、城市配置和游戏提示。按场景、模组、键或实际调用点记录。无语言键的按钮、配置文本、动态名称和手册分开处理，优先使用原生资源接口。保留专名和原有有效译名，避免覆盖完整上游语言表。
3. [暂缓的 34 条](COVERAGE.md#后续批次)含 31 条 GeckoLib 示例，不能当作玩家实际缺失清单。校验格式参数、换行和样式，随下一次集中测试复查简中、英文回退和界面截断。未经实测的界面继续标记待验。

## 复现

从仓库根目录将 `MOZU_MODS_DIR` 指向本地已锁定的 25 个模组所在目录。先运行清单和只读核验。只有修改译源或校验规则时才重新组装，组装后再核验。KubeJS 生成物只用构建器更新。

```text
node work/integration/localization/inventory.cjs
node work/integration/localization/verify-localization.cjs
node work/integration/localization/assemble-module.cjs
node work/integration/localization/verify-localization.cjs
node work/integration/build.cjs
node work/integration/verify.cjs
```

- 译源位于 `src/`，前两批前缀为 `bic_zh_`、`dd_zh_`、`wda_zh.`、`sg_zh_`、`ie_zh_`、`el_zh_`。改动后同时核对模块、回执和联动包清单。
- 停用时 78 个文件，启用时 92 个文件，差异限 14 份语言资源。第二批包中 84 个文件指纹不变。已通过构建和九项静态检查。未安装、未启动 Minecraft。
- 后续凭实际调用路径或截图复查[暂缓项](COVERAGE.md#后续批次)。组装器按命名空间和具体键保留草稿，不能直接把所有译源作为资源复制。保留原简中，修正有实际传参或内容证据的错误。不要将第三方语言原表、JAR 或本机路径放入仓库。

## 合测

先在隔离世界切换简中，核对 Curios 装饰品栏、页码与数量顺序，神化按键说明、属性公式、Patchouli 按钮和配置禁用提示。条件未满足的界面记为未覆盖。无需为检查译文改动装备、清空栏位或启用示例。

同一次隔离启动中检查寂静装备复合材料、蓝图与特性，沉浸工程职业、字幕和新砖材，神秘遗物贪婪之锅的手册与提示。另看方块、卷轴等物品的动态数值是否有残留参数、错行或遮挡，特别是 `theCube11`、`avariceScroll5`、`theInfinitum9`、`cosmicScroll12`。检查 WDA 原译与维度门名称，切回英文确认不受影响。无需为了语言表单开游戏。
