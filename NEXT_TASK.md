# 下一任务 · 主世界建筑分流与低频合测

2026-12-22 [专属预设、楼顶绯红门和重载合测](PROGRESS.md#skyline-journey-20261222)已结束。隔离实例使用 `cf2cc9e`，[构建指纹](work/l13/audit/journey-closeout-build.json)已核对。正式池和自然入口保持关闭，保留本次隔离存档供回归。当前无需重开游戏。

## 下一开发项

1. 凯拉要塞已完成离线接入，第六至十批尚未安装。优先用[新建 512 格隔离世界](work/l13/KAYRA.md#acceptance)抽测 `kayra_5` 和 `kayra_2`。核对 169 片、四层出口、梯口避让、原笼、驻军与首领、84 个签名箱位、首次加载开销、Y=255 以上内容重载。按 `inspectInGame` 抽查 18 个未确认箱位。下轮将[三艘空中舰船登船与共享双箱](work/l13/SKY.md#acceptance)、[鸟舍梯井与四层出口](work/l13/AVIARY.md#acceptance)、[矿井运输矿车与跨层步行](work/l13/MINING.md#acceptance)和[铸造厂梯井与流体](work/l13/FOUNDRY.md#acceptance)放在同一次隔离启动。地狱南瓜继续用隔离五级门核实两条原生死亡掉落和残留实体，分级生态与祭坛安全完成前保留主世界来源。
2. [储备图](work/l13/structure-review/RESERVE.md)的十个 WDA 起点均有可选实现，仍待实测。下轮[低频合测](work/l13/DARK_SETTLEMENT.md#下轮低频合测)和[船队](work/l13/FLEET.md#acceptance)、[职业箱、整墓、驻军](work/l13/FIELD_EDITION.md#下轮低频合测)、[猎犬丘](work/l13/ACCEPTANCE_FIXTURES.md#hounds-v3)按需抽样，共用重载。当前不开游戏，不更换隔离实例。
3. 后续合测用 [扩展对照门](work/l13/ACCEPTANCE_FIXTURES.md#sites-v1)抽测 `site_caravan_4`、`site_main_2` 和 `site_firewell_3`。预先核对分级包，首次进入、开完原箱、重载再开各导出一次，执行 [site-loot-check](work/l13/site-loot-check.cjs)。另看小丑有效强化数、展示框与机关、暗箱可达和三处 WDA 工作站认领与补货。按[分流对照](work/l13/EXTERNAL_STRUCTURES.md#同种子复现)用新建的同种子 `mozu_survival` 隔离副本复查[第二处楼顶线索](work/l12/README.md#skyline-test)。比较结构引用、实际屋面、选址结果及对应口袋的加载和战利品。旧区块保留原建筑与安全拒绝。避免用删除注册、跳过安全检查或强放门解决冲突。新生成布局可能变化，原坐标不保证仍有八层楼。
4. [B4 分级和成长试验](work/l13/loot-budget/CLOSEOUT.md)另用新实例。外部首开验收只需分级包，成长保底另验。此次营地未启用对应数据包，隔离客户端预检缺钢织星线注册及贴图。下轮合测前按清单复核并准备，保留本次原箱对照。

## 城市和客户端后续合测

- 这次已验证八层非残楼的手动绯红门、入口身份、两条出口连接、重载和首领终态。另验 7 层、楼型上限 6 层、残楼及低一格平台拒绝。按[楼顶步骤](work/l12/README.md#skyline-test)和[重载对照](work/l13/STATE_AUDIT.md#compare)在同一会话中分别在门旁、口袋内导出。若出口显示 `UNLOADED`，在房内加载后补导。原生多出口样本可复用已标记开发世界的 `dark_oak_exits`。
- 两人同门、换出口重试、一人暂入自建空间或断线、另一人先走等场景留待两名真人到齐再测。金门或不稳定门须等所有人安全离开才关闭。存档故障及强制中断只在另备的可丢弃副本验证。保留[特殊怪物](work/l13/SPECIAL_MOB_COMPAT.md)与[三维度自然入口](work/l13/CROSS_DIMENSION_ENTRIES.md)的专项。

[分次加载与屋顶复查](PROGRESS.md#roof-coverage-20261222)保留正式自然队列专项。具备独立验收世界和完整池条件后，再测低视距分次经过相邻区块、重启回访、暂时占位、同栋不同分区先后加载和近邻让位。现在不改正式开关，不凭离线楼高比例调整城市战斗压力。

下轮顺带检查[简中遗留项](work/integration/localization/HANDOFF.md#next-zh)，优先处理沉浸工程手册“最新动态！”版本正文，继续抽查神化固定名和手册分页。按需在隔离客户端启用[本地动画修复包](work/integration/client-repair/README.md)，确认重新加载结果和动作衔接。无需单独启动。

L12 已核对分区、[同笼保护与照明对照](work/l12/README.md#control)、清怪恢复、楼板与重载。夜间仅有位置拒绝。下次分别在街面和地下室按[第 4 版步骤](work/l12/README.md#night)短时观察，记录实际自然入场和精英样本。再按条件核对[农场与共享压力](work/l12/README.md#farm)、非城市及口袋排除，双人须由两名真人验证。默认每 200 刻单笼 4、街区 12、全维城市笼 28，暂不据单次放行调整。

维护排查分开跟踪城市初入、区块生成与读档卡顿，复核悬挂实体位置及其余客户端资源加载错误。保留 B4 维护清单，确认重复发奖、存档风险或成长阻断时优先修复。

B4 原有合测清单保留，能合并时再测。先核对隔离物品脚本和开发世界标记，再按清单跑低级门、两栋 V 级修道院、重进和重载。如有余力携带首领终态、自然建筑和 JEI 对照。多人另在有两位真人时补测。缺少的注册和贴图可用 [预检工具](work/l13/loot-budget/tiers/growth-preflight.cjs) 重新暂存，当前未安装。以下清单保留具体步骤，不要求每轮全部执行。

## 合测备选与历史步骤

B4 下次低频合测按[大型建筑回收步骤](work/l13/loot-budget/harvest/REPORT.md#field)合并[增补展示与供电](work/l13/loot-budget/recovery/REPORT.md#field)、[原展示组](work/l13/loot-budget/displays/REPORT.md#field)与[实放方块](work/l13/loot-budget/materials/REPORT.md#field)。先备份隔离标记世界。保留 `harvest-pack`，先配 `survey-pack`，再停用调查包、改配 `settle-pack`。两份基础包不能同时启用。用同种子、新位置和新实例，优先 `material_nest_iv` 或 `display_bath_ii`。`infested_iv` 核对神殿灯芯。调查组结构零扣，结算组查展示药效、封存书架、挖掘与供能。先看是否有目标拼片，再取首开前后与重载的定向快照。用 `batch.cjs` 区分命中、缺样、已改动和未加载。沿用低频合测，暂不为此单独启动。旧桥接缺方块及 v7 读档支持，回退须还原完整备份。

[物品内容评估](work/l13/loot-budget/contents/REPORT.md#field)中 10 种展示物已接入试验，剩余 102 槽保持原样。[九类可拆资源](work/l13/loot-building-block-review/REPORT.md#field)的 15 种来源已能在隔离结算组按整栋实际余额保留或替换，14 种只观察。接下来核对替代物加工能否逆转、神化供能、实际生成耗时、首开顺序与金粒补偿。暂不扩大结算范围。结合[本体和内容物](work/l13/loot-fixture-review/REPORT.md#field)与[邻接机关](work/l13/loot-material-substitution-review/REPORT.md)，复核框内漏斗和安装漏斗、[风车和飞艇](work/l13/loot-hopper-review/REPORT.md#field)的流向和比较器。后续有代表性样本再补宫殿、五级浴场和二级机械巢穴。一级散钻额度仍为零。

2026-12-20 [WDA 27 图首开](work/l13/loot-budget/tiers/REPORT.md#field)合并到下次隔离验证。先核对非箱表来源和静态材料绕过，再扩大投放。扩展包已经包含两图整栋模式。按同种子 `plague_ii` 和 `plague_iii` 取指定实例快照，用 `buildingLoot` 核对实际拦截件数与余额。顺带核对修道院科技预留、矿井金粒入槽、机械探测和重载。不把未抽中当作拦截成功，不为随机事件单独启动游戏。

[设备、漏斗及双箱](work/l13/loot-budget/automation/REPORT.md#field)随新强盗塔、风车或飞艇合测。先看建造报告里的 `deferredInventoryCalls` 和实例快照 `buildingLoot.access`，再分开测容量、模拟读取、插入、比较器和真实搬运。核对每半签发、首开、实付与重载。预装钻石只读，不从流向推断玩家取得。

[外部单箱](work/l13/loot-budget/exterior/REPORT.md#field)、[建筑分组](work/l13/loot-budget/buildings/REPORT.md#field)及[动态注入、城市高价箱与搬运](work/l13/loot-budget/sources/REPORT.md#field)并入下一次低频合测，当前先不开游戏。优先找未开多层楼，预览同栋与邻楼，对照调查和结算、亲开与设备、神化原装备恢复、子表归属与个人物品入槽。另有样本再测 Create 装拆、矿车跨维度原账与整组撤销。用 `exterior/verify.cjs` 和 `buildings/review.cjs` 比较同档全量快照，留意 `allExteriorSources` 及 `gaps`。

加入[怪物房、工程师木箱与同步追加](work/l13/loot-budget/compat/REPORT.md#field)。新区域怪物房对照旧箱，住宅用两只箱分测亲开和设备，额外样本再试打包。查 `compat.coverage`、`needsReview` 及首开和重载间的差异。未观察到同步追加就保留缺项。

<a id="b4-followup-20261221"></a>
## B4 单人小测后的工作

[单人小测](PROGRESS.md#b4-runtime-20261221)已收尾。已覆盖无标签对照、保持开窗、提前关窗、工程木箱、机械活塞搬运和正常读档。保留隔离桥接，勿用旧桥接读取含新凭据的存档。后续按现有低频安排合测，不为已通过的样本单独启动。

[跨卸载与考古合测](work/l13/loot-budget/buildings/REPORT.md#detached)并入下述批次。保留出现远端签发、回载首开与重载三份全量快照。另用不带类别的 `auto survey` 做[刷取与物品包](work/l13/loot-budget/buildings/REPORT.md#native-awards)对照，选物后和生成实体后各导出。没有自然样本时保留缺口。同时按[到账与恢复步骤](work/l13/loot-budget/buildings/REPORT.md#receipts)增加拾取后的快照。重载后先恢复观测上下文再做只读对账。个人补给另用 `auto balance confirm` 新批次及 `mozu_b4_balance` 标签，和旧试验标签互斥。保留发奖及重载两份样本。按[合堆与过门步骤](work/l13/loot-budget/buildings/REPORT.md#ground)保留同一来源前后两份完整快照。优先测漏斗部分吸取、漏斗矿车整收、过门后实际接收和重载稳定，普通物混合歧义组单独留待查。用 `route.cjs` 区分没有对应路线和同批无关事件。继续补真实满包回落、多人分捡和断电错位。按[分档样本](work/l13/loot-budget/buildings/REPORT.md#calibration)查村庄与高阶箱位实际发放、末地城和堡垒遗迹后开收益，以及两张城市高均值子表。早期固定 24 点，已发分档批次保持 `scale=2`。仅保护后箱的旧批次保留 `scale=3`。新个人批次确认 `scale=4` 和首箱预支不超过 1 点，按[后开保护与下游物流](work/l13/loot-budget/buildings/REPORT.md#freight)留受限、后续实发、重载三份快照，用 [reserve.cjs](work/l13/loot-budget/buildings/reserve.cjs) 核验。随同一次启动测单段传送带进出、原版漏斗单件转交、机械动力漏斗和沉浸工程实收。优先查设备净额与个人实收不重计、停带重载不误认。按[换带与加工步骤](work/l13/loot-budget/buildings/REPORT.md#changeover)测试带接带、等件数产物及收货人。用 [transit.cjs](work/l13/loot-budget/buildings/transit.cjs) 对照流转前、收货后和重载三份快照。观察停带重载、多产物和混装时的在途或待查记录。优先按[机械锯、黄铜隧道与停带四份快照](work/l13/loot-budget/buildings/REPORT.md#split)合测。专用配方只进隔离世界，确认四块红砖和三块燧石合计计入原黏土的 1 点。合并[研磨机留货重载与粉碎轮出料](work/l13/loot-budget/buildings/REPORT.md#machines)，另起观测批次。用 [machines.cjs](work/l13/loot-budget/buildings/machines.cjs) 核对四份快照。[搅拌盆四快照对照](work/l13/loot-budget/buildings/REPORT.md#basin)已可与这批合测。按 [basin-check.cjs](work/l13/loot-budget/buildings/basin-check.cjs) 核对两轮合堆、停机重载、漏斗一件和玩家三件。另验侧出口满箱、部分接收与余量。五类机器正式放开前仍需各自的重载实证。同料合堆、混装漏斗和两种抽取器已有[分段合测步骤](work/l13/loot-budget/buildings/REPORT.md#slot-flow)，与上述机器合并一次启动。先核对六件到桶只认四件，再测抽取器卡住和正常抛出。[多箱分流和水桶面团](work/l13/loot-budget/buildings/REPORT.md#relay-water)加入同一次隔离验收。优先核对双段回带、空桶返还和成本守恒。分流缺可用转向方式时记缺样。

[中断恢复与岩浆分账](work/l13/loot-budget/buildings/REPORT.md#recovery-lava)并入同批低频合测。另用隔离配方包，不与 `split-pack` 同开。先验两次压制、一件留漏斗、另一件归玩家，重进后再验回带、区块卸载、取货和末次重载。用 [kiln-check.cjs](work/l13/loot-budget/buildings/kiln-check.cjs) 查四份快照，`slot` 不能代验 `both`。

[分送与自动供液](work/l13/loot-budget/buildings/REPORT.md#pump-supply)已具备合测条件。无需单独开游戏。优先核对漏斗送一留二、接收方后加载、替换木桶拒认，以及双液第一锅停机、暂停重进、补液后第二锅。再开独立同局卸载组。重进先在原维度用 `/expedition test building auto status` 选回记录。每组四份快照交给 [supply-check.cjs](work/l13/loot-budget/buildings/supply-check.cjs)，不得拿重启结果代验卸载。隔离配方不进正式包。[本轮合测扩展](work/l13/loot-budget/buildings/REPORT.md#liquid-loops)安排未选调查时再次存退、首罐与原料同步回载、沉浸工程末端对照，另用三份快照核验焦炉副产物、回灌和分次用液。满桶跨设备搬运、液体分流、未泵满就消耗、在途瓶液、接收箱继续出货、同液多槽及未落盘队列已转[维护清单](work/l13/loot-budget/CLOSEOUT.md#维护清单)，有复现证据再排期。[流体成本试算](work/l13/loot-budget/buildings/REPORT.md#fluid-study)仍需扩展未核价副产物和其他容器。首箱记录另统计满包、本箱无余量、无保护压力和实际预支次数。未签发远端证明仍需重复卸载验证。不要仅凭表结果扩大扣款范围。

[B4 自动建筑合测](work/l13/loot-budget/buildings/REPORT.md#automatic)与 JEI 和新价格一起验。先在有结构的隔离世界运行 `/expedition test building auto survey village`，再探索新区块。用 `status`、`nearby` 找待开组，导出登记、首开、重载三阶段的全量快照。随后对不同新建筑用 `settle confirm village` 做实际结算，检查其他成员预留、重开不重复、证据不全不签发。同次按[分段、续办和小容器清单](work/l13/loot-budget/buildings/REPORT.md#segmented)核对一批暂停和重载，先用 `auto status`，再用 `auto resume confirm`。检查等待新区块时其他建筑正常登记、旧份额不变。人工漏斗和投掷器只验库存。城市、矿井车、下界与末地分批收样。当前不要求单独启动。

1. [外部箱补价与缺项追踪](work/l13/loot-budget/exterior/REPORT.md#field-prices)随下一次合测。用新签发的村庄样本对照实际物品与报价，普通词缀盾牌合计 7.5 点，休眠之眼 2 点仍享受个人保护。核对新快照的 `unpriced`、`priceGaps` 与重载结果。旧箱 4 件未知不得回填，不得重新发奖。整栋转化与独立追加另取有来源凭据的自然样本。
2. 同次检查 [JEI 列表、普通锻造、神化镶嵌及二次加载](work/integration/jei/REPORT.md#client-guard)。搜索可能较慢，记录实际体验与日志。现有隔离实例仍为 `f753ca6`，合测前更新，暂不单独开游戏。
3. 有两名真人时按[菜单与搬运步骤](work/l13/loot-budget/delivery/OWNERSHIP.md#field)补换人开箱、提前关闭后另一人留窗、断开和重连。[`overflow pair`](work/l13/loot-budget/rescue/OVERFLOW.md#field) 仍使用临时背包，不能替代[真实本人领取](work/l13/loot-budget/rescue/REPORT.md#field)。有实际个人暂存再验他人拒领、本人限领、恢复与余额，另留专服重启和异常写入。其他处理器、双箱和自然建筑来源随对应样本验证。

## 指南、进度与其他待验项目

2026-12-18 [指南与进度修正](PROGRESS.md#zh-guide-20261218)已构建，未部署。并入下次隔离合测，不单独开游戏。核对简中书页是否截断，已有旧指南的玩家只补发新版一次。用未完成初期加工的角色仅获得四种工件中的一种，检查进度与一次性奖励，重登不再奖励。JEI 检查见下方合测第 5 项。

[铁料对照](PROGRESS.md#b4-iron-20261219)已完成离线试算。[强盗塔和宫殿](work/l13/loot-budget/iron/REPORT.md#field)待核实空桶实际电弧炉产量、可达箱位及搜刮时间。保留正式掉率，不预扣炼钢利润。[寂静装备箭](PROGRESS.md#b4-gear-arrow-20261219)已有部件证据与条件估值。[装备附魔和耐久](PROGRESS.md#b4-gear-states-20261219)已离线核对，遇到三座建筑时顺带记录首开物品的耐久、附魔、词缀与实际拆解量。[堡垒两项估价与装备强化分配](PROGRESS.md#b4-fort-quality-20261219)已完成离线试算。[独立宝石](PROGRESS.md#b4-gems-20261219)已按来源试算。[首开宝石试点与装备拆解](PROGRESS.md#b4-first-open-20261219)已离线验证。[整栋结算](PROGRESS.md#b4-settlement-20261219)已接入独立试点。下次低频合测按[整栋首开步骤](work/l13/loot-budget/settlement/REPORT.md)用新包新建强盗塔或宫殿，保留旧宝石账户和未登记箱对照。优先核实无宝石箱、普通房间削空、双箱、满箱退款、自动化、多人和重载，按实际数据决定是否调整份额。实物充足再核对[取石和拆解](work/l13/loot-salvage-review/REPORT.md)。合测若有[堡垒木桶](work/l13/loot-budget/fort/REPORT.md)或[宫殿装备](work/l13/loot-budget/quality/REPORT.md)，顺带核对烟花数据、书本数及附魔词缀共存情况，不单独开图。按第 8 项顺带记录修道院首开、搜刮时间、神化物品和首领掉落。[箭标签对照](work/l13/loot-budget/gear-arrow/REPORT.md#acceptance)用 `/expedition test gear_arrow`，实际箱内箭有样本再测。[城市星尘](work/l13/city-progression-review/REPORT.md)触发条件、织造钢板、后期进度重登与 JEI 提示并入低频合测，不单独开游戏。

2026-12-15 [猎犬丘原笼](PROGRESS.md#hound-mound-20261215)接续[两塔四处原笼兼容](PROGRESS.md#tower-cage-20261215)。[合测步骤](work/l13/EXTERNAL_STRUCTURES.md#cage-watch)覆盖三扇新建的隔离门。旧塔没有登记，仅作负对照。先查光照、BIOME_ADAPTED、事件改判和实际入场，再验重载与搬运失效。[猎犬丘明暗对照](work/l13/EXTERNAL_STRUCTURES.md#hound-mound)按普通猎犬判定，预置变种不计。未安装，未开游戏，正式池与自然入口继续关闭。

[农场与墓碑](work/l13/farm-grave-review/REPORT.md)维持原地生成。后续合测有现成样本时再核对农夫补货、转化后实际入场、机械手与真人触发差异、已取物品跨重载状态。不为此单开游戏。

[地狱南瓜验收门](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-altar) `bic_pumpkin_v` 已接入首召互斥、[两次换形](work/l13/audit/pumpkin-chain-build.json)、[仆从及二代召唤](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-followers)，见[仆从离线回执](work/l13/audit/pumpkin-followers-build.json)。[爵士](work/l13/pumpkin-review/REPORT.md)和[领主](work/l13/pumpkin-lord-review/REPORT.md)已分别核对原件。[首领位移和范围再生](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-isolation)、[船与魔壤保护](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-property)、[闪电与延迟爆炸隔离](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-hazards)及[两条链的最终结算](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-finale)已接入。以下检查并入建筑合测，不为南瓜单开游戏。

1. 先查首召互斥、部分入列、同场限额和二代召唤。首召 `CLAIMED`、阶段 `PENDING` 和达到上限的 `REFUSED` 均不能盲目重召。保留旧区块倒序加载与同刻多次保存耗时的观测。
2. 两扇门分别留战马或无头实体，核对头颅死亡、重进、重启后的 `acceptedHeadDeathUuid` 和 `recordedDefeatedBossIds`，确认另一场未受影响。独立副本测取消死亡、死亡动画中断、旧实体回载和多人掉落。不要以进度或首领缺席判通关。正式分级、奖励调整及开放入口另决。

2026-12-15 [汉化与合入状态](PROGRESS.md#zh-review-20261215)、[堡垒试点进度](PROGRESS.md#fort-sites-20261215)和[构建回执](work/l13/audit/fort-encounter-sites-build.json)。十种特殊怪物（P1 四种、P2 三种、P3 三种）均已离线接入受控预算，全部未安装。上次隔离安装记录为 `9949769`。正式池、自然入口均关闭，生产目录未引入十种特殊怪物。

## 接力顺序

1. [P3 六扇门](work/l13/SPECIAL_MOB_COMPAT.md#p3-固定验收门)与 [P1/P2 十扇门](work/l13/SPECIAL_MOB_COMPAT.md#合并小测)并入后续低频合测，不为本轮单开游戏。优先单母体先测战斗仆从、雷击与最终死亡计分，再用双母体测独立名额和重载。奖励蛋另验正确主人、拒绝重试与跨维度随行。
2. [萤火复核](work/l13/firewell-review/REPORT.md)随 P3 合测。先对照格挡与未格挡的受击者，再用整石和悬空对照死亡写火、LAVA 粒子、全局与实例计数和客户端残火。火井常驻怪、熔岩与箱子另验。爆破工对照袋内及跨界方块、实体伤害与门设备。未产生有效尝试时列作未覆盖。保留双人、重启和其他 Forge 监听器的联合验收。
3. [14 份简中资源](work/integration/localization/HANDOFF.md#合测)随堡垒、商队、瞭望塔、黑暗塔与特殊怪物合测。检查 Curios 栏位和页码、神化与属性面板、手册动态参数、WDA 原译及切回英文。另有 [34 条暂缓译文](work/integration/localization/COVERAGE.md#后续批次)需取得实际调用证据。正式客户端不要求寻找 GeckoLib 示例。
4. 十种特殊怪均已出隔离：如后续发现新的不安全路径，可恢复隔离并记录原因与替代方案，不得降低安全标准。生产名册、正式价格与等级仍未定，等固定门实机结论后再写入。
5. [四扇 BiC 验收门](work/l13/EXTERNAL_STRUCTURES.md#下次合测)合测[商队](work/l13/caravan-review/REPORT.md)混合实体、双箱和预装物品，另查常驻小丑起始血量、首次受击强化与死亡召唤实际入场。再查[瞭望塔](work/l13/lookout-review/REPORT.md)楼梯、五箱和八个有货木桶、外围返回及重载不刷新。核对 25 层高档箱与 34 层基础箱。记录守门骑士格挡及死亡召唤，分开测腐烂僵尸低血、致命伤与侵染重叠，追踪后代实际加入和峰值。三笼分点观测，只有不安之魂的两处绑定原笼适配地理判断。两塔各在靠近原笼前启动观测，停表后按实例导出，再开下一窗。塔顶区分观察到的首个怪种、延迟重置、换怪及实际加入。[黑暗塔](work/l13/dark-tower-review/REPORT.md)另查八笼、九箱、预装容器与塔顶可达性。按受击前生命区分召唤尝试、落点拒绝和实际入场，复查共享 4 名额、跨袋隔离和卸载回载。归属正常时第一阶段过杀须转阶段，核对失败重试、第二阶段重载、最终死亡只记一次、原生掉落及重进不复活。
6. [神化四塔](work/l13/EXTERNAL_STRUCTURES.md#神化塔合测)按[原件审查](work/l13/apo-tower-review/REPORT.md)先用针叶塔核对四框、宝石和箱顶书架。在同一塔内[导出三次快照](work/l13/EXTERNAL_STRUCTURES.md#apo-observation)，依次为首次未取、取走一颗宝石及一件箱内物品后重入、重载后。让开发者离线对比，现场只需补查登塔、开盖和额外掉落。繁茂塔查藤蔓入口，主塔和沙塔另查陷阱与沙塔展示框背衬。
7. B4 依据[战利品注入审查](work/l13/loot-injection-review/REPORT.md)扩展原表、预装物品与外部修改器的来源清单。先查低级门的合格装备栈和宝石，再按门级与来源核算实际产量。保留共享箱、已取不补及 III+／金门材料门槛。合测时顺带记录针叶塔和商人营地的首开方式及重载结果。按 [EL 来源](work/l13/enigmatic-loot-review/REPORT.md#合测与下一步)一并记录商人营地帐篷、强盗塔木桶及普通箱、原生笼房与金门的展开时机。DD 两份旧遗迹若要转入候选，先查 `dimdoors:dimdoors_dungeon`。不凭最终物品反推修改器，不单开游戏。
8. [科技补给](work/l13/tech-loot/REPORT.md)和[修道院分箱](work/l13/loot-budget/monastery/REPORT.md#acceptance)合并到一次已有的隔离测试。两个试点包分目录，仅用于带开发标记的世界。用新建 `camp_ii`、`thornborn_v` 核对旧补给，用 `monastery_iii`、`monastery_iv`、`monastery_v` 检查新补给单独签发。优先记录原箱位、首次实际入槽与拒付原因、原奖励保留、自动化和重载。多人争开和满箱未覆盖时单列。未验证前不扩大范围。
9. [WDA 缺表合测](work/l13/WDA_LOOT_REPAIR.md#随建筑批次合测)随下一批建筑验证。主世界用新坐标放置 loot_house_i、loot_fort_ii、loot_towers_iii。按实例核对选件、WDA loot site 记录、开箱前表名与重载不补发。没抽到的片段不计通过。另 6 个不可达旧名暂不配奖励，新增入口时先复核。[Silent Gear](work/l13/silent-gear-review/REPORT.md)收容所分开记录药水箱的下界要塞子表、普通箱直接装备及神化收益。不单开游戏。

## 三图修复后的接力顺序

1. [五组问题已离线修复](PROGRESS.md#large-fix-20261214)。新阵容需用新开实例合测，不要用旧口袋判断首发。记录计划人数、实际落位、退款、角色与首领状态，区分原生笼、补刷和援军。仍待实机确认。
2. [十种特殊怪物兼容](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#special-mob-compat)首批四种已离线复核。下一步按上方合测清单验收，未经确认不进正式池。

## 接力重点

1. 可继续独立开发。涉及阵容时保留每个成员最多两项、守护与共生硬互斥、实放退费和既有存档绑定。扩展生产名册前先核对实际效果与预算。寄生、分裂、复活、镜像仍为设计评估。
2. 下次合并小测候选（按量合并，不单独开游戏）：
   - [十九扇预算门](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#budget-gates)按需选新门。先核对酒馆 II 预扣后至多 5 只僵尸，IV 默认种子 20261106 观察精英、守护连线与距离退款，V 确认一名首领与至多六名护卫。IV/V 击败一名首发护卫后存档重载，再击败一名，核对第一波。仅 V 第四名后有第二波。对照 reinforcements 字段核实多人共享、援军击杀不计、离场与无落点不补发。再核对首领转阶段、重载、最终击败和重入。对比同等装备双人战斗耗时、减员与退路，记录被堵门或满场连射的情况。
   - 大房优先合测 hind_iv 和 palace_v；三张新图按量合并：感染神殿看四层分区实际落点与原生刷怪笼叠加（每层 5～8 个笼），瘟疫收容所看派生房间是否堵门、狭窄走廊压力与尖牙/尸壳群叠加，荆棘塔看主塔高层桥口、梯道与屋顶室的高低位分布。
   - 观测与人口快照核对 `weightSource` 和目标权重。预期余烬 III 堡垒骷髅 50、普通 III 为 90，回响 IV 强盗塔 120、普通 IV 为 160。已有实例不要拿来验收新的首次阵容。
   - [两扇机制门](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#mechanic-gates)检查共生双向分摊与断链、适应衰减与重载，顺带看首次生成进度。保留旧版对照，合测前再更新联机两端。
3. 下一开发批候选（自主推进）：
   - **额外站位引擎**已完成[堡垒离线试点](work/l13/ECOSYSTEM_EXTENSION.md#fort-sites)。下次合测用新门 `fort_sites_iv`，核实首发、两翼通路、服务器开销、重进和重载。先按原生守军密度判断是否值得额外出怪。蘑菇村庄和浴场保持原处理，若继续扩展，先审查独立干地平台。
   - 共生/适应的候选配置与离线分析已入 sweep 报告；投放仍等固定门实机结论。
   - 非 WDA 建筑入池、L12 后续工作包、终局水中合成、性能专项继续排队。
4. 客户端已接入可选通道 `combat_cues_v2`。未更新的一端可能收不到战斗提示，不能据此认定服务器没有结算。

[共生与适应的历史交接](PROGRESS.md#symbiosis-adaptation-20261214)保留了上一批的修复与实机待验项。

## 开发与测试节奏

用户反馈手测过于频繁。当前无需重开游戏，待测项不阻塞独立开发。优先做静态审查、编译与受影响的自动化用例。数值、范围、预算和提示微调不单独安排玩家上线。下次有实质玩法变化时，把需要看画面、看寻路或验证存档的项目合并到同一次启动。只有遇到可能损坏存档、导致崩溃或阻塞后续开发，且离线方法不能确认的风险时，才提前提出最小验证。

[门框显示和铺岛优化](work/l13/WDA_RUNTIME_BATCH1.md#loading-20261214)已完成首版开发、离线回放与[构建验证](work/l13/audit/door-loading-build.json)，尚未安装。可以继续独立开发，保留多人和完整发布验收。下次合测前只更新一次隔离实例，先核对当时最新的构建回执。

## 后续合测候选

下面是可按版本挑选的项目，不要求一次全部完成。尽量复用同一次进入和返回，已确认的视觉效果没有相关改动时不重复测。

1. [守护与破甲](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#cue-check)用新门 `monastery_guard_trio_iv` 与 `camp_mech_iii`，核对三人守护、10 格边界、破甲当次挡伤和后续正常扣血。借同场景观察首次生成耗时。已有实例不重抽。双目标、强壮、狂乱、重载和联机可见性按场景补验。若届时已有更新构建，先核对实际安装版本。
2. 按[五扇验收门](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#budget-gates)核对生产预算（monastery_iv、camp_iv、camp_v 优先），对比报告中的机制计划/实放与预扣、计划与实际落位。修道院 IV 验劫徒蛆虫召唤与守护协同，营地 V 验首领仆从与 summonQuota 差值。
3. 根据实测调整机制价格、各项机制及无机制的权重和预算点数，目前均为可配置的初值。共生与适应已离线实现、待实测调参；寄生、分裂、复活、镜像、领域、仪式与首领专属机制留待后续批次（可行性评估见生态文档）。P1 原生分裂和复活兼容与上述新增机制分开，P2、P3 均限工程门，正式名册未放行。
4. 复用第 1 项新营地，同一次首次生成观察远近提示、就绪与重入，运行 [WDA 报告汇总](work/l13/WDA_RUNTIME_BATCH1.md#loading-20261214)对照耗时与卡顿。无需为测速另外创建 camp_respawn。余烬、回响、自然刷怪观测 v2 按场景合并。
5. [JEI 信息页](work/integration/jei/REPORT.md)随下次隔离启动核对。先确认装入的联动包带新版指南标记。简中搜索星纤维、钢织星线、符石坯片、稳定织物和突变肢骨，核对 14 项信息页的换行、分类共存及织造摆法，记录织造配方实际可见性。看 3 个按键名和神化返还提示。无 JEI 启动、冒险模块关闭时的条件配方另在合适的隔离配置下核对，不能靠热重载模拟卸载。

## 历史接力（2026-12-13 生态批次前）

2026-12-13 [单人合测](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#field-20261213)已结束。隔离实例保留 7c8a35c，最后存档位置在已通关的五级营地。下次从出口正常返回主世界。保持正式池与自然入口关闭。

首轮[WDA 首次生成优化](work/l13/WDA_RUNTIME_BATCH1.md#pacing-20261213)已完成离线验证，见[构建回执](work/l13/audit/wda-generation-pacing-build.json)。下次有合适的隔离批次再备份并替换，暂不安装。使用新的 camp_respawn 固定门，核对生成时长、队列等待、最慢刻、90/90 区块与回程，确认没有长期持票。相同入口重进不能作为生成测速。对照本轮三座营地 64.34、65.00、53.20 秒。确认真实瓶颈后再调整冷加载、原生规划与最终保存，不能省略落盘和出口校验。

1. 后续合并旧 camp_ii 预置满额对照、首阶段致命伤与召唤上限。需要真实召唤来源和触顶拒绝证据。不可重置本轮已完成的首领。
2. 可合并余烬、回响及自然刷怪观测 v2。多人同袋、组件取消入场、超大图性能与卸载重载另验。BiC 两个原生预警窗口与开门预兆分开统计。
3. 待实测后再写生产预算，调权重、精英及召唤额度。六个暂缓的 BiC 身份和 MM 四怪须单独审查。保留非 WDA 建筑筛选，简中补译按文首优先级推进。

2026-12-12 已完成[单人跨维度往返与旧档重载](work/l13/CROSS_DIMENSION_ENTRIES.md#field-20261212)和[刷怪观测首批对照](work/l13/DIMENSION_SPAWN_OBSERVATION.md#field-20261212)。无需立即重开游戏。正式候选池、自然入口保持关闭。

后续按以下顺序安排。
1. 继续三级补刷名册和下界剩余样区审查。余烬、回响与猩红门开门预兆已做完本批静态开发。[专属门小测](work/l13/CROSS_DIMENSION_ENTRIES.md#exclusive-doors)可并入下一轮，先备份隔离实例，保持两个正式开关关闭。
2. 核对新的主岛、地面和区块拒绝提示。下一轮合测补下界封墙与熔岩孤块、冷区块、5×5 区块回退、重载后再穿门及返回耗时。保留主岛半径 1024 和下界通路 8 格供样例调校。多人独立锚点与真实自然生成另验。
3. 补灵魂沙峡谷、绯红森林和末地城样本。将 BiC 自带预警与猩红门广播分开记录。单人先看开关门、穿门和存档，再分多人同维度与异维度核对收听范围。
4. 保留非 WDA 建筑入池与简中补译计划。3 个历史失败实例保持原状，恢复专项仅用备份副本，不能为清空计数删除记录。

保持 BiC 注入与神化配置。按[下界与末地审查 §4](work/l13/NETHER_END_SPAWN_REVIEW.md)区分候选、实际入场和非自然路径，先收集样本再讨论日常遇敌参数。

2026-12-11 二级营地、下界诡异森林和末地外岛的隔离合测已收尾，见[本轮实测结果](work/l13/OVERWORLD_SPAWN_GUARD.md#roster-field-batch)。其他口袋名册与等级、灵魂沙峡谷等样区待后续合测。

2026-12-11 二级营地苦力怕自然补刷的同实例对照已通过，见[实测记录 §7.3](work/l13/OVERWORLD_SPAWN_GUARD.md)。首批原版候选的群系和生成谓词已静态审查，二级正式名册的僵尸已实测，其他候选仍待覆盖。隔离测试包的权重 1000 仅用于获得对照样本。

[三维度入口](work/l13/FORMAL_TIERS.md)已接入独立门型与主题地图子池。专属环境、战斗与奖励定位仍待设计和验证。按[性能路线图](ROADMAP.md)收集首次生成与冷区块回退样本。

两个维度的共同候选幻影苦力怕已取得自然来源证据。末地主岛已取得原生拒绝样本。灵魂沙峡谷、绯红森林仍待独立取样。BiC 全群系候选在探索口袋的实体自身限制继续适用。

主世界环境生成沿用已有观察；口袋自然补刷已取得单人二级营地苦力怕的正反两组证据。猩红门的 BAD_FEELING 主世界开门广播已接入，详见[路线图](ROADMAP.md)，待实机。

2026-12-11 主世界环境刷怪守卫静态交付（本批）：来源盘点 + `PositionCheck` 拦截主世界 NATURAL 非原版敌对怪，友好实体/结构内容/口袋/城市维度不受影响；全量 524 项测试通过，JAR SHA-256 e3107eeed243dbb3a560f85ca622589b6bd35c911b399fbe91dc1b87f7bef50d，未安装未实机。同一晚主世界+探索口袋隔离对照步骤就绪，待 Codex 复核后并入下一轮合并小测（可同轮合并：camp_iii 骷髅实机弓掉落、monastery_ii 跨重载、camp_budget 少刷/威胁折减分支）。后续顺序不变：非 WDA 建筑入池（结构内置怪逐结构定案）→ zh_cn 缺键整理。正式候选池和自然入口继续关闭。

2026-12-11 三门小测已结束。优先核查并收紧主世界夜间模组敌怪来源，用主世界和探索口袋对照验证；其次试接非 WDA 主世界建筑，整理 zh_cn 缺键。实施范围、候选资源和验收依据见 [路线图](ROADMAP.md)。已有威胁非零、危险站位少刷及多人仍待集中验证。

2026-12-04 预算对照门 camp_budget 与刷怪笼威胁核对完成（静态）。下一轮隔离小测合并：camp_iii 实机射箭与装备掉落、monastery_ii 替代和通路、camp_budget 预算小队/跳过危险站位后的实刷数量/自然补刷观察（步骤见 [B1 小测](work/l13/WDA_RUNTIME_BATCH1.md)）；预算生产数值待样例验证后再写入生产条目。后续候选（等用户安排，不并行擅改）：IV 精英 / V 高威胁精英或首领名册（需先扩展替代类型审查）、10 座候选清单地图验证。正式候选池和自然入口继续关闭。

2026-12-04 点数预算与候选池机制静态交付（生产目录暂不写预算数值，样例预算在测试夹具营地 III 级）。下一轮在隔离世界合并验证 camp_iii 的实际射箭与装备掉落、monastery_ii 的替代和通路；预算机制的实机验证待生产数值定案后随样例批次。后续候选（等用户安排，不并行擅改）：(1) 合并小测（camp_iii/monastery_ii + 多人/自然入口等待验事项）；(2) B3 后续：为营地样例定预算数值并写入生产条目、IV 精英 / V 高威胁精英或首领名册（需先扩展替代类型审查）、10 座候选清单地图验证。正式候选池和自然入口继续关闭。

2026-12-04 B3 小批扩展静态交付：商人营地 III 级混合替代（僵尸+骷髅，远程/小队配合）+ 修道院 II 级复用已验证僵尸替代规则；替代白名单扩展为 {zombie, skeleton}；新增 camp_iii / monastery_ii 固定对照门（同种子 20261104）。只读核对归档：模板实体/刷怪笼/自然补刷三来源分离，替代怪直写路径不与神化精英/词缀叠加（SPAWN_SCALING_REVIEW.md 2026-12-04、b3-replacement-spawn-audit.json）。全量 500 项测试与打包通过，未安装未实机。下一步候选（等用户安排，不并行擅改）：(1) 把 camp_iii / monastery_ii 与多人、自然入口等待验事项攒成一轮隔离小测（步骤与成功条件见 [B1 小测新案例](work/l13/WDA_RUNTIME_BATCH1.md)）；(2) 继续 B3 点数预算与候选池实现（依据 [B3 后续规划](work/l13/FORMAL_TIERS.md#b3-后续规划怪物点数预算与候选池)）、IV 精英 / V 高威胁精英或首领名册、10 座候选清单地图验证。正式候选池和自然入口继续关闭。

2026-12-04 camp_i / camp_ii 单人隔离对照通过。本轮全量 Gradle 回归已通过。接力从 B3 [怪物点数预算与候选池](work/l13/FORMAL_TIERS.md#b3-后续规划怪物点数预算与候选池) 开始，先做 III 级商人营地，再挑一张模板带友好或中立实体的地图验证规则复用。先核对实体来源、落点、精英上限及神化叠加。正式候选池和自然入口继续关闭。将新案例与多人、自然入口等待验事项分批安排。

2026-11-29 敌对替代样例加固（本批，按用户复核）：替代类型白名单（仅僵尸）前移到目录加载；整组落点预检+失败回滚；新增 camp_i/camp_ii I/II 固定对照门（同结构种子 20261104、铆定生产候选条目），对照命令与成功条件已写入 [B1 小测](work/l13/WDA_RUNTIME_BATCH1.md)。全量 496 项通过、0 失败 0 错误，编译与打包成功。JAR SHA-256 dc45581d2cf45bcacffda5db2f5f2176fe6cddf07017f7167ad75bda6608abf2，未安装未实机。回执 [hostile-replacement-hardening-build.json](work/l13/audit/hostile-replacement-hardening-build.json)。

当时的小测建议（营地对照已完成）：先确认启动与混合目录，用 camp_i/camp_ii 对照 I/II 级商人营地（同种子，I 保留原 NPC、II 替代数量与位置、建筑/地图箱/通路保留），击败一只僵尸返回重进确认不刷新、跨重启存活保留已击败不重生；再带一个原生地牢重进案例。可再按一轮操作量合并成就奖励、失败恢复只读对账或机关保护，不在正式世界启用候选池。对照通过后再扩展到其他图和等级。

2026-11-29 商人营地敌对替代样例静态交付（本批）：II 级在原 NPC 位置 1:1 生成持久僵尸，I 级保留原 NPC，III～V 仍只过滤；替代只在首次生成执行，重进不重复；配置校验与快照往返齐备。新增 EncounterPolicyTest 5 项，全量 494 项通过、0 失败 0 错误，编译与打包成功。JAR SHA-256 1f564d250d8359341d0c03c160ba940bde34ec63a202636adc1e347eff073f86，未安装未实机。回执 [hostile-replacement-example-build.json](work/l13/audit/hostile-replacement-example-build.json)。

当时的小测建议（营地对照已完成）：先在隔离实例确认启动与混合目录，比较 I/II 级固定商人营地门（I 级原 NPC、II 级替代僵尸数量与位置、建筑/地图箱/通路保留），返回后重进确认不重复生成，带一个原生地牢重进案例。旧暂停语句均为历史记录。可再按一轮操作量合并成就奖励、失败恢复只读对账或机关保护，不在正式世界启用候选池。实机验证商人营地样例通过后再扩展到其他图和等级。

2026-11-29 用户恢复隔离实验，条件成熟可提出合并测试，无需等待另一次总开关授权。当前收尾：正式配置 31 条（29 WDA + 2 原生：chain_t、cage_monolithless），重算档内均权且精确保持各级 S/M/L/X 概率，目录测试校验两个提供者。20 项定向测试、编译及打包通过。JAR SHA-256 2A79C9C5AF302204E4C9375952B9B98AC0BB8392AFC8CD17E89D18CEA43FD9D2，未安装未实机，正式池和自然入口关闭。四图当前只过滤 NPC，敌对替代已实现商人营地样例。

下一批合并小测建议先在隔离实例确认启动与混合目录，比较两个固定等级的商人营地 NPC，带一个原生地牢重进案例。旧暂停语句均为历史记录。可再按一轮操作量合并成就奖励、失败恢复只读对账或机关保护，不在正式世界启用候选池。

2026-11-29 首版基线落地（本批）：Codex 五级档概率按档内均分写入 29 座可交付地图候选条目，竹门 `unstable_tier_weights [15,25,30,20,10]` 入 settings；正式池与自然入口关闭；10 座待验地图留候选清单；四座 NPC 建筑 II～V 挂 hostile_only（通关/机关 NPC 例外暂无，单列于 FORMAL_TIERS.md）。FormalTierBaselineTest 强制 enabled 构造逐图逐级校验；全量 489 项通过，编译与打包成功。JAR SHA-256 2d877192fd7fa46200a2e12ba4b14dd21f6470afbe224bd698bf50cbdc0fa1ea。同日孤儿口袋对账收成纯只读（移除 release 分支，孤儿保持注册不被重新分配）；钢织星线模块复核启用：贴图 16×16 非空白、双配方一致、forge:plates/steel 与 Silent Gear 定义核实，0.2.2 重建 78 文件，verify.cjs 9 项全通过。未安装未实机。回执 [formal-tier-baseline-build.json](work/l13/audit/formal-tier-baseline-build.json)。

2026-11-29 崩溃窗口孤儿口袋对账与爆炸边界跨越修复静态交付：`/expedition admin pockets`（只读列表）与 `release <id> confirm`（双重确认、先存盘、不自动删除），审计快照新增 orphanPockets；怪物爆炸中心在袋外时逐块剥除袋内受影响方块。新增 11 项测试，全量 485 项通过，编译与打包成功。JAR SHA-256 c9fa76ce65bd1df46bffb92327530425cbcb90924d90be49db8883b206918abc，未安装未实机。见 [orphan-pocket-ledger-build.json](work/l13/audit/orphan-pocket-ledger-build.json) 与 [环境保护旁路审查](work/l13/ENVIRONMENT_DESTRUCTION_REVIEW.md)。

2026-11-29 环境保护复核：允许无主红石 TNT 和玩家归属 TNT 按原版破坏普通方块，怪物归属 TNT 保持拦截，关键设备仍受专用保护。环境保护及补刷相关 24 项定向测试通过，编译和打包成功。未安装、待合并实测。

2026-11-29 自然补刷守卫复核：respawn_roster 仅过滤明确列出的口袋等级或边狱，缺省维持原行为，显式空名单禁止该范围自然补刷。加载时拒绝未知实体；口袋需匹配当前实例的原生口袋编号与边界，金门与无归属空间不套用等级名单。仅过滤 NATURAL 已有候选，不新增刷怪条目。边狱保留 monolith 的候选配置待实际配置与验收。20 项定向测试、编译及打包通过。JAR SHA-256 0B0157ACF9694325BF450FF4220083C6658EF2D3BD08BB897C69B5D3768E115E，未安装未实机。

2026-11-29 新玩法方向：地牢内外生成宝箱统一按获取难度、奖励强度与稀有度平衡，纳入 B4。现阶段为设计，见 [宝箱奖励方案](work/l13/FORMAL_TIERS.md#2026-11-29-正式方向全整合包宝箱奖励平衡)。

2026-11-29 刷怪来源与强化叠加审查交付（只读）：四维度来源清单与叠加证据归档（[报告](work/l13/SPAWN_SCALING_REVIEW.md)、[证据](work/l13/audit/spawn-sources-review.json)），SM-03/SM-04 证据链闭合。关键发现：探索实例补刷表已被 BiC 注入（非空）；Apotheosis 精英结构在边狱无维度限制（待实机）；WDA 原箱子受词缀/宝石注入且地牢维度可用全部稀有度。B3 参数建议四条随 FORMAL_TIERS 一并定案。

2026-11-29 怪物环境破坏保护与流体拾取守卫静态交付（未安装未实机）：桥接口袋内非玩家来源三层拦截（EntityMobGriefingEvent / ExplosionEvent.Detonate / LivingDestroyBlockEvent），玩家与玩家点燃 TNT 不受影响；FillBucketEvent + FluidPickupGuardMixin 堵住受保护位置流体复制旁路；全量 466 项测试与打包通过。实机对照（末影人/火焰/苦力怕/凋灵及模组怪、桶与 FluidUtil 拾取）并入下一轮小测。同日 classic 三份定义内容级审查完成，维持不启用（定义策略 107/125）。

2026-11-28 B3 补丁：启用的候选目录拒绝空池，关闭状态仍支持空目录。模板骑乘组先确定全部保留成员，再剔除其余实体；敌对替代名册与实机骑乘验证仍待处理。37 项定向测试、Gradle 编译和打包通过。JAR SHA-256 65300C09375D60C47CEC29DBB4C5FC98F8288C3CBBA30455D7E1898093F00578。未安装。

2026-11-28 B3 批次：可配置候选池与遭遇选择已落地（测试配置），全量 456 项测试与打包通过，未安装未实机；实机验证随下一轮小测合并。

下一批候选（等用户选择，不并行擅改）：
1. 隔离实机验收准备（测试已恢复；下轮小测可合并：B3 选择确定性/遭遇过滤/快照重载、正式候选条目与五级权重抽样（池仍关闭，用测试门对照）、early_expedition 进度授予、钢织星线、重型机关房与六间即时房、怪物环境破坏保护实机对照含爆炸边界跨越、口袋对账只读命令、流体拾取守卫实机对照）。
2. B3 后续：逐级敌对组成（II 近战、III 远程/小队、IV 精英、V 高威胁精英/首领）、精英概率与战斗上限；10 座候选清单地图的空间/机关/容量验证后按当时基线补入（keep_kayra 需 512 格高口袋验收）。
3. B4 首领与成长奖励（依赖 B3 参数与五级池；宝箱奖励平衡按 FORMAL_TIERS 全局方向推进）。
4. 钢织星线美术终审（审核总监）与安装验证随合并批次；实机前不把静态通过当交付。

2026-11-28 成就数据纠错：中期单个事件同时检查稳定织物及暗金属锭；后期五条成就条件分别必需，可累计。初期加工及后期固定奖励分别用两个必出池。v0.2.2 重建 74 文件，9 项静态检查及 4 项生成数据定向核对通过。未安装未实机。

2026-11-28 桥接批次：early_expedition 进度授予接线完成（ProgressionGrants + ManagedTransit 挂接），全量 437 项测试与打包通过，未安装未实机；实机验证随下一轮小测合并。

2026-11-28 实现批次：progression 成就模块已落地并随 0.2.2 构建、9 项静态检查通过；steelwoven_fiber 模块代码侧就绪、离线校验通过，待美术总监交付贴图与审核总监复核后启用；early_expedition 桥接授予接线随桥接下一批实现。

2026-11-28 跨侧工艺与成就静态设计交付：成就表 + 一早一晚两条工艺样例已归档至 [成就与工艺样例设计](work/l13/CROSS_MOD_ACHIEVEMENT_DESIGN.md)，同步修正 [跨模组统合草案](CROSS_MOD_PROPERTIES.md) 成就章节。新证据：星尘来自末地城宝箱，星纤维归后期；怪物皮→皮革为原生配方；早样例推荐神化符石工业线（不新增配方），晚样例提案钢织星线复合部件（需新增 1 物品 + 1 贴图）。未新增物品/配方/进度文件/代码，未改运行配置。

2026-11-28 机关回归修正：重型机关档案保存实际组件原点，运行时转换活塞底座坐标；旧记录缺原点仍可读取但不授予重型机关运动许可。removeBlock 只为通过现有位置、时限和原版活塞调用来源校验的写入放行。35 项定向测试通过，含非零偏移回归，Gradle 编译与打包成功。JAR SHA-256 744C4EE5FD5F02735B71C1914749206F3AAD9BD4D13BF2AE05BD2859A69196F9。未安装，实际活塞回缩和跨重载留待小测。

2026-11-28 恢复审查：管理操作限权限 4；仅已确认分配前三次失败可管理员重试；分配不明继续隔离。重新指派前核对并保存旧原生口袋，WDA 清单按实例和口袋编号分别保存。14 项定向测试通过，含中断且无目的地的回归；编译与打包成功，JAR 指纹 E1500FE5A31E0B1FFF65032D7ECA49ADBE2890EBDB89C65ED502C6B30A3B2C65。新产物未安装，恢复命令与旧空间保留仍待实机。

2026-11-28 本轮累计交付：失败门恢复（限次重试+管理员恢复）、重型机关房机械档案（定义策略 107/125）、保护系统静默移除拦截与剩余旁路审查；全量 432 项测试通过，均未安装未实机。见 [失败门恢复](work/l13/FAILED_GATE_RECOVERY.md)、[重型机关房](work/l13/HEAVY_MACHINE_ROOMS.md) 与 [保护审查](work/l13/LOCAL_DEVICE_PROTECTION.md)。

下一批候选（等用户选择，不并行擅改）：
1. 用户确认五级池/NPC 提案后，进入 B3 正式分级与怪物联动实现。
2. 两间重型机关房与六间即时房的隔离实机验收准备（等用户恢复测试）。
3. 跨侧工艺与成就按 CROSS_MOD_PROPERTIES.md 设计范围推进（待用户定案）。

2026-11-28 交接：本轮 B1 单人小测收尾，暂无需玩家继续操作。商人营地 READY、进出、标记石头返回后重进保留、新旧门立即回头返回均已确认。后续批次再验证完整重启、多人、其他 WDA 地图及 labfinal/Create/裂隙保护。完整发布验收仍待完成。

2026-11-28 重型机关房机械档案静态交付：见 [重型机关房](work/l13/HEAVY_MACHINE_ROOMS.md)。定义策略 107/125 仅是静态通过，实机验收仍待后续批次。

2026-11-28 失败门恢复静态交付：见 [失败门恢复](work/l13/FAILED_GATE_RECOVERY.md)。实机验收仍待后续批次；重试计数、管理员恢复与入口核对是静态交付，不等于运行通过。

2026-11-28 B1 补验：用户确认新橡木营地放置的标记石头在返回后重进仍保留；旧深色原生门和新橡木营地门均可在抵达后立即回头返回。此为单人重进与主动返回通过，未验证完整重启或多人。

失败门恢复待办（设计建议）：暂时性错误且尚无空间分配或世界写入时，允许限次重试，并沿用锁定内容、种子和已有旅程结果。分配状态不明或已有部分施工时继续隔离，由管理员显式处理；若获准重新生成，先保留旧空间，使用新的独立预留并核对入口状态。确定性模板错误须先修原因。禁止自动覆盖旧区块或刷新已开放地牢及其奖励。

2026-11-28 B1 小测部分通过：修复版成功启动并进入测试世界。用户确认 II 级橡木验收门 oak_camp 可进入及返回；深色橡木门为独立 dark_oak_exits 案例。商人营地报告 READY，45 个规划片段，90/90 放置及索引区块，诊断总耗时约 53.7 秒。建筑逐处完整性、标记块重进、旧深色门立即回头、机关及多人仍待验收。

2026-11-28 玩法决定：所有可交付地图可在五级探索门中抽到，各级保留非零候选权重；高难度提高大型地图的相对权重，并调整同图内部遭遇、陷阱和奖励。商人营地等含友好／中立 NPC 的地图通常仅在 I 级樱花木门保留该类 NPC，其他等级默认改用仅含敌对怪物的遭遇池。区分首次生成实体、刷怪笼和后续补刷，保留关键机关与已生成实例；具体名册、例外及权重待定。当前为计划，未实施。

2026-11-28 启动回归：B1 初次启动在 Create EntityMixin 准备时报告 Entity 提前加载。桥接可选 Create 检查改为只查找类资源。3 项定向测试、编译及 reobfJar 通过。修复 JAR 已备份替换至隔离实例并校验 F78DEFD5BE53E5B4E436C519A8179048FAC9556CB53536D717DB033B3E3FA53B，重启待验，营地与回头返回尚未测试。

2026-11-28 用户已恢复 B1 隔离实机测试。已备份旧桥接并在隔离实例更新为本地纠错版，校验 SHA-256 1ED6A5E8B6D679EFE711865C938CD5A8F6F3744976DAC8CF5944E75402901298。先测 oak_camp 与 SM-01，结果待记录。下文暂停安排为历史记录。

2026-11-28 已明确成就判阶段、工艺决定制作、节点可选装备或材料。早期开放弱跨侧工艺，少数后期可要求两侧工序。见 [阶段与工艺设计](CROSS_MOD_PROPERTIES.md#成就阶段与跨侧工艺)。

双模板与背景板已并入[统合评估](CROSS_MOD_PROPERTIES.md#双模板与背景板)，待评审。现阶段仅分析和验证可行性。

跨模组固有属性统合已进入设计待办，安排在现阶段审查和修复之后。用户确认方案前仅补足证据，见 [候选与路线](CROSS_MOD_PROPERTIES.md)。

2026-11-27 本地纠错：续修活塞直接写入来源校验、Create 拆卸失败时取消、DD 裂隙 setData/copyFrom/handleTargetGone 三条直接改写路径。保留启动时原生存档反序列化。34 项定向测试通过，Gradle 编译及 reobfJar 成功。机关跨重载及实际 Mixin 行为待隔离验收，测试仍暂缓。修正留在工作树，原暂存保留。

2026-11-24 当前状态：用户暂缓本次 B1 实机测试。2026-11-23 已授权更新并校验隔离实例桥接，未取得本轮运行验收结果；正式实例未改，正式候选与自然入口仍关闭。等待用户明确恢复测试，不自动启动游戏、重复安装或安排新的零散小测。后续尽量合并相关模块，关键阻断再单独提出。静态开发继续推进：同日完成 labfinal 机械档案与受信任运动、Create 搬运两侧守卫、受管裂隙目标守卫、B2 静态收尾四个批次（详见 PROGRESS.md），构建 412 项全量通过、未安装未实机。

更新：2026-11-24。先读 PROJECT.md、PROGRESS.md、本文件与对应设计文档。最新用户玩法优先；每阶段更新交接、提交并推送，核对远程。

## 当前可接力状态

首轮隔离单人小测已结束，部分通过：原生生成/返回/重进、入口朝向、直接防拆、金门单人关闭、完整重启后的标记块和实例状态保留。范围见 [首轮摘要](work/l13/audit/runtime-smoke-20261122-summary.json)。多人、间接保护、完整 WDA、战斗/奖励尚未验收。

本批新增 WDA 阶段/计数/耗时诊断，28 项定向测试（新增 10）及编译通过；保留其余 362 项，共 390 项，不是全量执行。格式仍为 6。新 JAR **已安装至隔离实例、未实测**，本轮测试暂缓；指纹以 [构建回执](work/l13/audit/build-summary.json) 为准。前批主动返回修复包含在新 JAR，SM-01 仍未实机关闭。

## 恢复测试前

本次仅暂停实机测试，不代表取消开发。后续开发可继续不依赖实测的静态/API 审查；B1 的运行结论仍保留待验证，不用更多同类静态样例代替。以下测试步骤仅在用户明确恢复后执行。

## 恢复后的待办

用户最新安排：小测反馈已登记到 [后续工单 SM-01～SM-06](work/l13/FOLLOW_UP.md)，按所属模块合并处理。不要看到旧反馈就再次单独调难度或改传送；fb7e118 已有修复保留，新 JAR 已安装至隔离实例，实测暂缓。

1. [B1 第一座营地小测](work/l13/WDA_RUNTIME_BATCH1.md) 已具备准备条件，下一步实际验证 oak_camp：完整原生生成、草地岛屿、返回/重进、与旧原生实例隔离。先核对已安装指纹与当前构建；仅版本变化且游戏关闭时再更新，不重复安装。若暂不启动，不把继续增加同类静态样例当作运行进展。39/39 静态入口覆盖不等于整座生成通过。
2. 同次启动合并旧 dark_oak_exits 的 SM-01 回头返回复验。等待时导出一次 snapshot 查看 activeWdaBuild；终态报告自动留在存档 expedition_reports/wda-build-*.json，最终再导出完整快照。不为每条反馈重启，不同时测城堡或多人。诊断记录只本地保留，汇总脱敏结论后提交。若出现命令救援再带 SM-02 记录。
3. 难度/规模暂不单独调参：SM-03 主世界入口怪物、SM-04 原生房间/边狱未见怪物、SM-05 房间规模，与正式候选/分级/怪物联动一起审查；同时对应 L12 来源/数量/强化互斥工作包。SM-06 黑色地板可辨识度并入视觉/指南，不擅自限制普通方块破坏。
4. 阻断生成/传送、存档一致性或重复奖励问题仍需在依赖工作前处理；“后期工单”不代表忽略关键正确性。完整批次 B1～B5 与关闭条件以 FOLLOW_UP.md 为准。旧 FAILED/PREPARED 仍隔离保留。

## 后续未完成范围

- 局部保护：labfinal 机械档案已静态交付（25 组件+支撑验证、64 tick 受信任运动窗口、附加组件仅限桥接副本剥除），实机运动/黏液黏连/拉杆循环待验收。Create 6.0.8 组装/拆卸两侧守卫已静态交付（受保护位置在实体创建前拒绝组装、落点受保护时整笔取消拆卸），移动中装置与 actor 方块写入、真实搬运对照待实机验收。DD 配置工具改写受管裂隙目标已静态拦截（受管/受保护位置上的裂隙拒绝非桥接目标），实机工具交互待验收。直接改方块实体其余路径、区块分区直写、特殊流体、关键非方块设备和完整怪物环境保护仍待审查。见 [保护设计](work/l13/LOCAL_DEVICE_PROTECTION.md)。
- 原生房间：六份即时定义适配保留，静态策略 107/125，剩余 18 缺口：8 blank 与 7 classic/ruins/unused 按设计不启用；3 份 classic 定义指向别处。jungle_riddle_fixed 与 telecommunication 已交付机械档案与桥接生成器定义（静态），实机未验收。labfinal 已从缺口移除但不代表实机放行。不能以别名替换不同建筑或启用 blank/unused 凑数。eden 长 1913、sewer 长 1013 保留完整尺寸，负载待实测。见 [定义适配](work/l13/NATIVE_DEFINITION_ADAPTERS.md)、[重型机关房](work/l13/HEAVY_MACHINE_ROOMS.md) 与 [路线](work/l13/NATIVE_ROOM_ROUTES.md)。
- WDA：39/39 只有入口/路线静态证据，0 完整建筑实机验收。后续优先完整原生生成、悬浮环境/空间隔离、首次生成负载，然后正式五级池、怪物/神化叠加、最终死亡判定和一次性奖励、III+ 成长材料。未改建筑不重复全量测试。
- 多人/异常：不同玩家锚点、金门/不稳定门全员离开、断线/死亡/其他传送、宝箱内容及首领奖励跨重启仍需专项，单人通过不能代替。
- mc-pilot 与 MC-Runtime-Test 只有只读研究，未安装。终局材料清单及水中合成未完成。

辅助包更新为 42 说明 + 1 标记，包含本次短测步骤；没有安装。原日志、存档、第三方 JAR/下载源码、构建缓存和辅助 ZIP 不上传。历史构建与小测原始结论保留，不把旧 JAR 的通过状态赋给新产物。
