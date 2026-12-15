# 非 WDA 建筑迁移审查（神化塔 / IE 村庄职业房 / BiC 猎犬丘、火井等）

日期：2026-12-15。范围：只读核对 `work/mod-audit/manifest.json` 锁定的三个本地 JAR（SHA-256 全部一致），复用 `work/l13/audit-lib.cjs`。结论分三类：**建议迁入口袋 / 建议保留原地 / 暂缓待验证**。本轮不实施任何迁移、屏蔽或注册。

- 复跑：`MOZU_MODS_DIR=<锁定 mods 目录> node work/l13/structure-review/audit-structure-migration.cjs`（不带参数即与已提交清单逐字段比对）。
- 测试：`MOZU_MODS_DIR=<同上> node --test work/l13/structure-review/audit-structure-migration.test.cjs`（24 项全过；缺 JAR 时 jar 用例跳过，纯逻辑反例照常）。
- 机器可读清单：`structure-migration-review.json`（schema 1，28 条目：4 塔 + 25 间 IE 房合一条 + 23 个 BiC 结构集条目）。

证据标注：**已核实**＝JAR 内数据/字节码常量池可复现；**推断**＝有依据但未逐条还原或需游戏内确认；**待实机**＝必须进游戏验证。

## 一、优先项

### 1. 神化塔（Apotheosis 7.4.8，4 结构集/4 模板）→ 建议迁入口袋，优先级 高

已核实：4 个结构集（tower_main/leaf/sand/spruce）各自单件刚性模板，无拼图扩展、无 `spawn_overrides`；`WORLD_SURFACE_WG` 高度图 + `beard_thin`，random_spread spacing 26、separation 15～20；群系经标签划分（main：森林/山地/平原，leaf：丛林/沼泽/繁茂，sand：恶地/热带草原/沙漠，spruce：针叶/雪地）且全部排除海洋；结构文件与处理器均带 `apotheosis:module=adventure` 条件（冒险模块关闭时原版同样不生成）。

模板事实（逐块统计）：塔身 9×25～31×9（spruce 11×25×11）；每塔 **4 个物品展示框 + 1 箱**（`apotheosis:chests/tome_tower`：钻石/绿宝石/金铁锭、随机附魔书、随机宝石、uncommon～rare 随机词缀装备）；**无刷怪笼、无预置敌怪、无事件触发方块**。tower_main 与 tower_sand 顶层为**陷阱箱 + 下方 4 块 TNT**，但两者之间隔一层书架，模板内无任何红石元件（红石通路不导通，推断陷阱不触发，待实机对照）；leaf/spruce 为普通箱，无 TNT。

代码挂点（已核实）：处理器列表引用自定义处理器类型 `apotheosis:item_frame_gems`（`ItemFrameGemsProcessor` 的 `processEntity` 处理 `minecraft:item_frame`，注册于 Adventure 模块）——结构放置时向 4 个展示框注入随机宝石（宝石抽取规则细节为推断）。另有 `boss_1.nbt` 无任何结构集引用（代码用途，不在本次范围）。

判定理由：纯战利品建筑、自洽小体积、无结构内置怪；正是神化冒险模块的主世界核心产出（宝石+词缀），适合口袋分级投放（建议 IV 级起）。
潜在副作用：屏蔽 4 个结构集后主世界失去宝石/词缀塔产出，需口袋补齐；生成器需为 `apotheosis:item_frame_gems` 处理器建立白名单复核（现有 BiC 管线只允许 `block_ignore`）；神化词缀/宝石在口袋维度的掉落与稀有度约束待实机确认。
最小验收：先以 tower_spruce（安全款，无 TNT）做单塔试点门，核对 4 展示框实际获得宝石、宝箱可开且内容符合同等级定位；tower_main 另验陷阱箱开箱后 TNT 是否引爆（对照原版行为）；通过后 4 塔复用同管线，再屏蔽对应 4 个结构集。

### 2. 沉浸工程村庄职业房（IE 10.2.0-183，25 模板）→ 建议保留原地，优先级 keep

已核实：25 份模板（desert/plains/savanna/snowy/taiga × electrician/engineer/gunsmith/machinist/outfitter），尺寸 8～11 格；每间 **1 个拼图块**（`minecraft:building_entrance`，plains/desert 指向本群系 streets 池，其余三群系指向 `minecraft:empty`）、**2 个箱子**（`immersiveengineering:chests/engineers_house`：处理过的木棍、铁/钢/铝棍等低值材料）、**各自职业的工作站方块**齐备（电工=circuit_table、工程师=turntable、枪匠=workbench、机械师=craftingtable、裁缝=shader_banner）；**无预置实体、无刷怪笼、无事件触发**。模板不是独立建筑，而是原版村庄房屋池的注入件。

