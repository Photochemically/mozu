# 第二批简中补译交接（寂静装备 / 沉浸工程 / 神秘遗物）

2026-12-15。DS 第二批，基线 `e0c8125`（main），与 Codex 并行开发，仅本地提交、未推送。
模块 `localization_zh_cn` 已在源码配置启用（上一批由 Codex 启用），本批扩展为六个命名空间。

## 复现

在仓库根目录，以 `MOZU_MODS_DIR` 指向实际 mods 目录（锁定 JAR 与 SHA-256 校验）：

```text
node work/integration/localization/inventory.cjs
node work/integration/localization/assemble-module.cjs
node work/integration/localization/verify-localization.cjs
node work/integration/build.cjs
```

- 修改 `src/` 下 `sg_zh_*`、`ie_zh_*`、`el_zh_*` 前缀文件（第二批）与 `bic_zh_*`、`dd_zh_*`、`wda_zh.*`（首批）。
- 组装脚本验证全部六个命名空间后生成模块与覆盖回执；验证脚本只读并做反向断言。
- 不启动游戏、不写 outputs、不安装、不读写存档、不提交第三方原文或 JAR。

## 本批变更

1. **新增三个命名空间**：`silentgear`（293 补译）、`immersiveengineering`（60 补译 + 1 定点修正）、
   `enigmaticlegacy`（28 补译 + 3 上游未译修正）。模块补丁总键数 1,370 → **1,755**。
2. **组装脚本扩展**：
   - `original` 原文豁免扩充至 127 键（含 IE 涂装专名/彩蛋/语言元数据、SG 等级名与纯格式串、
     EL 分段句柄/格式码/注释/梗标题），src 中必须写原值。
   - `upstreamDupes` 上游重复键例外：`silentgear` en_us 的 `part.silentgear.type.cord`
     （值序列 ["Cord","Cord"]，取最后值），锁定文件与值序列，回执记录 upstreamDuplicateKeys。
   - `fixUpstream` 上游缺陷定点修正：IE `desc.immersiveengineering.info.colour`（上游 zh 多带 %1$s）。
   - 校验分层：自写译文仍严格校验（占位符+颜色序列+含汉字）；上游既有中文仅校验非空+含汉字
     （EL 上游重构句式导致 123 键颜色序列与 en 不同，不改写）；上游拉丁同值键必须显式豁免。
3. **验证脚本扩展**：六命名空间启停断言、第二批关键译文断言（cord=线绳、贪婪之锅、渐增饥饿、
   电磁铁、火枪手、麻凝土砖等）、豁免键不进入补丁的断言、negativeCases 保留。
4. 文档：TERMS.md 增补第二批术语与豁免汇总；COVERAGE.md 增补第二批结果与校验分层说明。

## 验证结果

- 六命名空间全部通过：组装、回执一致、build 启停（78→84 文件，仅增 6 份语言资源）、
  路径冲突、占位符/颜色/失效键/覆盖检查、上游重复键值序列核对。
- 逐模组计数（回执 `coverage-report.json`）：
  - 寂静装备：963 英 / 20 豁免 / 649 沿用 / **293 新增**
  - 沉浸工程：1405 英 / 60 豁免 / 1283 沿用 / **60 新增 + 1 定点修正**（1 空值键跳过）
  - 神秘遗物：1496 英 / 47 豁免 / 1418 沿用 / **31 新增**（28 缺失 + 3 上游未译修正）
- 首批三命名空间计数与断言保持原值（867 / 501 / 2），未受影响。
- Git 范围仅 `work/integration/localization/` 与 `work/integration/modules/localization_zh_cn.json`；
  `CROSS_MOD_PROPERTIES.md` 的用户修改未触碰。

## 未解决问题与建议

1. **译名待定案**（TERMS.md 第七节）：bort=波尔特金刚石、dimerald=黯淡绿宝石、tyrian steel=泰瑞恩钢、
   fusilier/commando/bulwark=火枪手/突击兵/壁垒兵。定案后可批量调整并重跑三脚本。
2. **上游遗留**：SG zh_cn 44 个失效旧键、EL 大量分段句柄（zh 空值/残段）与 123 键颜色重构——
   本批不覆盖；如后续要根治需整体重写 EL zh_cn（工作量另估）。
3. **第三批缺口**（约 60 键）：机械动力 11（其中 9 空值）、GeckoLib 31（先核实是否可见）、
   Placebo 6、curios 5、神化 3、属性库 3、Patchouli 2、cloth-config 1、caelus 1、lostcities 1。
4. **实机验证**（随低频合测）：切换简中检查寂静装备工作台/蓝图提示、沉浸工程新砖与村民职业、
   神秘遗物贪婪之锅提示；再切英文核对原文，避免把语言包加载失败当作缺键。
5. 上游 en_us 重复键机制只接受锁定例外；如其他模组出现重复键，先离线确认值序列再扩展
   `upstreamDupes`，不得放宽通用校验。
