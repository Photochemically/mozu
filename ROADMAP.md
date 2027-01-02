# 路线图入口

<a id="boss-road-01000"></a>
## 当前主线 · 从探索到首领，再回到改变后的世界

目标是让玩家看见一处异样，决定去不去，战胜首领后拿到一种新本事，并有理由回到熟悉的地方。借鉴《泰拉瑞亚》灾厄模组的成长节奏，使用本包的城市、维度门、工业、边狱和原创遭遇。主线随时允许分头行动、跳过可选首领和回头补打。以下排序代表开发先后，玩家可以自由选择。

| 阶段 | 做到什么才算完成 | 状态 |
| --- | --- | --- |
| 生存精简与首轮胜利 | 无登记游玩。击败不同首领能改变能力、食物或生态，重载及多人不重复结算 | [0.100.0 离线实现](work/integration/EXCHANGE.md#adventure-01000)，待合测 |
| 第一次主动寻敌 | [城里最后一盏灯](work/integration/EXCHANGE.md#last-light-01010)可由夜街与遗迹发现。可绕行、撤退、复战，击败后灯芯引路，原址亮灯 | 0.101.0 离线通过，[待合测](work/integration/EXCHANGE.md#trial-01010) |
| 地区变化 | 外岛残照可以闪避和格挡。守卫者和凋灵胜利分别开放可回访的回流和灰渡 | [0.102.0 离线通过](work/integration/EXCHANGE.md#afterglow-01020)，[待合测](work/integration/EXCHANGE.md#trial-01020) |
| 中期分支与配装 | 海底神殿和凋灵战支持工业架稳、神秘凝视、近战重击和举盾。基础装备可打，无需工厂。旧地牢只接已验真的最终结算 | [0.103.0 离线通过](work/integration/EXCHANGE.md#counters-01030)，[待合测](work/integration/EXCHANGE.md#trial-01030) |
| 屠龙后与边狱 | 残照的余响引出外岛脚印，经白门探索边狱，亲自答到、挑战点名人，再回外岛听第七声。保留原路、协作和独立结算 | [0.104.0 离线通过](work/integration/EXCHANGE.md#seventh-01040)，[待合测](work/integration/EXCHANGE.md#trial-01040) |
| 点名后的世界 | 三处常驻遗址出现空席。带任一段残声回外岛即可借紫颂根听城与折跃门。亲历第七声后还能用余响接住残照的红影 | [0.105.0 离线通过](work/integration/EXCHANGE.md#seats-01050)，[待合测](work/integration/EXCHANGE.md#trial-01050) |

**范围控制**　暂停增加开荒教学、奖励窗口、出发核对、远征账本、回程分料和换装管理页。物流按需使用。新增内容优先交付场景、遭遇、行动能力和有辨识度的掉落。旧记录与玩家建造不删除。正式开关、旧存档迁移、多人安全和实机性能仍按各自验收条件处理。

### 旧功能与维护索引

[0.99.0 工坊首件与远征分料](work/integration/EXCHANGE.md#share-0990)已衔接工坊首件、备货和行粮的用料。[0.98.0 工坊缺料与生活生产](work/integration/EXCHANGE.md#workshop-0980)把木料、纸张、农产和工位准备接到中期分支。[0.97.0 起步、出发与回程](work/integration/EXCHANGE.md#flow-0970)将早期制作、选路和卸货前清点串起来。[0.96.0 行装、工坊与基地提示精简](work/integration/EXCHANGE.md#focus-0960)先看当下能做的一步，完整清单和分料依据按需展开。[0.95.0 返程跟单与分批收货](work/integration/EXCHANGE.md#transit-0950)让返程快补和基地生产共用个人待收量，可按实领分批销单和分项取消。[0.94.0 途中换装与返程快补](work/integration/EXCHANGE.md#restock-0940)沿用个人行程，核对已用量和同程缺口，保留开箱确认。[0.93.0 穿戴与远征备料](work/integration/EXCHANGE.md#departure-0930)把装备能力接到个人行装、生产与补货，让首次强化影响下一趟远征。[0.92.0 高阶成品与首次强化](work/integration/EXCHANGE.md#application-0920)接续分批取件、保留急修和已记目标用料，比较补给用途并在取件后复核强化消耗。[0.91.0 工坊与研习共用备料](work/integration/EXCHANGE.md#study-0910)从中期工坊接到高阶路线，先用现有中间件，区分工业用料、急修与日常维修。[0.90.0 工坊选路与问价](work/integration/EXCHANGE.md#workshop-0900)把现有成品、可用工位和单笔采购带入中期分支。前一段由[0.89.0 花料后核对](work/integration/EXCHANGE.md#after-0890)衔接[0.88.0 归来用料取舍](work/integration/EXCHANGE.md#spending-0880)，从首次花料跟到成品、耐久、余料与下一步。后续把开局到首次高阶研习合在一次生存复测中。

[0.88.0 归来用料取舍](work/integration/EXCHANGE.md#spending-0880)衔接[0.87.0 首次归来整理](work/integration/EXCHANGE.md#homecoming-0870)，覆盖首次登记、普通维修、装备与工坊备料、研习和目录换货。实机随开局流程一起复核。

[0.87.0 首次归来整理](work/integration/EXCHANGE.md#homecoming-0870)接上[空手到首次进门](work/integration/EXCHANGE.md#first-steps-0860)与[个人补给](work/integration/EXCHANGE.md#survival-0850)。后续关注第一批稀有材料的用途取舍。[0.84.0 工坊取件核对与手记简版](work/integration/EXCHANGE.md#work-receipt-0840)将本次净增和下一步合并提示，生活手记保留完整入口。[0.79～0.84 单人实测](PROGRESS.md#field-trial-0840)已核对真实背包变化和取件提示，多人同桶与各自通知隔离留待合测。[0.83.0 工坊下一步](work/integration/EXCHANGE.md#next-work-0830)按能否直接登记、开工、核对条件和缺料选择一批操作。[0.82.0 缺料去处与工坊补料](work/integration/EXCHANGE.md#sourcing-0820)从手上缺的材料选目的地，到基地先查专用桶，收队再核对缺口。下一步观察路线推荐是否易读、补料会不会干扰日常仓储。[0.81.0 高阶研习与以太备料](work/integration/EXCHANGE.md#master-0810)比较自产、机械师小齿轮和远征收获，优先留出装备维修与组合用料。[0.80.0 中期路线与合并备料](work/integration/EXCHANGE.md#midgame-0800)沿用同一组奖励，支持按现货、设备与已完成目标选择分支。

[生活手记与成长分支](work/integration/EXCHANGE.md#field-path-0790)打通落脚、种植、交易、工坊备餐与海岸探索。后续沿用现有节点和个人补给，减少强制步骤。

[果园、剥皮与工坊备木](work/integration/EXCHANGE.md#orchard-0780)接入两类种植、三种果实用途和书房备料。[单人工坊合测](PROGRESS.md#field-trial-0780)覆盖玻璃罩跨存档生产、林肥与造纸、现场问价和厨房实收。后续保留自动分拣到站与多人同桶。[渔业、沿海备餐与活鱼放养](work/integration/EXCHANGE.md#coast-0770)接入渔夫、厨房、沿海加工与潜水行程，待合测。[市集问价与流浪商人换货](work/integration/EXCHANGE.md#market-0760)接入实际报价、补货估算和个人预留，待合测。[蜂蜜、牛奶与远征解毒备品](work/integration/EXCHANGE.md#care-0750)接入牧场、蜂场、工坊和行程，待合测。[药圃、酿造与远征备药](work/integration/EXCHANGE.md#brew-0740)已接入种植、手作、工业调配与工坊合单，待合测。[测绘手记与抄写](work/integration/EXCHANGE.md#atlas-0730)已接入职业交易、远征和工坊，待合测。[合并备料与书房加工](work/integration/EXCHANGE.md#batch-0720)完成基地物流离线收尾。此前的[单项生产清单与分批补料](work/integration/EXCHANGE.md#tasks-0710)，承接[四站现货与生产需求](work/integration/EXCHANGE.md#stations-0700)、[基地仓储与四站配送](work/integration/EXCHANGE.md#depot-0690)、[牧场、纺织与家具](work/integration/EXCHANGE.md#stead-0680)、[农场、厨房与职业房](work/integration/EXCHANGE.md#farm-0670)、[基地建设与生活生产](work/integration/EXCHANGE.md#base-0660)与[工坊照明与行前核对](work/integration/EXCHANGE.md#ready-0650)。远征辅助留待合测，相关阶段见[按目标生产与补货](work/integration/EXCHANGE.md#resupply-0640)、[按目标备料与分料](work/integration/EXCHANGE.md#packing-0630)、[下一趟远征](work/integration/EXCHANGE.md#outlook-0620)、[远征见闻](work/integration/EXCHANGE.md#notes-0610)、[小队约定](work/integration/EXCHANGE.md#crew-0600)、[行前拾遗](work/integration/EXCHANGE.md#goals-0590)、[回程整理](work/integration/EXCHANGE.md#haul-0580)、[拾遗录](work/integration/EXCHANGE.md#discoveries-0570)、[异闻录](work/integration/EXCHANGE.md#bestiary-0560)、[远征行程与开箱补货](work/integration/EXCHANGE.md#journey-0550)、[远征生产与小队](work/integration/EXCHANGE.md#supply-0540)、[远征出发清单](work/integration/EXCHANGE.md#trip-0530)、[远征采集与显迹粉](work/integration/EXCHANGE.md#finds-0520)、[远征行粮与营火整备](work/integration/EXCHANGE.md#food-0510)、[跨模组材料与工艺](work/integration/MATERIALS.md)、[职业房交易和个人成长](work/integration/EXCHANGE.md)、[工坊收购与强化兼容](work/integration/ECONOMY.md)、[高阶材料、维护与分级](work/integration/WORKSHOP.md)、[工地回收、换件与异界工艺](work/integration/CIRCULAR.md)、[工坊捷径与强化保护](work/integration/FLOW.md)、[一步指引、职业房与工艺捷径](work/integration/JOURNEY.md)、[加工预估、装备对照与交易收支](work/integration/RETURNS.md)、[工业回收与维修报价](work/integration/RECOVERY.md)、[职业房与装备成本](work/integration/MARKET.md)、[跨渠道回卖与工艺比较](work/integration/CROSS_MARKET.md)、[副产与循环供料](work/integration/BYPRODUCTS.md)、[自动化产线与工具寿命](work/integration/LINE_COST.md)、[跨区块补料与出料](work/integration/LINE_LOGISTICS.md)、[神秘侧成长分支与个人补给](work/integration/EXCHANGE.md#arcane-0170)、[工业防具强化与大师委托](work/integration/EXCHANGE.md#armor-0180)、[神秘防具改造、修理与大师书单](work/integration/EXCHANGE.md#relic-0190)、[防具材质、联动与试搭](work/integration/EXCHANGE.md#sets-0200)、[寂静装备部件专长](work/integration/EXCHANGE.md#parts-0210)、[精加工与维修选材](work/integration/EXCHANGE.md#quality-0220)、[强力物品配方控制、分级回收与维护](work/integration/EXCHANGE.md#master-0230)、[以太锻造、法石大修和边狱首领校对者](work/integration/EXCHANGE.md#limbo-0240)、[边狱三异、遗物与校对者逆读](work/integration/EXCHANGE.md#limbo-0250)、[边狱潮汐、遗物维护与首领攻防](work/integration/EXCHANGE.md#limbo-0260)。[下一步](NEXT_TASK.md)合测边狱探索与世界事件、双选备料、高级工艺、分级成交、长期维护、分级加工、换件保级、实际耗料与采掘省耗、同件配对与分件防护、混搭和原生整套取舍、维修与拆解差额、专长书、铁砧费用、职业成品、旧角色领取、新路线、自然成交、动态回收和产线中断续办。L13 暂时冻结新增功能。

## 主世界城市、村庄与自然门选址

2026-12-24 [城市与村庄避让、聚落优先落门](work/l12/README.md#settlement-entries)已完成[野外分布回放、通行与到岗检查](work/l13/SETTLEMENTS.md#wild-access)。下一步用[同种子新世界](work/l13/SETTLEMENTS.md#sampling)核对实际保护范围、农夫生产与分区落门比例。最高层楼顶专属门独立验收。

三维度日常遇敌以各自原版体验为目标。结合[自然刷怪样本](work/l13/DIMENSION_SPAWN_OBSERVATION.md#field-20261212)和[候选表审查](work/l13/NETHER_END_SPAWN_REVIEW.md)再调数值。[下界与末地外岛入口](work/l13/FORMAL_TIERS.md)已有权重规则和四态贴图。2026-12-12 [固定验收门往返及旧档重载](work/l13/CROSS_DIMENSION_ENTRIES.md#field-20261212)完成单人验证。[专属门](work/l13/CROSS_DIMENSION_ENTRIES.md#exclusive-doors)已经完成首批静态开发，另验自然队列、危险地形和多人。

## L13 维度门表现

2026-12-24 [七类常规门及两类专属门的裂隙和粒子](work/l13/FOLLOW_UP.md#door-visuals)与[职业房区块读取修复](work/l13/FOLLOW_UP.md#cherry-house-20261224)离线验证通过。下一步按[合测清单](work/l13/FIELD_ROUTE.md#recheck-field)验收。

## L13 战斗与怪物协同

[地牢战斗机制与怪物协同系统](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics)已完成首轮[四门单人对照](PROGRESS.md#mechanic-field-20261213)。接下来合并验证[守护跟随、战前辨识和破甲反馈](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#cue-check)，再核对[正式地图预算](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#budget-gates)。

### 特殊怪物兼容与分批解禁

[十种候选与放行条件](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#special-mob-compat)已列入后续计划。P1 四种（孪生骷髅、幻影苦力怕、突变僵尸、突变骷髅）、P2 三种（夜魇追踪者、不安之魂、突变末影人）与 P3 三种（骷髅爆破工、萤火、突变苦力怕）均已于 2026-12-14 离线接入受控预算（[专项设计](work/l13/SPECIAL_MOB_COMPAT.md)），十六扇固定验收门待合并小测。[三图分区与入口安全](PROGRESS.md#large-fix-20261214)已离线修复，待合测。生产目录未引用，待逐种实测后定等级、单价与必出率。

## 性能与稳定性专项（计划，尚无性能验收结果）

参考环境为 i5-13500H、16 GB 笔记本单独运行双人服务器。先记录固定种子、硬件、JVM 堆、视距和模拟距离，再对比相同站位与路线。每项分开记录首次加载、缓存后重访和无人停留三种情况。下面是调优目标，均待实测确认。

1. **L13 主体完成后**，测 WDA 大型建筑首次生成、两人分头进入不同地牢、三维度寻找入口与返回、无安全落点重试。记录等待时间、最长服务端刻、加载区块数及队列长度。离开后检查区块票和活动实体是否回落，保留玩家改动与地牢数据。
2. **整合包功能稳定后**，对比 Lost Cities 探新区、口袋怪物 AI、KubeJS 高频事件、存档检查点和诊断开关的开销。服务端用采样分析定位慢调用，客户端另测门动画、粒子和帧时间。每次只调整一个变量并回测。
3. **上线前**，集中双人跑 4 小时，分阶段比较新档与累计探索约 100 座地牢的存档。记录 TPS、MSPT 中位数和 p95、GC 后堆占用、保存和重启耗时。暂以日常接近 20 TPS、典型 MSPT 低于 35 ms、分头探索尽量维持 18 TPS 以上为目标。记录长停顿和双人断线恢复，禁止以删档、常驻区块或跳过持久化换取指标。
4. **上线后**，以真实存档跟踪性能回退、怪物密度与成长资源分布。仅合并有对照数据的优化，在副本验证回滚与重载后再部署。仓库只保留脱敏汇总。

## V 级猩红探索门与 Born in Chaos 的 BAD_FEELING 联动（静态实现，待实机）

任一玩家成功打开主世界的 V 级猩红探索门时，向当时位于 minecraft:overworld 的每位在线玩家播放一次预兆音效，包含开门者及远处玩家。由服务端识别门从关到开的转换，逐玩家发送，不受门口声音衰减距离限制。同一次开门去重，关闭后再次打开可再次触发。进入口袋、穿过已开门或在口袋内开门均不触发。下界、末地、口袋、边狱和其他维度的玩家均不接收。触发不依赖首领或遭遇抽选。已核对 BiC 1.7.5 的两个预警音源。本批选用 `born_in_chaos_v1:stalker_roar_distant`，仅向各位主世界玩家发送本地声音，不授予效果、不触发首领。BiC 自带的预警仍独立运行。验收覆盖远近两名主世界玩家、异维度玩家、多人同开、重新开门和随后穿门。

## 2026-12-11 主世界、口袋建筑与简中补译

1. **主世界敌怪（优先）**。主世界环境刷怪只允许原版敌怪，模组新增敌怪交由探索口袋的分级候选池选取。此规则覆盖旧 L12 在主世界城市主动补入模组敌怪的方向。先盘点群系注入、夜间特殊事件、结构内置怪、刷怪笼与模组直接生成路径，再按实体实际注册 ID、阵营和生成原因处理。原版怪数量若仍超标，另行排查额外刷怪事件与神化强化。保护已有实体、友好 NPC 和动物；召唤、转化、跨维传送和旧存档加载需与自然刷怪分别验证。验证同一夜间条件下主世界新增敌怪及口袋白名单出怪，检查材料获取途径。

   **2026-12-11 已实施（静态，待实机）**：盘点完成（BiC 44 add_spawns / 41 forge:any、结构 12 刷怪笼+32 预置实体、无夜间 tick 直接生成；MM 程序化 addSpawn；神化不加实体类型）并落地环境刷怪守卫（`PositionCheck` 拒非原版敌对 NATURAL，结构/刷怪笼/袭击/转化/命令与友好实体/口袋/lostcity 均不受影响），隔离对照步骤就绪。待实机对照与结构内置怪逐结构定案（随建筑迁移批次）。见 [OVERWORLD_SPAWN_GUARD.md](work/l13/OVERWORLD_SPAWN_GUARD.md)。
2. **[主世界新增建筑迁入口袋](work/l13/EXTERNAL_STRUCTURES.md#overworld-buildings)**。主世界保留原版、Lost Cities 和模组功能性建筑，仅迁移其他模组的非功能性建筑。先验[分流](work/l13/EXTERNAL_STRUCTURES.md#塔类对照与分流)与[WDA 功能豁免](work/l13/EXTERNAL_STRUCTURES.md#wda-usage)，分批复核[五级候选](work/l13/FORMAL_TIERS.md#external-v1)。[隔离试点及 BiC 清单](work/l13/EXTERNAL_STRUCTURES.md)覆盖 31 个结构集、26 个被引用模板，平原马戏商队、猎犬丘、火井、平原瞭望塔、平原黑暗塔和地狱南瓜接入隔离验收门，均待实机。[迁移审查](work/l13/structure-review/REPORT.md)另核对 23 个 BiC 结构集、4 个神化塔和 25 间 IE 职业房。[神化四塔](work/l13/EXTERNAL_STRUCTURES.md#神化塔隔离试点)已接入隔离门和[展示框批末检查](work/l13/apo-tower-review/REPORT.md)，先验针叶塔的四框与原箱，再对照繁茂塔、主塔和沙塔的通路与机关。[刷怪审查](work/l13/structure-spawn-review/REPORT.md)已核对 12 个笼的首次尝试与重置候选。[五处原笼适配](work/l13/structure-spawn-compat/REPORT.md)与[按笼观测](work/l13/EXTERNAL_STRUCTURES.md#cage-watch)待猎犬丘和两塔合测。猎犬丘先看普通猎犬实际入场、数量与材料收益，再判断是否适合作为附属遭遇。[商队](work/l13/caravan-review/REPORT.md)先核对小丑群体强化、死亡召唤与预置资源，按等级评估威胁和材料限制。[火井](work/l13/firewell-review/REPORT.md)已接四级对照门，另与 P3 普通萤火对照。评估附属遭遇前另查常驻怪预算、熔岩引燃与箱子等级。[地狱南瓜验收门](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-altar)已做首召互斥与两次换形，[领主原件](work/l13/pumpkin-lord-review/REPORT.md)已复核，[仆从归属、限额和二代召唤](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-followers)、[位移与范围再生](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-isolation)、[船与魔壤保护](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-property)及[闪电与延迟爆炸隔离](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-hazards)已做离线验证，[战马与无头实体退场、最终结算](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-finale)已接入，需合测，正式独立入口或附属遭遇仍待定。模组职业房与[功能性农场](work/l13/farm-grave-review/REPORT.md)留在主世界，墓碑因材料与进度用途暂保留。着火转化与腐土交互已静态审查，工作站认领、召唤入场与机械手归属待合测。[瞭望塔](work/l13/lookout-review/REPORT.md)先核对低血和侵染转化、飞虫数量、三笼实际入场与两档箱表，再定分级。[黑暗塔](work/l13/dark-tower-review/REPORT.md)五级固定门只作验收，跨级前先调整试点身份校验、仆从额度与分级奖励。逐项核对主世界停生和口袋承接，保留旧建筑。维度门入口沿用现行规则，Create 测试模板和工业多方块模板排除在建筑清单外。
3. **简体中文**。[隔离客户端补译](work/integration/localization/HANDOFF.md#next-zh)已核对 JEI 按键及工程师手册样本。待补“最新动态！”版本正文，继续跟踪神化固定名、硬编码界面与动态提示。

本批为需求与本机资源核查，三项均待实现。建筑清单是数据驱动资源的初筛，涉及代码注入和村庄拼图的来源另行核查。

2026-11-29 新玩法方向：地牢内外生成宝箱统一按获取难度、奖励强度与稀有度平衡，纳入 B4。已完成[神化三条路径与代表表审查](work/l13/loot-injection-review/REPORT.md)，[科技侧三图试点](work/l13/tech-loot/REPORT.md)独立启用，[Silent Gear 注入与 WDA 缺表复核](work/l13/silent-gear-review/REPORT.md)已完成离线检查，[三图旧箱表处理](work/l13/WDA_LOOT_REPAIR.md)已接入首次生成。[EL 箱表来源](work/l13/enigmatic-loot-review/REPORT.md)完成离线交叉核对，[结构方块](work/l13/loot-budget/materials/REPORT.md)及[展示物](work/l13/loot-budget/displays/REPORT.md)已接入整栋预算隔离试验，[预装漏斗](work/l13/loot-hopper-review/REPORT.md)已追踪模板内流向，[物品内容](work/l13/loot-budget/contents/REPORT.md)已完成独立估值，[机关本体审查](work/l13/loot-fixture-review/REPORT.md)已对齐展示与库存来源。[高价值展示物和神殿供电](work/l13/loot-budget/recovery/REPORT.md)进入隔离结算，[九类建筑材料](work/l13/loot-building-block-review/REPORT.md)已复核，[整栋回收](work/l13/loot-budget/harvest/REPORT.md)已接入隔离试验，优先验证铜、书架、煤的实际可回收量和替换后功能。其余六类先观察。实取、实际产出和正式掉率待验证，见 [宝箱奖励方案](work/l13/FORMAL_TIERS.md#2026-11-29-正式方向全整合包宝箱奖励平衡)。

2026-12-19 [单表](work/l13/loot-valuation/REPORT.md)、[整栋](work/l13/loot-valuation/building/REPORT.md)与[外部箱](work/l13/external-loot-review/REPORT.md)已接入[跨阶段试算](work/l13/loot-budget/REPORT.md)。[大型建筑分配](work/l13/loot-budget/large/REPORT.md)、[城市星尘](work/l13/city-progression-review/REPORT.md)和[两步加工](work/l13/material-bypass-review/REPORT.md)已离线复核。[铁料分配对照](work/l13/loot-budget/iron/REPORT.md)已覆盖分档回收和部分搜刮，待验证电弧炉与实际路线。[箭的部件与估值](work/l13/loot-budget/gear-arrow/REPORT.md)和[装备耐久与附魔](work/l13/loot-gear-review/REPORT.md)已核对原件。[堡垒两项估价](work/l13/loot-budget/fort/REPORT.md)与[附魔词缀分档](work/l13/loot-budget/quality/REPORT.md)已试算。[神化宝石](work/l13/loot-gem-review/REPORT.md)已单列六图填箱前增量，[宫殿与强盗塔首开试点](work/l13/loot-budget/first-open/REPORT.md)已接入独立追加宝石，待实测入箱与重载。[词缀装备拆解](work/l13/loot-salvage-review/REPORT.md)已核对回收路径。[整栋结算](work/l13/loot-budget/settlement/REPORT.md)已接入隔离试点，[自动化与双箱](work/l13/loot-access-review/REPORT.md)已核查原件，待合测普通箱削空、实付、混表双箱和旧账本兼容。[修道院试点](work/l13/loot-budget/monastery/REPORT.md)待验证多人、自动化和重载，再决定是否扩至其他建筑。

[WDA 分级首开](work/l13/loot-budget/tiers/REPORT.md)扩展至 27 个候选目录，[实放材料](work/l13/loot-budget/materials/REPORT.md)和[设备首开](work/l13/loot-budget/automation/REPORT.md)均在隔离试验范围。下一步按真实首开和流向复核双箱、展示物与预装机关。[外部箱](work/l13/loot-budget/exterior/REPORT.md)可单独登记，[建筑账户](work/l13/loot-budget/buildings/REPORT.md)覆盖城市、原版结构和神化动态奖励的手动分组试验。[来源与搬运](work/l13/loot-budget/sources/REPORT.md)加入首取候选、城市财宝子额度和搬运检查。[怪物房与首开兼容](work/l13/loot-budget/compat/REPORT.md)增加生成凭据、工程木箱与同步追加核账。[自定义菜单和发奖](work/l13/loot-budget/delivery/REPORT.md)支持签发后的直接及延迟写入。[处理器和暂存](work/l13/loot-budget/rescue/REPORT.md)增加槽位归属、溢出原物保留和离线诊断。[满箱试验](work/l13/loot-budget/rescue/OVERFLOW.md)覆盖两份身份的模拟领取和机械动力、沉浸工程库存路径。[菜单归属与搬运](work/l13/loot-budget/delivery/OWNERSHIP.md)增加延迟写入复核及机械动力异地落箱观察。待验证楼体边界、注入顺序、整栋收益、矿车和机械搬运、重载与多人兼容，再决定正式范围及额度。

2026-11-28 已明确成就判阶段、工艺决定制作、节点可选装备或材料。早期开放弱跨侧工艺，少数后期可要求两侧工序。见 [阶段与工艺设计](CROSS_MOD_PROPERTIES.md#成就阶段与跨侧工艺)。

[双模板与背景板](CROSS_MOD_PROPERTIES.md#双模板与背景板)已进入[模块化首批开发](work/integration/MATERIALS.md)。以各功能模块维护配方和部件。



复用现有路线与工作包，不复制任务列表或另设完成率。

- [当前 B1～B5 批次、依赖、退出条件与反馈工单](work/l13/FOLLOW_UP.md#后续交付批次与依赖)。
- [L12 分区、战位、精英和据点](work/l12/README.md)完成[首轮单人抽测](PROGRESS.md#l12-field-20261222)。后续分开核对自然入场、精英分布、[刷怪农场与多人共享](work/l12/README.md#farm)及服务器负载。
- [双人生存城市预设与超高楼入口](work/l12/README.md#city-profile)已完成[同路线计时及手动绯红门单人核验](PROGRESS.md#skyline-journey-20261222)。下一步核对外部结构冲突、破损屋面、多区块去重、正式自然队列和特殊门关闭。正式开关保持关闭。
- [L12 六包、L13 十四包及已定玩法](outputs/L12-L13待办与决策清单.md)。
- [完整整合开发计划](outputs/维度门-WDA口袋地牢整合-开发计划.md)。
- [历史批次总览](outputs/开发批次与进度总览.md)：其中有日期的旧状态不覆盖当前记录。

最新执行顺序以 [NEXT_TASK.md](NEXT_TASK.md) 为准，实际完成情况以 [PROGRESS.md](PROGRESS.md) 为准。玩法冲突采用用户较新的明确决定，不能根据旧计划回退。
