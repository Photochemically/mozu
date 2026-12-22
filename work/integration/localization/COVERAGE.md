# 简中语言资源审查

2026-12-15。以 [25 个本地模组指纹](../../mod-audit/manifest.json) 对照 JAR 的 `assets/<namespace>/lang/en_us.json` 与同目录简中资源。用 `node work/integration/localization/inventory.cjs <mods目录>` 可复查。表内按每个命名空间分别求键集合差，再按 JAR 汇总。上游重复键按最终值统计。数据包文本、其他语言目录、硬编码提示和实机显示另验。

## 首批结果

| 模组 | 英文键 | 原文空值 | 保留署名、专名或命令 | 沿用简中 | 新增或纠正 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 混沌诞生 | 1022 | 152 | 3 | 0 | 867 |
| 维度门 | 506 | 0 | 4 | 1 | 501 |
| 地牢浮现 | 107 | 0 | 0 | 105 | 2 |
| 合计 | 1635 | 152 | 7 | 106 | 1370 |

- 混沌诞生有 150 条空字幕、空的 `dark_upgrade.description_1` 和异形空键 `zh_cn`，均不写入。独立保留 2 条唱片署名和 Ai。83 个刷怪蛋与实体名逐一比对。
- 维度门原简中有 45 键，只有 `entity.dimdoors.monolith` 命中同名英文键。其余 44 键不写入补丁。保留 3 条唱片署名和命令 `/fabricconvert`。
- WDA 两条机械巢穴进度文本仍是英文，补丁只含这两条。旧译名差异见 [术语表](TERMS.md)。

## 原始 JAR 清单

“缺键”为英文存在而简中不存在，含原文为空的情况。“多余”为反向差集，不直接判定失效。“相同”表示两种语言的值相同且含至少三个连续英文字母，可能为专名，需人工复核。零键只说明没有扫描到所选路径的英文表。

| JAR | 英文 | 原简中 | 缺键 | 其中原文空 | 多余 | 相同 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Apotheosis-1.20.1-7.4.8.jar | 1014 | 1012 | 3 | 0 | 1 | 104 |
| ApothicAttributes-1.20.1-1.3.7.jar | 130 | 127 | 3 | 0 | 0 | 1 |
| architectury-9.2.14-forge.jar | 0 | 0 | 0 | 0 | 0 | 0 |
| born_in_chaos_[Forge]1.20.1_1.7.5.jar | 1022 | 0 | 1022 | 152 | 0 | 0 |
| caelus-forge-3.2.0+1.20.1.jar | 1 | 0 | 1 | 0 | 0 | 0 |
| cloth-config-11.1.136-forge.jar | 49 | 48 | 1 | 0 | 0 | 4 |
| create-1.20.1-6.0.8.jar | 3646 | 3635 | 11 | 9 | 0 | 11 |
| curios-forge-5.14.1+1.20.1.jar | 48 | 43 | 5 | 0 | 0 | 0 |
| dimdoors-5.4.4-1.20.1-forge.jar | 506 | 45 | 505 | 0 | 44 | 0 |
| DungeonsArise-1.20.x-2.1.58-release.jar | 107 | 107 | 0 | 0 | 0 | 2 |
| EnigmaticLegacy-2.30.1.jar | 1496 | 1468 | 28 | 0 | 0 | 7 |
| Essential_forge_1-20-1.jar | 0 | 0 | 0 | 0 | 0 | 0 |
| geckolib-forge-1.20.1-4.8.4.jar | 31 | 0 | 31 | 0 | 0 | 0 |
| ImmersiveEngineering-1.20.1-10.2.0-183.jar | 1405 | 1345 | 60 | 0 | 0 | 51 |
| incontrol-1.20-9.5.1.jar | 0 | 0 | 0 | 0 | 0 | 0 |
| kubejs-forge-2001.6.5-build.26.jar | 0 | 0 | 0 | 0 | 0 | 0 |
| lostcities-1.20-7.5.7.jar | 1 | 0 | 1 | 0 | 0 | 0 |
| MutantMonsters-v8.0.8-1.20.1-Forge.jar | 112 | 112 | 0 | 0 | 0 | 0 |
| Patchouli-1.20.1-85-FORGE.jar | 90 | 89 | 2 | 0 | 1 | 1 |
| Placebo-1.20.1-8.6.3.jar | 6 | 0 | 6 | 0 | 0 | 0 |
| PuzzlesLib-v8.1.36-1.20.1-Forge.jar | 0 | 0 | 0 | 0 | 0 | 0 |
| rhino-forge-2001.2.3-build.10.jar | 0 | 0 | 0 | 0 | 0 | 0 |
| silent-gear-1.20.1-3.6.7.jar | 963 | 714 | 293 | 0 | 44 | 3 |
| silent-lib-1.20.1-8.0.0.jar | 5 | 5 | 0 | 0 | 0 | 0 |
| tacz-1.20.1-1.1.8-hotfix2.jar | 295 | 295 | 0 | 0 | 0 | 2 |

