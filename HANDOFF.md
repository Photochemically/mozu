# 开发交接入口

当前交接见[0.105.0 点名后的空席](PROGRESS.md#seats-01050)和[冒险主线](ROADMAP.md#boss-road-01000)。前期记录见[0.104.0 外岛与白门](PROGRESS.md#seventh-01040)、[0.103.0 中期首领与配装](PROGRESS.md#counters-01030)、[0.102.0 残照与区域变化](PROGRESS.md#afterglow-01020)、[0.101.0 城里最后一盏灯](PROGRESS.md#last-light-01010)、[0.100.0 世界首领与生存精简](PROGRESS.md#adventure-01000)、[0.99.0 工坊首件与远征分料](PROGRESS.md#share-0990)、[0.98.0 工坊缺料与生活生产](PROGRESS.md#workshop-0980)、[0.97.0 起步、出发与回程](PROGRESS.md#flow-0970)、[0.96.0 行装、工坊与基地提示精简](PROGRESS.md#focus-0960)、[0.95.0 返程跟单与分批收货](PROGRESS.md#transit-0950)、[0.94.0 途中换装与返程快补](PROGRESS.md#restock-0940)、[0.93.0 穿戴与远征备料](PROGRESS.md#departure-0930)、[0.92.0 高阶成品与首次强化](PROGRESS.md#application-0920)、[0.91.0 工坊与研习共用备料](PROGRESS.md#study-0910)、[0.90.0 工坊选路与问价](PROGRESS.md#workshop-0900)、[0.89.0 花料后核对](PROGRESS.md#after-0890)、[0.88.0 归来用料取舍](PROGRESS.md#spending-0880)、[0.87.0 首次归来整理](PROGRESS.md#homecoming-0870)、[0.86.0 从空手到首次进门](PROGRESS.md#first-steps-0860)、[0.85.0 生存引导与个人补给](PROGRESS.md#survival-0850)、[0.84.0 单人工坊取件合测](PROGRESS.md#field-trial-0840)、[0.84.0 工坊取件核对与手记简版](PROGRESS.md#work-receipt-0840)、[0.83.0 工坊下一步](PROGRESS.md#next-work-0830)、[0.82.0 缺料去处与工坊补料](PROGRESS.md#sourcing-0820)、[0.81.0 高阶研习与以太备料](PROGRESS.md#master-0810)、[0.80.0 中期路线与合并备料](PROGRESS.md#midgame-0800)、[0.79.0 生活手记与工坊分支](PROGRESS.md#field-path-0790)、[0.78.0 基地生活生产单人合测与玻璃罩修正](PROGRESS.md#field-trial-0780)、[0.78.0 果园、剥皮与工坊备木（离线）](PROGRESS.md#orchard-0780)、[0.77.0 渔业、沿海备餐与活鱼放养（离线）](PROGRESS.md#coast-0770)、[0.76.0 市集问价与流浪商人换货（离线）](PROGRESS.md#market-0760)、[0.75.0 蜂蜜、牛奶与远征解毒备品（离线）](PROGRESS.md#care-0750)、[0.74.0 药圃、酿造与远征备药（离线）](PROGRESS.md#brew-0740)、[0.73.0 测绘手记与抄写（离线）](PROGRESS.md#atlas-0730)、[0.72.0 合并备料与书房加工（离线）](PROGRESS.md#batch-0720)、[0.71.0 单项生产清单与分批补料（离线）](PROGRESS.md#tasks-0710)、[0.70.0 四站现货与生产需求（离线）](PROGRESS.md#stations-0700)、[0.69.0 基地仓储与配送（离线）](PROGRESS.md#depot-0690)、[0.68.0 牧场、纺织与家具（离线）](PROGRESS.md#stead-0680)、[0.67.0 农场、厨房与职业房（离线）](PROGRESS.md#farm-0670)、[0.66.0 基地建设与生活生产（离线）](PROGRESS.md#base-0660)、[0.65.0 行前核对与工坊照明（离线）](PROGRESS.md#ready-0650)、[0.64.0 按目标生产与补货（离线）](PROGRESS.md#resupply-0640)、[0.63.0 按目标备料与分料（离线）](PROGRESS.md#packing-0630)、[0.62.0 下一趟远征（离线）](PROGRESS.md#outlook-0620)、[0.61.0 远征见闻（离线）](PROGRESS.md#notes-0610)、[0.60.0 小队约定（离线）](PROGRESS.md#crew-0600)、[0.59.0 行前拾遗（离线）](PROGRESS.md#goals-0590)、[0.58.0 回程整理（离线）](PROGRESS.md#haul-0580)、[0.57.0 拾遗录（离线）](PROGRESS.md#discoveries-0570)、[0.56.0 异闻录（离线）](PROGRESS.md#bestiary-0560)、[0.55.0 行程与补货（离线）](PROGRESS.md#journey-0550)、[0.54.0 远征补给生产与临时小队（离线）](PROGRESS.md#supply-0540)、[0.53.0 远征单人合测与照明修正](PROGRESS.md#field-trial-0530)、[0.53.0 远征出发清单（离线）](PROGRESS.md#trip-0530)、[0.52.0 远征采集与显迹粉（离线）](PROGRESS.md#finds-0520)、[0.51.0 远征行粮与营火整备（离线）](PROGRESS.md#food-0510)、[0.50.0 装备决策单人实测](PROGRESS.md#field-trial-0500)、[0.50.0 维修与整件替换核对（离线）](PROGRESS.md#result-0500)、[0.49.0 维修、换件与整件替换（离线）](PROGRESS.md#plan-0490)、[0.48.0 工作台换件与整套试装（离线）](PROGRESS.md#fit-0480)、[0.47.0 工坊单人实测](PROGRESS.md#field-trial-0470)、[换装对照](work/integration/EXCHANGE.md#swap-0470)、[0.46.0 整套维修备料与耐久提醒](work/integration/EXCHANGE.md#care-0460)、[0.45.0 远征观测与回程](work/integration/EXCHANGE.md#field-0450)，工业经济暂时收尾。历史见[0.44.0 共用干线与停机盘点](work/integration/EXCHANGE.md#trunk-0440)、[0.43.0 持续带载与双人合测](work/integration/EXCHANGE.md#load-0430)、[0.42.0 电弧回收与产线瓶颈](work/integration/EXCHANGE.md#flow-0420)、[0.41.0 工业吞吐与自供电](work/integration/EXCHANGE.md#line-0410)、[0.40.0 多方块设施与点名人体型](work/integration/EXCHANGE.md#plants-0400)、[0.39.0 整机工坊与同行簿](work/integration/EXCHANGE.md#machines-0390)、[0.38.0 电工备料与成交回执](work/integration/EXCHANGE.md#wire-0380)、[0.37.0 工坊加工与替代](work/integration/EXCHANGE.md#factory-0370)、[0.36.0 精密装配和代工](work/integration/EXCHANGE.md#precision-0360)、[0.35.0 以太组合备料](work/integration/EXCHANGE.md#forge-0350)、[0.34.0 附魔工坊](work/integration/EXCHANGE.md#shelves-0340)、[0.33.0 校对与协作](work/integration/EXCHANGE.md#limbo-0330)、[0.32.0 边狱环境与探索](work/integration/EXCHANGE.md#limbo-0320)、[0.31.0 边狱演出](work/integration/EXCHANGE.md#limbo-0310)、[0.30.0 立体角色](work/integration/EXCHANGE.md#limbo-0300)、[玩家定名清单](work/integration/LIMBO_NAMES.md)、[0.29.0 潮眼与终审](work/integration/EXCHANGE.md#limbo-0290)、[0.28.0 潮外遗址与校对者三幕](work/integration/EXCHANGE.md#limbo-0280)、[0.27.0 退潮合影与陪读](work/integration/EXCHANGE.md#limbo-0270)、[0.26.0 边狱潮汐与落笔](work/integration/EXCHANGE.md#limbo-0260)、[0.25.0 边狱三异与逆读](work/integration/EXCHANGE.md#limbo-0250)、[0.24.0 以太锻造与边狱事件](work/integration/EXCHANGE.md#limbo-0240)、[0.23.0 高级工艺与分级经济](work/integration/EXCHANGE.md#master-0230)、[0.22.0 工艺品质与选材](work/integration/EXCHANGE.md#quality-0220)、[0.21.0 部件与使用场景](work/integration/EXCHANGE.md#parts-0210)、[0.20.0 材质与混搭](work/integration/EXCHANGE.md#sets-0200)、[0.19.0 改造与专长书](work/integration/EXCHANGE.md#relic-0190)、[0.18.0 防具与大师委托](work/integration/EXCHANGE.md#armor-0180)、[0.17.0 成长与领取](work/integration/EXCHANGE.md#arcane-0170)、[0.16.0 物流与复测方法](work/integration/LINE_LOGISTICS.md)、[离线结果](PROGRESS.md#limbo-0260)、[0.15.0 单人实测](PROGRESS.md#line-field-0150)与[下一任务](NEXT_TASK.md)。隔离实例已从 [0.50.0](PROGRESS.md#field-trial-0500) 经 [0.53.0 照明修正版](PROGRESS.md#field-trial-0530) 及 [0.78.0 玻璃罩修正版](PROGRESS.md#field-trial-0780) 更新到 [0.84.0](PROGRESS.md#field-trial-0840)，临时测试组件已撤下。[0.32.0 边狱单人实测](PROGRESS.md#limbo-field-0320)之后的收录与战斗提示修正本轮未复测。保留[工坊](PROGRESS.md#workshop-field-0260)及[边狱前测](PROGRESS.md#limbo-field-0260)，上轮[合影、遗址、潮眼与终审](PROGRESS.md#limbo-field-0290)为单人副本实测。多人和自然地形待验，见[NEXT_TASK](NEXT_TASK.md)。L13 暂时冻结新增功能，保留 [v4 桥接](PROGRESS.md#v4-field-20261227)，[v5 离线优化](PROGRESS.md#terrain-pursuit-20261227)未安装，正式目录和自然入口仍关闭。

2026-12-24 [多人祭坛与整包检查](PROGRESS.md#pumpkin-recovery-20261224)及[地狱南瓜分级](PROGRESS.md#pumpkin-v11-20261224)已做离线验证。按[三扇门对照](work/l13/PUMPKIN_SITE.md#acceptance)与七图复测合并，条件允许时加[队友重进](work/l13/PUMPKIN_RECOVERY.md#低频双人对照)。未安装，未启用正式生成。

2026-12-23 [七图首测](PROGRESS.md#seven-field-20261223)保留当时的鸟舍失败记录。新址复查已成功，余项见[七图清单](work/l13/SEVEN_FIELD.md#recheck)。

2026-12-23 [黑暗塔、地狱南瓜](PROGRESS.md#dark-v5-20261223)与[瞭望塔和水面船队](PROGRESS.md#fleet-v4-20261223)仍待[隔离合测](work/l13/DARK_SETTLEMENT.md#下轮低频合测)。正式池与自然入口保持关闭。

2026-12-23 [三座完整墓地、跨层唤醒与猎犬丘](PROGRESS.md#field-wake-20261223)已离线验证，未安装。下一项见[接力清单](NEXT_TASK.md)。后续集中核对[职业箱、整墓与驻军](work/l13/FIELD_EDITION.md#下轮低频合测)和[原笼](work/l13/ACCEPTANCE_FIXTURES.md#hounds-v3)。

2026-12-22 [专属城市与楼顶门单人合测](PROGRESS.md#skyline-journey-20261222)已结束，隔离实例使用 `cf2cc9e`，正式开关保持关闭。[建筑分流和五级扩展](PROGRESS.md#sites-v1-20261222)已离线验证，未安装。按[下一任务](NEXT_TASK.md)继续核查外部候选收益和战斗难度，集中做[起点、楼顶与口袋对照](work/l13/EXTERNAL_STRUCTURES.md#同种子复现)。另跟踪[手册更新日志](work/integration/localization/HANDOFF.md#next-zh)和[B4 分级合测](work/l13/loot-budget/CLOSEOUT.md)。以下为历史批次。

2026-12-21 [B4 沉浸工程供液、焦炉与桶瓶](PROGRESS.md#b4-liquid-loops-20261221)已离线验证，未安装。[把重复存退与末端供液](work/l13/loot-budget/buildings/REPORT.md#liquid-loops)并入[分送及双液合测](work/l13/loot-budget/buildings/REPORT.md#pump-supply)，焦炉与回灌使用单独三份快照。重启后不会自行续办，缺少证据不补发。正式开关不变。

2026-12-21 [B4 黄铜隧道、机械锯和停带恢复](PROGRESS.md#b4-split-20261221)已离线验证。按[隔离世界四份快照](work/l13/loot-budget/buildings/REPORT.md#split)安排下一次低频合测，专用配方未安装。

2026-12-21 [B4 换带、加工归属和首箱预支](PROGRESS.md#b4-changeover-20261221)已离线验证。新个人试验采用第四版。按[三份快照步骤](work/l13/loot-budget/buildings/REPORT.md#changeover)合测。未安装或启动游戏。

2026-12-21 [B4 后开箱保护和下游物流](PROGRESS.md#b4-freight-20261221)已完成离线验证，未安装。此前签发的第三版保留作对照。接力时按[三份快照和物流核验](work/l13/loot-budget/buildings/REPORT.md#freight)做低频合测。重点观察只开首箱的体验及机器转运途中重载的缺样。

2026-12-21 [B4 掉落物转移与收益校准](PROGRESS.md#b4-trail-20261221)已离线验证，未安装。下次按[实物路径](work/l13/loot-budget/buildings/REPORT.md#ground)与[分档参数](work/l13/loot-budget/buildings/REPORT.md#calibration)合测。新个人试验批次启用分档，旧账沿用签发时版本。

2026-12-21 [B4 非标准奖励到账和中断复核](PROGRESS.md#b4-receipts-20261221)已离线验证，未安装。下轮沿用[低频合测步骤](work/l13/loot-budget/buildings/REPORT.md#receipts)。个人限额只在独立试验批次启用，原生奖励不回收。

2026-12-21 [B4 跨卸载签发与考古估值](PROGRESS.md#b4-detached-20261221)已完成离线验证，未安装。[下一次合测](work/l13/loot-budget/buildings/REPORT.md#detached)沿用隔离命令。未签发的远端证明不会跨暂停或重启，真实奖励记录不等同于玩家入包。

2026-12-21 [B4 分段核验、续办和特殊容器](PROGRESS.md#b4-segmented-20261221)已通过离线回归。重启后先查当前维度的 `auto status`，按[合测步骤](work/l13/loot-budget/buildings/REPORT.md#segmented)确认续办。尚未安装。

2026-12-21 [B4 新区块自动识别](PROGRESS.md#b4-discovery-20261221)已通过离线验证。[指令与验收](work/l13/loot-budget/buildings/REPORT.md#automatic)区分本次排队和历史账本。默认关闭，尚未安装，留待低频合测。

2026-12-21 [B4 外部补价、缺项明细及 JEI 兼容](PROGRESS.md#b4-prices-jei-20261221)已通过离线回归。下轮按[合测清单](NEXT_TASK.md#b4-followup-20261221)核对新箱和客户端，保留旧账本。

2026-12-21 [B4 单人小测与收尾](PROGRESS.md#b4-runtime-20261221)已完成。隔离实例保留 `f753ca6`，临时发奖脚本已停用。先看[实测范围](work/l13/loot-budget/delivery/OWNERSHIP.md#single-player-20261221)和[下一步](NEXT_TASK.md#b4-followup-20261221)。真人联机、真实溢出领取和异常恢复仍待验。各批离线构建与源码入口见[菜单和搬运](PROGRESS.md#b4-ownership-20261221)、[满箱对照](PROGRESS.md#b4-overflow-20261221)及[处理器与首取恢复](PROGRESS.md#b4-rescue-20261221)。

2026-12-20 [B4 大型建筑回收](PROGRESS.md#b4-harvest-20261220)已通过离线验证。依照[九类审查](PROGRESS.md#b4-building-block-review-20261220)与[展示物及供电](PROGRESS.md#b4-reviewed-sources-20261220)继续。`harvest-pack` 叠加在一份结构基础包上，15 种方块可结算，14 种只观察。新账户写 v7，旧实例不追扣。未安装，按[低频合测与批量核验](work/l13/loot-budget/harvest/REPORT.md#field)接力。

2026-12-20 [WDA 分级首开](PROGRESS.md#b4-tiers-20261220)已扩至 27 个候选目录。单独启用原分级包仍沿用 v3，按[下次合测步骤](work/l13/loot-budget/tiers/REPORT.md#field)用指定实例快照核账。

[B4 设备与外部试验](PROGRESS.md#b4-automation-exterior-20261221)已通过离线回归。按[口袋箱位](work/l13/loot-budget/automation/REPORT.md#field)和[外部逐箱](work/l13/loot-budget/exterior/REPORT.md#field)接力。前者导出指定实例，后者导出不带 UUID 的完整快照。仅外部单箱完成上述单人样本，口袋设备及自动化路径仍待验。

2026-12-19 [整栋首开结算](PROGRESS.md#b4-settlement-20261219)、[首开宝石试点和词缀拆解](PROGRESS.md#b4-first-open-20261219)、[神化宝石与整栋增量](PROGRESS.md#b4-gems-20261219)、[堡垒木桶与强化收益](PROGRESS.md#b4-fort-quality-20261219)、[三座建筑装备状态](PROGRESS.md#b4-gear-states-20261219)、[寂静装备箭与隔离诊断](PROGRESS.md#b4-gear-arrow-20261219)、[强盗塔与宫殿铁料](PROGRESS.md#b4-iron-20261219)、[修道院分箱补给](PROGRESS.md#b4-monastery-20261218)与[跨阶段材料加工](PROGRESS.md#b4-materials-20261218)完成离线验证。接续[城市星尘与拆解](PROGRESS.md#b4-city-20261218)和[宫殿估价与大型建筑分配](PROGRESS.md#b4-large-20261218)。[分箱试点](work/l13/loot-budget/monastery/REPORT.md)默认关闭，与[可选 JEI](PROGRESS.md#jei-information-20261218)、[简中指南和初期进度](PROGRESS.md#zh-guide-20261218)同列[低频合测](NEXT_TASK.md)。

[WDA 缺表处理及验收门](PROGRESS.md#wda-loot-repair-20261216)接续 Silent Gear 的原件审查。合测步骤见 [三图验收](work/l13/WDA_LOOT_REPAIR.md#随建筑批次合测)。 [EL 合并复核](PROGRESS.md#enigmatic-loot-20261216)补充原版子表概率与 DD 首次展开风险。

2026-12-16 [地狱南瓜验收门](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-altar)已接入两条首领链的首召、转阶段和[仆从](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-followers)。[合入版构建及火井复核](PROGRESS.md#firewell-review-20261216)更新了普通萤火测试提示，火井暂不入池。[位移和范围治疗](PROGRESS.md#pumpkin-isolation-20261216)已做离线核验。[马戏商队原件](PROGRESS.md#caravan-review-20261216)已复核，一级仅作对照，随建筑批次验收。[船与魔壤保护](PROGRESS.md#pumpkin-property-20261216)已接入。[瞭望塔审查](PROGRESS.md#lookout-review-20261216)完成离线复核，转化与三笼入场待合测。[闪电与延迟爆炸隔离](PROGRESS.md#pumpkin-hazards-20261216)已接入。[黑暗塔复核](PROGRESS.md#dark-tower-review-20261216)专项 94 项通过，首领与仆从实机验证并入建筑批次。[头颅结算与残留处理](PROGRESS.md#pumpkin-finale-20261216)已接入。[神化塔与南瓜合入构建](PROGRESS.md#apo-tower-review-20261216)已通过离线验证，四框挂载新增批末复核。[神化塔快照](PROGRESS.md#apo-observation-20261216)已接入指定实例导出。[合并验证与神化战利品复核](PROGRESS.md#loot-injection-20261216)已区分原箱、转换与追加，原掉率保留。[科技补给三图试点](PROGRESS.md#tech-supplies-20261216)仅随低频合测验证。[Silent Gear 合并复核](PROGRESS.md#silent-gear-20261216)另列药水箱与未解析表名。[后续任务](NEXT_TASK.md)随建筑合测核对双分支重启、未决入列、宝石与实际奖励。未安装，不单独开游戏。

[农场与墓碑复核](PROGRESS.md#farm-grave-20261216)已合入。两类建筑保留原生成，查看[原件证据与实机边界](work/l13/farm-grave-review/REPORT.md)。

2026-12-15 [猎犬丘隔离门进度](PROGRESS.md#hound-mound-20261215)及[原笼明暗对照](work/l13/EXTERNAL_STRUCTURES.md#hound-mound)已就绪。与两塔合测，未安装或实机。见[并行接力和验收顺序](NEXT_TASK.md)。

2026-12-15 [两塔原笼兼容进度](PROGRESS.md#tower-cage-20261215)、[五处决策](work/l13/structure-spawn-compat/REPORT.md)及[下次合测](NEXT_TASK.md)。旧塔不登记，未安装或实机。

2026-12-15 [按笼观测进度](PROGRESS.md#cage-watch-20261215)及[两塔操作与快照字段](work/l13/EXTERNAL_STRUCTURES.md#cage-watch)。接力先看[下一任务](NEXT_TASK.md)，未安装或实机。

2026-12-15 [神化塔和建筑刷怪审查合入](PROGRESS.md#spawn-merge-20261215)。先看[刷怪笼判定和限制](work/l13/structure-spawn-review/REPORT.md)和[下一步](NEXT_TASK.md)。[神化塔合测](work/l13/EXTERNAL_STRUCTURES.md#神化塔合测)从针叶塔开始，尚未安装或实机。

2026-12-15 [黑暗塔与建筑审查合入](PROGRESS.md#structure-merge-20261215)。查看[汉化合测](work/integration/localization/HANDOFF.md#合测)、[三座 BiC 建筑验收](work/l13/EXTERNAL_STRUCTURES.md#下次合测)和[接力顺序](NEXT_TASK.md)。未安装或实机，暂不开放正式地牢池和自然入口。

2026-12-15 [第二批汉化与商队试点合入](PROGRESS.md#zh-caravan-20261215)。[语言复核及合测](work/integration/localization/HANDOFF.md)、[商队验收门](work/l13/EXTERNAL_STRUCTURES.md)和[接力顺序](NEXT_TASK.md)。简中补译默认启用，商队仅供隔离验收。未安装。

2026-12-15 [首批汉化与堡垒分支合入](PROGRESS.md#zh-review-20261215)。[复现命令与待验事项](work/integration/localization/HANDOFF.md)和[接力顺序](NEXT_TASK.md)。汉化已在 KubeJS 构建配置启用，堡垒仍限验收门。两项均未安装或实机验收。

2026-12-15 [堡垒双翼站位](PROGRESS.md#fort-sites-20261215)已离线验证，未安装。参见[下次合测步骤](work/l13/ECOSYSTEM_EXTENSION.md#fort-sites)、[当前构建回执](work/l13/audit/build-summary.json)和[接力顺序](NEXT_TASK.md)。正式池与自然入口保持关闭，汉化单独交接。

2026-12-15 [P3 六组修正](PROGRESS.md#special-mob-p3-20261215)已完成离线回归及双映射闪电验证。见[六扇验收门](work/l13/SPECIAL_MOB_COMPAT.md#p3-固定验收门)、[构建回执](work/l13/audit/special-mob-compat-p3-build.json)和[接力顺序](NEXT_TASK.md)。P1～P3 待合测。上次隔离安装记录为 `9949769`，正式池与自然入口关闭。

## 历史批次（安装状态以页首为准）

2026-12-14 [P2 特殊怪物兼容](work/l13/SPECIAL_MOB_COMPAT.md#p2-第二批)（夜魇追踪者、不安之魂、突变末影人）已完成六组修复和离线注入验证，四扇工程门待合测。详见[本轮进度](PROGRESS.md#special-mob-p2-20261214)、[构建回执](work/l13/audit/special-mob-compat-p2-fix-build.json)和[下一任务](NEXT_TASK.md)。未安装，未实测。上次隔离安装记录为 `9949769`，正式池与自然入口关闭。

2026-12-14 [共生与适应](PROGRESS.md#symbiosis-adaptation-20261214)的结算修复、客户端和自动化测试已完成，未安装、未实机。见[本轮构建回执](work/l13/audit/symbiosis-feedback-build.json)、[下一任务](NEXT_TASK.md)与两扇新[验收门](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#mechanic-gates)。上次隔离安装为 `9949769`（[构建记录](work/l13/audit/guard-trio-armor-build.json)）。沿用低频合测，正式池与自然入口继续关闭。

2026-12-14 [门框进度与铺岛优化](PROGRESS.md#door-loading-20261214)离线通过；[三人守护与破甲保护](PROGRESS.md#trio-armor-20261214)已装入隔离实例待实机。

2026-12-13 [两图预算与召唤修复](PROGRESS.md#encounter-fixes)已完成离线验证。[五扇生产配置验收门](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#budget-gates)仍待另测。

2026-12-13 地牢生态[单人合测](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#field-20261213)使用 `7c8a35c`。随后完成[WDA 首次生成优化](work/l13/WDA_RUNTIME_BATCH1.md#pacing-20261213)的离线验证，同条件性能对照仍待安排。

2026-12-12 先读 [PROJECT.md](PROJECT.md)、[PROGRESS.md](PROGRESS.md) 和 [NEXT_TASK.md](NEXT_TASK.md)。单人隔离合测已收尾，详见[跨维度与存档](work/l13/CROSS_DIMENSION_ENTRIES.md#field-20261212)及[刷怪样本](work/l13/DIMENSION_SPAWN_OBSERVATION.md#field-20261212)。后续[专属门批次](work/l13/CROSS_DIMENSION_ENTRIES.md#exclusive-doors)已离线构建，尚未安装，不能沿用上次普通门的实测结论。性能专项见[路线图](ROADMAP.md)。

下界与末地刷怪交接见[修订审查与后续方案](work/l13/NETHER_END_SPAWN_REVIEW.md)、[隔离样本](work/l13/OVERWORLD_SPAWN_GUARD.md#roster-field-batch)和 [NEXT_TASK.md](NEXT_TASK.md)。

2026-12-11 二级营地正式僵尸补刷通过，两个维度的首批样区已取得单人存档证据。参见[本轮实测结果](work/l13/OVERWORLD_SPAWN_GUARD.md#roster-field-batch)和[下一任务](NEXT_TASK.md)。

2026-12-11 二级营地苦力怕单人隔离对照已完成。两组快照摘要见[刷怪实测记录 §7.3](work/l13/OVERWORLD_SPAWN_GUARD.md)，下一批见 [NEXT_TASK.md](NEXT_TASK.md)。

2026-12-11 本轮（代码端）：主世界环境刷怪守卫静态交付——盘点 BiC/MM/神化实际生成来源，`PositionCheck` 拦截主世界 NATURAL 非原版敌对怪，友好实体/结构内容/口袋/lostcity 不受影响；全量 524 项测试通过（原 515 + 9），JAR 916099 字节、SHA-256 `e3107eeed243dbb3a560f85ca622589b6bd35c911b399fbe91dc1b87f7bef50d`。未安装、未实机，正式池与自然入口关闭。设计、边界与同一晚隔离对照步骤见 [OVERWORLD_SPAWN_GUARD.md](work/l13/OVERWORLD_SPAWN_GUARD.md)，回执 [overworld-spawn-guard-build.json](work/l13/audit/overworld-spawn-guard-build.json)。待 Codex 复核；下一批候选见 NEXT_TASK.md。

2026-12-11 接力入口见 [下一任务](NEXT_TASK.md) 和 [三门单人验收](work/l13/WDA_RUNTIME_BATCH1.md)。本轮三个实例均已生成并进入，预算门成功返回。三项新需求已列入路线图。

2026-12-04 本轮（代码端，B3 预算对照门与刷怪笼威胁核对静态交付）：新增独立对照门 `camp_budget`（工程案例 expedition_bridge:acceptance/camp_budget，同种子 20261104、同目标建筑）走点数预算样例（预算 10：melee 僵尸 成本1/权重3/上限6 + ranged 骷髅 成本2/权重2/上限2），camp_iii 普通名册不变；两个试点图可达模板刷怪笼数量为 0，同区域无刷怪笼附加威胁（SPAWN_SCALING_REVIEW.md、b3-replacement-spawn-audit.json）。预算审查修复（9a49893：预算路径跳过危险站位、Enemy 计数、pointsDeducted 语义、长整型权重）已复核采纳。全量 515 项测试通过、0 失败；JAR 913686 字节，SHA-256 `A4F94FF7B53FD986450BDEBC9F1EA05A5CC801B44213B19590A9951101896E69`。未安装、未实机，正式池与自然入口关闭。回执 [b3-budget-gate-build.json](work/l13/audit/b3-budget-gate-build.json)。下一批候选见 NEXT_TASK.md。

2026-12-04 本轮（代码端，B3 点数预算与候选池机制静态交付）：`encounter_budget` 角色池（melee/ranged/elite，成本/权重/上限，仅已审查替代类型），同层与 hostile_only 成对、与普通名册互斥；确定性选队 + 被保留敌对模板实体按 melee 成本折减 + 预算不足/角色到上限允许少刷；WdaBuildJob 按序落位、沿用整组预检/回滚/骷髅补弓。生产目录暂不写预算数值（FormalTierBaselineTest 锁定），样例预算在测试夹具营地 III 级。全量 513 项测试通过、0 失败；JAR 912688 字节，SHA-256 `BEF4887B46D985ABFF966BE2776E19AA8720DF9EC51F1217E3D7AADCC3431DD2`。未安装、未实机，正式池与自然入口关闭。回执 [b3-encounter-budget-build.json](work/l13/audit/b3-encounter-budget-build.json)。下一批候选见 NEXT_TASK.md。

2026-12-04 本轮（代码端，B3 小批扩展静态交付）：商人营地 III 级混合替代名册 [zombie, skeleton]（远程+近战小队配合，沿用整组落点预检与失败回滚）；替代白名单按位置审查扩展为 {zombie, skeleton}；修道院 II 级复用已验证僵尸替代规则（村民/铁傀儡位）；新增 camp_iii（III 级深色橡木）与 monastery_ii（II 级橡木）固定对照门（同种子 20261104）。只读核对归档：模板实体/刷怪笼/自然补刷三来源分离，替代怪直写路径不与神化精英/词缀叠加（[SPAWN_SCALING_REVIEW.md](work/l13/SPAWN_SCALING_REVIEW.md) 2026-12-04、[b3-replacement-spawn-audit.json](work/l13/audit/b3-replacement-spawn-audit.json)）。全量 500 项测试通过、0 失败，编译与打包成功；JAR 902643 字节，SHA-256 `48E13BE5EA5B2B17EF2EEE9B937DA1C96D1C257D705A24F557A03CD290BE4B64`。未安装、未实机，正式池与自然入口关闭。回执 [b3-tier3-monastery-build.json](work/l13/audit/b3-tier3-monastery-build.json)，批次说明见 [FORMAL_TIERS.md](work/l13/FORMAL_TIERS.md)。下一批候选见 NEXT_TASK.md。

2026-11-29 本轮（DS 侧，按用户复核收口）：敌对替代样例加固——替代类型白名单（首版仅 minecraft:zombie）前移到目录加载；替代生成改整组落点预检（边界/脚下支撑/空气/流体/实际碰撞体/相互重叠）与中途失败回滚；新增 `camp_i`/`camp_ii` I/II 固定对照门（同结构种子 20261104、铆定生产候选条目），对照命令与成功条件写入 [B1 小测](work/l13/WDA_RUNTIME_BATCH1.md)。全量 496 项测试与打包通过，未安装未实机，正式池与自然入口继续关闭。回执 [hostile-replacement-hardening-build.json](work/l13/audit/hostile-replacement-hardening-build.json)，批次说明见 [FORMAL_TIERS.md](work/l13/FORMAL_TIERS.md)。下一批候选见 [NEXT_TASK.md](NEXT_TASK.md)。

2026-11-29 本轮（DS 侧）：商人营地敌对替代样例静态交付——`hostile_replace` 令牌 + `encounter_replacements` 名册；商人营地 II 级在原友好/中立 NPC 位置 1:1 生成持久僵尸，I 级保留原 NPC，III～V 仍只过滤；替代只在首次生成执行，重进不重复；位置/确定性/快照往返均有测试。新增 EncounterPolicyTest 5 项（原 4 项保留），全量 494 项通过，编译与打包成功，未安装未实机，正式池与自然入口继续关闭。回执 [hostile-replacement-example-build.json](work/l13/audit/hostile-replacement-example-build.json)，批次说明见 [FORMAL_TIERS.md](work/l13/FORMAL_TIERS.md)。实机对照并入下轮合并小测；样例通过后再扩展其他图与等级。下一批候选见 [NEXT_TASK.md](NEXT_TASK.md)。

2026-11-29 用户恢复隔离实验，条件成熟可提出合并测试，无需等待另一次总开关授权。当前收尾：正式配置 31 条（29 WDA + 2 原生：chain_t、cage_monolithless），重算档内均权且精确保持各级 S/M/L/X 概率，目录测试校验两个提供者。20 项定向测试、编译及打包通过。JAR SHA-256 2A79C9C5AF302204E4C9375952B9B98AC0BB8392AFC8CD17E89D18CEA43FD9D2，未安装未实机，正式池和自然入口关闭。四图当前只过滤 NPC，敌对替代已实现商人营地样例（见上条），其余图与等级待扩展。

2026-11-29 本轮（DS 侧）：首版五级权重基线落地——Codex 档概率按档内均分写入 29 座可交付地图候选条目与竹门 `unstable_tier_weights [15,25,30,20,10]`；正式池与自然入口关闭；10 座待验地图留候选清单；四座 NPC 建筑 II～V hostile_only（通关/机关 NPC 例外单列于 FORMAL_TIERS.md）。新增 FormalTierBaselineTest，全量 489 项测试与打包通过，未安装未实机。同日孤儿口袋对账收成纯只读（移除 release 分支，孤儿保持注册不被重新分配）；钢织星线模块复核启用（贴图结构、双配方、钢板标签、Silent Gear 定义核实；0.2.2 重建 78 文件，verify.cjs 9 项全通过）。回执 [formal-tier-baseline-build.json](work/l13/audit/formal-tier-baseline-build.json)。下一批候选见 [NEXT_TASK.md](NEXT_TASK.md)。

2026-11-29 本轮（DS 侧）：崩溃窗口孤儿口袋对账静态交付——OrphanPocketLedger 纯分类 + `/expedition admin pockets`（只读）与 `release <id> confirm`（双重确认、先存盘、绝不自动删除、旧区块保留）；审计快照新增 orphanPockets；同日修复怪物爆炸边界跨越（中心在袋外时逐块剥除袋内受影响方块，玩家与无主 TNT 不受影响）。新增 11 项测试，全量 485 项通过，编译与打包成功，未安装未实机，正式池与自然入口继续关闭。剩余旁路审查见 [ENVIRONMENT_DESTRUCTION_REVIEW.md](work/l13/ENVIRONMENT_DESTRUCTION_REVIEW.md)，回执 [orphan-pocket-ledger-build.json](work/l13/audit/orphan-pocket-ledger-build.json)。下一批候选与用户待定项见 [NEXT_TASK.md](NEXT_TASK.md)。

2026-11-29 修订（同轮收口）：按用户决定移除孤儿口袋 release 分支，对账收成纯只读；孤儿口袋保持注册，DD 网格不会重新分配这些位置。见 [FAILED_GATE_RECOVERY.md](work/l13/FAILED_GATE_RECOVERY.md)。

2026-11-29 本轮（DS 侧）：怪物环境破坏保护静态交付——桥接口袋内非玩家来源三层拦截（EntityMobGriefingEvent 拒绝、非玩家归属爆炸清空方块破坏、LivingDestroyBlockEvent 取消），玩家与玩家点燃 TNT 不受影响；受保护位置流体拾取收口（FillBucketEvent + FluidPickupGuardMixin）；classic 三份定义内容级审查维持不启用（107/125）。全量 466 项测试与打包通过，未安装未实机，正式池与自然入口继续关闭。下一批候选与用户待定项见 [NEXT_TASK.md](NEXT_TASK.md)。

2026-11-28 本轮（DS 侧）：B3 测试配置候选池与遭遇选择静态交付——tier_weights/encounters 格式、逐图逐级正权重校验、商人营地 I 级保留 NPC / II+ hostile_only 对照、首次生成实体内存过滤、选择快照重载不重抽；全量 456 项测试与打包通过，未安装未实机，正式池与自然入口继续关闭。此前：early_expedition 进度授予静态交付、progression 成就与钢织星线模块（贴图待美术总监、复核待审核总监）、失败门恢复与重型机关房机械档案、五级池与 NPC 难度设计提案。下一批候选与用户待定项见 [NEXT_TASK.md](NEXT_TASK.md)。

B1 单人小测已收尾：商人营地 READY、进出、标记石头返回后重进保留、新旧门立即回头返回均已确认。后续批次再验证完整重启、多人、其他 WDA 地图及 labfinal/Create/裂隙保护。

[双模板与背景板](CROSS_MOD_PROPERTIES.md#双模板与背景板)已进入[模块化首批开发](work/integration/MATERIALS.md)。以各功能模块维护配方和部件。

Codex 与 DS 接力时查阅 [跨模组固有属性统合草案](CROSS_MOD_PROPERTIES.md)，认领范围并维护同一份证据与决策记录。

本文件复用现有交接体系，不重复记录易变化的安装状态、测试数字或下一步。接力顺序：

1. [AGENTS.md](AGENTS.md)：开发规范、技术边界、禁入文件和 Git 流程。
2. [PROJECT.md](PROJECT.md)：项目范围、当前安装/测试状态与源码位置。
3. [PROGRESS.md](PROGRESS.md)：实际交付、测试证据、未完成范围。
4. [NEXT_TASK.md](NEXT_TASK.md)：用户最新安排、暂停/恢复边界与下一步。
5. 按任务查 [架构](ARCHITECTURE.md)、[路线图](ROADMAP.md)、[已知问题工单](work/l13/FOLLOW_UP.md)、[依赖](DEPENDENCIES.md)。

每阶段更新上述对应权威文档并提交推送；不要在本文件再抄一份进度。历史日志保留日期，不能将旧产物的实测结果赋给新 JAR。构建与安装证据见 [当前回执](work/l13/audit/build-summary.json)，实机结论另见 PROGRESS.md 的报告链接。
