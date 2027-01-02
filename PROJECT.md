# mozu：Minecraft 1.20.1 Forge 模组联动开发

[0.47.0 工坊单人实测](PROGRESS.md#field-trial-0470)已验证单人四种观测、换装前后效果、六槽分料与铁砧实扣、个人提醒及重登。法石槽可能尚未解锁，测试需先正常取得法石。

当前开发版为 0.105.0 联动包与独立 Forge 组件 expedition_exchange。联机双端配同版组件，旧版余响可手动转换。默认冒险模式取消登录发书，个人辅助需要主动开启。本轮未安装，隔离实例仍为 [0.84.0 单人工坊实测版](PROGRESS.md#field-trial-0840)，覆盖生活手记、两条研习、工坊木桶、高炉和工作台取件。上一版见 [0.78.0 工坊实测修正版](PROGRESS.md#field-trial-0780)。保留 [0.53.0 远征实测](PROGRESS.md#field-trial-0530)作为历史对照。

[点名后的空席](work/integration/EXCHANGE.md#seats-01050)复用点名人和末影龙的世界记录。VacantWatch 与白门共用玩家生命周期，VacantScene 用个人投影显示遗址异象，SeatRite 判断动作。Vacancy 分开保存本人发现和听到的回声。ChorusSignal 只在玩家主动应答后分批读附近已加载区块。AfterglowHunt 在原有第二击中核对余响反制，不改变普通攻击或首领掉落。

[外岛与白门](work/integration/EXCHANGE.md#seventh-01040)由 EchoJourney 串起残照掉落、个人脚印、边狱观察、点名人和返岛尾声。EchoSite 和 EchoTransfer 管落脚条件与限时区块请求，EchoWalk 读取动作，EchoCurtain 复用 LightScene 做个人演出。EchoThread 将当前身体的回程绑定与跨死亡保存的答到记忆分开。沿用原来的世界屠龙记录、个人点名人战绩与余响冷却。

[中期首领与配装](work/integration/EXCHANGE.md#counters-01030)由 BossCounters 在原版首领战中跟踪被锁定玩家。CounterKit 复用套装、附魔与可选的神化宝石，CounterBeat 判定每一轮接招和反击，CounterTell 负责提示与见闻。战斗状态只在内存里，继续沿用世界胜利与区域变化。

[残照与区域变化](work/integration/EXCHANGE.md#afterglow-01020)沿用 WorldChapter 的海、灰、龙胜利标记。AfterglowHunt 处理残照的攻击、格挡和离场，EchoRelic 提供独立余响物品。RegionVisits 和 RouteWalk 跟踪玩家当前通过的亮点，RegionSite 只检查已加载的地形。RegionPaths 独立保存首次走通的地点，重访时 RegionScene 按当下地形投影。没有增加个人任务账本。

[城里最后一盏灯](work/integration/EXCHANGE.md#last-light-01010)由 LightSite 选已加载的夜街和遗迹，LightCourt 管邀战和退出，LightFight 管两阶段判定，LastLight 注册独立实体与守夜灯芯。LightScene 提供预警，LightRenderer 绘制实体，LightPath 短暂标记落脚点。LightHistory 单独记录主世界街区胜利，战斗和投影不进存档。

[世界首领进程与生存精简](work/integration/EXCHANGE.md#adventure-01000)从首领胜利、地区变化与实际物品能力组织玩法。WorldChapter 在主世界保存共享胜利，WorldEvents 接原生结算与点名人首胜，WorldRules 判定能力和掉落，AdventureDesk 提供短入口。旧个人目标、工坊、交易、部件与物流保持独立。详见[当前路线](ROADMAP.md#boss-road-01000)。

以下为可选工具的既有架构。[0.99.0 工坊首件与远征分料](work/integration/EXCHANGE.md#share-0990)把中期工序接到现有木桶盘点。WorkshopFlow 只生成可编辑草稿，WorkshopBatch 依据运行中的配方分首件用料。StationSupply 复用行装与留样判断，BatchPlan 分别结算主背包、桶内散货和各站封包。普通行程扣成品后重算个人可制量，同程快补沿用原账。没有新增存档字段或后台轮询。

[0.98.0 工坊缺料与生活生产](work/integration/EXCHANGE.md#workshop-0980)沿用 MidProbe 的一次随身与工位检查。WorkshopNext 在登记、直接制作、可换工艺、备料和补缺之间选择当前一步。WorkshopRecipes 按缺口核对运行中的配方，WorkshopPrep 只从已持有且未预留的原料估算当前批次。WorkshopDesk 提供重查与展开入口。没有新菜单、存档字段或后台轮询。

[0.97.0 起步、出发与回程](work/integration/EXCHANGE.md#flow-0970)把已摆放工位、随身材料和起步进度分开判断。SurvivalFlow 只读选择下一步，JourneyDesk 用原行程标识区分预览与收队，用 ReturnOrder 现有修订号核对再次出发。ReturnDesk 和 HaulDesk 在分类、翻页和物品详情沿用同一趟回程记录。没有新存档字段、周期扫描、附加奖励或自动转移。

[0.96.0 行装、工坊与基地提示精简](work/integration/EXCHANGE.md#focus-0960)由 NextAdvice 在本次查询内决定优先显示的操作。行装复用个人随身检查、可制量、装备暂缓和同程余单。工坊复用已选工序与材料缺口，基地复用当前散货分配与拆包预测。提示不发起取货、不预留共享库存、不新增定时扫描或持久数据。原有完整清单从明细进入。

[0.95.0 返程跟单与分批收货](work/integration/EXCHANGE.md#transit-0950)把同程缺口接到基地单项任务和合单。StationSurvey 在两次试算间复用同一份行程口径，StationTrip 先分实物再暂缓重合需求。TransitDesk 将已核验的专用封包转成一次性个人建议。ReturnOrder 只保存本人确认的同程余单，按版本核对追加、分批实领和撤单。SupplyRefill 沿用原库存交接，普通快补和领到货分开授权。无后台扫描、全局预订或机器控制。

[0.94.0 途中换装与返程快补](work/integration/EXCHANGE.md#restock-0940)把个人行程接到已确认使用和现货缺口。JourneyBook 的出发与收队快照可附两项能力，进行中的记录可附两类用尽提醒。JourneyBalance 把使用、自动补入和其他变化分开，复用个人生产清单。JourneySlip 把快补数量关联到本人行程和收队状态。ResupplyIntent 和 SupplyRefill 在确认和开箱时复核，原有取货与回滚路径不变。无新轮询或世界配置。

[0.93.0 穿戴与远征备料](work/integration/EXCHANGE.md#departure-0930)把玩家当前穿戴接入个人出发清单。DepartureBag 收集随身成品和观测组合，TripWear 只读当前穿戴，TripGear 按目的地和行程长度调整个人建议数。行装核对、个人生产、补货、备药、问价和基地远征订单共用这个口径。TripGearDesk 在玩家主动请求时才比较装备和强化余料。队伍分料仍按通用量，历史行程只记实物。没有新增定时检查或存档字段。

[0.92.0 高阶成品与首次强化](work/integration/EXCHANGE.md#application-0920)复用个人研习进度、已记目标、急修分料和铁砧报价。StudyUseProbe 只在主动查询时读取主背包，逐件用防具副本试算。StudyUseDesk 与 ArmorBench 共用可用量。WorkReceipt 对照本步原计划与实际净增。GearCheck 的临时记录可附一份单次强化预览，TemperReceipt 比对完整结果、普通材料与经验，沿用原比较入口。未新增常驻扫描、存档字段或扣费逻辑。

[0.91.0 工坊与研习共用备料](work/integration/EXCHANGE.md#study-0910)沿用个人进度、工位扫描和既有材料目标。StudyCare 从普通维修方案取实际分配量。ForgeDesk 先给装备与附加目标分料，MasterProbe 再按物品和配方标签核对可用余量。StudyRoute 按缺料、工况和日常维修冲突比较路线，StudyView 展示现货去向及顺路工序，WorkOrder 只用当前实物安排下一步。新增单路组合仍用原有五字段，不保存材料快照或授权。

[0.90.0 工坊选路与问价](work/integration/EXCHANGE.md#workshop-0900)沿用成熟工坊与个人交易窗口。MidProbe 按请求读取随身普通材料和当前配方，复用 WorkScan 的局部工位检查。MidWorkshop 把实际可做批数与整条路线用量分开，MidPlan 先认成品，再按缺料与工位选做法，MidView 合并相邻的同工位步骤。MidSupply 每次独立试算一笔，MidCounter 只为主动问价者保留一份限时意向，在 WorkshopPrices 核对过的交易窗口读实价。没有增加常驻扫描、玩家存档或交易写入。

[0.89.0 花料后核对](work/integration/EXCHANGE.md#after-0890)沿用起步整理入口。SpendProbe 将本次查过的配方与建议配对，SpendFollow 只在个人主动记下时保存一份短期对照，复用 GearOutcome 的时间窗与装备比较、WorkReceipt 的整批核对。SpendResult 比较随身成品、耐久、普通用料和中期条件，SpendView 按当前可支配余量给一个下一步。取件和铁砧事件只补充证据，不发新消息。工坊目标与整套维修原有回执保持独立。

[0.88.0 归来用料取舍](work/integration/EXCHANGE.md#spending-0880)沿用 field_start。ReturnDesk 在现货和上趟清单提供同一入口，取舍只核当前主背包。SpendProbe 按请求读取个人进度、工坊目标、普通维修、实际配方与职业目录，SpendPlan 计算共用预留和用掉一份后受影响的备选，SpendDesk 展示一条建议与可选分类。不增加存档字段、定时扫描或交易行为。

[0.87.0 首次归来整理](work/integration/EXCHANGE.md#homecoming-0870)沿用 field_start。ReturnDesk 分开显示当前背包和上趟净增，HaulBag 共用实物检查和留样。ReturnProbe 核对当前配方，按需复用 WorkScan 查看工位。ReturnPlan 只给一项加工或攒料建议，沿用原有行程和个人记录，不写入库存、销售或生产队列。

[0.86.0 从空手到首次进门](work/integration/EXCHANGE.md#first-steps-0860)沿用个人手记、既有奖励和实际背包。FirstSteps 只做判断，FirstBag 按请求检查背包、副手和近处已加载工位，FirstDesk 接入首页、奖励和进门准备。首次探索仍由桥接在落地时登记。field_start 的建议值不参与传送、掉落或领取消耗，不新增玩家存档字段。没有启用正式地牢池或自然入口。

[0.85.0 生存引导与个人补给](work/integration/EXCHANGE.md#survival-0850)将首页压缩成当前阶段与一项建议。Growth 读取进度并排序，Claims 仍独占领取判定和发放。RewardInbox 只在服务器内存里按玩家合并通知，手记、工坊和结算回执共用领奖状态。打包开关 quiet_progress 控制八项成长成就的公共播报。补给、配方和存档格式不变。

[0.84.0 工坊取件核对与手记简版](work/integration/EXCHANGE.md#work-receipt-0840)沿用个人材料目标。确认保存或主动恢复后，WorkFollow 临时跟进当前玩家的一道工序。WorkReceipt 对照随身净增、用料变化、本人取件事件和实际进度。只有目标物资变化或对应研习通知才触发工位重查。结果没有发奖、取料或代加工权限，退出不持久化核对过程。生活手记默认展示一项建议，全部内容仍可查看。

[0.83.0 工坊下一步](work/integration/EXCHANGE.md#next-work-0830)把本人正在准备的装备、研习或附加目标转成一批具体操作。WorkScan 只在查询时读取附近已加载区域，WorkFloor 核对相对位置、工作盆、热度和转速。MasterPlan 保留每步的原配方，WorkOrder 复用已有备料分配，用一批的实际投入筛选候选，WorkDesk 负责方向、数量和重查入口。仅提供建议，不开机、不代取、不新增进度或后台任务。

[0.82.0 缺料去处与工坊补料](work/integration/EXCHANGE.md#sourcing-0820)复用 ForgeDesk 和 MasterDesk 的现货分配。SupplyJob 只记个人目标，SourceProbe 重新检查配方及物品，SourceBill 把现货、可熔粗矿、补料缺口分开，SourceMap 按可同路寻找的物资种类推荐目的地。SourceDesk 串起行装、回程和专用木桶。DepotTickets 区分只读盘点、向外配送和按缺口取料，MaterialRun 通过 RefillPlan 校验并提交槽位变更。没有后台搬运和跨区块仓库扫描。

[0.81.0 高阶研习与以太备料](work/integration/EXCHANGE.md#master-0810)沿用个人高阶研习的三选一规则。MasterDesk 按个人进度提供星线与合金、符石与秘宝两条路线的用料查询。MasterProbe 核对进度以外的配方、材料与部分工位，MasterPlan 合并中间产物。ForgeSupply 在展开缺口时保留现货分配，供研习追加清单和回程对照复用。WorkshopQuote 只暂存本次询价的配装目标，在本人打开符合条件的机械师菜单时交给 MasterSupply 重算。无新存档字段。

[0.80.0 中期路线与合并备料](work/integration/EXCHANGE.md#midgame-0800)通过 `/mozu path mid` 比较基地、工业、神秘和远征。MidGoal 核对个人进度条件，MidProbe 按需取背包、配方与邻近工具，MidPlan 合算共用条件和一条分支，MidDesk 提供操作入口，MidReserve 在皮肤商报价时提示预留。沿用同一份成熟工坊奖励和原进度。只做离线验证。

[生活手记与成长分支](work/integration/EXCHANGE.md#field-path-0790)将首页缩成当下建议和常用入口，日常、远征、装备与工坊工具集中在 `/mozu menu`。六个目标用原版个人进度承接，`/mozu path` 按未完成条件给出做法。两条工坊路线以可选扩展接入原奖励节点，不新增账本。0.79.0 仅离线验证。

[果园、剥皮与工坊备木](work/integration/EXCHANGE.md#orchard-0780)沿用市集问价和四站任务。OrchardRoutes 读取实际配方，OrchardPlan 管理种苗、鲜果、林肥和木材的分配，OrchardDesk 展示可替代工艺。StationPlan 仅在配方允许的格子补板和台阶。未收集的副产物不会充作纸浆或肥料。

沉浸工程园艺玻璃罩的服务端主方块在生产前后核对进度、肥效、电量、水量与四个产出槽的数量。`ClocheSaveMixin` 只在数值变化时通知所在区块需要保存。`ClocheCheckpoint` 仅保留上一组数值，物资和生产进度仍由原设备读写。

[渔业、沿海备餐与活鱼放养](work/integration/EXCHANGE.md#coast-0770)复用潜水行程和市集。CoastRoutes 校验现用配方，CoastPlan 统一分配熟鱼、可烟熏的生鱼、海带与行粮原料。ProvisionOrder 先分配成品，再分配各人能提供的材料，最后单列尚待供液的替代方案。厨房和远征共用站点库存，CoastPond 单独核对活鱼，仅读取鱼种和数量。

[市集问价与流浪商人换货](work/integration/EXCHANGE.md#market-0760)从 `/mozu market`、解毒和备药页进入。MarketPlan 复用酿造用量和现场工艺，顺序分配本人余货与绿宝石。MarketDesk 在原版菜单打开后核对交易对象、落实牧师空瓶折扣限制。MarketVisits 暂存当次问价和成交。流浪商人换货单独开关，次数随原版商品保存。

[蜂蜜、牛奶与远征解毒备品](work/integration/EXCHANGE.md#care-0750)从 `/mozu care`、备药和行程页进入。CareDesk 查询效果副本、本人随身物品和就近蜂场。CarePlan 负责预留与工坊容器分料。CareProcessing 以当前世界配方比较余料用途。JourneyBook 可选记录本人实际饮用次数，不替玩家解除效果或发放物资。honey_processing 独立提供两条加热搅拌配方。

[药圃、酿造与远征备药](work/integration/EXCHANGE.md#brew-0740)从 `/mozu brew`、出发与归来页进入。BrewPlan 分开计算随身成品、酿造台半成品和工业整批用量，BrewRoutes 逐步核对 Forge、机械动力与沉浸工程的运行时配方，BrewGarden 读取种植产物与花汤效果。酿造底料沿用同一工坊木桶的备料与封包预测。独立的 herbal_workshop 提供五条机械动力加工配方。没有新增物品、存档字段或周期扫描。

[制图、测绘与知识生产](work/integration/EXCHANGE.md#atlas-0730)从 `/mozu atlas` 进入。FieldAtlas 仅整理普通图面、已记录采样点和上次归途，AtlasDesk 预览后重新核对，仅写入副手的全新书与笔。AtlasTrades 复用村民菜单与成交事件，在本人持久数据中记录接图和纪要两项能力。AtlasCraft 与 BookBinding 共用库存、装订和供水条件。chart_press 独立处理空图、书与笔和发光展示框，未增加地图存档、交易池或全局扫描。

[合并备料与书房加工](work/integration/EXCHANGE.md#batch-0720)完成基地物流的本轮离线开发。BatchDesk 把任务顺序写进聊天按钮，DepotTickets 绑定一次原桶核验。StationSurvey 共用一次现场读取和配方缓存，BatchPlan 区分分站封包与共用散货，逐项扣减现货、留种和手补空间。BookBinding 核对实际手作与冲压配方，供水单列。scriptorium 增加造纸、装订、蓝图纸、讲台和制图台加工。清单没有全服预订或后台调度。

[单项生产清单与分批补料](work/integration/EXCHANGE.md#tasks-0710)在开桶凭据中绑定 DepotTask。StationSurvey 按单一目标复用配方、分料与远征计算。TaskParcels 只读同一次菜单中的机械动力包裹，TaskStock 按地址和分包身份排重，分别计算散货和拆包后的清单。TaskDesk 显示收货空间及短时缺口对照。对照不参与计算，既有四站盘点、过滤器和交货入口保持独立，无新存档字段或逐刻扫描。

[四站现货与生产需求](work/integration/EXCHANGE.md#stations-0700)接在原有开桶核验之后。StationSurvey 只读取当前 27 个桶格、本人随身补给和附近牲畜。StationPlan 按牧场、厨房、远征、工坊逐项扣减同一份现货，StationTrip 复用行程、照明、行粮和磨粉计算。StationDesk 标明缺口、加工、原料替代与跨站留用，另算主背包能手动补入的量。预测产出、包裹和其他仓库不入账。复用原盘点凭据，没有新存档字段、常驻任务或机器写入。

[基地仓储与四站配送](work/integration/EXCHANGE.md#depot-0690)复用远征补货的菜单核验与槽位回滚。DepotRules 把六条互斥的清单映射到四站，DepotFilters 配置机械动力原生过滤器，DepotInventory 只读盘点。DepotPlan 先按品种留量再轮流配货。DepotTickets 按人和原桶实例绑定一次盘点或发货，DepotTransfer 只在本人当刻成功开桶后办理。无后台仓库索引、跨区块写入或新存档字段。实际运输沿用机械动力和沉浸工程。三组开关独立，depot-audit.cjs 检查新工艺，economy.cjs 同时核对回收入口。

[牧场、纺织与家具](work/integration/EXCHANGE.md#stead-0680)沿用农产页。PastureDesk 按拴绳触发局部查询，PasturePlan 先留种再分配成对饲料。拿剪刀时 RoomPlan 用 BenchPlan 合并四张手作配方，扣除本次交易和厨房已列出的蜜脾。只做个人估算，不新增后台扫描和存档字段。七组工艺由 `stead-workshop.cjs` 在构建时展开，`stead-audit.cjs` 独立按原件核对账目。各组不依赖交易组件。

[农场、厨房与职业房](work/integration/EXCHANGE.md#farm-0670)复用原版作物、沉浸工程和机械动力。五组加工与设施配方独立开关，第六组 FarmOrders 只为带标记的职业房居民追加收购与加工。沿用原版库存和补货。TradeDesk 的农产页按现有背包分配，KitchenPrep 仅在查询时核对可补齐的做法，沿用原版配方与 ForgeMachines 工艺检查。无新增持久状态、计时器或物品注册。

[基地建设与生活生产](work/integration/EXCHANGE.md#base-0660)由七个独立模块提供。构建时按原料、窗型和颜色展开静态加工配方。基地生产采用现有粉碎机、工作盆、注液器和机械手，联动原版、机械动力、沉浸工程及 Born in Chaos。独立核对原配方用量与已发布文件。沿用原方块、存档和机器，不增加后台任务或建造指令。

[行前核对与工坊照明](work/integration/EXCHANGE.md#ready-0650)完成远征辅助的本阶段离线收尾。DepartureCheck 复用 PackingPlan 的个人目标量、JourneyLog 的实带量和 DepartureBag 的装备快照。只在主动查询或记下行程时核对，跳过预估生产和待取库存。不会增加行程字段、后台轮询或物品操作。工坊的 `industrial_lighting` 与 `hanging_lights` 独立控制两组机械动力配方、提示与 JEI 说明，沿用两模组的灯具与材料。

[按目标生产与补货](work/integration/EXCHANGE.md#resupply-0640)复用个人 PackingPlan 和扣除收藏、随身用品后的 HaulPlan 余量。ResupplyPlan 以单人 ProvisionOrder 统一备料、加工、待供液留料及两类补货上限。ResupplyIntent 只随本人一次开箱许可驻留内存，按行程与重点重查，RefillPlan 区分缺货与背包空间，实收后才更新原行程。未新增存档字段或物品转移入口。

[按目标备料与分料](work/integration/EXCHANGE.md#packing-0630)复用探索目标、行程见闻和回程整理。PackingPlan 将本人的有效图鉴化为工具与目标需求，SampleCover 合并可共用的普通样品。HaulPlan 分开上一趟净增和下一趟目的地，PackingTool 核对实际工具配方，PackingSplit 以同一份余量依次估计收购、额外加工和未分配物资。全部按请求重算，不新增存档字段、自动操作或跨玩家共享。

[下一趟远征](work/integration/EXCHANGE.md#outlook-0620)由可选模块 `field_outlook` 接入行前目标、拾遗录、远征见闻与回程整理。按本人有效线索和随身样品调用已有拓印规则试算，再从剩余缺项推导再访与探新建议。上次行程和见闻只提供查存货、净增和探索重点的参考。卷内收益按实际地点所属路线分别提示，不增加存档、轮询、自动领奖或队友数据共享。

[远征见闻](work/integration/EXCHANGE.md#notes-0610)由可选模块 `field_notes` 接入原有记下行程和确认收队流程。个人见闻与物资账分开保存，同一玩家、行程编号、路线和长短途才能对照。出发时固定个人图鉴起点，收队时保留最近一趟结果。收队后新增只在下一次出发前单列。沿用探索目标的地点和生物范围，不轮询世界，不同步队友图鉴或改变奖励。

[小队约定](work/integration/EXCHANGE.md#crew-0600)由可选模块 `field_coordination` 接入既有临时小队。仅在队内暂存自愿提出的方向、工具和成品认领及已读标记。清单把同行方向与查询者本人的图鉴和道具比对，成品分摊复用队伍现有的调剂算法。邀请预览不返回分工，新人加入清空约定。无常驻轮询、个人进度转移或新增存档。

[行前拾遗](work/integration/EXCHANGE.md#goals-0590)由可选模块 `field_goals` 连接出发清单、拾遗录、异闻录和边狱个人记录。按目的地提示未完成拓印、陶纹、跨路线合拓和待辨明生物，未访只显示环境传闻。随数据包重载核对可选的地牢直接投放资料，正式池关闭时不引导追踪其中的怪物。未新增成长门槛、玩家账本、世界查询或掉落。

[回程整理](work/integration/EXCHANGE.md#haul-0580)由可选模块 `field_haul` 提供。复用个人最近一次收队清单，按当前主背包重算留样、同路线补给、加工余量和职业房收购。开店时复用已有的交易归属检查与折扣下限，单独显示实际菜单报价。只在查询和开店时计算，无新增存档、轮询、物品转移或收益结算。

[拾遗录](work/integration/EXCHANGE.md#discoveries-0570)由可选模块 `field_discoveries` 提供。主世界个人触发原版战利品表时，隐藏进度记下线索。玩家拓印随身样品后，个人记录保存地点和陶纹。三卷共 14 处，20 种陶纹可追查出处，进度联动显迹粉、一次性补给与三件合拓旧物。复用个人领奖流程，独立于容器预算和成长节点，不改原版掉落或 L13 桥接。

[异闻录](work/integration/EXCHANGE.md#bestiary-0560)由可选模块 `field_bestiary` 提供。复用望远镜举镜事件，副手书本启用独立的生物观察。四卷共 20 种，个人记录分初见和辨明，材料可反查已辨明来源。结合远征装备、地牢强化和现有加工、收购查询。无新增客户端依赖、实体标记或奖励结算，未改动 L13 生成和战斗规则。

[途中消耗、回程清点与开箱补货](work/integration/EXCHANGE.md#journey-0550)由可选模块 `field_journey` 和出发清单共同启用。玩家主动记行程和确认收队，个人存档只留当前和上次行程。实际消耗、自动补入和随身物品净变化分列，回程可按新增原料及当前库存核对再加工。原版命名木桶和个人末影箱须经一次授权、现场打开并核实菜单，按当时缺口转移普通成品。补货请求不持久化，不借用临时队伍权限，不远程读取仓储。

[远征补给生产与临时小队](work/integration/EXCHANGE.md#supply-0540)由可选模块 `field_logistics` 提供。三种行粮基础食材增加沉浸工程灌装路线，普通火把可用机械动力机械手生产。出发清单按当前配方与库存列出单人或小队备料，分开计算现货、可直接加工、待供液和仍缺的材料。仅经参与者主动确认后在队长附近共享补给统计，个人供气独立检查。只在内存短期保留队伍关系，查询不移动物品。此版本未安装，尚待实机核实。

装备决策暂时收尾，回到跨模组玩法。可选模块 `field_departure` 提供[远征出发清单](work/integration/EXCHANGE.md#trip-0530)。`/mozu trip` 按矿洞、水下、遗迹与高处分开列出成品缺口，点选目的地后用当前背包、穿戴和配方计算短途或长途备料。清单复用行粮、显迹粉与观测装备，独立核对照明加工、海晶碎片共用和实际穿戴的气源。按需读取，不设出发条件，不扣料，不常驻轮询，不写存档。已做单人实测。

[远征采集与显迹粉](work/integration/EXCHANGE.md#finds-0520)由独立开关 `field_finds` 提供。12 种采集物可用机械动力石磨或沉浸工程粉碎机加工成四种消耗品。蹲下举镜可检查前方露出的多处目标，原有观测搭配会提升范围和数量。服务端只在使用时采样，仅读取已加载的方块状态，命中一次最多扣一份。原有单点观测和回程标记独立保留。没有新增存档字段、战利品注入或交易回路。已做单人实测。

[远征行粮与营火](work/integration/EXCHANGE.md#food-0510)由可选 `field_rations` 提供。机械动力的四种食材和沉浸工程的工业大麻纤维可手作单包，也可用 Born in Chaos 掉落加热搅拌两包。KubeJS 注册食物并应用基础效果，交易组件在完成进食时按当前观测搭配或可见营火延长一次。备料按需读取背包和当前配方，不改掉落表、职业报价、工业回收或世界生成。已做单人实测。

玩家在铁砧上快速取件时，组件会比对移动前的成品与移动成功后的返回值。Forge 触发取件事件时原物品堆已空，只有同一菜单、同一方案和同一物品堆的事件才可参与核对。普通取件仍直接读取事件。

[维修与整件替换核对](work/integration/EXCHANGE.md#result-0500)通过可选 `gear_receipts` 接入三案对照、整套备料和单件或双件换装。只在玩家选择记下时保存个人预期，分开核对六槽结果、旧件去向、铁砧取件和库存经验差额。换件继续走原工作台记录。两份记录各自有效约十分钟，不写存档，不干预实际结算。

[维修、换件与整件替换](work/integration/EXCHANGE.md#plan-0490)通过可选 `gear_decisions` 从同一份装备和背包状态分别推算三种去向。复用换装、原生换件和整套维修，按实际来源格处理手持、已穿戴和余件。原生维修材料不足时，备料页和配装页统一按暂不上砧显示耐久与联动。比较页只读，主动记下换件方案才沿用原有的个人临时记录。

[工作台换件与整套试装](work/integration/EXCHANGE.md#fit-0480)通过可选 `part_fitting` 调用当前寂静装备原配方，用副本模拟扣料和返件。主手换件后可配一件备用防具，统一调用整套对照。个人短期记录用于核对工作台输出和实际穿戴，原生工作台继续负责结算。

[换装对照](work/integration/EXCHANGE.md#swap-0470)通过可选 `loadout_review` 按需对照一件备品或两件防具。主手与选中格共用一个位置，换下的物品回到来源格。换前和换后分别调用已有套装、寂静专长、合影、远征、单件属性与整套维修规则。未新增结算路径、常驻扫描或存档字段。

[整套维修备料](work/integration/EXCHANGE.md#care-0460)通过可选 `set_service` 按需检查四件护甲和主副手。以物品副本调用各模组维修规则，共用一次背包清点，分别比较普通与替代材料，按槽位合并缺口和上砧费用。提醒由玩家本次在线自选，仅检查六个装备位。查询、提醒及实际维修分开运行，不加存档字段、货币、配方或新的扣料入口。

工业经济按上轮工坊实测结果暂时收尾，转回跨模组配装。[远征观测](work/integration/EXCHANGE.md#field-0450)通过可选 `field_survey` 读取四种饰品与七件头具的搭配。服务端按实际功能槽和手持动作判断，提供望远镜辨认、出发前的背包与供气维修检查、个人临时回程标记。没有新增存档字段、领取流程或配方。

[共用干线与停机盘点](work/integration/EXCHANGE.md#trunk-0440)在厂房入口增加双源顺序试算、干线路径统计、接头两侧库存核对与流体泵实扣。计量窗口仍为临时状态。玩家主动保存时，Forge 玩家数据单独保留一份有上限的盘点数值，供复工时只读比较。可选 `plant_trunk` 提供提示与 JEI 说明。0.44.0 的上轮记录见[工坊单人实测与边界](PROGRESS.md#trunk-field-0440)。

[持续带载与双人合测](work/integration/EXCHANGE.md#load-0430)沿用厂房入口。双线试算可对照恒定电源和柴油自供电。现场计量按电网与接头分开统计连续取电，机组出口按容器、送液和抽液核对。合测去重选点，双方各自保留临时计数。可选模块 `plant_load` 增加 JEI 和物品说明。[0.43.0](PROGRESS.md#load-0430)的持续带载和主动抽液已随 0.44.0 单人实测，双人合测逻辑仍限离线验证。

[0.42.0 电弧回收与产线瓶颈](work/integration/EXCHANGE.md#flow-0420)沿用厂房入口。原生动态回收在排单、整批放料和完工扣料时核对条件。计量按玩家临时绑定机组、出口罐和本地电网，窗口结束即释放，不写存档。可选模块 `plant_flow` 和 `plant_meter` 提供 JEI 与物品提示。组件负责回收保护、计量、试算和原有柴油扣费。[0.42.0](PROGRESS.md#flow-0420)完成离线验证。[工坊副本](PROGRESS.md#flow-field-0420)已核对原生动态回收、八槽并行、堵管恢复、两条低压铜线及重载。接头既能输出又能接收，现场读数包含供电侧接头自身收到的电量。

[0.39.0 整机工坊与同行簿](work/integration/EXCHANGE.md#machines-0390)在现有工坊备料与成交成本上扩展动力、输送和配电设备。组件逐项核实原生配方、合批与可复用零件，`machine_workshop` 管理拆件和粉碎。边狱图鉴与残章使用新显示名，沿用既有存档与奖励键。[0.39.0](PROGRESS.md#machines-0390)通过离线验证。

0.38.0 [0.38.0 电工备料与成交回执](work/integration/EXCHANGE.md#wire-0380)复用工坊整批备料计算，成交后按实付与实收重新核对同量自产。可选模块 `wire_workshop` 负责铅粒拉线和旧电气件粉碎。成本提示不修改成交、库存、折扣或存档。[0.38.0](PROGRESS.md#wire-0380)已离线验证。

0.37.0 [板材、机壳与电子管](work/integration/EXCHANGE.md#factory-0370)在精密装配、职业房报价和附魔工坊按需读取当前配方，分开核算通用材料、指定成品、机加工与整单代工。可选模块 `factory_stock` 增加三种金属粒直接压板。不改职业、奖励和存档。[0.37.0](PROGRESS.md#factory-0370)已离线验证。

[精密装配与代工](work/integration/EXCHANGE.md#precision-0360)读取服务器装配顺序和结果权重，区分平均投入、九成把握的备料量和连续回流。机械师限量代工小齿轮，沿用职业房报价、折扣和补货。交易查询与回执对照同量工作台配方。查询不扣料，不改变概率和奖励。[0.36.0](PROGRESS.md#precision-0360)已离线验证。

[以太组合备料](work/integration/EXCHANGE.md#forge-0350)按一次查询的库存合算防具、超维之眼、两级视界书架和穿戴维修，比较法石与工件的用途。按缺口反推可核验的加工批次，待领首胜奖励仅作独立试算。无需后台扫描，不锁库存，不新增存档字段。[0.35.0](PROGRESS.md#forge-0350)已离线验证。

[附魔工坊](work/integration/EXCHANGE.md#shelves-0340)让机械动力、沉浸工程和寂静装备的工件参与神化附魔设施制作。七条工业配方与原方并存，保留灌注和专用材料。服务端按已加载配方和玩家主背包核算单件、两步升级与两件合做的缺料。无新增货币、解锁条件或存档字段。[0.34.0](PROGRESS.md#shelves-0340)已离线验证。

[校对者现场规则](work/integration/EXCHANGE.md#limbo-0330)按个人席位限制巨碑怪选人，格挡读取落笔时的真实防御状态，掩护和合注按整组采样结算。使用原有第 6 版配置，不新增存档字段。[0.33.0](PROGRESS.md#limbo-0330)仅离线验证。[边狱单人实测](PROGRESS.md#limbo-field-0320)基于 0.32.0，工坊升级后未复测边狱。

[边狱环境与探索](work/integration/EXCHANGE.md#limbo-0320)沿用[个人演出](work/integration/EXCHANGE.md#limbo-0310)与[立体角色](work/integration/EXCHANGE.md#limbo-0300)。服务端依据原有分区和时钟同步可见的天气、潮界、遗址与已完成步骤，客户端绘制动态轮廓。临时投影按人限量与回收。[边狱命名手册](work/integration/LIMBO_NAMES.md)保留原编号、新旧名称和机制说明。

[潮眼、潮晶和终审](work/integration/EXCHANGE.md#limbo-0290)复用分区时钟轮换斜角追猎区。永久遗物与可消耗的个人潮晶分开保存。采集、追猎和校对按本人处理，止潮与缺注分别在事件有效和实际提供提示时扣费。终审按原有落笔判定播放反馈，第五页合并预告以减少小窗口遮挡。0.29.0 [两份单人副本实测](PROGRESS.md#limbo-field-0290)覆盖跨潮收支、首胜、逆读、最少粒子下的守印与截墨，以及两份副本的重载防重领。多人协作待验。

[潮外遗址与三幕校对](work/integration/EXCHANGE.md#limbo-0280)复用边狱的分区时钟，在外围安排三处常驻场景和两种轮换奇遇。地图按种子、坐标和运行时间计算，布景与动作判定按玩家隔离。五项残章独立保存，常驻收录给终审增加可选防御。校对者沿用六页与同次反击援护，初读和逆读保留原有结算。三处遗址与两种奇遇均在隔离副本完成收录。

[边狱潮汐与校对者落笔](work/integration/EXCHANGE.md#limbo-0260)以世界种子和运行刻确定险区，追猎和首领战按玩家结算，复用同版个人投影。两种潮汐遗物在工业维护入口修正修复效率，预览和铁砧共用规则。

[边狱三异与失页录](work/integration/EXCHANGE.md#limbo-0250)使用独立于地牢的个人观察与收录。投影由服务端按玩家发送，图集随同版客户端组件分发。三件遗物随角色保存，图鉴、逆读金印和首胜奖励相互独立。原生地形、出入和巨碑怪保留。

[以太锻造和边狱事件](work/integration/EXCHANGE.md#limbo-0240)分开启停。锻造沿用神秘遗物原编号，工业件和法石可替代，备料读取当前配方，法石大修复用铁砧。边狱首领由同服共享时序和个人判定组成，主动报名后才收材料。冷却与胜利随玩家保存，领奖复用原有背包事务，不连接 L13 正式池或改变世界生成。

[配方控制与分级经济](work/integration/EXCHANGE.md#master-0230)首先核算整批投入和替代工艺，按原编号限制易绕过的强力合成。五级收购与工业维护共用原生品质，分别由村民交易和铁砧完成结算。工艺控制和分级订单可分别关闭。

[精加工与选材](work/integration/EXCHANGE.md#quality-0220)沿用寂静装备的原生分级。八条配方在加工时确定品质，成品专长按参与部件读取品质。维修建议只在查询时比较原生铁砧、工作台散料和修理包，实际扣费仍走原有流程。

[寂静装备部件专长](work/integration/EXCHANGE.md#parts-0210)按成品上的纯料部件和场景判定采掘损耗与环境防护。服务端按需读取原生构造，换件预览、背包建议与实际结算共用规则，沿用已有装备对照，不增加存档字段。

[防具混搭](work/integration/EXCHANGE.md#sets-0200)按实际穿戴计算七种材质专长，服务端在换装与生命周期事件更新临时属性。主手预览、背包建议和实际效果复用同一套判定。保留原模组护盾、电气防护、供气和防火条件。

[神秘防具改造与大师专长书](work/integration/EXCHANGE.md#relic-0190)分开加载。神秘工坊把工业维护、材料强化与已有装备对照扩展到三套防具，按强化情况核算保护费。拆解估算按需读取神化当前配方并与修满成本对照。大师书单复用职业房交易、附魔兼容性、价格和收据检查。

[防具强化与大师委托](work/integration/EXCHANGE.md#armor-0180)共用成品检查。铁砧按已有附魔与材料逐级报价，口袋内职业房可提供五级附魔成品。两份配置可分别关闭，沿用原生附魔、商人补货与同版组件的经验提示。

[个人成长](work/integration/EXCHANGE.md#arcane-0170)在旧领取键下增加神秘侧中期和高阶备选。独立配置按条件名称扩展，原有选择表不变。进度提示从服务端个人记录读取，发奖先确认容量再写入，回滚不确定时暂停对应节点。

[工业物流](work/integration/LINE_LOGISTICS.md)在沉浸工程电弧炉和搅拌机的原生出料点复核当前接收端，按物理部件管理外部接口寿命。保留[副产与循环供料](work/integration/BYPRODUCTS.md)的工艺、价格及[产线与工具寿命](work/integration/LINE_COST.md)的扣料、磨损、余电与查询规则。未引入新货币、区块强加载或待发货存档。数据和组件需同版使用。

L13 暂时冻结新增功能，保留低频合测、多人和发布验收。隔离实例保留 0.42.0 联动与交易组件，保留已有汉化和 v4 桥接。[工坊单人实测](PROGRESS.md#workshop-field-0260)已核对指定交易、铁砧、重铸拆解和同会话续产。[边狱与工坊续测](PROGRESS.md#limbo-field-0260)已覆盖三异、追猎与维修、初读和逆读、重载以及完工库存。0.27～0.29 的单人范围见[合测记录](PROGRESS.md#limbo-field-0290)，真实双人陪读与掩护待验。0.15.0 [单人产线实测](PROGRESS.md#line-field-0150)已核对断电重载和完工存档。[只读存档工具](work/integration/LINE_COST.md#field-0150)支持两份停机对照、三份固定工况核验，不随包安装。实际跨区块物流与多人仍待测。

L13 [特殊建筑与完整分流条件](work/l13/PUMPKIN_RECOVERY.md#正式建筑分流前检查)将发布前的原件、候选包、有效配置和存档核对与启动时的注册表校验分开。仅在完整 v11 会话中允许无开发标记的分级口袋结算，外部试点沿用隔离限制。[多人传送](work/l13/WDA_RUNTIME_BATCH1.md#landing-claims)分开保存每位玩家的行程。回程检查落点依赖的相邻区块，临时占位后复查离开位置与目的地，取消或异常会释放。关服后可按[七图实物核对](work/l13/SEVEN_FIELD.md#recheck)读取登记容器和运输矿车。正式开关保持关闭。[当前离线结果](PROGRESS.md#landing-storage-20261227)不替代真人并发和无标记发布世界验收。

L13 [首进与生成对账](work/l13/WDA_RUNTIME_BATCH1.md#windowed-v5)沿用单任务、主线程拼装写入和完成前保存。[凯拉](work/l13/KAYRA.md)主片与鸟舍固定主体在分配前后台预读，完成后回主线程复核。大型建筑可在原生拼图片之间让出当前刻，[凯拉主片](work/l13/KAYRA.md#dry-prefix)还可分批放置连续的无液体普通方块。管理员[恢复失败实例](work/l13/FAILED_GATE_RECOVERY.md#safe-reopen)须核对入口、行程、空间和收益账本，保留旧空间及未落地抽选。预读、原生规划和区块放置分别计时。[首版离线回执](PROGRESS.md#native-chunk-20261227)之后修正了整包启动注入，已有[副本实测](PROGRESS.md#v4-field-20261227)。[v5 离线验证](PROGRESS.md#terrain-pursuit-20261227)覆盖固体铺岛调度、门保护索引和驻军停滞绕行，隔离实例仍保留 v4。固体、水体、建筑和索引分阶段预取，首个区块超时后仍预取，命中已加载区块恢复按时限追加。[鸟舍](work/l13/AVIARY.md#主体模板处理)按放置区块筛选固定模板，非标准处理器走原流程。外围首进优先朝向建筑。多人等待资格随本次生成结束，重试仍读取各自已持久化的行程。关服后的核对工具只读比对生成清单、任务报告、状态快照与账本。[六个历史世界的回查](PROGRESS.md#build-window-20261227)与新构建实测分开。

[A4/B3 原测](PROGRESS.md#field-a4-b3)与 [151329b 复测](PROGRESS.md#b3-recheck-20261227)覆盖农夫返岗和塔、鸟舍往返。隔离实例现装 [v4 实测修订](PROGRESS.md#v4-field-20261227)。[收容所站台与追击](work/l13/FIELD_EDITION.md#stairs)拦截 BiC 眩晕的强制下移，普通寻路停滞时有限绕路。[单人复查](PROGRESS.md#field-close-20261227)实测命中后站稳和同一驻军自主上楼。辅助接管、多人拥堵、生成超时恢复和逐帧切换仍待验证。保留旧门和测试标记。

[聚落避让与自然入口](work/l13/SETTLEMENTS.md)限专属预设的新版分流主世界。城市规划和实际特征写入分别保护，C1 与原版村庄分片冲突时优先整场换址。[在用的小农场](work/l13/VILLAGE_FARM.md#working-plot)保护原有耕地及近地工作区，在本场内限制四种僵尸对原农夫的追击与直接近战，在怪物直接引爆时保护原堆肥桶、耕地、作物、原屋门床及门床支撑。[原农夫住宿](work/l13/VILLAGE_FARM.md#overnight)在新农场首次认岗后核实本屋床位，睡眠和次日恢复生产分开观察。过夜后在工作时段对持续空闲的原农夫提供[有限引导](work/l13/VILLAGE_FARM.md#shift)。普通门与八层楼顶共用间距和入口账本。村道按地形投影保护，避开狭窄夹道。聚落在原落点不足时同区块按序考虑至多 80 个追加点，仅对其中最多 28 个未被平面筛掉的位置做详查。野外仍需 1/128 抽签，抽中后仅用原半径 8 格内至多 32 个候补。村庄预排按会话缓存，主点失败后以[平面范围](work/l13/SETTLEMENTS.md#village-mask)排除不可能的备选，地面列只在本次选址内复用。隔离对照分开记录结构生成、区块首次完整加载、农夫进出及农场拦截事件。[分流统计](work/l13/SETTLEMENTS.md#census)按会话计新生区块，关闭后可只读核对整份存档中的门体和链接。见[离线回放](PROGRESS.md#coverage-20261226)和[A3/B2 实测](PROGRESS.md#ab-field-20261226)。

[樱花门职业房与空地调查](work/l13/FIELD_ROUTE.md)在主体索引完成后重新分批加载附属房、调查地面和墓地所需区块。每批最多六个，地面逐列从已加载的完整区块读取。工作站认领期间保留职业房所需区块。主楼、附属职业房与墓地按同一次首建分别登记，保留工位、居民、木箱、预算和完整足迹约束。旧档不补建。

[门与裂隙](work/l13/FOLLOW_UP.md#door-visuals)仅接管受管入口和已核实口袋身份、位置及链接的返回门。客户端按维度缓存当前和即将到达的视图，复用九类像素图集、粒子与开关过渡。普通 DD 门和独立裂隙保持原绘制。[驻军](work/l13/RESIDENTS.md#驻军单独核验)从被过滤居民的原位及四邻向下找至多两格，同层通行与安全落位分别判定。酒馆先查楼内，再按缺口查庭院。[大型图驻军第二版](work/l13/FIELD_EDITION.md#density)只在新选图时写入可选字段 `Selection.GarrisonEdition`。10 个地图等级组合增加普通成员，精英、首领和机制点数维持原额度。无该字段的旧门保留原编队，已生成口袋不补怪。[跨层视线](work/l13/FIELD_EDITION.md#sight)按口袋轮流检查，同层接近与受击独立处理。唤醒后撤回该怪剩余的视线请求。[跨层追击](work/l13/FIELD_EDITION.md#stairs)仅辅助已有目标、导航停滞的驻军僵尸，按口袋和已有玩家目标轮转[有限步行搜索](work/l13/FIELD_EDITION.md#crowd)，参考同伴位置及在走路线避让。未安装。

[本体居民](work/l13/RESIDENTS.md)与附属房主人分别登记。单门快照只观察已加载位置和指定居民。酒馆一二级、[村庄职业房过滤和小农场](work/l13/VILLAGE_FARM.md)在上一批取得部分实机证据，见[本轮结果和遗留项](PROGRESS.md#field-recovery-20261224)。正式目录与入口仍关闭。

[独立新世界分流对照](work/l13/ROUTING_PAIR.md)在两个同种子开发世界比较有效起点、村庄实际职业房和自然门。仅分流组使用服务器会话内的 51 图目录。C1 小农场保留，三处 WDA 功能建筑随新版目录迁移。v11 主世界允许不安全的普通地面门位在同区块内小幅移位，保留原抽签、楼顶优先和最小间距。正式开关仍关闭。

[第十一批地狱南瓜](work/l13/PUMPKIN_SITE.md)将可选目录扩展至 51 张，主世界外部建筑分流可覆盖 15 个 BiC 和神化起点。五级祭坛由同一实例内的玩家共用。开场守卫、首领预留和累计仆从各自扣点，掉落与击败分开核对。旧目录不切换，正式开关仍关闭。

[祭坛中断恢复与整包检查](work/l13/PUMPKIN_RECOVERY.md)记录触发者、分支和原实体身份，以两次写盘区分准备与可能已经召唤。只对准备阶段提供现场复原。其他阶段只确认同一实例中的原实体，仆从重载沿用原费用。正式分流前按候选包、已装模组、配置和存档启用的数据包分层核对。

[第十批凯拉要塞](work/l13/KAYRA.md)扩展可选目录至 50 张。只对 512 格探索口袋启用整栋方案，保留原生成器并按区块处理主模板，分批复查四处梯井与四层出口。12 区驻军共用原有唤醒和持久化，84 个原箱按六张表与实物共用 B4 账本。正式开关关闭。

[第六至十批七图合测](work/l13/SEVEN_FIELD.md)已在隔离世界完成首轮。修复版按实例锁定的驻军配置登记首领终态。模板装饰南瓜限定在单次写入内处理。受阻单箱按位置、表和原遮挡物匹配，开盖标记与一次性结算分开。前五个箱位可多用整栋余额，序号由已使用记录恢复。岩岛逐列自上向下铺设。[七图复查](work/l13/SEVEN_FIELD.md#close-20261227)已确认新凯拉最终击败登记与四个旧遮挡箱跨读档不重复结算。前五箱收益未专项验收。

[第九批空中舰船](work/l13/SKY.md)扩展可选口袋目录至 49 张。沿用 WDA 原拼图生成，按主片还原船体坐标，核对原始笼位、演员与货舱，分批布置和复检空中通路。B4 先扣可回收实物，再按箱表及签名分配稀有材料，重用共享首开记录。正式开关仍关闭。

[云端鸟舍](work/l13/AVIARY.md)在可选第八批接入完整虚空拼图。以主片坐标为基准校验笼位、实体和箱位，另建带围护的上下通路。四处出口沿用个人返回锚点。B4 在首次开放前为可回收实物预扣，后续按 37 个签名位置共享整栋预算。新增只注册方块的装饰黑曜石，已放置它的存档需要保留注册。未改变正式开关。

[L12 城市危险](work/l12/README.md)复用 Lost Cities 接口，限定主世界和独立失落城市维度。按区域、据点、[战位与精英](work/l12/README.md#formation)及[农场与跨层压力](work/l12/README.md#farm)限制已有候选。服务器按维度共享活怪与 200 刻入场额度，按对象确认刻末在场或当刻离场。固定笼按已核实方块位置另计。楼板只分隔附近压力，观察窗口按管理员隔离。保持神化原有属性和掉落，独立于 B4、L13、人数和天数。

[城市观察](work/l12/README.md#night)复用自然生成检查点。第 4 版导出按实际位置记录夜间阶段和匿名重叠首例，仅保留在当前会话。普通强制限额达到街区上限可停止搜集，管理员预判与观察范围内保留完整计数。楼顶调查在已加载区块只读核对门体和目标，分次检查的内存进度可丢弃，最终决定前仍复查。无新增存档字段。

[城市预设与楼顶门](work/l12/README.md#city-profile)单独限定主世界的 `mozu_survival`。Lost Cities 7.5.7 完成初始配置后，桥接注册可选的公开预设。楼高在原楼层规划阶段约束，实际生成地上 8 层的非残楼才接收屋顶信息。普通地表入口避开楼体。L13 的自然入口开关、候选池和传送账本继续生效。仅待办屋面写入可选的 `CityRoofs` 列表，门和关闭记录仍以原入口身份为准。布局缓存、入口距离索引、近楼列表和计时快照不写入存档。

[分次探索与复查](work/l12/README.md#roof-coverage)将主世界普通候选的邻区块检查结果与实际门位分开。生成线程只交接几何信息，服务端先登记合格屋面，再按区域记录已处理的区块。只有主世界待办引用的检查标记进入 `CityRoofCoverageV1`。间距、当前屋面、实体占位及已登记入口始终优先，重试不绕过传送账本。现场预览和两种放门路径共用选址逻辑。

2026-12-22 [专属预设与绯红门单人合测](PROGRESS.md#skyline-journey-20261222)已核对完整八层楼手动放门、同楼去重、营地往返与重载。正式自然入口及候选池保持关闭。[建筑分流](work/l13/EXTERNAL_STRUCTURES.md#塔类对照与分流)在主世界有效起点登记前检查来源，保留原版、Lost Cities、小农场及无候选的 WDA。WDA 已有可选目标时消费原抽选，避免加权结构集重试。隔离对照覆盖 15 个外部来源及 10 个固定目标，旧模式仍限 9 个塔来源。启动时按族预检，快照区分有效起点、实际拦截、已加载引用与未加载状态。[五级扩展](work/l13/FORMAL_TIERS.md#external-v7)按版本从 31 张基础地图组装 34、37、38、42、43、44 或 45 张候选，默认不启用。第五至七批可承接 14 个非 WDA 来源，固定验收门仍独立于随机目录。

2026-12-23 [塔楼、首领与整栋奖励](work/l13/DARK_SETTLEMENT.md)分三处接入。新版黑暗塔按选择版本和等级保留常驻、限制原笼和召唤，复用分级原箱与预装账本。地狱南瓜沿用两条祭坛链，在最终头部死亡确认前预登记原掉落事件。主世界铸造厂外部试验沿用原有独立账本。三者均未实机验收。

[铸造厂口袋](work/l13/FOUNDRY.md)复用原生拼装和分批放置。第六批按完整包围盒适配厚岩岛，在起始厅加双向梯井，从两层分别搜索可达门位。施工期延迟水和熔岩更新，释放后复核路线。原笼绑定口袋和坐标，六类原箱与可拆金属共用分级账本。主世界分流取决于已启用的候选，固定门不占自然抽选。

[地下矿井](work/l13/MINING.md)在第七批复用厚岩包覆和分级首开。按真实原片轨道分步检查矿道、高差和离轨站位，复核通过后补一辆预装矿车。两种矿道轨和非气泡柱岩浆块注册为无物品、无掉落的专用方块，视觉使用原版模型。原轨、原料和两类原箱共用口袋账本，快照对矿车只读观察。没有修改原版轨道或玩家自建物品的掉落。

2026-12-23 [职业房、完整墓地和驻军](work/l13/FIELD_EDITION.md)通过独立目录选项 `grass_v1` 接入。新樱花门在配套小中型场景中固定生成一间职业房。WDA 草地岛按实测可放整墓的空地率抽选，怪物按地图与等级以安全站位、保留原怪和机制成本约束人数。职业及规则版本随选图写入 `Selection.FieldV1`，无此标记的旧选图不升级。新目录分流三处 WDA、五类沉浸工程职业房和 19 座 BiC 墓地。仅改新生成流程，旧存档不追补。

分级试验同时启用时，[附属物资](work/l13/FIELD_EDITION.md#b4-整栋预算)进入同一栋建筑的 GemLedger。职业房固定费用先于结构物资分配，两只工程木箱保留原表并在首开时结算。整墓按锁定原件汇总费用，放置通过后整笔记账。含附属物资的账本写版本 9，旧账本按原模式读。大型驻军使用实际拼片坐标和房间边界，生成报告逐区列出落位，与单实例快照共同供离线核验。 两座带伴生动物的墓地在三级以上另有分级入口，五级成对碎片共用一个顶级名额并另占一个成长名额。跨层唤醒需要近距离视线。单实例快照仅统计已加载的驻军。

[外部建筑战利品](work/l13/FORMAL_TIERS.md#external-v4)复用 B4 已签名的首次开箱账本。仅限有开发标记且启用分级包后新生成的分级地图。`InitialV1` 记录商队初始存货、四塔展示费和新版瞭望塔与船只的固定费用，原箱和展示共用总额及宝石分额。原样试验门、普通主世界容器和旧 WDA 记录不增加这项扣款。单实例快照可以[核对三次收支](work/l13/ACCEPTANCE_FIXTURES.md#sites-v1)。

[瞭望塔与三艘船](work/l13/FLEET.md)按选图身份复用原生生成器。两段船壳按刚性接点、子件和完整表组检查，岸边登船线只增设支撑。常驻先扣开局点数，原笼以实例和原位置识别。瞭望塔另管转化与侵染。第四批的 59 个原表箱位按实例共用整栋预算，旧门不补扣。

2026-12-22 [L12 隔离单人实测](PROGRESS.md#l12-field-20261222)验证了城市分区样本、据点保护与重载、同笼对照和跨层压力。夜间只见位置拒绝，未取得自然入场样本。多人共享、农场产量与服务器性能仍待验收。

[简中补译交付](work/integration/localization/HANDOFF.md#next-zh)按构建清单及模组指纹单独核验客户端资源。语言表包含神化固定精英名，沉浸工程手册走独立文本路径。隔离实例的 18 份资源均匹配。JEI 按键及工程师手册通过单人抽查，独立版本日志的正文仍为英文。[动画兼容工具](work/integration/client-repair/README.md)仅从本机原件生成可选资源包，与通用联动包分开。

2026-12-18 [可选 JEI 信息页](work/integration/jei/REPORT.md)及[简中补译](work/integration/localization/COVERAGE.md)通过联动包生成器交付。JEI 独立开关控制 14 项材料信息和 3 个按键译名。客户端脚本按模组预加载条件跳过，并检查事件组。默认指南共 35 页，指南发放标记 0.2.3 独立于联动包版本 0.2.2。[初期加工](work/integration/modules/progression.json)按四种工件任选一种检测，沿用原进度 ID。

B4 战利品模型复用[单表抽取](work/l13/loot-valuation/REPORT.md)、[整栋箱位](work/l13/loot-valuation/building/REPORT.md)和[外部箱条件](work/l13/external-loot-review/REPORT.md)。[城市星尘审计](work/l13/city-progression-review/REPORT.md)分开检查选表、实体事件、加工与进度发奖。[跨阶段预算](work/l13/loot-budget/REPORT.md)计算组命中率，[大型建筑分配](work/l13/loot-budget/large/REPORT.md)模拟共享额度、限件和拆解回收。[材料加工审计](work/l13/material-bypass-review/REPORT.md)核对两步内的加工途径，每项原料按设备替代方案取一次增值，燃料情景独立。[铁料对照](work/l13/loot-budget/iron/REPORT.md)复用同一批箱位，按整栋共享预算比较炼钢、回收和部分搜刮，空桶动态回收作为条件情景。[寂静装备箭](work/l13/loot-budget/gear-arrow/REPORT.md)区分部件装配、礼物选阶与标签直接生成。离线替代仅对后者试算，开发世界另有箭标签诊断。257 项基础字典、[首批补充估价](work/l13/loot-price-review/REPORT.md)及宫殿 13 项分开维护。[三座建筑装备审计](work/l13/loot-gear-review/REPORT.md)按原表、子表和追加池分开保留耐久及条件附魔，复用现有价格与标签情景，神化取顶层规则。[灾厄堡垒木桶估价](work/l13/loot-budget/fort/REPORT.md)限定来源和烟花数据。[附魔与词缀分配](work/l13/loot-budget/quality/REPORT.md)复用整栋分配器，在抽样时携带条目状态，按件取使用与回收的较高值，跨箱共享附魔书上限。[独立宝石](work/l13/loot-gem-review/REPORT.md)分开计算原箱、全局追加与展示框，按整栋顶层箱位试算填箱前增量，宝石与拆解回收择一估价。[词缀拆解](work/l13/loot-salvage-review/REPORT.md)核对耐久与回收去向。上述离线模型不直接改变游戏掉率。

[首开宝石试点](work/l13/loot-budget/first-open/REPORT.md)单独由隔离世界标记和测试包启用。只登记新建宫殿与强盗塔的已放置箱桶。按战利品上下文追踪神化追加的独立宝石，分槽前占额，成功入槽后记账。[整栋首开结算](work/l13/loot-budget/settlement/REPORT.md)另有独立测试包。按实放箱位权重预留，81 项费率与可核实的追加宝石共用总额。口袋维度独立保存 `expedition_gem_budget`，整栋账户启用 v2，旧宝石账户仍按原规则结算。主账本与正式箱不变。[双箱和自动化](work/l13/loot-access-review/REPORT.md)按实际首填的方块坐标分别结算，试点只从自身状态推算配对位置供诊断。

[B4 收尾与维护清单](work/l13/loot-budget/CLOSEOUT.md)汇总当前验收边界。绑定首领的原生物品批次和最终死亡分别持久化。整栋结算凭据阻断同箱签名重放。可选成长试验复用 27 个 WDA 目标与整栋余额，按实例首次合格结算累计共享进度，账本 v8 保留顺序与未确认写入。未改正式材料配方、金门原箱、正式候选池和自然入口。

[WDA 分级首开](work/l13/loot-budget/tiers/REPORT.md)在独立试验包中复用两图模式，另给 25 个建筑目录绑定 75 张表。扩展账户启用 v3，按已有规模或实际登记数确定额度，合计原物资、追加宝石及启用的科技补给。指定实例快照 `buildingLoot` 只读账本。旧两图费率、正式候选和世界配置不变。

[结构物资试验](work/l13/loot-budget/materials/REPORT.md)沿用 27 图首开与隔离开发标记，只读登记与分级结算二选一。结算组在模板展示实体进入世界前核对[已定价展示槽](work/l13/loot-budget/displays/REPORT.md)，按实际交付扣费，再为通过施工复核的可采方块扣账。箱表沿用同一栋的余额与稀有份额。[增补组](work/l13/loot-budget/recovery/REPORT.md)在旧展示组后按槽位与药效结算，蚀败之楼的独立红石灯供电块排在普通结构材料后。超额供电块换成无物品的神殿灯芯。未启用回收叠加包时，增补展示或供电记录写 v6。[漏斗](work/l13/loot-hopper-review/REPORT.md)只记录索引时仍在无表漏斗内的钻石，零扣款，旧实例不补记。[静态来源](work/l13/loot-static-sources-review/REPORT.md)和[替代审查](work/l13/loot-material-substitution-review/REPORT.md)只提供校验依据，模板计数不进入实际余额。[物品内容评估](work/l13/loot-budget/contents/REPORT.md)单独复算 44 种展示物、药效和预装库存，排除已定价的展示槽和载体本身。[机关本体审查](work/l13/loot-fixture-review/REPORT.md)按位置核对材料与机关，按实体索引或容器坐标及槽号关联内容。制作成本、可拆解产物和既有单价分别记录，离线审查本身不执行扣款。[大型建筑可拆材料审查](work/l13/loot-building-block-review/REPORT.md)逐片记录九类方块，区分工具条件、直接分解、除蜡刮除和机器加工。该清单不作为实放账本。

[大型建筑回收](work/l13/loot-budget/harvest/REPORT.md)以独立数据包叠加在一份结构试验包上。跟踪新 WDA 实例的成功写入并在通路完成后复核。15 种可回收方块共用结构余额，另 14 种只读。试用上限 15% 包含在原结构 30% 内。`HarvestPlacement` 分区执行，`HarvestReceipt` 留存位置与分配，叠加包账户写 v7，兼容旧账本，重载不改世界。`HarvestInspection` 仅定向快照抽查已加载的位置，`verify.cjs` 和 `batch.cjs` 核对账本与样本，不读取玩家背包。正式世界不自动启用。

[设备与双箱](work/l13/loot-budget/automation/REPORT.md)只在已启用试验的 WDA 施工范围内暂缓待填箱表、漏斗及标准物品接口的插入和提取。就绪后复用原生首次填充。单个物理半箱关联原表、种子、位置、同账本邻侧和玩家上下文。旧记录保持未知。`HopperTrace` 在定向快照中只抽查已加载的预装机关。

[外部单箱](work/l13/loot-budget/exterior/REPORT.md)和[建筑试验](work/l13/loot-budget/buildings/REPORT.md)共用独立 `ExteriorLedger`。有建筑的维度写 v2，兼容 v1 单箱。按宿主、顶层表、物理位置或运输矿车身份、种子及凭证匹配。管理员可按原版结构起点和拼片、城市楼体或同区块同层铁路登记。每箱预留总额及神化份额，按新入槽结算。仅在指定名单和上下文中追踪原装备改写、额外装备与宝石，调查保留原物，结算执行调整。仅限有开发标记的隔离世界，未自动开放，不改 WDA 预算或主存档版本。

[来源与搬运](work/l13/loot-budget/sources/REPORT.md)在同一填充上下文记录 Forge 全局修改前后净变化，按可选的 `Sources` 子项保存。只对已确认来源的三类城市财宝计算子表上限。保护原版玩家首取候选，按实际入槽复核。位置绑定的未开箱限制机械搬运，已登记矿车在原版三维度沿用原车账户。

[怪物房、工程师木箱与首开追加](work/l13/loot-budget/compat/REPORT.md)复用外部账本。主世界自然生成的怪物房可按同次放箱和中心笼的凭据归组，缺凭据时只保留逐箱方式。工程师住宅精确匹配木箱和箱表，可纳入村庄组。可选 `Menu` 回执核对入槽后到玩家开箱返回之间的同步变化。纯增加按剩余额度记账，混合、未定价或超额部分保留供复核，不回收玩家物品。

[自定义菜单与首开发奖](work/l13/loot-budget/delivery/REPORT.md)将同步核对扩展至 Forge `NetworkHooks`。按开箱事件绑定菜单对象和物理库存。接入方可在已登记的玩家首开事件内申请向原箱或本人主背包写入普通补给。可选 `Deliveries` 回执区分即时、延迟、预算、实际写入和中断。未知定时器和普通背包变动不推断来源，正式脚本没有启用该接口。

[处理器与中断恢复](work/l13/loot-budget/rescue/REPORT.md)按实际槽与原箱核对库存路径。外部结算组可将证实未入槽的个人首取原物留给本人。暂存单独占额，首次有暂存的维度升级为账本版本 3。领取时核验玩家持久收据。异常写入只核账，不重抽或自动重试。备份诊断只在测试工具中提供。

[满箱对照与多人领取](work/l13/loot-budget/rescue/OVERFLOW.md)把实际领取和临时背包放在同一套事务下。按玩家和凭据隔离，写入后逐格回读。新增机械动力分段、版本包装和沉浸工程区间、木箱界面核对，仍只允许沿可证明的菜单路径向原库存追加。临时对照摘要 `overflowProbe` 与真实箱位分开，不随存档保存。

[实际菜单与搬运核对](work/l13/loot-budget/delivery/OWNERSHIP.md)按开箱人、背包、当次菜单和物理映射复核延迟发奖。每笔记录阶段和失效原因，旧记录不补造证据。机械动力搬运对照仅观察同次开服首开的原箱，在装载和卸载前后按格比较，落地复查后与原账户核对，不随移动转移首开资格。

[自然建筑自动识别](work/l13/loot-budget/buildings/REPORT.md#automatic)是显式启动的隔离试验。按本批新转为完整区块时的来源证据，在服务端分批核对结构拼片、楼体、怪物房和原始运输矿车。签发后与手工登记复用同一套整栋预算、领取与恢复机制。[大型分段与续办](work/l13/loot-budget/buildings/REPORT.md#segmented)把未结束的生成证据和队列独立保存，重载后暂停，确认续办前核对原账本。已签发批次仍按原预留结算。小容量容器按实际格数接入。[跨卸载核验](work/l13/loot-budget/buildings/REPORT.md#detached)让已卸载的固定成员凭本批卸载和序列化证明参与一次整栋预留，现场至少保留一位成员。未签发证明不跨重启。[考古与非标准产出](work/l13/loot-budget/buildings/REPORT.md#native-awards)记录实际选择、实体生成结果或根表产物，单独估值。[到账核验与跨来源试验](work/l13/loot-budget/buildings/REPORT.md#receipts)跟踪原交付调用及拾取后的库存净增，按实际领取人归属。新增限额仅由独立命令启用，约束本批个人追加补给，不改原生奖励。新批次的签发凭据与个人决策随发现记录保存，续办前对照外部账本和已加载箱位。[掉落物记录](work/l13/loot-budget/buildings/REPORT.md#ground)在同服的三个原版维度追踪合堆、落地和库存净增。漏斗与漏斗矿车独立入账，不转嫁给玩家。[物流核验](work/l13/loot-budget/buildings/REPORT.md#freight)按同一个运输对象、库存净增和一次性漏斗收据跟踪机械动力直带、漏斗和沉浸工程的部分入库路径。新限额批次按[五档参数](work/l13/loot-budget/buildings/REPORT.md#calibration)共享个人余额，含 IV 或 V 档箱位的建筑先为待开成员保留可借额。[第四版隔离试验](work/l13/loot-budget/buildings/REPORT.md#changeover)允许高阶多箱建筑为首箱个人补给预支至多 1 点，计入个人额度。已签发批次沿用各自规则。机械动力换带按复制入队和原件离带两端核实，等件数加工单独跟踪产物与剩料，实收沿用原物估值。[机械锯与黄铜隧道](work/l13/loot-budget/buildings/REPORT.md#split)按每个产物分支的实收件数分摊原价，按批次和控制器存档凭据核对停带货物。[研磨与粉碎](work/l13/loot-budget/buildings/REPORT.md#machines)按实际出槽和收货区分分批及整堆加工。[搅拌盆与多来源结算](work/l13/loot-budget/buildings/REPORT.md#basin)核对实扣、实产和旧槽余值，按原始来源保留豁免。五类机器按各自暂存凭据续办。[同料合堆与混装漏斗](work/l13/loot-budget/buildings/REPORT.md#slot-flow)分开核验入槽、设备抽取、掉落实体和终点。只在原始实收环节计价，玩家实收才影响个人补给。[多箱分流与回带](work/l13/loot-budget/buildings/REPORT.md#relay-water)按箱记录实收范围，单张未混装收据可逐件转回传送带，保留原料成本与豁免。生存手持水桶、空盆制面团是首条可核验耗水和返桶的配方，净水成本按此情景为零。[中断恢复与岩浆成本](work/l13/loot-budget/buildings/REPORT.md#recovery-lava)核对原槽余量、区块卸载和回载实物，待入带缺件只记待查。三条石材配方按岩浆实耗独立记成本，主副产物按实际件数分摊，玩家投入不计入战利品。

[分送与供液恢复](work/l13/loot-budget/buildings/REPORT.md#pump-supply)在隔离调查中按接收容器保留部分交付数量，核对漏斗余量、机器在途物资及输入槽余液。机械泵只认实抽与实收，水和岩浆分别记账。同槽手倒和管道补量按比例分摊，返桶只记一次。真实双液运行与跨区块卸载顺序待合测。[液体来源与回收](work/l13/loot-budget/buildings/REPORT.md#liquid-loops)按最后注入设备识别沉浸工程供液，按独立记录核对焦炉固液产出、桶瓶回灌及分次加工。暂停调查可在选回前为原机器保存凭据，需明确续办才继续采样。容器周转和成本试算均不增加个人收益。其余流体见[原料成本试算](work/l13/loot-budget/buildings/REPORT.md#fluid-study)。尚待实机验证。正式世界未启用。

[外部箱实测补价](work/l13/loot-budget/exterior/REPORT.md#field-prices)共用逐箱和整栋词缀溢价，个人保护与报价独立。外部账本可选保存未计价物品的编号与件数，旧记录沿用原金额。桥接另有[可选 JEI 客户端兼容](work/integration/jei/REPORT.md#client-guard)，在索引依赖缺失时使用内置线性搜索，并避开神化动态镶嵌的无效静态预览。两处均已离线验证，未安装。

2026-12-21 仅隔离实例安装 `f753ca6` 桥接。[单人小测](PROGRESS.md#b4-runtime-20261221)已验证临时满箱、原版箱与沉浸工程木箱首开、提前关窗、机械活塞搬运及退回菜单后读档。临时脚本已停用。真人领取、跨玩家换窗和异常中断仍待验，正式实例与开关不变。

2026-12-15 [BiC 原笼兼容](work/l13/structure-spawn-compat/REPORT.md)仅由猎犬丘、瞭望塔和黑暗塔三扇隔离门的首次建造签发五处登记。独立维度账本 `expedition_bic_cages` v1 与方块令牌共同确认来源。只在原始游戏规则、光照和排除条件通过后适配四种怪的地理判断，保留 Forge 后续否决。拆除即撤销，旧塔不回填。主存档版本仍为 7。[猎犬丘](work/l13/EXTERNAL_STRUCTURES.md#hound-mound)保留三只常驻猎犬，原笼仅适配普通猎犬。砂岩回廊独立于原件，随地形预留并按区块放置，明暗对照和实际入场待验。

2026-12-15 [按笼观测](work/l13/EXTERNAL_STRUCTURES.md#cage-watch)接入现有隔离验收命令和审计快照。服务端只在手动开启的窗口内按实例和来源方块坐标汇总。原版与神化分别采集激活、尝试和重置，普通放置检查复用原调用，位置检查后以同刻同一实体对象关联实际加入。不改变刷怪规则、实体、存档格式或正式开关。运行时效果待合测。

2026-12-16 [外部建筑试点](work/l13/EXTERNAL_STRUCTURES.md)用独立来源标识 `BIC` 和 `APOTHEOSIS` 复用现有结构队列、口袋预留、首次放置和外围返回流程。平原马戏商队、猎犬丘、平原瞭望塔、平原黑暗塔与地狱南瓜共用模板指纹、原始注册名和实体位置核对。每扇验收门单独绑定结构、等级和布局，两种塔共用宝箱、木桶与刷怪笼检查，各自验证楼梯。[瞭望塔原件审查](work/l13/lookout-review/REPORT.md)追踪预置实体、守门骑士受击、腐烂僵尸转化与后代召唤，区分原笼地理适配、受管子体配额和最终入场。[黑暗塔原件审查](work/l13/dark-tower-review/REPORT.md)区分受击时点、换形归属、已加载仆从计数与独立实体掉落。黑暗塔首次放置时为常驻高阶唤骨者绑定独立遭遇，沿用转阶段和完成记录，受伤召唤按实例核对归属和额度。[神化四塔](work/l13/apo-tower-review/REPORT.md)通过独立验收门接入，每座塔都在自己的模板副本上调用原宝石处理器。方块分区块放置，通路通过后逐个挂框，四个框全部加入后再次核对身份、位置、朝向、支撑和物品。失败时仅清理本批尝试加入的实体并隔离实例。[单塔只读快照](work/l13/EXTERNAL_STRUCTURES.md#apo-observation)仅在指定验收实例时读取已加载结构索引、原件挂点与现场数据，未增加存档字段或常驻扫描。正式目录拒绝两类试点。[其他建筑迁移审查](work/l13/structure-review/REPORT.md)在桥接之外读取原件、比对结构链并核对实际调用。[马戏商队审查](work/l13/caravan-review/REPORT.md)把原始生成参数、模板生物、普通变体自然生成、死亡召唤与奖励分开核对，另查默认与增高口袋的昼夜条件。[地狱南瓜审查](work/l13/pumpkin-review/REPORT.md)覆盖玩家与机械手破坏、转化药剂改召领主、爵士阶段和原生结算。[领主原件审查](work/l13/pumpkin-lord-review/REPORT.md)单列阶段、召唤分流、范围效果、地形和掉落。爵士与领主共用祭坛，按各自分支核对后继实体。[建筑刷怪审查](work/l13/structure-spawn-review/REPORT.md)另查 Forge 与神化的刷怪笼执行流程、实际注册谓词、DD 群系和 BiC 条件。清单区分首次尝试和延迟重置候选。审查结论不会改变游戏配置。WDA、原生房间、自然入口与主世界结构生成策略保持原状。

[地狱南瓜验收门](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-altar)保留原件，单独扩大草地战斗场地。仅固定工程实例在 `PortalRecord` 内保存可选的 `PumpkinTrigger`。两个 BiC 回调共用同一处祭坛、触发分支和首个实体 UUID，移除前写入记录，服务器核实入场后才记为 `JOINED`。不靠进度或首次召唤推定击败，不改原生战利品。分支确认后由 `PumpkinChain` 在原生换形前登记四个后继角色，`PumpkinPhases` 验证同一口袋的父代、成员身份和服务端实际入列。两次换形各保留原阈值和后续回调。[仆从归属与限额](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-followers)由同一实例的 `PumpkinMinions` 记录，仅在六个原过程按真实父代接入。存档扩展可选的 `PumpkinTrigger.Minions`，旧档不收编既有实体。[位移与范围再生](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-isolation)复用这两份归属记录，分别在原生传送、受击选址和施加再生处校验，观测计数不入档。[船与魔壤保护](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-property)在原过程的删船、船咒和魔壤写入处分别核对，旧魔壤的定时破坏按位置隔离。[转阶段闪电与延迟爆炸](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-hazards)按实例和参与者隔离。闪电与携带者的 Forge 持久数据记录入口实例、口袋、根首领和自身 UUID。两类爆炸使用单次伤害来源传递归属，沿用原威力，关闭地形破坏。[最终结算](work/l13/EXTERNAL_STRUCTURES.md#pumpkin-finale)把原生死亡确认与头颅退场分开。既有阶段记录内可选保存已确认死亡的头颅 UUID，分支完成复用 `DefeatedBosses`。仅按身份移除对应战马和无头实体，不新增奖励。

[农场与墓碑审查](work/l13/farm-grave-review/REPORT.md)单独追踪模板实体、触发召唤、进度、固定容器和条件掉落。小农场留主世界，墓地随新版迁入口袋。`OverworldSpawnGuard` 限制自然敌怪，着火和掘土引发的 `MOB_SUMMONED` 需单独评估。

2026-12-15 整合 [简中补译](work/integration/localization/HANDOFF.md) 和[堡垒双翼站位](work/l13/ECOSYSTEM_EXTENSION.md#fort-sites)。联动源码 0.2.2 已启用可关闭的 `localization_zh_cn`。第三批汉化复核后，17 个命名空间参与语言校验，其中 14 份简中增量资源随 KubeJS 组装。35 条未确认会显示的译文只保留在源码中。安装资源依赖以 Forge 模组 ID 为准，资源路径沿用各自命名空间。修正范围和上游例外由[语言校验](work/integration/localization/COVERAGE.md)记录。堡垒试点仍限独立验收门，正式地牢池与自然入口保持关闭。未安装，未实机。

2026-12-15 [堡垒额外站位](work/l13/ECOSYSTEM_EXTENSION.md#fort-sites)已完成首轮离线验证。地牢条目可保存相对建筑锚点的分区脚位。首次生成时复用首发预算、原守军扣点、整组预检和按实际成员结算的流程。仅 `fort_sites_iv` 验收门使用，未改正式堡垒、余烬门或水域地图。未安装，待低频合测。

2026-12-15 [P3 特殊怪物兼容](work/l13/SPECIAL_MOB_COMPAT.md#p3-第三批)完成六组修正与离线验证。爆炸按区域过滤受损方块，[萤火](work/l13/firewell-review/REPORT.md)只在服务端按目标位置拦截受管口袋内的死亡写火，保留攻击点燃和死亡粒子。火井的熔岩流动和引燃另验。突变苦力怕保留雷击充能，最终爆炸后的退场凭据用于援军计分。战斗仆从每家最多四只，死亡奖励宠物另验主人。六扇工程门待合测，正式目录与开关未改，未安装。

2026-12-14 [P2 特殊怪物兼容](work/l13/SPECIAL_MOB_COMPAT.md#p2-第二批)已复核。夜魇追踪者与不安之魂按所在口袋抑制白昼退场。突变末影人保留母体绑定，每家最多四只临时分身。本体、化身、分身与强制抛高分别检查落点。四扇工程门待合测。正式目录未引用，未安装。

2026-12-14 [P1 特殊怪物兼容](work/l13/SPECIAL_MOB_COMPAT.md)已完成首版复核与离线修正。通过原生调用绑定母体，实例账本按家族保存子体、复活名额和结算凭据，配置及工程门共用准入与成本检查。两扇 III 级、四扇 IV 级固定门待合并验收。生产名册未引入这四种怪物，P2、P3 进度见上。

2026-12-14 [三图投放修复](PROGRESS.md#large-fix-20261214)已离线通过。按真实房间或楼层分区，收容所先确定门位，塔楼按连接配对。首发队序可随条目保存，结算按实际落位编号回算。等待合并小测。[特殊怪物兼容](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#special-mob-compat)进度见上。

2026-12-14 [三大地图怪物投放](PROGRESS.md#large-three-20261214)接续生态批次：感染神殿四层分区（蜘蛛/洞穴蜘蛛机动补充）、瘟疫收容所从已拼装房间派生分区（近距压力）和荆棘塔分层驻守（远程权重提高）均接入分档预算、有限援军与机制计费，新增六扇验收门。八张图共 19 个预算档、2,000 种子扫描全部预算内。正式池和自然入口仍关闭，新版未安装。见[设计](work/l13/ECOSYSTEM_EXTENSION.md)、[回执](work/l13/audit/large-three-budget-build.json)与[合测安排](NEXT_TASK.md)。

2026-12-14 [地牢生态与预算调校](work/l13/ECOSYSTEM_EXTENSION.md)覆盖五图十三个首发预算档。遗骸和宫殿按原建筑的局部坐标分三、四组安排首发，先预留人数费用再抽机制。补刷名册在加载时按门型、地图与等级解析，守卫、观测和人口快照共用结果。等级限制怪物池，地图大小提供额外点数。IV/V 先留出至多一波和两波援军费用，五级首发优先唯一首领。预留和首发配置随选图保存，击败进度按实例持久化。正式池和自然入口仍关闭，新版未安装。见[离线验证](PROGRESS.md#ecosystem-extension-20261214)与[合测安排](NEXT_TASK.md)。

2026-12-14 [共生与适应](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics)完成离线修复和客户端开发。共生每对 6 点，双方各占一个名额。Forge 伤害事件结束后复核分摊，搭档拒收时保留原目标伤害。适应首击按注册键及标签开始积累，六类独立衰减。守护与共生强制互斥。可选通道 `combat_cues_v2` 同步有效搭档及最高两类抗性，客户端绘制双环、断环、晶体与分摊方向。两扇固定营地门仅供隔离验收，生产目录未投放。未安装、未启动。见[本轮构建回执](work/l13/audit/symbiosis-feedback-build.json)。

2026-12-14 [首次生成显示与铺岛优化](work/l13/WDA_RUNTIME_BATCH1.md#loading-20261214)将 WDA 的列和区块、原生口袋的区块计数交给 `BuildProgress`。服务端按入口向附近玩家发送进度，客户端绘制门框刻度、近距离简条及星芒。金门沿用同步生成。完成信号在出口和保存验证之后发送。固体铺岛按列复用材质判定，服务器平稳且有余量时追加工作。无存档格式或正式开关变更。

2026-12-14 [战斗机制](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics)扩展守护至半径 10 格、同队最多三人，第三人从小队预算另付 1 点。服务端伤害与客户端连线使用同一距离，跟随优先保护更多队友。护甲沿用对半分摊，耗尽护甲的有效一击不扣生命。已有实例沿用保存的阵容和绑定，无需改写存档。`421b4ba` 的单人小测已收尾。隔离实例已安装 `9949769`，尚未启动新版。后续按[集中验收安排](NEXT_TASK.md)合并手测，开发可继续。

2026-12-13 [战斗提示](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#combat-feedback)由服务端把 `MechanicView` 转成精简状态，向 32 格内的追踪玩家按变化发送。客户端独立绘制徽记、短标签、守护连线和破甲动画。不改变预算与存档，不强制全局发光。详见[离线验证](PROGRESS.md#combat-cues-20261213)，尚未安装或实测。

2026-12-13 [守护跟随与状态接口](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#combat-feedback)修订。`GuardFollowPlan` 按服务器时间决策，`GuardFollowGoal` 调用原生寻路。两人已受护时停止追赶，否则优先尝试共同站位。已保存的受护关系可分批恢复。`MechanicView` 与实际减伤共用距离和绑定判定。新增[双目标修道院门](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#mechanic-gates)。[验证范围](PROGRESS.md#guardian-follow-20261213)限离线，未更新实例。正式开关关闭。

2026-12-13 [地牢战斗机制](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics)已接入选队、WDA 实放、存档及 Forge 伤害事件。按站位、名额和距离结算，只在同实例同批队友间建立守护。预置威胁、角色、机制共用预算，计划与实放分开记账。隔离实例版本 `a635386` 已完成[四门单人对照](PROGRESS.md#mechanic-field-20261213)，生产预算、玩家受击和多人仍待验。

2026-12-13 [两图生产预算](work/l13/FORMAL_TIERS.md#production-costs)支持配置预置敌人成本和优先角色。WDA 分配前复核选定等级，旧首领按所属实例的已保存名册结算。受控召唤分开记录放行、最终入场与失败结果。已补[五扇配置验收门](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#budget-gates)。

2026-12-13 [WDA 首次生成优化](work/l13/WDA_RUNTIME_BATCH1.md#pacing-20261213)按每刻可用时间追加同阶段工作，滚动预取最多三个固体地形区块，写世界仍由服务器主线程负责。包含该优化的桥接已用于[四门小测](PROGRESS.md#mechanic-field-20261213)，相同条件的前后性能对照待做。

2026-12-13 [地牢怪物生态复审](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md)已分开管理首次预算、自然补刷、受控召唤与最终击败。角色和实体独立抽取，补刷按实际群系权重校正。余烬、回响继承单类上限。BiC 1.7.5 的 13 个候选中 7 个可配置，6 个暂缓新生成。首领身份随实体保存，完成集合沿用原格式。固定营地已完成[单人合测](work/l13/DUNGEON_MONSTER_ECOSYSTEM.md#field-20261213)，覆盖二级补刷和照明、四级精英及五级首领转阶段、重入和重载。共享召唤上限与多人待验。后续 e389b5b 已为商人营地和修道院写入角色预算，尚未实机验证。正式池与自然入口关闭。

2026-12-12 单人隔离合测已收尾。修复 Forge 观测监听器冲突后，旧档加载、自然刷怪与口袋观测、正常退档和重进均完成。下界与末地外岛的固定验收门可返回来源维度，schema 6 升级到 7 后旧记录保留。见[跨维度实测](work/l13/CROSS_DIMENSION_ENTRIES.md#field-20261212)与[刷怪样本](work/l13/DIMENSION_SPAWN_OBSERVATION.md#field-20261212)。

[三维度入口](work/l13/FORMAL_TIERS.md)已接入余烬、回响两种 DD 门、独立候选池、四态模型、粒子及音效。[猩红门预兆](ROADMAP.md)只在主世界由玩家开门时广播。已随桥接安装到隔离实例，专属门和预兆本轮未测。正式候选池与自然入口仍关闭。首次加入专属门记录后才启用 [schema 8](work/l13/CROSS_DIMENSION_ENTRIES.md#exclusive-doors)，未加入时仍写 schema 7。

2026-12-12 下界与末地自然刷怪审查已修订。[审查工具与证据](work/l13/NETHER_END_SPAWN_REVIEW.md)分列抽取前静态权重、BiC 空间相容子集和既有实测。保留全群系注入，后续先按维度采集拒绝与成功入场证据。没有修改玩法，正式候选池与自然入口保持关闭。

2026-12-11 首批五级口袋补刷名册已安装到单人隔离实例。二级营地僵尸自然入场通过，下界诡异森林和末地外岛已完成首轮采样。每级权重、并发上限与逐图调节仍待设计。正式候选池与自然入口关闭。参见[名册设计](work/l13/FORMAL_TIERS.md)和[本轮实测结果](work/l13/OVERWORLD_SPAWN_GUARD.md#roster-field-batch)。

2026-12-11 三门隔离小测已收尾，逐案例结果见 [B1 实测记录](work/l13/WDA_RUNTIME_BATCH1.md)。新方向为主世界原版敌怪、扩展口袋建筑来源和简中补译，范围见 [路线图](ROADMAP.md)。

2026-12-11 主世界环境刷怪守卫静态交付（本批，代码端）：`OverworldSpawnPolicy` + `OverworldSpawnGuard` 落地——主世界 NATURAL 环境刷怪只出原版敌怪，非原版敌对怪（BiC 全群系注入、突变怪等）在 `MobSpawnEvent.PositionCheck` 被拒；结构内置/刷怪笼/袭击/转化/命令等非环境路径、友好 NPC/动物/已有实体、探索口袋（继续分级池）与 lostcity（L12 后置）均不受影响。来源盘点归档：BiC 44 个 add_spawns（41 forge:any）+ 27 份结构 NBT（12 刷怪笼、32 预置实体）+ 无夜间 tick 直接生成证据；MM 程序化注入；神化强化与结构内置怪单列观察项。全量 524 项测试通过（原 515 + 本批 9）。JAR 916099 字节，SHA-256 e3107eeed243dbb3a560f85ca622589b6bd35c911b399fbe91dc1b87f7bef50d。未安装、未实机；同一晚主世界+探索口袋隔离对照步骤见 [OVERWORLD_SPAWN_GUARD.md](work/l13/OVERWORLD_SPAWN_GUARD.md)。正式候选池与自然入口关闭。

2026-12-11 口袋补刷诊断按探索实例、实体类型和观察时段，记录原版自然刷怪器选中候选、放置判定和最终写入结果。二级营地的苦力怕拒绝与允许两组已在同一单人隔离实例通过。正式池与自然入口继续关闭。三维度入口设计见 [FORMAL_TIERS.md](work/l13/FORMAL_TIERS.md)，证据见[刷怪实测记录](work/l13/OVERWORLD_SPAWN_GUARD.md)。

2026-12-04 B3 预算对照门 camp_budget 就绪（点数预算样例，生产数值仍待验）；两个试点图刷怪笼威胁静态核对为 0；camp_iii / monastery_ii / camp_budget 三个新案例待合并小测。正式候选池与自然入口关闭。

2026-12-04 B3 点数预算与候选池机制落地（`encounter_budget` 角色池/成本/权重/上限/折减/少刷，生产数值待样例验证）；替代白名单 {zombie, skeleton}；camp_iii / monastery_ii 对照门就绪；替代怪来源与神化叠加已归档。正式候选池与自然入口关闭。

2026-12-04 B3 小批扩展：商人营地 III 级混合替代名册（僵尸+骷髅，远程/小队配合），修道院 II 级复用已验证僵尸替代规则；替代白名单扩展为 {zombie, skeleton}；camp_iii / monastery_ii 固定对照门就绪；模板实体/刷怪笼/自然补刷来源与神化叠加已归档。正式候选池与自然入口关闭。

2026-12-04 敌对替代生成优先使用模板原站位。站位不安全时，按固定顺序在各轴 ±2 格内寻找稳固落脚点，整批检查通过后才生成。

2026-12-02：营地替代生成使用原生世界碰撞查询，整个怪物身体须位于预留空间内。

2026-11-29 敌对替代样例加固（本批，按用户复核）：替代类型审核门前移到目录加载（白名单首版仅僵尸，未审核 ID 配置期拒绝，生成期保留防御校验）；替代生成改为整组落点预检（边界/脚下支撑/两格空气/流体/实际碰撞体/替代实体重叠，全部通过才写世界，中途失败回滚已放出替代怪并记录原因，不安全站位确定性隔离）；新增 `camp_i`/`camp_ii` I/II 固定对照门，铆定生产候选条目与同一结构种子 20261104，验收命令与成功条件写入 B1 小测文档。全量 496 项测试通过、0 失败 0 错误，编译与打包成功。JAR 902132 字节，SHA-256 dc45581d2cf45bcacffda5db2f5f2176fe6cddf07017f7167ad75bda6608abf2。未安装未实机，正式池与自然入口关闭。回执 [hostile-replacement-hardening-build.json](work/l13/audit/hostile-replacement-hardening-build.json)，批次说明见 [FORMAL_TIERS.md](work/l13/FORMAL_TIERS.md)，对照步骤见 [B1 小测](work/l13/WDA_RUNTIME_BATCH1.md)。

2026-11-29 商人营地敌对替代样例静态交付（本批）：`hostile_replace` 令牌与 `encounter_replacements` 名册落地——商人营地 II 级在原友好/中立 NPC 位置 1:1 生成持久僵尸（近战基线），III～V 仍只过滤不替代，I 级保留原 NPC。替代位置为被过滤模板实体原位（模板自证可站立），生成前核对两格空气与无流体；每位置用种子⊕坐标确定选怪与朝向，重进/重载不重抽；替代只在首次生成执行，重进不重复生成。配置校验：令牌必须与同层 hostile_only 成对且有名册，名册实体已注册且必须是 Mob。新增 EncounterPolicyTest 5 项（原 4 项过滤表保留），持久化与基线测试更新；全量 494 项通过、0 失败 0 错误，编译与打包成功。JAR 899504 字节，SHA-256 1f564d250d8359341d0c03c160ba940bde34ec63a202636adc1e347eff073f86。未安装未实机。回执 [hostile-replacement-example-build.json](work/l13/audit/hostile-replacement-example-build.json)，批次说明见 [FORMAL_TIERS.md](work/l13/FORMAL_TIERS.md)。

2026-11-29 用户恢复隔离实验，条件成熟可提出合并测试，无需等待另一次总开关授权。当前收尾：正式配置 31 条（29 WDA + 2 原生：chain_t、cage_monolithless），重算档内均权且精确保持各级 S/M/L/X 概率，目录测试校验两个提供者。20 项定向测试、编译及打包通过。JAR SHA-256 2A79C9C5AF302204E4C9375952B9B98AC0BB8392AFC8CD17E89D18CEA43FD9D2，未安装未实机，正式池和自然入口关闭。四图当前只过滤 NPC，敌对替代已实现商人营地样例（见上条），其余图与等级待扩展。

2026-11-29 首版五级权重基线落地（本批）：Codex 定案的档概率（I～V 的 S/M/L/X）按档内地图均分换算正整数权重，写入 29 座可交付地图的正式候选条目；竹门 `unstable_tier_weights [15,25,30,20,10]` 入 settings；正式池与自然入口保持关闭。10 座待验地图（空中/舰船/地下/keep_kayra）留候选清单。敌对替代名册基线沿用保守清单并挂接四座 NPC 建筑（II～V hostile_only），涉及通关/机关的 NPC 例外暂无（四图通路均为方块机关，见 FORMAL_TIERS.md）。FormalTierBaselineTest 以强制 enabled 构造逐图逐级校验并断言档概率精确比例；全量 489 项测试通过，编译与打包成功。JAR 895509 字节，SHA-256 2d877192fd7fa46200a2e12ba4b14dd21f6470afbe224bd698bf50cbdc0fa1ea。同日孤儿口袋对账收成纯只读（移除 release 分支，孤儿保持注册不被重新分配）；钢织星线模块复核通过并启用（贴图 16×16 非空白、双配方/钢板标签/Silent Gear cord+binding 核实，集成包 0.2.2 重建 78 文件，9 项静态检查通过）。未安装未实机。回执 [formal-tier-baseline-build.json](work/l13/audit/formal-tier-baseline-build.json)，基线细节见 [FORMAL_TIERS.md](work/l13/FORMAL_TIERS.md)。

2026-11-29 崩溃窗口孤儿口袋对账与爆炸边界跨越修复静态交付：新增 OrphanPocketLedger 纯分类（被账本引用的口袋永不判孤儿）、DD 目录扫描与管理员命令 `/expedition admin pockets`（只读列表），审计快照新增 orphanPockets 字段。同日按用户决定收成纯只读：移除 release 分支，孤儿口袋保持注册，DD 网格不会重新分配这些位置。同时修复怪物爆炸边界跨越：中心在袋外时逐块剥除袋内受影响方块（岛缘/岛下引爆场景），玩家与无主 TNT 不受影响。新增 11 项测试，全量 485 项通过，编译与打包成功。JAR 884640 字节，SHA-256 c9fa76ce65bd1df46bffb92327530425cbcb90924d90be49db8883b206918abc。未安装未实机。回执 [orphan-pocket-ledger-build.json](work/l13/audit/orphan-pocket-ledger-build.json)，旁路审查见 [环境保护旁路审查](work/l13/ENVIRONMENT_DESTRUCTION_REVIEW.md)。

2026-11-29 环境保护复核：允许无主红石 TNT 和玩家归属 TNT 按原版破坏普通方块，怪物归属 TNT 保持拦截，关键设备仍受专用保护。环境保护及补刷相关 24 项定向测试通过，编译和打包成功。未安装、待合并实测。

2026-11-29 自然补刷守卫复核：respawn_roster 仅过滤明确列出的口袋等级或边狱，缺省维持原行为，显式空名单禁止该范围自然补刷。加载时拒绝未知实体；口袋需匹配当前实例的原生口袋编号与边界，金门与无归属空间不套用等级名单。仅过滤 NATURAL 已有候选，不新增刷怪条目。边狱保留 monolith 的候选配置待实际配置与验收。20 项定向测试、编译及打包通过。JAR SHA-256 0B0157ACF9694325BF450FF4220083C6658EF2D3BD08BB897C69B5D3768E115E，未安装未实机。

2026-11-29 新玩法方向：地牢内外生成宝箱统一按获取难度、奖励强度与稀有度平衡，纳入 B4。现阶段为设计，见 [宝箱奖励方案](work/l13/FORMAL_TIERS.md#2026-11-29-正式方向全整合包宝箱奖励平衡)。

2026-11-29 怪物环境破坏保护静态交付：桥接探索实例（带 PocketIdentity 的口袋）内，非玩家来源的怪物破坏三层拦截——EntityMobGriefingEvent 拒绝（末影人搬运、苦力怕破坏、凋灵等 getMobGriefingEvent 消费）、ExplosionEvent.Detonate 清空非玩家归属爆炸的方块破坏（保留实体伤害与击退）、LivingDestroyBlockEvent 取消非玩家实体破坏（凋灵/末影龙/僵尸拆门及模组等价物）。玩家与玩家点燃的 TNT 不受影响；无主 TNT 保持原版行为（玩家红石设备不受影响）。受保护位置流体旁路收口：FillBucketEvent 拦桶装、FluidPickupGuardMixin 让 FluidUtil.tryPickUpFluid 直接失败，堵住“写被拒但物品照发”的复制路径。新增 9 项测试（决策表+契约），全量 466 项通过，编译与打包成功。JAR 865699 字节，SHA-256 570270E8E57CE3B99EA158DE8CA5C3589EDEB4A2878F3442D388BD1BB85E0E49。未安装未实机。同日完成 classic 三份定义内容级审查（simple_small_t/small_maze/transfer_tunnel 自有模板与生成器实际指向的模板完全不同且从未被任何生成器引用），维持不启用，定义策略仍 107/125。回执 [environment-protection-build.json](work/l13/audit/environment-protection-build.json)，审查证据 [classic-pointer-review.json](work/l13/audit/classic-pointer-review.json)。

2026-11-28 B3 补丁：启用的候选目录拒绝空池，关闭状态仍支持空目录。模板骑乘组先确定全部保留成员，再剔除其余实体；敌对替代名册与实机骑乘验证仍待处理。37 项定向测试、Gradle 编译和打包通过。JAR SHA-256 65300C09375D60C47CEC29DBB4C5FC98F8288C3CBBA30455D7E1898093F00578。未安装。

2026-11-28 成就数据纠错：中期单个事件同时检查稳定织物及暗金属锭；后期五条成就条件分别必需，可累计。初期加工及后期固定奖励分别用两个必出池。v0.2.2 重建 74 文件，9 项静态检查及 4 项生成数据定向核对通过。未安装未实机。

2026-11-28 机关回归修正：重型机关档案保存实际组件原点，运行时转换活塞底座坐标；旧记录缺原点仍可读取但不授予重型机关运动许可。removeBlock 只为通过现有位置、时限和原版活塞调用来源校验的写入放行。35 项定向测试通过，含非零偏移回归，Gradle 编译与打包成功。JAR SHA-256 744C4EE5FD5F02735B71C1914749206F3AAD9BD4D13BF2AE05BD2859A69196F9。未安装，实际活塞回缩和跨重载留待小测。

2026-11-28 恢复审查：管理操作限权限 4；仅已确认分配前三次失败可管理员重试；分配不明继续隔离。重新指派前核对并保存旧原生口袋，WDA 清单按实例和口袋编号分别保存。14 项定向测试通过，含中断且无目的地的回归；编译与打包成功，JAR 指纹 E1500FE5A31E0B1FFF65032D7ECA49ADBE2890EBDB89C65ED502C6B30A3B2C65。新产物未安装，恢复命令与旧空间保留仍待实机。

2026-11-28 交接：本轮 B1 单人小测收尾，暂无需玩家继续操作。商人营地 READY、进出、标记石头返回后重进保留、新旧门立即回头返回均已确认。后续批次再验证完整重启、多人、其他 WDA 地图及 labfinal/Create/裂隙保护。完整发布验收仍待完成。

2026-11-28 B1 补验：用户确认新橡木营地放置的标记石头在返回后重进仍保留；旧深色原生门和新橡木营地门均可在抵达后立即回头返回。此为单人重进与主动返回通过，未验证完整重启或多人。

2026-11-28 B1 小测部分通过：修复版成功启动并进入测试世界。用户确认 II 级橡木验收门 oak_camp 可进入及返回；深色橡木门为独立 dark_oak_exits 案例。商人营地报告 READY，45 个规划片段，90/90 放置及索引区块，诊断总耗时约 53.7 秒。建筑逐处完整性、标记块重进、旧深色门立即回头、机关及多人仍待验收。

2026-11-28 玩法决定：所有可交付地图可在五级探索门中抽到，各级保留非零候选权重；高难度提高大型地图的相对权重，并调整同图内部遭遇、陷阱和奖励。商人营地等含友好／中立 NPC 的地图通常仅在 I 级樱花木门保留该类 NPC，其他等级默认改用仅含敌对怪物的遭遇池。区分首次生成实体、刷怪笼和后续补刷，保留关键机关与已生成实例；具体名册、例外及权重待定。当前为计划，未实施。

2026-11-28 启动回归：B1 初次启动在 Create EntityMixin 准备时报告 Entity 提前加载。桥接可选 Create 检查改为只查找类资源。3 项定向测试、编译及 reobfJar 通过。修复 JAR 已备份替换至隔离实例并校验 F78DEFD5BE53E5B4E436C519A8179048FAC9556CB53536D717DB033B3E3FA53B，重启待验，营地与回头返回尚未测试。

Codex 与 DS 共用仓库接力。[跨模组固有属性统合](CROSS_MOD_PROPERTIES.md) 为后续设计研究，当前处于评审阶段。

2026-11-28 保护系统静默移除拦截静态交付（本批）：`Level.removeBlock` 拦截受保护位置，剩余旁路审查记录在案；全量 432 项测试通过。未安装、未实机。

2026-11-28 重型机关房机械档案静态交付（本批）：两间重型机关房获得机械档案、受信任运动与桥接生成器定义，定义策略 107/125，全量 431 项测试通过。未安装、未实机。见 [重型机关房](work/l13/HEAVY_MACHINE_ROOMS.md)。

2026-11-28 失败门恢复静态交付（本批）：分配前失败限次重试、分配后/中断隔离、管理员恢复命令；新增 13 项测试，全量 425 项通过。未安装、未实机。正式五级池与 NPC 难度规则设计提案已归档待用户定案。见 [失败门恢复](work/l13/FAILED_GATE_RECOVERY.md) 与 [五级池提案](work/l13/FORMAL_TIERS.md)。

2026-11-27 本地纠错：续修活塞直接写入来源校验、Create 拆卸失败时取消、DD 裂隙 setData/copyFrom/handleTargetGone 三条直接改写路径。保留启动时原生存档反序列化。34 项定向测试通过，Gradle 编译及 reobfJar 成功。机关跨重载及实际 Mixin 行为待隔离验收，测试仍暂缓。修正留在工作树，原暂存保留。

2026-11-24 当前状态：用户暂缓本次 B1 实机测试。2026-11-23 已授权更新并校验隔离实例桥接，未取得本轮运行验收结果；正式实例未改，正式候选与自然入口仍关闭。等待用户明确恢复测试，不自动启动游戏、重复安装或安排新的零散小测。后续尽量合并相关模块，关键阻断再单独提出。

更新：2026-11-24。仓库：https://github.com/Photochemically/mozu 。当前阶段：首轮小测问题已分派至[后续工作包](work/l13/FOLLOW_UP.md)，按完整生成、兼容边界、正式分级/战斗、成长奖励、完整验收推进。难度与体验反馈随相关模块处理，阻断问题仍优先解决。实验室自身机关运动和模组搬运整笔操作仍待处理，L12 尚未实施。本仓库保存源码、配置、设计决策和验证证据，不是可以直接放进 mods 的完整整合包。

## 接力入口

本批为 WDA 队列加入阶段计数、聚合耗时、快照中的活动进度和自动终态报告，区分内容放置与真正 READY；报告写入失败不回退游戏状态，不改生成/传送/重建规则。28 项定向测试及编译/重混淆通过，另保留 362 项旧结果，共 390 项，不是本轮全量运行。格式仍为 6。下一次以 oak_camp 验实际完整生成、岛屿、进出与重进，顺带 SM-01；暂不做大城堡或多人。最新产物已安装到隔离实例，运行验收暂缓。

前批[局部设备保护](work/l13/LOCAL_DEVICE_PROTECTION.md)已单人观察到直接防拆和金门正常关闭，未验收完整间接修改路径。原生定义现为 107/125 静态通过、18 份缺口；`labfinal` 已由验证过的局部机械档案替代整房间禁建（本批静态交付，实机运动未验收），两间重型机关房已交付机械档案与桥接生成器定义（静态，未实机）；Create 等搬运兼容仍未完成；正式开关未打开。

依次阅读 [当前进度](PROGRESS.md)、[下一任务](NEXT_TASK.md)、[依赖还原](DEPENDENCIES.md)；开发约定见 [AGENTS.md](AGENTS.md)。原有 README 和初始提交保留。

2026-11-20 验收约定：由开发会话在适当节点主动提出范围明确的小批运行测试，提前准备步骤、成功条件与结果收集，阶段性回答具体问题。每轮结束将真实结果、发现的问题、必要修改及下一步同步到仓库并核对远程；仍保留最终完整验收。首轮单人小测已完成，自动化游戏工具尚未安装。

| 内容 | 权威位置 |
| --- | --- |
| 模块化 KubeJS、配方、材料、城市补给、贴图 | `work/integration/`；修改 `modules/` 和 `assets/`，由 `build.cjs` 生成 |
| Forge 桥接源码、资源、逻辑测试 | `work/l13/bridge/` |
| L13 门配方脚本 | `work/l13/pack/kubejs/server_scripts/expedition_l13_doors.js`（尚未部署） |
| 玩法细则与待办 | [L12-L13待办与决策清单](outputs/L12-L13待办与决策清单.md) |
| 总体设计与批次 | [开发计划](outputs/维度门-WDA口袋地牢整合-开发计划.md)、[批次总览](outputs/开发批次与进度总览.md) |
| 技术设计、历史实现记录 | `work/l13/*.md`，其中 `DEV_NOTES.md` 按历史追加 |
| 静态审查证据、版本与构建回执 | `work/l13/audit/`；历史失败记录不是最新结果，最新入口为 `build-summary.json` |
| 阶段性及最终实机验收 | 小批测试流程见 [开发约定](AGENTS.md)；[验收方案](outputs/L12-L13集中验收方案.md)、[开发验收夹具](work/l13/ACCEPTANCE_FIXTURES.md) |
| 终局材料方向 | [水中合成设计](outputs/终局目标-水中合成设计.md) |
| 跨侧工艺与成就（成就表、工艺样例） | [静态设计](work/l13/CROSS_MOD_ACHIEVEMENT_DESIGN.md)，统合总纲见 [CROSS_MOD_PROPERTIES.md](CROSS_MOD_PROPERTIES.md) |

`work/build-integration.cjs`、`integration-model.json`、`install-integration.ps1` 和 `prepare-stage2-source.cjs` 是第一阶段/迁移历史，不能代替现行模块化源码。`work/install-stage2.ps1` 是本地升级工具，执行前必须审查目标与版本。下载源码、反编译输出、原始模组资源和发布包可重新生成，未随仓库上传。

## 当前版本与架构

Minecraft 1.20.1、Forge 47.4.10、Java 17、Gradle 8.8、ForgeGradle 6.0.54。核心模组为 Dimensional Doors 5.4.4、WDA 2.1.58、KubeJS 2001.6.5-build.26、Architectury 9.2.14。完整既有模组版本/指纹见 `work/mod-audit/manifest.json`；WDA 等后加入目标见 `work/l13/audit/target-versions.json`，两个清单需要合看。

原环境联动脚本为 **0.2.1**，隔离实例的 65 个联动文件此前已核对。桥接同名版本 **0.3.0-dev** 有多次构建。按交接记录，隔离实例上次安装的是 `8c21d40`，本轮构建仅离线验证。正式候选池和自然入口开关保持关闭。桥接负责空间分配、原生和 WDA 生成、入口、返回及存档。KubeJS 和数据包负责配方与可配置内容。配置格式 schema 1。实例存档通常写 **7**，使用专属门后写 **8**，保留 1～6 旧档读取路径。仅在来源明确为主世界时补全旧版缺失的返回维度。

[L13 传送与恢复](work/l13/FAILED_GATE_RECOVERY.md#journal)以玩家、实例和方向复用抽取结果。玩家索引、成功写入标记、待离场人数和账本加载标识均不进入存档。普通保存与传送检查点统一原子替换。房间生成中断仍保留现场，特殊门仅在全员安全离开且原入口归属可证时续办拆除。[快照对照](work/l13/STATE_AUDIT.md#compare)核对原生房内连接和返回出口，楼顶门与普通入口共用同一门体检查。

机械巢穴的 void/start_deck 使用实际原桥接口专门选址；桥段几何随完整建筑平移，固定到达点沿用既有存储。详见 [桥侧入口](work/l13/MECHANICAL_BRIDGE_ENTRY.md)。小飞艇新增 dry/start_ladder 专用模式：依据实际最低梯子推导地面，保留完整梯链及两半船体，施工后检查原路线；固定到达点及旧快照兼容沿用原位置字段，见 [梯脚入口](work/l13/SMALL_BLIMP_ENTRY.md)。蘑菇矿井新增start_mine干地模式：核对完整八件主体，地基止于主体下方，按真实方块验证地面至原平台的步行路线；详见 [蘑菇矿井入口](work/l13/MUSHROOM_MINE_ENTRY.md)。灼热矿井新增rock/start_well：保留原井与四件大厅、原熔岩和下坠危险，地面降至原井口高度，入口设在井沿外；施工阶段暂存本实例水与熔岩tick，原图与入口检查完成后按预算释放。详见 [灼热矿井井沿入口](work/l13/SCORCHED_WELL_ENTRY.md)。typhon 使用 water/shore_dive，保留海床原高度和三个稀疏组件。玩家在干岸抵达，经水柱潜到原建筑外侧。水深与 1～4 处岸边出口随实例保存。详见 [typhon 海床与干岸入口](work/l13/TYPHON_DIVE_ENTRY.md)。

灯塔根据原生生成高度推导施工地面，保留岛缘到原台阶和底层梯脚的路线，沿用现有出口和存档格式。详见[灯塔入口](work/l13/LIGHTHOUSE_ENTRY.md)。风车沿用原地表，按实际田地分布检查岛缘出口到两侧石阶的路线。详见[掠夺者风车入口](work/l13/WINDMILL_ENTRY.md)。商人营地沿用原地表，施工后逐顶核对帐篷和中央地图箱的可达性。详见[商人营地入口](work/l13/MERCHANT_CAMP_ENTRY.md)。掠夺者营地沿原土径检查帐篷与火圈外围，保留原信号营火和敌人装备。详见[掠夺者营地入口](work/l13/ILLAGER_CAMP_ENTRY.md)。草原小屋按完好与废墟两种原门道检查，蘑菇小屋沿原云杉台阶进入底层。详见[两座小屋入口](work/l13/GROUND_HOUSE_ENTRIES.md)。浴场从原基座旁搭脚手架到选中的西侧或东侧门廊，保留池水和屋顶战利品。详见[浴场入口](work/l13/BATHHOUSE_ENTRY.md)。渔屋按水深和栈道配置从两条原码头通道进屋。详见[渔屋岸线](work/l13/FISHING_HUT_ENTRY.md)。许愿井按实际起始池核对原效果，经地面和原坡上到井沿。详见[许愿井入口](work/l13/WISHING_WELL_ENTRY.md)。巨型蘑菇核对红色四件与双生八件主体，沿原菌柄开始攀爬，并检查原宝箱与骷髅刷怪件。详见[巨型蘑菇入口](work/l13/GIANT_MUSHROOM_ENTRY.md)。丛林树屋根据主体／根部首件推导地面，经原树干和持久树叶到第一层木平台，并核对 11 个原实体附件。详见[丛林树屋入口](work/l13/TREE_HOUSE_ENTRY.md)。废弃神庙保留原贴地道路与附件，一种主体沿原石阶进入，另一种在墙外空格搭建五格脚手架连接原大厅。详见[废弃神庙入口](work/l13/ABANDONED_TEMPLE_ENTRY.md)。绿林酒馆按原阶梯校准施工地面，沿原半砖平台进入大厅，保留地下首段与随机分支，核对原处理器和生成图中的战利品。详见[绿林酒馆入口](work/l13/GREENWOOD_PUB_ENTRY.md)。蘑菇村庄检查原半砖坡及所有生成房屋的入口，保留原水源、刷怪笼和海龟，并在施工后核对海龟位置与数量。详见[蘑菇村庄入口](work/l13/MUSHROOM_VILLAGE_ENTRY.md)。山贼村庄保留贴地道路及刚性房屋，核对每个地块的外侧通路与十种原房屋入口；两种高台阶各加一块外侧垫步，保留红沙、水源和原遭遇。详见[山贼村庄入口](work/l13/BANDIT_VILLAGE_ENTRY.md)。各建筑当前的入口、证据与待验收项见[39 座 WDA 建筑入口覆盖表](work/l13/WDA_ENTRY_COVERAGE.md)。

荆棘城堡保留原绝对高度、完整选中塔群与悬挂房间，背景岛面止于最低组件下方，经原断桥或封口侧边的支撑脚手架接入。128 组原件图覆盖 34 份资源和 1～4 个出口，沿用原 medium_terminator 别名；原宝箱及骑乘/药水怪物保留，完整探索与原生随机图仍待实机验收。见[荆棘城堡入口](work/l13/THORNBORN_TOWERS_ENTRY.md)。WDA 39/39 现有入口或路线静态证据不等于完整游戏交付；正式分级、怪物联动及实机验收未完成。

繁花之宫保留 27 件三层完整主体和原在池刷怪附件，岛面对齐原高台，经两端支撑的九格脚手架桥接上北侧原含水台阶与花园；原水/熔岩施工暂存，容器和刷怪配置保留。目录 42 份模板中有一份未在原池，本批不启用。完整内部/上层和流体行为尚待实机验收，见[繁花之宫入口](work/l13/SHIRAZ_PALACE_ENTRY.md)。

瘟疫疯人院按原绝对高度保留完整地下图与 bury 预留范围，使用 rock/start_room；原起始房间落脚，按指定数量在不同原房间布置出口，不挖墙或缩减出口。原病房替换、宝箱、药水陷阱、刷怪和水源按实际生成顺序核对。见[地下原房间入口](work/l13/PLAGUE_ASYLUM_ENTRY.md)。

蚀败之楼保留四层完整外壳、12 层内部及原生选中的房间和刷怪附件；背景岛面对齐原西侧两级台阶，经台阶进入底层外廊，不新增通路方块。24 组原件样例覆盖全部 46 份模板和 1～4 个出口，原宝箱、蜘蛛/特殊骷髅配置保留；原生随机图及完整内部/上层通行仍待验收。见[蚀败之楼入口](work/l13/INFESTED_TEMPLE_ENTRY.md)。

刻律涅牝鹿的尸骨保留三段完整骨架及原埋藏高度，入口通往各段露出骨架旁，地下宝箱不自动挖出。施工分批核对原非连接方块、骨轴、黄金与战利品；不额外铺路、不拆骨架或加入敌人。实际生成、发掘/开箱和双人重启仍待集中验收。见[尸骨遗迹入口](work/l13/HIND_ENTRY.md)。

修道院保留四间底层房间、完整屋顶与原生选择的全部翼楼、农园及居民。岛面与原地板齐平；先走原地面通路，没有外门时在原窗台两侧的空气中添加五格有支撑脚手架。216 组原模板组合覆盖 27 种主楼、两个桥梁入口高度和 1～4 个出口，保留原水源/流水、村民与铁傀儡；原随机图和上层探索仍待实机验收。见[修道院入口](work/l13/MONASTERY_ENTRY.md)。

斗兽场保留四块完整主体、11 个原骷髅与中央幻翼刷怪笼，岛面与原拱廊地板齐平，从四座原拱门之一步行进入外圈拱廊。32 组原模板拼装逐一检查 1～4 个出口，原生成器扩展的预留范围保留；完整看台/中央场地探索仍待实机验收。见[斗兽场入口](work/l13/COLISEUM_ENTRY.md)。

山贼高塔按原三种首件与完整连接图生成，岛面取最低原组件下方，原断桥平台通过空位中的有支撑脚手架接入。80 组原模板样例覆盖全部 26 份模板及 1～4 个出口；原随机图和游戏内攀爬尚未验收。见[高塔入口](work/l13/BANDIT_TOWERS_ENTRY.md)。

掠夺者堡垒已接入完整八件主体与原房间/敌人连接检查；在主体外以支撑脚手架接上原西侧或东侧通道，保留原地面、机关和战利品。72 组原模板组合逐一核对 1～4 个出口；完整随机生成与实际攀爬仍待验收。见[堡垒入口](work/l13/ILLAGER_FORT_ENTRY.md)。

原生实验室 labfinal 已用验证过的局部机械档案替代原整房间禁建：固定原模板指纹，生成时锚定实际放置的两只黏性活塞核对全部 25 件组件并保护组件与支撑，自有活塞运动获得 64 tick 受信任写窗口；验证失败拒绝启用。实机机关运动、黏液黏连与拉杆循环仍待验收。见[局部设备保护](work/l13/LOCAL_DEVICE_PROTECTION.md)。Create 6.0.8 搬运已在组装（捕获阶段拒绝受保护位置）与拆卸（目标落点受保护则整笔取消）两侧接入守卫，Create 为可选依赖，无 Create 时自动停用；移动中装置与 actor 写入待实机验收。DD 配置工具对受管裂隙目标的直接改写已拦截（受管/受保护位置上的裂隙拒绝非桥接目标）。

## 已确定且必须保留的玩法边界

以下为接力摘要，详细例外以最新待办清单和用户最新确认优先，不重新设计已确定规则。

- “维度门”默认包含 DD 与 WDA。每扇自然探索门绑定一个永久实例：一座完整 WDA 建筑或一个原生口袋房间，统一候选体系，略偏大型内容。首次实际进入才生成；再次进入从入口开始，建筑修改、宝箱、首领状态不刷新。保留原建筑机关、刷怪设施与探索路线。
- 五级外观依次为樱花、橡木、深色橡木、诡异、绯红；不稳定门采用竹门外观。探索门只能在主世界自然出现，不能主动制造、拆除或搬运。环境依据建筑适配，地形不能破坏原建筑。等级与战斗难度相关，建筑规模不是唯一标准。
- 主世界普通自然入口按原布局默认每 12×12 区块或聚落布局每 4×4 区块等概率提名 1～2 扇。聚落布局对通过间距的野外候选另抽 1/128。默认水平间距至少 48 格，不补足数量。五级/金门/不稳定权重为 15/30/30/15/5/2.5/2.5，可配置。不稳定门先抽等级再抽内容，其等级权重尚待方案。
- 所有探索实例有效外部出口直接回主世界，按建筑大小设置合理数量；不再串联其他探索实例。按玩家记录原主世界入口，在其所在区块周围 3×3 区块安全返回，必须有安全回退。原生房间内部同实例路线可保留，跨实例出口需改接。
- 普通探索进入/离开边狱概率为 3%/2%，不稳定为 5%/3%；每次有效操作独立且只判定一次，重试、恢复、重复监听不能重复抽取。
- 金门使用专用原生奖励房，所有出口按同样的 3×3 区块规则返回主世界，不另加边狱概率；金门与不稳定入口仅在全部参与者安全离开后消失，处理死亡、断线与临时离开，空间数据永久保留。
- 玩家铁门：6 铁块+1 末影珍珠，公共口袋；石英门：8 石英块+1 末影珍珠，私人口袋。自建空间正常位置往返、不触发边狱，探索时允许临时进入自建空间。保留不产生新随机地牢的原生交通/修复工具。
- 普通方块可建造破坏，普通刷怪笼可拆；入口出口及关键设备保护，覆盖爆炸、机械搬运和特殊工具等路径。怪物默认不得破坏地形（已静态落地：桥接口袋内非玩家破坏/爆炸/搬运三层拦截，实机待验）。多人、存档重启后必须保持连接和奖励状态；不开发维度自动回收，不长期加载无人空间。
- 双人平衡：普通怪物为主，少量精英与合理首领；联动 Born in Chaos、Mutant Monsters、神化等，避免人数/地区/神化多重强化。分阶段首领只在真正最终死亡后记录完成。保留 WDA 战利品，III+及金门可产中期必要成长材料，低级池不得产出；避免随机卡进度，使用共享宝箱。
- B4 [神化战利品复核](work/l13/loot-injection-review/REPORT.md)分开核对原表与子表、原物品栈转换、额外装备、额外宝石及展示框。只读工具使用锁定原件，可另查实例配置。神化掉率未改。
- B4 [科技补给试点](work/l13/tech-loot/REPORT.md)复用 WDA 放置和索引阶段。新建任务需开发世界标记和对应外置数据包。[修道院分箱试点](work/l13/loot-budget/monastery/REPORT.md)在 III～V 级优先取代旧科技补给。根据实际箱位先预留原物资和补给，决定随原箱 ForgeData 保存。原表首次填充后核实归属并核价，只用空槽。无人开箱也不重分配。两个包均不内置，不改存档架构和旧箱。
- B4 [Silent Gear 来源审查](work/l13/silent-gear-review/REPORT.md)使用原件、嵌套表、模板位置和候选目录交叉核对，保留未解析表名及其模板坐标。脚本与证据不打入桥接。
- B4 [WDA 缺表处理](work/l13/WDA_LOOT_REPAIR.md)把可达的 6 个旧名限定在强盗塔、灾厄堡垒和蘑菇屋的 9 个模板位置。首次生成时跟随选件旋转、平移和实际写入，在设备与通路核验后的 INDEX 阶段按同建筑原件处理。已存在的表与用户数据包优先，另 6 个不可达旧名仅参与离线检查。无全局别名、无存档升级。
- B4 [Enigmatic Legacy 来源核对](work/l13/enigmatic-loot-review/REPORT.md)将箱表加载、子表抽选、玩家全局修改器及 DD 原生容器首次展开分开记录。核对 25 张原版目标表、WDA 的六个替代表与普通及金门原生引用。仅作离线审查，未接管 EL 掉率。
- L12 城市危险区域与生活区域分开，照明/清理/据点经营有效，不随天数无限全局增强、不重复叠加 L13 强化，不破坏现有城市补给和怪物材料用途。
- 主世界环境刷怪只出原版敌怪（2026-12-11 定案并静态落地）：模组新增敌怪只进探索口袋分级候选池；结构内置怪/刷怪笼、袭击等原版事件、友好 NPC/动物与存档已有实体不受影响；神化强化原版怪与原版事件大量生成单列观察，不属此规则。
- 终局方向为龙蛋+下界之星+各大模组代表性高难材料 1～2 种，同格水中投入合成。五张用户批准的 PNG 已保存，其中终局星形贴图只是预留；材料清单、产量和龙蛋处理尚未定案，合成未实现。

## 测试与交接

开发期静态/API 审查和关键模块编译，最后集中验收启动、完整建筑、环境、自然入口、等级、传送、多人退出、首领奖励与存档重载。编译通过不能代替实机验收。当前不启动游戏、不自动安装桥接。

每完成阶段更新 PROJECT/PROGRESS/NEXT_TASK、提交源码与必要证据并推送，核对远程提交。只同步开发必需资料；不上传登录凭据、游戏存档、备份、模组 JAR、工具链或下载缓存。历史本机路径仅用于辨认旧记录，换机按 DEPENDENCIES.md 指定路径。