## 第二批复核（2026-12-15）

增补按实际写入补丁的键统计。继承项沿用 JAR 中已有简中，豁免项保留原语言包或英文回退。两类均不写入。每行各分类与原文空值相加应等于英文键总数。

| 模组 | 英文键 | 原文空值 | 豁免 | 沿用简中 | 补缺 | 已有键仍为英文 | 修正原译 | 合计写入 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 寂静装备 | 963 | 0 | 21 | 649 | 291 | 2 | 0 | 293 |
| 沉浸工程 | 1405 | 1 | 60 | 1283 | 60 | 0 | 1 | 61 |
| 神秘遗物 | 1496 | 0 | 46 | 1406 | 28 | 3 | 13 | 44 |
| 第二批 | 3864 | 1 | 127 | 3338 | 379 | 5 | 14 | 398 |

- 寂静装备缺少 293 个简中键。其中 `custom_gem` 仅有占位符，`grade.MAX` 为评级，均保留英文回退。另有两项进度标题原为同值英文。旧简中另有 44 个无同名英文键的条目，未据此推断全部失效。
- 沉浸工程的 `info.colour` 多出一个参数。与模组实际名称对齐自动化工程师装配台，恢复挖掘机将矿石倒入漏斗的提示。
- 神秘遗物原简中有六行动态参数与实际调用不符。核查 2.30.1 的 `TheCube`、`AvariceScroll`、`TheInfinitum`、`CosmicScroll` 传参，连同相邻的分行文字共修正 13 行。移除了原简中写死的 15% 和 85%，不改变游戏配置。原手册中跨页合并的中文保留，豁免依赖锁定 JAR 的键名，不复制对应的整段英文页面。
- 两批六个命名空间合计 5,499 个英文键。原文空值 153，豁免 134，沿用 3,444，补丁 1,768。回执中 `written` 1,754 含补缺及同值英文改写，`fixedUpstream` 14 为原译修正。首批 1,370 条与上次合入逐键一致。
- 自写译文严格检查中文、参数位置和类型、样式顺序、手册分页和换行。神秘遗物允许原有中文调整断句与颜色，各行动态参数仍须与其英文键一致。第二批获准的重复键、原文豁免和术语见[术语表](TERMS.md)。

## 第三批复核结果

2026-12-15。剩余 19 个 JAR 的原始差集为 64 键。机械动力的 9 个空值不写入。55 个非空缺键中补 21 个，34 个暂缓。另修正 Curios 的 3 个原译，TaCZ 另有一条中英文同值的草稿暂缓。前两批 1,768 条没有变动，现有 14 个命名空间共 1,792 条补丁。合并后没有把暂缓项算成已发布。

| 命名空间 | 补缺 | 修正 | 同值保留 | 格式串 | 暂缓 | 依据与待验条件 |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| curios | 5 | 3 | 0 | 0 | 0 | CuriosCommand 的丢弃、全部丢弃、替换、增减和设置输出。CosmeticButton 读取 isViewingCosmetics，PageButton 传入当前页和总页数 |
| apotheosis | 2 | 0 | 124 | 3 | 1 | AdventureKeys 的按键名和版本提示。另有分节注释键 |
| attributeslib | 3 | 0 | 5 | 0 | 0 | AttributesGui 的公式与无调节器提示。另有分节注释键 |
| create | 1 | 0 | 32 | 6 | 1 | SignalBlock 用 CreateLang 构造提示。speed_controller 的进度标题没有实参，保留原译 |
| patchouli | 2 | 0 | 3 | 1 | 0 | ItemModBook 的默认书名与 GuiBookWriter 的模拟页眉按钮 |
| placebo | 6 | 0 | 0 | 0 | 0 | TrailsManager、WingsManager 定义按键。序列化和未找到提示来自管理命令，需满足实际触发条件 |
| cloth-config2 | 1 | 0 | 4 | 0 | 0 | TooltipListEntry 的禁用提示。资源目录与 Forge 模组 ID cloth_config 不同 |
| caelus | 1 | 0 | 0 | 0 | 0 | CaelusApiImpl 创建的飞行属性，具体显示面板待验 |
| lostcities | 0 | 0 | 0 | 0 | 1 | 尚未定位生成器名的调用 |
| tacz | 0 | 0 | 1 | 1 | 1 | 同值英文的备份提示缺少显示证据 |
| geckolib | 0 | 0 | 0 | 0 | 31 | 普通安装不注册示例 |

