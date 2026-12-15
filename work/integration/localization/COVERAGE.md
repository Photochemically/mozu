# 全模组汉化覆盖率及缺口报告（2026-12-15 静态审查）

数据来源：`work/mod-audit/` 下 25 份模组审查资料（JSON 为 JAR 内文件路径→内容映射，index.txt 为路径清单），
对应模组 JAR 指纹已由 Codex 核实与当前实例一致。全部为静态统计，未启动游戏。

## 一、总览（25 个模组）

| 模组 | en_us 键 | zh_cn 键 | 缺口 | 状态 |
| --- | ---: | ---: | ---: | --- |
| born_in_chaos_v1 1.7.5 | 1022 | 0 | 1022 | **第一批已全译** |
| dimdoors 5.4.4 | 506 | 45（44 失效） | 461 | **第一批已全译** |
| DungeonsArise 2.1.58 | 107 | 107 | 2（英文残留） | **第一批已补** |
| MutantMonsters 8.0.8 | 112 | 112 | 0 | 完整，仅术语差异记录 |
| Apotheosis 7.4.8 | 1014 | 1012 | 2 | 第二批 |
| ApothicAttributes 1.3.7 | 130 | 127 | 3 | 第二批 |
| cloth-config 11.1.136 | 49 | 48 | 1 | 第二批 |
| create 6.0.8 | 3646 | 3635 | 11 | 第二批 |
| curios 5.14.1 | 48 | 43 | 5 | 第二批 |
| EnigmaticLegacy 2.30.1 | 1496 | 1468 | 28 | 第二批 |
| ImmersiveEngineering 10.2.0-183 | 1405 | 1345 | 60 | 第二批 |
| Patchouli 1.20.1-85 | 90 | 89 | 1 | 第二批 |
| silent-gear 3.6.7 | 963 | 714 | 249 | 第二批（缺口最大） |
| silent-lib 8.0.0 | 5 | 5 | 0 | 完整 |
| tacz 1.1.8 | 268 | 266 | 2 | 第二批 |
| geckolib 4.8.4 | 31 | 0 | 31 | 第二批 |
| Placebo 8.6.3 | 6 | 0 | 6 | 第二批 |
| caelus 3.2.0 | 1 | 0 | 1 | 第二批 |
| lostcities 7.5.7 | 1 | 0 | 1 | 第二批 |
| architectury / Essential / incontrol / kubejs / PuzzlesLib / rhino | 0 | 0 | 0 | 无语言文件（库/无 UI 文本） |

第一批合计覆盖：**1635 键**（BiC 1022 + DD 506 + WDA 107）。
第二批候选缺口合计：**约 400 键**（silent-gear 占 249）。

## 二、第一批细节

### 2.1 Born in Chaos（en=1022，原 zh_cn 完全缺失）

- 全部 1022 键已译：effect 61、gamerule 86、block 134（含 18 座玩家纪念墓碑铭文）、advancements 124、
  entity 86、item 362（含 15 条药水键与 79 枚刷怪蛋）、item_group/itemGroup 11、death 6、jei 1。
- 150 条字幕键原 en 值为空（作者未提供文案），译文保持空，与原版行为一致。
- 特殊处理：
  - 墓碑人名与铭文按原意翻译，人名保留原文；
  - `gamerule.theappearanceofthe_nightmare_stalker` 键名与其英文值内容不符（作者笔误，值为
    "Generation of Infected Diamonds"），按实际值译「感染钻石生成」，并已在术语表备注；
  - `zh_cn` 异形键（作者误置）未收录。
- 术语与项目定案一致：夜魇追踪者/不安之魂/幻影苦力怕/孪生骷髅/骷髅爆破工/萤火/突变怪不在此模组。

### 2.2 Dimensional Doors（en=506，原 zh_cn 45 键中 44 键为旧格式失效键）

- **已失效旧键**：原 zh_cn 键名缺 `dimdoors.` 命名空间段（如 `block.gold_door`），在 5.4.4 的
  en_us 中已不存在，实际不生效。本批覆盖文件仅收录新格式键，44 个失效键全部排除。
- 原 45 键中的有效译文（金门/石英门/裂痕/巨石/扭曲之门等）已按新键名重新收录，保持译名不变。
- 新增补译 461 键：全部方块/物品/成就/命令/配置界面（cloth-config 文本）/裂痕交互消息/边狱死亡
  与出口消息/统计项/虚拟目标类型。
- 「Limbo」统一译为项目定案词「边狱」；stable fabric 统一为「稳定织物」（与 progression 成就一致）。

### 2.3 When Dungeons Arise（en=107，原 zh_cn 覆盖完整）

- 仅 2 处英文残留：`find_mechanical_nest` 成就的 title（"Welcome To The Machine"）与
  desc（"Find a Mechanical Nest"）。本批补译，保留成就名引用风格：《欢迎来到机器》。
- 其余 105 键原译可靠，原样保留进覆盖文件（覆盖文件为整体替换语义，必须含全部键）。
- 术语冲突（疆盗/旅商/灾厄 vs 山贼/商人/掠夺者）未改动，见 TERMS.md 待定案。

### 2.4 Mutant Monsters（en=112，zh=112）

- 键全覆盖、无英文残留、无失效键，译文质量良好，**本批不做覆盖**。
- 术语差异记录：官方 zh_cn「僵尸突变体/骷髅突变体/苦力怕突变体/末影人突变体」vs 项目文档
  「突变僵尸/突变骷髅/突变苦力怕/突变末影人」，见 TERMS.md。

## 三、第二批建议（按优先级）

1. **silent-gear 3.6.7**：缺口 249 键（材质/部件/属性 GUI 文本），与整合包工业线强相关，最优先。
2. **ImmersiveEngineering**：缺口 60 键，工业线核心模组。
3. **EnigmaticLegacy**：缺口 28 键。
4. **geckolib**：31 键无 zh（渲染提示/报错文本）。
5. create（11）、curios（5）、Apotheosis（2）、ApothicAttributes（3）、tacz（2）、
   cloth-config（1）、Patchouli（1）、Placebo（6）、caelus（1）、lostcities（1）：缺口小，
   可合并一批。
6. 硬编码英文排查：需实机截图/日志配合，语言文件无法覆盖的硬编码文本不在本模块范围内
   （如 BiC 部分告警文本在代码中、DD 门 GUI 的旧渲染文本），列待观察。

## 四、验证方式

- `node assemble-module.cjs`：从 src 组装模块 + 对照审查资料校验（占位符/失效键/缺失）。
- `node verify-localization.cjs`：JSON 合法性、assemble() 内存组装（默认禁用/临时启用两态）、
  语言键有效性、占位符与 § 格式码完整性、原译保留与失效键排除、路径冲突、未授权文件检查。
- 全部静态，未启动 Minecraft、未写 outputs、未安装资源。