代码注入（已核实）：jar 内没有 `data/minecraft/worldgen` 覆盖，也没有 IE 自己的结构集 JSON；注入走 `Villages$Registers` + `TemplatePoolAccess` accessor mixin 在注册期改 `rawTemplates`（RIGID 投影）。IE 同时为五职业注册英雄礼（`gameplay/hero_of_the_village/*`）与自定义交易。jar 内未发现村庄房生成开关（推断为无条件注入）。

判定理由：功能性建筑，无任何刷怪/触发内容；作为村庄拼图片单独迁入口袋价值低。**特别说明：屏蔽此处注入会移除五个职业的自然工作站 POI，自然村庄将不再出现这五种职业村民——职业交易与英雄礼随职业走，但野外获得这些职业的路径被切断（玩家自行放置工作站仍可培养，推断）。** 因此不屏蔽、不迁移，保留现状。

### 3. BiC 猎犬丘（mound_of_hounds）→ 建议迁入口袋，优先级 中

已核实：沙漠专属，5×4×5 微型土丘；**3 只 `dread_hound_not_despawn` + 1 个刷怪笼**（当前实体 dread_hound，无候选）；无战利品容器。代码挂点（已核实）：猎犬 tick 挂 `DreadHoundSpProcedure`，领袖实体挂 `DireHoundLeadercallProcedure`/`DirehoundleaderspawnProcedure`（MOB_SUMMONED 再召 dread_hound），即**击杀/受击会拉出领袖再补充猎犬的召唤链**；两类实体均只有普通攻击目标，**未发现放火、破坏方块等挂点**。
判定理由：小体积、沙漠定点、笼+预置+代码补兵的自洽遭遇，适合 III 级口袋。
潜在副作用：dread_hound 与 dire_hound_leader **不在已审预算候选名单**，迁入前须按既有流程做实体审查与定价；口袋内 MOB_SUMMONED 补兵与实例账本的计数/上限交互需验证；屏蔽原生成后沙漠失去该遭遇。
最小验收：III 级试点门，核对 3 只预置猎犬、笼出怪、击杀后领袖召唤链实际触发、重进/重载不重复召唤且账本计数正确；对照确认无地形破坏。

### 4. BiC 火井（firewell）→ 暂缓待验证，优先级 中

已核实：`#stronghold_biased_to` 群系（近要塞倾向标签），10×8×10 黑泥板砖井，**8 格熔岩** + 1 箱（`minecraft:chests/firewell_d`：暗金属碎片/堆、fire_dust、破碎头骨等 BiC 材料）；**3 只 `firelight_not_despawn`**，无刷怪笼。代码挂点（已核实）：萤火死亡执行 `FirelightDeathTimeIsReachedProcedure`（在死亡位置写火，与 P3 离线审查一致）；P3 补丁已在口袋内拦截实际写火，**尚未实机**。
判定理由：萤火属于 P3 隔离实体（生产名册未放行），火井迁移意味着萤火先于 P3 实机结论进入生产口袋，时机不成熟；熔岩与暗金属固定产出在原世界无替代。
潜在副作用：提前屏蔽会让主世界失去暗金属固定来源且无口袋替代；口袋内写火拦截与 LAVA 粒子表现需 P3 实机确认。
最小验收（条件）：P3 六扇工程门中萤火完整石块/悬空对照实机通过后，再以火井做迁移试点，核对 3 萤火、熔岩、宝箱与重载。

## 二、次优项（有余力批次）

### 5. BiC 农场（farm / mini_ferma）→ 建议保留原地，优先级 低

已核实：18×10×13；**1 个平原农夫村民（职业 farmer，等级 1）+ 堆肥桶 POI + 1 只 `pumpkin_spirit`（60 血，带近战攻击与仇恨目标）**；1 箱 `farm_drop`（小麦/苹果/金苹果等低值）。功能与敌怪混编；南瓜精灵不在已审候选名单。保留理由：功能性建筑（村民+工作站）、低威胁；若未来迁入，需先审 pumpkin_spirit 并入预算候选。

### 6. BiC 地狱南瓜（infernal_pumpkin / pumkin_evil）→ 暂缓待验证，优先级 低

