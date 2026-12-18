# 简体中文补译交接

2026-12-15。首批混沌诞生、维度门、地牢浮现，第二批寂静装备、沉浸工程、神秘遗物。模块 `localization_zh_cn` 默认启用。第三批复核后共 14 份资源、1,792 条补丁，其中本批 21 条补缺、3 条原译修正。另 35 条草稿保留在译源供审查，不随包安装。2026-12-18 接入 JEI 后：神化 `text.apotheosis.gems_returned` 从草稿改为发布，补丁升至 1,793、草稿降至 34；JEI 自身 3 个按键名由 `jei_information` 模块单独补译（不入 localization_zh_cn）。详见[实际分类](COVERAGE.md)、[术语](TERMS.md)和[指纹回执](coverage-report.json)。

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
