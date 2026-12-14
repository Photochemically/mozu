# 地牢生态扩展：逐图配置与量化审查（2026-12-14 批次）

在 `1374de7`（共生/适应修复与客户端提示）基础上完成本轮目标：扩展正式怪物预算配置、提高地牢间生态差异、完善五级难度核查，并建立可量化的离线审查。未新增战斗机制，未修改战利品体系，未启用正式候选池与自然入口，未安装、未实机。

## 1. 全目录静态审查结论

数据来源：锁定 WDA 2.1.58 JAR 的逐模板实体提取（新增脚本 [audit-ecosystem-inventory.cjs](audit-ecosystem-inventory.cjs)，证据 [ecosystem-template-inventory-20261214.json](audit/ecosystem-template-inventory-20261214.json)）＋ [content-catalog-audit.json](audit/content-catalog-audit.json) 的刷怪笼清单＋各建筑入口文档与布局测试的拼装级数据。

预算小队的唯一站位来源是**被 hostile_only 过滤掉的模板实体位置**（WdaBuildJob.spawnReplacements）。据此把 29 座生产 WDA 建筑分成三类：

| 类别 | 建筑 | 结论与处理 |
| --- | --- | --- |
| **budget_now（本轮接入）** | greenwood_pub（18 村民位） | 写入 II 替代名册与 III/IV/V 点数预算，见 §2。修道院、商人营地沿用已有预算。 |
| **native_thematic（保留原生，不写预算）** | illager_fort、bandit_towers、thornborn_towers、coliseum、scorched_mines、mushroom_mines、plague_asylum、infested_temple、shiraz_palace、illager_campsite、illager_windmill、bandit_village、mushroom_house、jungle_tree_house、abandoned_temple、mechanical_nest、small_blimp、fishing_hut、wishing_well、lighthouse、typhon、ceryneian_hind、bathhouse、small_prairie_house、giant_mushroom | 模板内无可被过滤的友好/中立实体（或全部为敌对预置/非生物件），预算路径没有可落位站位：写预算只会产生"全部点数被原生威胁折减、0 名成员"的空配置，不写。**生态差异改由逐图补刷名册承担（§3）**，并保留原建筑特色（掠夺者堡垒的唤魔/幻术师/卫道士、斗兽场 11 骷髅+幻翼刷怪笼、矿井的刷怪笼群等）。 |
| **drop_only（保留现状）** | mushroom_village（池塘海龟）、bathhouse（池中热带鱼） | 海龟/热带鱼位于水中，站位预检（稳脚+干燥+无碰撞）必然失败，预算小队恒为 0 人。保留 hostile_only 过滤，不写预算。后续若要给这类建筑加小队，需要"额外站位"引擎（见 §6）。 |

候选清单 10 座（aviary、heavenly_*、corsair/galley/undead_pirate_ship、foundry、mining_system、keep_kayra）与 2 个原生房间（chain_t、cage_monolithless）不写任何遭遇配置：原生房间按既定结论单独核对站位与出口后再议机制。

## 2. 绿色酒馆生产预算（本批新增）

静态依据：大厅模板 17 村民 + 侧房 1 村民 = 典型 18 个替换位；2 名原生卫道士为保留敌对威胁（各按 retained_cost=1 预扣）；原生 1 骷髅 + 1 僵尸刷怪笼为预算外威胁（沿用来源分离原则）。

| 等级 | 配置 | 设计意图 |
| --- | --- | --- |
| I | 保留原村民与卫道士（原遭遇） | 交易保留于 I 级 |
| II | hostile_only + hostile_replace `[zombie]` | 沿用营地 II 已实机验收的僵尸替代语义，17～18 只近战基线 |
| III | 预算 14：melee 僵尸 1/3/7 + ranged 骷髅 2/2/4 + mobile 蜘蛛 2/1/2；机制 [armor, tough]，none=6 | 室内近战+远程小队，两层易读词缀 |
| IV | 预算 16：lead elite；melee 僵尸 1/2/5 + ranged 骷髅 2/2/4 + elite 僵尸劫徒 3/1/2；机制 [armor, tough, frenzy, guard]，none=6 | 劫徒领队（原生能力占 1 名额），守护+狂乱协同，室内狭小空间的高可读性威胁 |
| V | 预算 14：boss 召骨首领 12/1/1；2 名原生卫道士折减 2 点后恰好放下首领 | 沿用修道院 V 的转阶段首领语义（预算内、预置敌人≤2 时成立） |

抽查（2000 种子规划层，见 [sweep 报告](audit/ecosystem-sweep-20261214.json)）：III 级小队 3～9 只（均值 5.94）、预算利用率 99.97%；IV 级 3～9 只（均值 5.03）、99.99%，精英均值 1.51，守护 0.09/队、连线 0.19/队；V 级恒为 1 首领、14/14。无越界、无难度倒挂（III<IV 点数与机制密度均递增）。

## 3. 逐图补刷名册层（引擎扩展 + 9 座建筑配置）

原有补刷名册只有全局分级与 ember/echo 门型两层，"单图调节"为遗留缺口。本批在 `InstanceRespawnRoster` 增加第三层：**逐图内容覆盖**（content → door → global，逐字段回退），目录条目可在 JSON 里写可选 `respawn_roster` 段（形状与门型覆盖一致：pocket_by_tier / pocket_weights_by_tier / respawn_cap）。校验与门型层同严：权重键必须恰好等于生效过滤集合（本批 9 座建筑只覆盖权重、不覆盖过滤与上限，因此必须重写该级全局名单的全部成员）；实体必须已注册。运行时 `InstanceSpawnGuard`/`PocketSpawnWatch` 按实例已选条目 id 查询；快照新增 `contentOverride` 字段。未配置条目行为与之前完全一致。