上游神化和属性库的 comment_id 按语言文件分别保留完整的 12 次和 2 次出现记录。同值保留和格式串各有独立键清单。Curios 修正针对实际参数语义和语序，未以原译必然抛异常作为依据。仅做静态验证，界面显示和覆盖优先级仍待合测。

## 第四批：JEI 纳入审查（2026-12-18）

JEI 作为新增可选依赖单独审查，不入 25 个锁定模组清单。JEI 15.24.0.151 自带 `assets/jei/lang/zh_cn.json` 132/135 键，缺 3 个按键名：`key.jei.showBookmarkTooltipFeatures`、`key.jei.quickMove`、`key.jei.shareToChat`。这 3 条由 `jei_information` 模块的 `resources` 写入 `kubejs/assets/jei/lang/zh_cn.json`（纯文本、无格式参数/颜色码），随 JEI 可选模块一起开关，与 localization_zh_cn 的 14 个命名空间无冲突。

因 JEI 接入，神化 `text.apotheosis.gems_returned`（AdventureJEIPlugin 的 WithdrawalExtension 展示“合成时返还宝石”）从暂缓改为发布。当前通用汉化发布 1,793 条，另有 34 条草稿。JEI 自身 3 键另计。分类标题、动态说明与条件配方仍需在简中界面逐项核对，原件有译文不能证明界面一定采用。

## 第五批 · 数据定义的名称与手册正文（2026-12-22）

- 神化 7.4.8 的 `ApothMiniboss` 对固定名调用 `Component.translatable`，翻译键直接取自 `data/apotheosis/minibosses`。逐文件比对 [4 个名称](src/names/apotheosis.json)，忽略空名和随机名分支。名称计入单独的 `apothFixedNames`，不改变按英文表统计的分母。通用发布 1,793 + 4 = 1,797 条，另有 JEI 3 条。
- 沉浸工程的 `ManualEntryBuilder` 先读当前语言的手册正文，再回退到英文。原件 84 篇英文中 81 篇有同名中文文件，补入 [熟料砖](../assets/manual/zh_cn/clinker_brick.txt)、[工业染料](../assets/manual/zh_cn/dyes.txt)和[电磁铁](../assets/manual/zh_cn/electromagnet.txt)。校验目录、入口定义及正文标记顺序，沿用原配方和插图。已有中文文件仍可能含英文段落。
- KubeJS 对语言 JSON 单独遍历，对手册按普通资源读取。字节码和[交付测试](delivery.test.cjs)覆盖两条路径。文件已在隔离实例核对，文字显示与资源优先级待实机确认。

## 后续批次

以下 34 条译源仍通过参数、样式与编码校验，组装时按精确清单从发布资源和依赖中排除。可在[逐键回执](coverage-report.json)的 deferredKeys 下查到。

- GeckoLib 4.8.4 的 GeckoLibMod.shouldRegisterExamples() 先判断 FMLEnvironment.production。只有非正式运行环境且 geckolib.disable_examples 未设为 true 才注册。官方启动器下切到创造模式不会改变此条件。31 条示例键不发布。
- 机械动力有 create:casing 物品标签，尚未确认当前组合会读取 tag.item.create.casing。
- 失落的城市 generator.lc_cavern 与 TaCZ commands.tacz.reload.backup 在所查类和非语言 JSON 中未找到直接引用。后者已经存在于上游中文表，仍与英文同值。动态拼键、实际提示及其他资源格式待查。
- 其余 8 个 JAR 在本次标准路径下没有额外缺键。这不代表硬编码提示、嵌套资源或手册已全部汉化。