已核实：5×3×5 小祭坛，**1 块 `infernal_evil_pumpkin_s` + 8 蜡烛**，无实体无笼。代码挂点（已核实）：该方块 `onDestroyedByPlayer` 播放 wither.spawn 音效、放置灵魂火并 **MOB_SUMMONED 召唤 Sir Pumpkinhead（首领）**——典型方块触发式首领召唤。Sir Pumpkinhead 未审查、不在预算名单；迁移需首领账本适配（参照 P3 结算凭据方向）。暂缓，保持原地。

### 7. BiC 墓碑（19 结构集/19 模板）→ 建议保留原地，优先级 低

已核实：19 组小型纪念建筑（8～18 格），无刷怪笼；每组 1～2 个**固定物品容器**（预置 Items 而非战利品表：暗金属碎片/堆、混沌种子、夜魇爪、lifestealer 头骨等 BiC 材料，个别含防具与药剂）；四组含友好动物（蝾螈/蜜蜂/兔子/青蛙）；每组至少 1 块 `tombstone_*` 方块，多数地面为 `rotten_soil`。代码挂点（已核实）：破坏墓碑方块 → 授予成就 `grave_ravager`；玩家破坏 `rotten_soil` → 按概率 MOB_SUMMONED 生成 maggot 并掉落物品。
判定理由：屏蔽会切断成就链路、maggot 触发遭遇与 BiC 固定材料来源；19 条结构集逐一迁移性价比低。若未来要迁，建议合并为单门“墓地合集”并单独定级固定宝箱。

## 三、汇总

| 建筑 | 结论 | 优先级 | 关键依据（已核实） | 首要风险/条件 |
| --- | --- | --- | --- | --- |
| 神化四塔 | 迁入口袋 | 高 | 无笼无怪、宝石/词缀箱、代码宝石处理器 | 处理器白名单；陷阱箱 TNT 实机对照 |
| IE 五职业村庄房 | 保留原地 | keep | 村庄池代码注入、工作站 POI、无刷怪 | 屏蔽会破坏五职业自然生成 |
| 猎犬丘 | 迁入口袋 | 中 | 3 犬+笼+领袖召唤链 | dread_hound 未审实体+账本交互 |
| 火井 | 暂缓待验证 | 中 | 3 萤火（死亡写火）+熔岩+暗金属箱 | 等 P3 萤火实机结论 |
| 农场 | 保留原地 | 低 | 农夫村民+堆肥桶+南瓜精灵 | pumpkin_spirit 未审 |
| 地狱南瓜 | 暂缓待验证 | 低 | 破坏触发 Sir Pumpkinhead 召唤 | 首领账本适配 |
| 墓碑 ×19 | 保留原地 | 低 | 固定材料箱、毁墓成就、腐土刷蛆 | 迁移性价比低 |

**最值得先接入：神化塔（建议先 tower_spruce 安全款试点，再铺开四塔）**；其次猎犬丘（先补 dread_hound/dire_hound_leader 实体审查）；火井排在 P3 萤火实机之后。

## 四、屏蔽原生成会破坏村民职业或其他机制的情况

1. **IE 村庄职业房**：屏蔽＝移除村庄池注入，五职业工作站不再自然生成于村庄，**自然村庄不再出现这五种职业村民**（职业交易与英雄礼随职业仍存在，玩家可自行放置工作站培养——推断）。不建议屏蔽。
2. **BiC 农场**：屏蔽会失去一个农夫村民+堆肥桶刷新点（影响小，村庄自身仍有农夫）。
3. **BiC 墓碑**：屏蔽切断 `grave_ravager` 成就、腐土 maggot 触发遭遇与暗金属等固定材料来源。
4. **BiC 火井/神化塔**：不涉及村民职业；屏蔽的主要损失是暗金属固定产出（火井）与宝石/词缀塔产出（神化塔），需口袋补齐后执行。
5. 神化塔的 `adventure` 模块条件与原版一致——模块关闭时塔本来就不生成，迁移校验应保持同条件。

## 五、未确认问题（待实机或待后续审查）

- 神化塔：`item_frame_gems` 处理器在口袋生成管线中的行为；陷阱箱+TNT 是否真不引爆；词缀/宝石在口袋维度的稀有度与掉落约束。
- 猎犬丘：dread_hound/dire_hound_leader 完整行为（召唤触发条件与频率、上限、跨重载），口袋账本对 MOB_SUMMONED 补兵的计数口径。
- 火井：P3 萤火写火拦截与原生 LAVA 粒子的实机表现。
- 地狱南瓜：Sir Pumpkinhead 的强度定位、首领结算与重载去重。
- IE 职业房：注入是否受运行时配置开关影响（jar 内无证据，运行时配置未查）。
- 全部屏蔽操作在实机验收通过前不执行；墓碑固定宝箱若未来迁移需单独定级。