首批差异化权重（III～V，二级沿用全局）：

| 建筑 | 定位 | III | IV | V |
| --- | --- | --- | --- | --- |
| bandit_towers / thornborn_towers | 塔楼·远程压制 | z80 s140 sp40 cs25 | z60 s160 sp40 cs25 w10 c10 | z50 s160 sp40 cs25 w10 c10 e8 |
| illager_fort | 城堡·守卫均衡 | z110 s90 sp40 cs25 | z100 s100 sp40 cs25 w8 c10 | z90 s100 sp40 cs25 w10 c10 e6 |
| scorched_mines / mushroom_mines | 矿井·近战伏击 | z120 s80 sp40 cs30(25) | z110(100) s90 sp40 cs30 w8 c10 | z100(90) s100 sp40 cs30 w8 c12 e6 |
| plague_asylum | 地下·控制 | z100 s90 sp40 cs30 | z90 s100 sp40 cs30 w12 c10 | z80 s100 sp40 cs30 w12 c12 e8 |
| coliseum | 露天·混合 | z110 s110 sp50 cs25 | z100 s120 sp50 cs25 w8 c10 | z90 s120 sp50 cs25 w10 c12 e8 |
| infested_temple / shiraz_palace | 巨构·高塔压力 | 沿用全局 | z100 s110 sp40 cs30 w8 c10 | z90 s120 sp40 cs30 w10 c12 e8 |

缩写：z=zombie、s=skeleton、sp=spider、cs=cave_spider、w=witch、c=creeper、e=enderman。数值为首批可配置初值，待隔离实测按体验调参；不影响首次遭遇、刷怪笼与受控召唤。

## 4. 五级难度与生成预算核查（量化审查工具）

新增 [EcosystemSweepTest](bridge/src/test/java/dev/expedition/bridge/diagnostics/EcosystemSweepTest.java)：用与运行时同一套 `EncounterBudget.select` + 生产 `mechanics.json`，对每个有预算的生产条目 × 等级 × 种子 1..2000 做规划层扫描，并合并模板静态清单。报告 [ecosystem-sweep-20261214.json](audit/ecosystem-sweep-20261214.json) 分为四层：

1. **planning**：小队规模 min/mean/max、点数 min/mean/max、预算利用率、折减、角色均值、机制均值、带机制成员占比、守护者/连线均值、欠刷率、越界数（恒 0）。
2. **templateStatic**：每建筑可替换位、敌对模板总量（模板清单上界，拼装级已知值单列：斗兽场 11 骷髅、酒馆 2 卫道士）、刷怪笼类型清单。
3. **tierShapes / tierInversions**：每建筑各等级的点数与机制密度形状；本批扫描**无难度倒挂**（首领级不按点数比较，其威胁来自转阶段首领本身）。
4. **candidates**：共生/适应的候选投放离线分析（见 §5）。

结论性核查：
- 每怪基础威胁成本沿用注册表单价（近战 1、远程/机动 2、精英 3～4、首领 10～12），原生能力计入机制名额（劫徒/重装骷髅 1、门骑士/混沌堕骑/召骨首领 2），无免费叠加。
- 模板预置怪按 retained_cost 预扣、刷怪笼与自然补刷不占用预算（来源分离沿用 SPAWN_SCALING_REVIEW.md）。
- 预算不足或安全站位不足允许少刷；守护无合法目标/共生无搭档退费（既有单元测试覆盖，规划层全部连线成立）。
- 所有地图仍在 I～V 全五级可抽（权重基线未动）。

## 5. 共生与适应：候选分析（不投入生产）

按用户要求，两机制保持**不进入生产目录**。离线候选分析（pub III / monastery III 各加 [armor,tough,symbiosis]、[armor,tough,adaptation] 及三组合）结论：
- adaptation 候选：约 0.95 只/队携带，全队带机制占比约 41%；不产生互斥冲突。
- symbiosis 候选：约 0.16 对/队（规划层全部成对），成员机制占比约 28%；**实际落位受 8 格距离约束，成对率取决于站位分布，必须以实放报告为准**。
- 三组合混搭时各机制出率被分摊，带机制占比约 38%。以上全部为离线数字，投放前仍以固定验收门（camp_symbiosis_iii / camp_adaptation_iii）的实机结论为准。

## 6. 未覆盖与下一批建议

1. **额外站位引擎（设计）**：敌对建筑（城堡/矿井/塔楼等）预算小队需要新的站位来源。候选方案：条目 JSON 增加 `encounter_sites`（相对结构锚点的显式偏移表），落位复用既有整组预检（边界/稳脚/两格空气/无流体/碰撞体），失败即跳过不写世界。坐标需逐建筑从布局数据选取并经过静态通路审查，禁止为凑覆盖率牺牲原内容。建议先在 illager_fort 试点，静态验收后再扩。
2. **蘑菇村庄/浴场**：水上站位无法放怪，等额外站位引擎或维持 drop_only；蘑菇村庄差异化暂靠原生猪灵刷怪笼。
3. **实机批次**：pub_iii/pub_iv/pub_v 三扇目录验收门已就绪（同种子的固定验收门，与五扇预算门同机制），下次合测可并入；逐图补刷权重用 PocketSpawnWatch 的 contentOverride 证据核对（对比同等级不同建筑的骨架/僵尸比例）。
4. **数值调参**：全部新数值为首批可配置初值，待隔离实测后统一调整；生产名册扩展前仍先核对实际效果与预算。
