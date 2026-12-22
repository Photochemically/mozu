# 简体中文补译交接

`localization_zh_cn` 默认启用，提供 14 份通用语言表（1,797 条）与 3 篇沉浸工程手册。可选 `jei_information` 提供另 3 个按键名。详见[实际分类](COVERAGE.md)、[术语](TERMS.md)和[指纹回执](coverage-report.json)。

<a id="next-zh"></a>
## 隔离实例补译交付与剩余英文

2026-12-22。L12 合测时已选 `zh_cn`，17 份审查原件指纹匹配，但 15 份语言表未部署。关闭游戏后仅向隔离客户端补入语言表及手册，18/18 路径与指纹一致。未增装 JEI 信息脚本、指南或桥接，未动正式实例。界面待验。

1. 下次合测在按键设置查 JEI 快速移动等三项。打开工程师手册，查熟料砖、工业染料和电磁铁，核对分页、配方锚点和颜色。若遇到 `Honeyed Archer`，期望名称为“蜜糖射手”。随机生成名和玩家命名保持原样。
2. 仍有英文时记录具体界面与原文。先复查目标文件指纹、语言与资源包顺序，再区分同值英文、缺键和代码写死的文本。Lost Cities 7.5.7 的 `GuiLCConfig` 对 Done 及城市说明直接调用 `ComponentFactory.literal`，应在专属预设阶段评估独立界面适配。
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
node --test work/integration/localization/delivery.test.cjs
node work/integration/localization/deliver.cjs check "<隔离实例绝对路径>"
```

最后一步只读。缺文件或有冲突时退出码为 2。已确认游戏关闭且目标仅限隔离实例时，可用 `install-missing` 替换 `check`，只新增缺失文件。版本与模组指纹、同名内容或目录链接异常时先停下检查。无 JEI 时自动略过其按键表。目标若有旧译文，需要另行备份并人工对照，不覆盖。

- 译源位于 `src/`，前两批前缀为 `bic_zh_`、`dd_zh_`、`wda_zh.`、`sg_zh_`、`ie_zh_`、`el_zh_`。改动后同时核对模块、回执和联动包清单。
- 其余模块维持当前配置时，停用补译后 80 个文件，启用后 97 个文件，差异仅含 14 份语言资源及 3 篇手册。JEI 按键表独立开关。
- 后续凭实际调用路径或截图复查[暂缓项](COVERAGE.md#后续批次)。组装器按命名空间和具体键保留草稿，不能直接把所有译源作为资源复制。保留原简中，修正有实际传参或内容证据的错误。不要将第三方语言原表、JAR 或本机路径放入仓库。

## 合测

先在隔离世界切换简中，核对 Curios 装饰品栏、页码与数量顺序，神化按键说明、属性公式、Patchouli 按钮和配置禁用提示。条件未满足的界面记为未覆盖。无需为检查译文改动装备、清空栏位或启用示例。

同一次隔离启动中检查寂静装备复合材料、蓝图与特性，沉浸工程职业、字幕和新砖材，神秘遗物贪婪之锅的手册与提示。另看方块、卷轴等物品的动态数值是否有残留参数、错行或遮挡，特别是 `theCube11`、`avariceScroll5`、`theInfinitum9`、`cosmicScroll12`。检查 WDA 原译与维度门名称，切回英文确认不受影响。无需为了语言表单开游戏。
