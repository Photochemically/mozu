# 简体中文补译交接

2026-12-15。首批混沌诞生、维度门、地牢浮现，第二批寂静装备、沉浸工程、神秘遗物。模块 `localization_zh_cn` 默认启用。当前有 1,768 条补丁，第二批占 398 条。详见[实际分类](COVERAGE.md)、[术语](TERMS.md)和[指纹回执](coverage-report.json)。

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

- 译源位于 `src/`，六个前缀依次为 `bic_zh_`、`dd_zh_`、`wda_zh.`、`sg_zh_`、`ie_zh_`、`el_zh_`。改动后同时核对模块、回执和联动包清单。
- 启停对照 78 与 84 个文件，差异限六份语言资源。首批启用时的 81 个文件逐项不变。已通过构建和九项静态检查。未安装、未启动 Minecraft。
- 后续先筛选[剩余缺键](COVERAGE.md#后续批次)。保留原简中，修正有实际传参或内容证据的错误。不要将第三方语言原表、JAR 或本机路径放入仓库。

## 合测

同一次隔离启动中检查寂静装备复合材料、蓝图与特性，沉浸工程职业、字幕和新砖材，神秘遗物贪婪之锅的手册与提示。另看方块、卷轴等物品的动态数值是否有残留参数、错行或遮挡，特别是 `theCube11`、`avariceScroll5`、`theInfinitum9`、`cosmicScroll12`。检查 WDA 原译与维度门名称，切回英文确认不受影响。无需为了语言表单开游戏。
