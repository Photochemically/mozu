# 依赖与接力环境还原

[JEI 客户端离线检查](work/integration/jei/REPORT.md#client-guard)在 `work/l13/bridge` 执行 `gradlew.bat --offline verifyJei`。`MOZU_JEI_JAR`、`MOZU_APO_JAR` 分别指向 JEI 15.24.0.151 和神化 7.4.8 原件，未指定时从 `MOZU_MODS` 或本地 `libs` 按文件名查找。该任务检查两份原件指纹，使用独立 JVM 加载四种组合。游戏和常规桥接编译没有增加 JEI 必装依赖。

B4 [库存到账与跨来源对账](work/l13/loot-budget/buildings/REPORT.md#receipts)的 `verifyTechSuppliesSrg` 另需清单锁定的 Silent Lib。可通过 `MOZU_SILENT_LIB_JAR` 提供完整路径，默认从 `MOZU_MODS` 或桥接 `libs` 查找。额外任务 `verifyB4Receipts` 需要 Node.js，在构建目录临时生成合成数据供快照工具核验，不需要玩家存档。

B4 [容器兼容离线检查](work/l13/loot-budget/compat/REPORT.md)的 `verifyTechSupplies` 打包映射验证还需要 `ImmersiveEngineering-1.20.1-10.2.0-183.jar`。`MOZU_IE_JAR` 可指定其完整路径，也可从 `MOZU_MODS` 或默认桥接 `libs` 目录查找，指纹按[原件清单](work/mod-audit/manifest.json)校验。脚本审查需要 `MOZU_MODS` 指向有完整锁定模组的目录。保持原件在仓库外，开发映射仍验证不加载可选挂钩的路径。 [特殊库存](work/l13/loot-budget/rescue/OVERFLOW.md)的打包映射检查还要锁定的机械动力 6.0.8，用 `MOZU_CREATE_JAR` 指向原件，默认使用桥接目录下的 `libs/create-6.0.8.jar`，校验同一清单的 SHA-256。

仓库不分发第三方模组 JAR、下载源码、JDK、Gradle 缓存或 Minecraft 数据。需要 Java 17、Node.js（本项目脚本仅用内置模块，无 npm 安装）、PowerShell，以及相同版本的合法模组副本。构建使用已提交的 Gradle 8.8 wrapper；第一次构建需要联网获取 Gradle/Forge/Maven 依赖，有缓存后才能使用 `--offline`。

## 最小桥接开发环境

本地 JAR 名称、目标名称及 SHA-256 锁定在 [bridge-dependencies.json](scripts/bridge-dependencies.json)（DD、Architectury、WDA、Create、Mutant Monsters 五份）。从现有实例的 `mods` 目录还原即可；以下命令在仓库根目录执行，替换示例路径：

```powershell
.\scripts\prepare-local-deps.ps1 -ModsPath 'D:\MinecraftInstance\mods' -ValidateOnly
.\scripts\prepare-local-deps.ps1 -ModsPath 'D:\MinecraftInstance\mods'
$env:JAVA_HOME = 'D:\Tools\jdk-17'
$env:GRADLE_USER_HOME = Join-Path (Get-Location) 'work\l13\gradle-cache'
Push-Location work\l13\bridge
.\gradlew.bat --no-daemon build
Pop-Location
```

脚本先校验全部源文件/已有目标指纹，再复制缺少的依赖，不覆盖不同版本，不改游戏实例。Java 测试直接读取这些锁定 JAR 和已提交审查夹具，因此不能随便升级依赖后沿用旧结论。Create 仅用于编译与 API 契约测试，其 shaded 库（catnip/registrate/flywheel/ponder）不需要单独获取。生产运行还需要 DD/KubeJS 的完整传递依赖，以上四份只表示桥接编译/单元测试输入，不是完整服务器 mods 清单。

WDA 版本资料见 `work/l13/audit/wda-release-metadata-20261104.json`，原作者项目为 https://www.curseforge.com/minecraft/mc-mods/when-dungeons-arise 。其他模组依据 `work/mod-audit/manifest.json` 和 `work/l13/audit/target-versions.json` 匹配具体文件及指纹，从作者发布渠道或用户现有实例取得。不要将缓存或 JAR 加入 Git。

## KubeJS 构建和静态检查

<a id="seats-01050"></a>
[0.105.0 点名后的空席](work/integration/EXCHANGE.md#seats-01050)使用同版联动包和 `expedition-exchange-0.105.0.jar`，双端同版。本次重映射构建 3,154,803 字节，SHA-256 `521482f500c72a5bd64cf22bc415bc59af8c6e5620350fff604201737b487c0c`。不增加依赖，复用原边狱遗址、余响及原版展示方块。空席需启用边狱遗址，外岛还需世界屠龙记录。新增玩家持久页 `expedition_exchange:vacant_seats`，不改世界胜利位、旧遗址与奖励记录。未安装。

<a id="seventh-01040"></a>
[0.104.0 第七声](work/integration/EXCHANGE.md#seventh-01040)使用同版联动包和 `expedition-exchange-0.104.0.jar`，双端同版。本次重映射构建 3,120,310 字节，SHA-256 `63a5ef2e1abe4e8b348ef18ef77d0c2facc18b7105a98a01291c6b3c2c68d646`。沿用 Forge 47.4.10、Dimensional Doors 5.4.4 及原有边狱配置。去程依赖海岸规则和可用的边狱维度。新记录仅为玩家当前往返锚点与持久答到进度，不新增注册项或改写旧物品。未安装。

<a id="counters-01030"></a>
[0.103.0 海与灰的接招](work/integration/EXCHANGE.md#counters-01030)搭配同版联动包与 `expedition-exchange-0.103.0.jar`，双端同版。本次构建 3,082,706 字节，SHA-256 `2e744034e1d5032abb6ab1553d3b91acbcc49d86da37dc4ee23a012bfcf439d9`。沿用现有模组。神化冒险模块可用时通过 SocketHelper 查询防具副本上的有效宝石。未增加实体、物品、数据包前置或持久记录，继承上一版余响注册与存档要求。未安装到实例。

<a id="afterglow-01020"></a>
[0.102.0 残照与区域变化](work/integration/EXCHANGE.md#afterglow-01020)配套同版联动包与 `expedition-exchange-0.102.0.jar`。本次构建 3,060,071 字节，SHA-256 `86accd9f0c3cf57378ca81b5293f4eeef037677da5e6f88d115a2456c405b2f0`。无新增第三方模组。新增物品 `expedition_exchange:weightless_echo` 与区域记录 `expedition_regional_passages`。双端需配同版，升级前备份，回退应还原配套存档。旧余响仍可使用，旧版组件不认识新注册物品。未更新隔离实例。

<a id="last-light-01010"></a>
[0.101.0 城里最后一盏灯](work/integration/EXCHANGE.md#last-light-01010)配套同版联动包和 `expedition-exchange-0.101.0.jar`，本次构建 3,017,278 字节，SHA-256 `567b555b362d3836fe8e77ca241f89491e4a124b55ac6b47c75b3d25a998c1f4`。无新增第三方依赖。街区查询兼容已有 Lost Cities 1.20-7.5.7，原版遗迹分支独立。新增 `expedition_exchange:last_light` 实体与 `expedition_exchange:watch_wick` 物品，取消忽略服务端版本的声明，联机时客户端和服务器均配同版组件。升级前备份存档，回退时还原配套存档，避免旧版缺少物品注册和街区记录支持。未安装，未验证真实联机握手。

<a id="adventure-01000"></a>
[0.100.0 世界首领与生存精简](work/integration/EXCHANGE.md#adventure-01000)使用同版联动包与 `expedition-exchange-0.100.0.jar`。本次构建 2,954,754 字节，SHA-256 `7bccc0d42b5402c6d5e650b0b57f482f5fd35267881e9e55b6ae37fcfeda75c6`。未新增外部依赖。六页笔记与旧手册由 KubeJS 合成，世界记录、首领事件、物品能力与可选辅助由 Forge 组件承担，需配套。升级前备份世界，降级版本不会解释新增记录。未更新隔离实例。

<a id="share-0990"></a>
[0.99.0 工坊首件与远征分料](work/integration/EXCHANGE.md#share-0990)配套同版联动包与 `expedition-exchange-0.99.0.jar`，组件 2,930,757 字节，SHA-256 `7c4e45e434a8fb8a6bf107b46129c3971bd75ed5345a190f2b87bd494d91c021`。沿用现有依赖、配方、任务配置与存档格式。未安装。

<a id="workshop-0980"></a>
[0.98.0 工坊缺料与生活生产](work/integration/EXCHANGE.md#workshop-0980)配套同版联动包和 `expedition-exchange-0.98.0.jar`，组件 2,904,547 字节，SHA-256 `c7fc66748a74e6f015cf712671c3df6ad3b0fe1594bacae48d2d886c50c87d14`。沿用现有依赖、配方、模块开关和存档格式。仅离线验证，未安装。

<a id="flow-0970"></a>
[0.97.0 起步、出发与回程](work/integration/EXCHANGE.md#flow-0970)配套同版联动包与 `expedition-exchange-0.97.0.jar`，组件 2,873,525 字节，SHA-256 `ae84e90ce529beaa11918a584fb4e86fa15ff61f68551d97cd9307e076cd3059`。沿用现有依赖、配置、存档和个人余单格式。未安装，未启动游戏。

<a id="focus-0960"></a>
[0.96.0 行装、工坊与基地提示精简](work/integration/EXCHANGE.md#focus-0960)配套同版联动包与 `expedition-exchange-0.96.0.jar`，组件 2,858,985 字节，SHA-256 `3cc804acccb7e6746beda7b41735bea560148a99fdbe88220e4fcc3896ee8c93`。沿用现有依赖、配置、存档和个人余单格式。未安装，未启动游戏。

<a id="transit-0950"></a>
[0.95.0 返程跟单与分批收货](work/integration/EXCHANGE.md#transit-0950)配套同版联动包与 `expedition-exchange-0.95.0.jar`，组件 2,842,336 字节，SHA-256 `5b1f26e2e4ff132b116252242c85b898921242401cce1c6ab536697b1095d8da`。无新增依赖，沿用机械动力封包读取和基地任务设置。玩家可选新增独立的 `ExpeditionIncoming1`，不改变原行程和见闻格式。切回旧版前先取消余单并备份玩家数据，旧版无法销掉新余单。未安装。

<a id="restock-0940"></a>
[0.94.0 途中换装与返程快补](work/integration/EXCHANGE.md#restock-0940)配套同版联动包与 `expedition-exchange-0.94.0.jar`，组件 2,814,093 字节，SHA-256 `a1eff36fdcdf69276ca59094bc6a8417d3a612515d61417d8c206a78ce8e8a9b`。无新增依赖。沿用个人行程记录，新增可选的 Ability 和 Warned 整数，支持读旧行程。旧版严格检查字段数量，回退须同时恢复升级前的玩家数据备份。未安装。

<a id="departure-0930"></a>
[0.93.0 穿戴与远征备料](work/integration/EXCHANGE.md#departure-0930)配套同版联动包与 `expedition-exchange-0.93.0.jar`，组件 2,795,656 字节，SHA-256 `29769ab598d3704bf659ee62dec81299db0b4a9f610b2e5ad2e86110897b984d`。复用机械动力气罐、Curios 功能槽、神秘遗物、现有装备强化、研习及远征接口。未新增依赖、存档字段或世界配置。未安装。

<a id="application-0920"></a>
[0.92.0 高阶成品与首次强化](work/integration/EXCHANGE.md#application-0920)配套同版联动包与 `expedition-exchange-0.92.0.jar`，组件 2,772,280 字节，SHA-256 `fe2a66134afa08ac8d8381c7c4291ab2b6b2047c3ee288ce8f720a37c415bbb8`。沿用既有 Forge、机械动力、沉浸工程、维度门、寂静装备、神化和研习数据。没有新增依赖、存档字段或进度条件。手续费对照仅保留在当前会话。未安装。

<a id="study-0910"></a>
[0.91.0 工坊与研习共用备料](work/integration/EXCHANGE.md#study-0910)配套同版联动包与 `expedition-exchange-0.91.0.jar`，组件 2,734,540 字节，SHA-256 `5d6dc13fd19d01b9fcccb08874b2e02c075e8c83949fd23b85693a8f3c5137ab`。沿用现有 Forge、维度门织机、机械动力、沉浸工程、寂静装备和神化接口。未新增模组。单路组合沿用既有记录格式，升级后新记的单路组合须用同版组件读取。未安装。

<a id="workshop-0900"></a>
[0.90.0 工坊选路与问价](work/integration/EXCHANGE.md#workshop-0900)配套同版联动包与 `expedition-exchange-0.90.0.jar`，组件 2,707,190 字节，SHA-256 `d9d488bf2e0718c9fbf0adc58dbd94f65d520f49846539cf9825f291e7aeb19c`。沿用现有 Forge 交易开窗、机械动力、维度门与沉浸工程接口。原生机械师离线核对使用锁定的 Immersive Engineering 10.2.0-183 与 JDK 17 的 javap。没有新增模组、存档字段或安装步骤，未安装到游戏。

<a id="after-0890"></a>
[0.89.0 花料后核对](work/integration/EXCHANGE.md#after-0890)配套同版联动包与 `expedition-exchange-0.89.0.jar`，组件 2,671,276 字节，SHA-256 `89b73c39736c8a82dcbb594659ec61ea1b68062125c903e76b130aa005b48401`。沿用 Forge 1.20.1 的合成取件和铁砧事件、现有装备比较与中期条件。没有新增模组、配置开关或存档字段。未安装到游戏。

<a id="spending-0880"></a>
[0.88.0 归来用料取舍](work/integration/EXCHANGE.md#spending-0880)配套同版联动包和 `expedition-exchange-0.88.0.jar`，组件 2,634,540 字节，SHA-256 `b5ad501289d26c27a21e57a2a66e15fa0cf572cb5d372a3d347fcf7404b10b82`。沿用 Forge 1.20.1 和现有模块。离线核价读取已锁定的 Minecraft、机械动力、维度门和 Born in Chaos 原件。汉化交付子测试另需在临时目录创建 Windows 目录联接的权限。未增加运行依赖，未安装到游戏。

<a id="homecoming-0870"></a>
[0.87.0 首次归来整理](work/integration/EXCHANGE.md#homecoming-0870)配套同版联动包和 `expedition-exchange-0.87.0.jar`，组件 2,595,835 字节，SHA-256 `b99a6bc095eafab3462f219a2fb27637c31d0799309120e281daa470938c1a83`。沿用 Forge 1.20.1 与既有模组。新增离线检查读取 ForgeGradle 缓存中已锁定的 1.20.1 客户端原件，核对粗矿熔炼和高炉配方。背包整理复用 `field_start`，上趟净增还需原行程与回程整理功能。未增加运行依赖，未安装到实例。

<a id="first-steps-0860"></a>
[0.86.0 从空手到首次进门](work/integration/EXCHANGE.md#first-steps-0860)配套同版联动包和 `expedition-exchange-0.86.0.jar`，组件 2,559,856 字节，SHA-256 `5c2617160a1513145db5f0611bc6b6748d8acec024ba38aabc05df61a0ffedee`。沿用原有 1.20.1 Forge 构建环境。新增离线对照读取已锁定的原版、机械动力、沉浸工程和 Born in Chaos 原件及桥接源码，未增加模组。构建开关 `field_start` 默认开启，旧指南首发标记不变。只生成本地构建，隔离实例未变动。

<a id="survival-0850"></a>
[0.85.0 生存引导与个人补给](work/integration/EXCHANGE.md#survival-0850)配套同版联动包和 `expedition-exchange-0.85.0.jar`，组件 2,533,474 字节，SHA-256 `2c1fb792b462ddc9d8951b60f1fd0ee0371b45f14a686f9d63cd65d51c12699d`。沿用 0.84.0 的原件与构建环境，无新模组或运行时依赖。打包开关 `quiet_progress` 默认开启，历史版本复现使用当时的开关集合。本轮只生成并核验本地构建，未替换隔离实例。

<a id="work-receipt-0840"></a>
[0.84.0 工坊取件核对与手记简版](work/integration/EXCHANGE.md#work-receipt-0840)使用同版联动包与 `expedition-exchange-0.84.0.jar`，组件 2,520,662 字节，SHA-256 `82ae87c6f991319843c1fae9222a9a116e301b5c79b21ebfab9b3e8461e417a6`。未增加运行时依赖。离线核对沿用 Forge 1.20.1-47.4.10 原件，增加熔炉普通取件、快速取件、取件通知及个人进度授予和撤销的调用顺序检查。

<a id="next-work-0830"></a>
[0.83.0 工坊下一步](work/integration/EXCHANGE.md#next-work-0830)使用同版联动包和 `expedition-exchange-0.83.0.jar`，组件 2,497,770 字节，SHA-256 `48f0c3ea005330844c65826b3661d01b69a352ef202e57555eee4d3382b6ba69`。编译动力工位检查时需解析机械动力基类继承的 Ponder 接口。构建任务先核对已锁定的 Create 6.0.8 原件指纹，再从内置依赖中取用 Ponder 1.0.91，仅加入编译路径。未新增运行时模组，未将依赖打入组件或提交原件。

<a id="sourcing-0820"></a>
[0.82.0 缺料去处与工坊补料](work/integration/EXCHANGE.md#sourcing-0820)使用同版联动包和 `expedition-exchange-0.82.0.jar`，组件 2,464,115 字节，SHA-256 `0477db619669dd14a463769cb5e467e665d4c3fe56277db159e642e1734090bc`。未增加运行时依赖。离线配方测试从六份锁定原件扩至七份，新增核对 Silent Gear 3.6.7 的下界、末地矿物分布与粗矿熔炼配方。继续使用原有依赖清单，不入库模组原件、构建产物或个人存档。

<a id="master-0810"></a>
[0.81.0 高阶研习与以太备料](work/integration/EXCHANGE.md#master-0810)使用同版联动包与 `expedition-exchange-0.81.0.jar`，组件 2,420,742 字节，SHA-256 `cb22fa62a2d6d6b5e76938b4ed1b5c2ddef4e867fe90a1944ae2a3bea4fdf6b3`。没有新增运行依赖。离线测试在 0.80.0 的五份锁定原件基础上加入 Enigmatic Legacy 2.30.1，由 `work/mod-audit/manifest.json` 核对六份文件的名称与指纹。用 `MOZU_MODS_DIR` 指向本机原件目录，或按下节布置组件 libs。未安装。

<a id="midgame-0800"></a>
[0.80.0 中期路线与合并备料](work/integration/EXCHANGE.md#midgame-0800)使用同版联动包与 `expedition-exchange-0.80.0.jar`，组件 2,357,350 字节，SHA-256 `da7dd35849b70de867b78df231302e422fa96c91babe4548e8661b108cf67f51`。不加运行时依赖。组件离线 test 需要 `MOZU_MODS_DIR` 或组件 libs 中按 `work/mod-audit/manifest.json` 锁定的 Create、Immersive Engineering、Dimensional Doors、Apotheosis 和 Born in Chaos 五份原件，指纹不符会失败。保留该清单与仓库原有 modules 相对位置。只做离线验证，未安装。

<a id="field-path-0790"></a>
[0.79.0 生活手记与成长分支](work/integration/EXCHANGE.md#field-path-0790)使用同版联动包与 `expedition-exchange-0.79.0.jar`。沿用机械动力、沉浸工程和原版进度，不加运行依赖。组件 2,300,835 字节，SHA-256 `acebf54fb87c33c7d94fb870ca52f52dd7f45774a75bd9e53f8ab0b7e3e57cc4`。只完成离线构建与校验，隔离实例仍使用下列 0.78.0 修正版。

[0.78.0 果园、剥皮与工坊备木](work/integration/EXCHANGE.md#orchard-0780)使用同版联动包和 `expedition-exchange-0.78.0.jar`。沿用机械动力和沉浸工程。[实测修正版](PROGRESS.md#field-trial-0780)仅更新同版组件，补上玻璃罩的区块保存通知。以构建校验值识别修正版，禁止并装两个同名组件。独立开关 `orchard_processing` 控制两种栽培、八种剥皮和林肥。`field_orchard` 依赖这些工艺及市集、酿造和解毒备品。工坊盘点另需开启站点和任务，合并清单沿用批次开关。没有新增模组。测试样品生成器不属于安装包。

[0.77.0 渔业、沿海备餐与活鱼放养](work/integration/EXCHANGE.md#coast-0770)使用同版联动包和 `expedition-exchange-0.77.0.jar`。沿用现有模组和指南。关闭 `field_coast` 或缺少行粮、出发清单、市集、解毒备品、酿造任一模块时，沿海行粮、渔夫规则和对应 JEI 说明一同停用。独立的 `coast_processing` 控制沉浸工程海带种植与机械动力鱼肥加工，流浪商人原版活鱼仍沿用原生菜单。

[0.76.0 市集问价与流浪商人换货](work/integration/EXCHANGE.md#market-0760)使用同版联动包与 `expedition-exchange-0.76.0.jar`。沿用原有 Forge、机械动力与沉浸工程版本，无新增依赖。`field_market` 需要同时启用 `field_care` 和 `field_brewing` 才会生成规则与 JEI 说明。`wandering_barter` 可单独关闭，已生成商品留在商人存档中。

[0.75.0 蜂蜜、牛奶与远征解毒备品](work/integration/EXCHANGE.md#care-0750)使用同版联动包与 `expedition-exchange-0.75.0.jar`。沿用 Forge 47.4.10、机械动力 6.0.8 和沉浸工程 10.2.0-183，无新增依赖。`honey_processing` 单独控制两条加热搅拌配方。`field_care` 控制提示、盘点和行程计次，工坊清单与饮用记录分别依赖原有任务、行程开关。已有饮用计次的行程回退旧版时请使用升级前副本。

[0.74.0 药圃、酿造与远征备药](work/integration/EXCHANGE.md#brew-0740)联动包配 `expedition-exchange-0.74.0.jar`。沿用 Forge 47.4.10、机械动力 6.0.8、沉浸工程 10.2.0-183。无新增依赖。`field_brewing` 控制备药、药圃与联动入口，工坊底料需同时开启任务清单。`herbal_workshop` 独立提供五条机械动力配方。药水沿用各自模组的原生配方与流体。

[0.73.0 测绘手记与抄写](work/integration/EXCHANGE.md#atlas-0730)使用同版联动包与 `expedition-exchange-0.73.0.jar`。`field_atlas` 沿用沉浸工程 10.2.0-183 的测绘工具数据，atlas.json 的 points 限 1 至 8，默认 8。远征纪要需启用行程记录，见闻统计和单项或合并备料跟随对应模块。`chart_press` 独立提供四条加工配方，使用机械动力 6.0.8 和寂静装备 3.6.7。无新增依赖。关闭手记不会回收技能或已写入的书页。

[0.72.0 合并备料与书房加工](work/integration/EXCHANGE.md#batch-0720)使用同版联动包与 `expedition-exchange-0.72.0.jar`。`batch_lists` 需启用 `base_depot`、`station_demand` 和 `task_lists`。batches.json 的 limit 限 2 至 4，默认 4。关闭不影响单项清单。`scriptorium` 独立提供七条加工路线，沿用机械动力 6.0.8、沉浸工程 10.2.0-183 和寂静装备 3.6.7，无新增依赖。木屑造纸沿用 `home_supplies`，停用时书房按实际可用路线计算。

[0.71.0 单项生产清单与分批补料](work/integration/EXCHANGE.md#tasks-0710)使用同版联动包和 `expedition-exchange-0.71.0.jar`。新开关 `task_lists` 依赖已启用的 `base_depot` 和 `station_demand`。沿用机械动力 6.0.8、Forge 47.4.10 与现有职业房、行程模块。tasks.json 的 minutes 限 1 至 10，只控制个人对照时间。普通四站盘点与发货无需本模块。未引入外部依赖。

[0.70.0 四站现货与生产需求](work/integration/EXCHANGE.md#stations-0700)使用同版联动包和 `expedition-exchange-0.70.0.jar`。复用上一版依赖，未增加外部模组。盘点要求 `base_depot` 和 `station_demand`。厨房订单依赖 `farm_orders` 与原职业收购，远征排产依赖 `field_departure` 与 `field_logistics`，自动识别进行中的远征另需 `field_journey`。原件核验使用本地锁定版本、Forge 47.4.10 和 JDK 17。

[0.69.0 基地仓储与四站配送](work/integration/EXCHANGE.md#depot-0690)使用同版联动包和 `expedition-exchange-0.69.0.jar`。复用机械动力 6.0.8 的过滤器、打包和运输设备，工程线配方同时要求沉浸工程 10.2.0-183。牧场与工坊清单含寂静装备 3.6.7，样本无法解析时不写过滤器。未增加外部模组。原件核验使用本地锁定版本、Forge 47.4.10 和 JDK 17。

[0.68.0 牧场、纺织与家具](work/integration/EXCHANGE.md#stead-0680)使用同版联动包与 `expedition-exchange-0.68.0.jar`。未增加外部模组。沿用 Create 6.0.8、Immersive Engineering 10.2.0-183、Silent Gear 3.6.7 和 Forge 47.4.10。构建时按模块声明选择原件，牧场和新屋查询需要原有农产订单及交易组件。锁定原件检查同时使用下列本机依赖和 JDK 17。

[0.67.0 农场、厨房与职业房](work/integration/EXCHANGE.md#farm-0670)使用同版联动包与 `expedition-exchange-0.67.0.jar`。未新增外部依赖。沿用下列锁定原件、Forge 缓存与 JDK。烘焙与炖锅使用 Create，农产初加工、田园和日用品使用 Create 与 Immersive Engineering。职业房交易另依赖原有 Dimensional Doors、职业房居民标记和 `career_orders`。关闭后重建，不清理存档内既有报价。

[0.66.0 基地建设与生活生产](work/integration/EXCHANGE.md#base-0660)使用同版联动包与 `expedition-exchange-0.66.0.jar`。未新增外部依赖。七个模块均可独立关停并重建。花田制色使用 Immersive Engineering，窗板和彩色玻璃使用 Create，雕花窗使用 Create 与 Born in Chaos，其余三组使用 Create 与 Immersive Engineering。验证读取 `MOZU_MODS_DIR` 下已锁定的 Create 6.0.8、Immersive Engineering 10.2.0-183、Born in Chaos 1.7.5，及 Gradle 缓存内的原版 1.20.1、Forge 47.4.10 与 JDK 17 工具。

[0.65.0 行前核对与工坊照明](work/integration/EXCHANGE.md#ready-0650)使用同版联动包与 `expedition-exchange-0.65.0.jar`。查行装复用目标备料前置，无需开启物流或组队。工坊配方可以分别关闭。`industrial_lighting` 使用 Create 6.0.8 和 Immersive Engineering 10.2.0-183，`hanging_lights` 使用 Create 和 Enigmatic Legacy 2.30.1。封装路线同时检查基础灯和封装灯的原开关。沿用既有 Forge 缓存和 `MOZU_MODS_DIR` 指定的原件，未新增模组或世界数据。

[0.64.0 按目标生产与补货](work/integration/EXCHANGE.md#resupply-0640)使用同版联动包与 `expedition-exchange-0.64.0.jar`。在 0.63 目标备料前置上启用 `field_logistics`，沿用 `field_journey` 的开箱有效期与本人容器规则。无需组队。关闭物流时保留原备料预览和通用行程补货，不启用按重点补货。无新增依赖或世界数据。

[0.63.0 按目标备料与分料](work/integration/EXCHANGE.md#packing-0630)使用同版联动包与 `expedition-exchange-0.63.0.jar`。复用 `field_notes`、`field_goals` 及其行程与个人来源前置，分料另需 `field_haul`。推荐入口随 `field_outlook`，行粮和显迹粉沿用原开关。未增加依赖或独立数据表。刷子、望远镜、书只按已核实的原版配方与 Forge 替代标签试算，按普通原料的准确物品计数。

[0.62.0 下一趟远征](work/integration/EXCHANGE.md#outlook-0620)使用同版联动包与 `expedition-exchange-0.62.0.jar`，无新增模组依赖。`field_outlook` 需要 `field_departure`、`field_goals` 以及至少一个个人来源（`field_discoveries`、`field_bestiary`、`limbo_trial`）。`pageSize` 取 1 至 6，默认 5。行程、见闻、回程整理、显迹粉、小队与 JEI 分别可选。关闭建议模块后沿用原行前拾遗。

[0.61.0 远征见闻](work/integration/EXCHANGE.md#notes-0610)使用同版联动包与 `expedition-exchange-0.61.0.jar`，无新增模组依赖。`field_notes` 需要 `field_departure`、`field_journey` 和至少一项个人来源（`field_discoveries`、`field_bestiary`、`limbo_trial`）。行前目标、小队、回程整理和 JEI 分别可选。关闭见闻不影响物资记录。

[0.60.0 小队约定](work/integration/EXCHANGE.md#crew-0600)使用同版联动包与 `expedition-exchange-0.60.0.jar`，没有新增模组依赖。`field_coordination` 需要 `field_departure` 和 `field_logistics` 已启用才可使用。`directions`、`tools`、`supplies` 分别控制提议、工具和成品认领。`field_goals` 可选，仅用于关联个人缺页。停用约定不影响原小队分料。

[0.59.0 行前拾遗](work/integration/EXCHANGE.md#goals-0590)使用同版联动包与 `expedition-exchange-0.59.0.jar`。沿用原依赖。`field_goals` 配合 `field_departure` 使用，拾遗录、异闻录和边狱可分别启停，至少启用其中一项。不依赖行程和回程整理。无须安装桥接即可查个人图鉴。八张地图的离线回归读取仓库内 `work/l13/bridge/src/main/resources/data/expedition_bridge/expedition_dungeons/`，不修改这些文件。

[0.58.0 回程整理](work/integration/EXCHANGE.md#haul-0580)使用同版联动包与 `expedition-exchange-0.58.0.jar`。沿用原有依赖。`field_haul` 配合 `field_departure` 和 `field_journey` 启用，每页默认 5 行，可选 1 至 6 行。两本图鉴、行粮、显迹粉和 JEI 各自可选，不新增存档。`field-haul.test.cjs` 用 JDK 17 的 `javap` 核对 Forge 47.4.10 官方映射缓存中的商人报价与库存逻辑。

[0.57.0 拾遗录](work/integration/EXCHANGE.md#discoveries-0570)使用同版联动包与 `expedition-exchange-0.57.0.jar`。沿用 Minecraft 1.20.1、Forge 47.4.10 和原有 KubeJS，未增加模组。通过本机固定原件核对原版战利品表、刷扫与开箱触发顺序。个人线索需要正常保存原版进度。显迹粉加成另需 `field_finds`。关闭拾遗录不删除已拓印的数据，但移除数据包后未拓印的原版隐藏进度可能丢失。

[0.56.0 异闻录](work/integration/EXCHANGE.md#bestiary-0560)使用同版联动包与 `expedition-exchange-0.56.0.jar`，沿用 Forge 47.4.10。离线从固定的 Born in Chaos 1.7.5、Mutant Monsters 8.0.8 和原版 1.20.1 原件核对收录种类和材料线索。没有新增运行依赖。地牢机制只读已有标记，不要求加载桥接类。

[0.55.0 行程与补货](work/integration/EXCHANGE.md#journey-0550)使用同版联动包和 `expedition-exchange-0.55.0.jar`，沿用 Forge 47.4.10、JDK 17 及原生产配方。离线核对需要 JDK 的 javap 和本项目 ForgeGradle 缓存中的官方映射类。未引入新的运行依赖。自动补货只接受原版命名木桶及本人末影箱。

[0.54.0 远征生产与临时小队](work/integration/EXCHANGE.md#supply-0540)使用同版联动包和 `expedition-exchange-0.54.0.jar`。沿用机械动力 6.0.8、沉浸工程 10.2.0-183 和 Forge 47.4.10，不新增模组。离线核查 `work/integration/field-logistics.test.cjs` 需要锁定的两份模组原件以及 Forge 映射缓存。`field_logistics` 关闭可还原上一版的配方和提示。配套更新时仍须备份并重启，当前隔离安装见[工坊实测](PROGRESS.md#field-trial-0780)。

[0.53.0 远征出发清单](work/integration/EXCHANGE.md#trip-0530)配套 `expedition-exchange-0.53.0.jar` 与同版联动包，无新增模组或注册物。`departure.test.cjs` 新增原版照明配方核对，沿用 0.52.0 的 1.20.1 原版客户端缓存。清单无需移动光源模组。角色穿戴和备用气罐分开核对，后者不计入已连接气源。行粮、显迹粉和观测组合保持独立开关。从 0.50.0 更新仍须备份并完整重启两端。

[0.52.0 远征采集与显迹粉](work/integration/EXCHANGE.md#finds-0520)使用同版联动包和 `expedition-exchange-0.52.0.jar`，沿用 0.51.0 的原件。新增四种 KubeJS 注册物，沿用原版方块材质。可独立关闭观测装备、行粮或 JEI 信息。离线检查 `field-finds.test.cjs` 从 `MOZU_MODS_DIR` 读取指纹锁定的模组，并读取 `GRADLE_USER_HOME/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar` 中的原版物品、掉落与标签。两端同步更新后完整重启，已有新物品的世界不可直接撤包。

[0.51.0 远征行粮与营火](work/integration/EXCHANGE.md#food-0510)配套 `expedition-exchange-0.51.0.jar` 和同版联动包，沿用已有依赖。行粮模块增加四个 KubeJS 物品，使用 Create 6.0.8、沉浸工程 10.2.0-183、Born in Chaos 1.7.5 与原版方块贴图。远征观测和 JEI 说明可分别停用。离线用 `field-rations.test.cjs` 核对 KubeJS 食物接口、原生加工和掉落条目，需要已有的模组目录与 1.20.1 原版客户端缓存。两端更新须完整重启，不能只重载数据包。

[0.50.0 维修与整件替换结果核对](work/integration/EXCHANGE.md#result-0500)配套 `expedition-exchange-0.50.0.jar`。沿用 0.49.0 依赖，增加可选 `gear_receipts`，需要 `gear_decisions`、`loadout_review`、`set_service`。离线验证包括 `gear-receipts.test.cjs`、交易组件测试、`verifyLimbo` 内的 Forge 铁砧参数、经验读取和快速取件检查（开发名 `quickMoveStack` 与运行名 `m_7648_` 各自织入，核对入口与全部返回点）、`verify-exchange.cjs`。运行 Node 测试时指定源文件模式 `node --test --test-concurrency=2 "**/*.test.cjs"`，避免把 Gradle 的网页报告当测试。临时目录须可创建目录链接才能验证汉化交付保护。

[0.49.0 维修、换件与整件替换](work/integration/EXCHANGE.md#plan-0490)配套 `expedition-exchange-0.49.0.jar`。沿用 0.48.0 原件，无新增下载。入口需 `gear_decisions`、`loadout_review`、`set_service`。换件另需原试装条件。运行 `gear-decisions.test.cjs`、交易组件回归与 `verifyLimbo`，再用 `verify-exchange.cjs` 核对重映射成品。

[0.48.0 工作台换件与整套试装](work/integration/EXCHANGE.md#fit-0480)配套 `expedition-exchange-0.48.0.jar`。沿用 Silent Gear 1.20.1-3.6.7 原件及现有依赖，无新增下载。联用 `part_fitting`、`gear_specialties`、`loadout_review`，整套维修与远征观测可选。校验原配方标识、实现、余件与工作台事件顺序。组件指纹见[离线记录](PROGRESS.md#fit-0480)。

[0.47.0 换装对照](work/integration/EXCHANGE.md#swap-0470)沿用原有模组与离线编译依赖，无新增外部下载。使用同版联动包与 `expedition-exchange-0.47.0.jar`。模块 `loadout_review` 独立，按已加载的远征、专长和整套维修配置提供对照。组件指纹与验证范围见[本轮记录](PROGRESS.md#swap-0470)。

[0.46.0 整套维修备料](work/integration/EXCHANGE.md#care-0460)沿用既有原版、Forge、寂静装备、神化及工坊依赖，无新增外部模组。使用同版联动包与 `expedition-exchange-0.46.0.jar`。模块 `set_service` 可独立关闭。离线检查增加原版铁砧调用顺序和成品维修校验，版本与指纹见[本轮记录](PROGRESS.md#care-0460)。

[0.45.0 远征观测](work/integration/EXCHANGE.md#field-0450)增加两份现有原件 `curios-forge-5.14.1+1.20.1.jar` 与 `EnigmaticLegacy-2.30.1.jar` 的只编译依赖，沿用 `MOZU_MODS_DIR` 和原件清单指纹。组件不内嵌第三方代码。停用对应模块时不需要读取这两套接口。用 `node --test work/integration/field-survey.test.cjs` 对照真实槽位标签、气源、头具资源与可选开关，`verifyPartSwaps` 复核打包后引用的接口。运行时物品是否注册及饰品配置是否启用还需进服检查。

[0.44.0 共用干线与停机盘点](work/integration/EXCHANGE.md#trunk-0440)沿用沉浸工程 10.2.0-183。用 `node --test work/integration/plant-trunk.test.cjs` 核对说明与可选开关，环境变量同下。组件离线验证包括真实泵与侧面接口、接头输入、干线流量和三台机组的队列访问。停机盘点只在玩家主动保存时使用 Forge 玩家数据键 `expedition_exchange_workshop_stock_v1`，不需要第三方存储依赖。

[0.43.0 持续带载与双人合测](work/integration/EXCHANGE.md#load-0430)沿用沉浸工程 10.2.0-183，无新依赖。设置 `MOZU_MODS_DIR` 指向锁定原件目录后运行 `node --test work/integration/plant-load.test.cjs`。组件的 `test` 覆盖双支路、供电与主动抽液收支、两人确认和独立计量，`verifyLimbo` 含 `verifyPartSwaps`，用真实模组类核对供电端、接头输出与流体接口注入。重映射后用 `node work/integration/verify-exchange.cjs` 检查交付物。

[0.42.0 电弧回收与产线瓶颈](work/integration/EXCHANGE.md#flow-0420)沿用沉浸工程 10.2.0-183 与现有 Forge 工具链，无新增依赖。用 `node --test work/integration/plant-flow.test.cjs` 检查说明、原料产量和首份启动成本。交易组件的 `verifyPartSwaps` 核验电弧排单与结算、多槽推进、流体出口和输电的原件注入及返回路径。

[0.41.0 工业吞吐与自供电](work/integration/EXCHANGE.md#line-0410)在既有沉浸工程 10.2.0-183 上实现。无需新增工业模组。使用 `node --test work/integration/plant-meter.test.cjs` 核对提示与配方。组件的 `verifyPartSwaps` 同步核对柴油机状态、七组计量和供电注入以及原机调用顺序。

移动光源仅供下一轮隔离客户端对照。两份 Forge 1.20.1 Beta 已在仓库外核对平台 SHA-512、文件长度及模组声明，均未安装。仅从项目发布页获取，下载前复核[已知冲突](https://github.com/ThinkingStudios/RyoamicLights/issues/6)。不得与其他动态光源叠加。未分发第三方文件。

| 客户端可选项 | 字节 | 本地复核 SHA-256 |
| --- | ---: | --- |
| [RyoamicLights 0.2.3](https://modrinth.com/mod/ryoamiclights/version/c2Th4NIB) | 160065 | `90eb8cda41d1781f8f99f2ddbee0fbe980a8e7864635ff0ba07162c7946b9b96` |
| [ObsidianUI 0.2.3](https://modrinth.com/mod/obsidianui/version/3UXTHiK6) | 212286 | `1f181e93507dda03e34419d970c90162b6f793d85d5dfcd47c405935dc0889a9` |

[0.40.0 多方块设施与点名人体型](work/integration/EXCHANGE.md#plants-0400)复用同一批原件。设置下文的原件目录后，用 `node --test work/integration/plant-workshop.test.cjs work/integration/limbo.test.cjs` 核对模板、配方和预览。组件新增两份汇总清单，仅含材料和批次信息，无第三方结构文件。离线导出模型沿用 `exportLimbo`，同行簿打开后选 A7 或在网址末尾加 `#A7` 查看同框。移动光源仍是 [可选候选](NEXT_TASK.md)，没有新增运行依赖。

[0.39.0 整机工坊与同行簿](work/integration/EXCHANGE.md#machines-0390)复用上版锁定原件与离线环境。用 `node --test work/integration/machine-workshop.test.cjs work/integration/economy.test.cjs work/integration/limbo.test.cjs` 核对 59 项清单、拆件去向与图鉴。组件构建后可用 `node work/integration/assets/limbo-gallery.cjs <新的本地输出文件.html>` 另存预览。无新增依赖。

[0.38.0 电工备料与成交回执](work/integration/EXCHANGE.md#wire-0380)继续使用同版机械动力、沉浸工程和 JDK 17。配置既有原件目录与离线依赖后，用 `node --test work/integration/wire-workshop.test.cjs` 核对源配方、供货和回收上限，组件测试 `WirePlanTest` 与 `WireMarketTest` 覆盖整批备料、折扣及窗口隔离。原件只读，未增加第三方依赖。

0.37.0 [工坊加工与替代](work/integration/EXCHANGE.md#factory-0370)沿用机械动力 6.0.8、沉浸工程 10.2.0-183、JDK 17 与现有原件目录。用 `node --test work/integration/factory-stock.test.cjs` 核对配方、包覆与冲压方法、模块开关和旧文件。组件的 `FactoryPlanTest` 核对加工和三笔委托的整批分摊。切换模块后用当前配置重新生成联动包。

0.36.0 [精密装配和代工](work/integration/EXCHANGE.md#precision-0360)沿用锁定的机械动力 6.0.8 和现有依赖。`precision_supply` 依赖 `career_orders`，关闭职业房委托时一并关闭。用 JDK 17 和下方原件配置运行 `node --test work/integration/precision-supply.test.cjs`，核对配方、抽取逻辑、13 种商品及转卖边界。独立组件的 `PrecisionPlanTest` 和 `WheelOrderTest` 核对概率、备料、库存和价格。

0.35.0 [以太组合备料](work/integration/EXCHANGE.md#forge-0350)沿用现有依赖。按下方配置原件目录后运行 `node --test work/integration/forge-planning.test.cjs` 核对组合和加工配方。独立组件中 `ForgePlanTest` 和 `ForgeSupplyTest` 核对分配、维修、待选奖励和批量，`verify-exchange.cjs` 核对成品。实际机器匹配、原料提取与费用仍需隔离实测。

0.34.0 [附魔工坊](work/integration/EXCHANGE.md#shelves-0340)沿用现有原件锁定清单，无新增模组。按下方配置 JDK 17、模组目录和原件缓存后运行 `node --test work/integration/shelf-workshop.test.cjs`，使用 JDK 的 javap 核对 Forge 严格匹配和沉浸工程回收筛选。组件测试包含 BenchPlanTest。历史对照使用 outputs 中各版已提交的模块清单，无需旧安装目录。

0.33.0 [校对与协作](work/integration/EXCHANGE.md#limbo-0330)沿用下方离线构建命令。注入验证另需锁定的 `dimdoors-5.4.4-1.20.1-forge.jar`，与既有六份原件合计七份，仅供验证。主源码编译仍用原有六份，维度门目标按类名可选挂接，不打包第三方代码。验证包含巨碑怪真实 SRG 目标及开发别名、Forge 两种映射下的格挡分支，不启动游戏。

0.32.0 边狱立体角色、环境与限时演出复用原版材质和 Forge，无新增模组。沿用交易组件的 JDK 17、Gradle 缓存与原件目录，离线运行 `work/l13/bridge/gradlew.bat -p work/integration/exchange --offline test jar verifyLimbo`。另需该缓存内 Forge 1.20.1-47.4.10 的开发映射与 SRG 版，缺失时校验失败。可加 `exportLimbo` 导出测试模型，再执行 `node work/integration/assets/limbo-gallery.cjs <新的本地文件.html>` 生成离线旋转预览和[命名表](work/integration/LIMBO_NAMES.md)。个人填写结果与预览文件都不随包发布。

`node work/integration/build.cjs` 可独立从已提交源文件生成当前配置版本的安装内容（现为 0.42.0，只写仓库 outputs，不自动安装）。交易、个人领取、工业维护、换件、重铸与拆解保护另需用同一份 Gradle 工具构建[独立组件](work/integration/LINE_COST.md#build)，并校验组件和数据。[神秘侧成长与领取](work/integration/EXCHANGE.md#arcane-0170)使用原有神化、维度门和神秘遗物，原配方核对见 [exchange.test.cjs](work/integration/exchange.test.cjs)。[潮眼、潮晶和终审](work/integration/EXCHANGE.md#limbo-0290)使用同版第 6 版边狱配置，沿用现有组件与原版粒子音效，不增加依赖。新版组件仍能读前五版配置，旧配置不启用潮眼和潮晶。[0.28.0 潮外遗址与三幕](work/integration/EXCHANGE.md#limbo-0280)使用第 5 版边狱配置。布景使用八种原版方块的模型，由个人展示实体构成。与 [0.27.0 合影和陪读](work/integration/EXCHANGE.md#limbo-0270)的第 4 版配置向下兼容，复用防具混搭和现有投影，不新增依赖。[边狱潮汐](work/integration/EXCHANGE.md#limbo-0260)与[边狱三异](work/integration/EXCHANGE.md#limbo-0250)的 48 格原创投影及插图资源由同版客户端组件内的字体资源提供。复核图集可用 Python 和 Pillow 执行 `python work/integration/assets/limbo_art.py --check`，构建和游玩无需 Pillow。[以太锻造与边狱](work/integration/EXCHANGE.md#limbo-0240)没有新增第三方依赖。配置 MOZU_MODS_DIR 后执行 node work/integration/relic-forging.cjs 核算原件配方、订单、战利品和工业成本。边狱事件需要同版联动组件、Dimensional Doors、机械动力和寂静装备。[高级工艺与订单回归](work/integration/master-materials.test.cjs)沿用下方的模组原件和 Forge 缓存，设置 MOZU_MODS_DIR 后可运行 node work/integration/master-materials.cjs 核对整批成本。构建与基础静态检查沿用本地源文件和提取缓存。[精加工回归](work/integration/precision-finishing.test.cjs)核验两类机器的八条配方。原生品质、维修和蓝图读取沿用同一批锁定原件，材料探针仅用于隔离测试。[部件专长回归](work/integration/gear-specialties.test.cjs)核验寂静装备成品与部件蓝图。组件编译和离线注入均需清单中的 Silent Gear 3.6.7 和对应 Silent Lib 原件，沿用 MOZU_MODS_DIR，禁止把原件打入组件。[防具混搭回归](work/integration/armor-sets.test.cjs)、[神秘防具与专长书回归](work/integration/relic-workshop.test.cjs)和[防具与大师委托回归](work/integration/armor-workshop.test.cjs)还需要 JDK 17 的 javap 核对原生附魔限制和铁砧事件。[跨区块读档回归](work/integration/line-logistics.test.cjs)、[产线与停机对照回归](work/integration/line-cost.test.cjs)、[供料与副产回归](work/integration/byproducts.test.cjs)、[跨渠道回归](work/integration/cross-market.test.cjs)、[职业房成本回归](work/integration/workshop-cost.test.cjs)、[工业回收回归](work/integration/recovery.test.cjs)、[逐批收支回归](work/integration/trade-batches.test.cjs)、[入门与工艺回归](work/integration/journey.test.cjs)、[生产与交货回归](work/integration/flow.test.cjs)、[回收与换件回归](work/integration/circular.test.cjs)、[经济回归](work/integration/economy.test.cjs)和[工艺回归](work/integration/workshop.test.cjs)使用 MOZU_MODS_DIR 下清单中的 25 份锁定原件、Forge universal 和 1.20.1 原版 client.jar（默认同一 Gradle 缓存，可用 MOZU_MC_JAR 指定）。独立组件编译时从 MOZU_MODS_DIR 读取并核验神化、Placebo、沉浸工程与机械动力，仅作编译依赖。verifyPartSwaps 任务连同寂静装备与寂静核心库共核验六个原件指纹，在字节码上检查重映射后的注入、外部接口、成交和电弧处理顺序，并用 Placebo 原函数核对经验点。锁定原件、材料回归及可选只读检查见[材料与工艺](work/integration/MATERIALS.md)。当前校验入口为 `work/integration/verify.cjs`，历史 `work/verify-integration.cjs` 依赖 v0.1.0 安装内容。完整校验 还依赖原模组资源提取缓存；需先提供清单中的完整模组集。两个提取脚本只读取 JAR，不运行模组：

```powershell
.\work\inspect-mods.ps1 -ModsPath 'D:\MinecraftInstance\mods'
.\work\l13\inspect-targets.ps1 -ModsPath 'D:\MinecraftInstance\mods'
node work/integration/build.cjs
node work/integration/verify.cjs
```

提取内容写入被忽略的 `work/mod-audit/` 和 `work/l13/audit/` 原始资源缓存；版本清单也会按实际输入刷新，检查差异，不能把不匹配版本误当锁定版本。第一阶段 `outputs/联动试用版-v0.1.0/文件清单.json` 保留用于迁移回归检查；各版本发布文件清单/静态结果是历史证据，安装内容可重建。静态检查不会证明游戏运行正确。

## 继续源码/API 审查

- DD 已核查源码提交：`DimensionalDevelopment/DimDoors@22eb5a58b242966b76340ee95e5dd75eeed32412`；证据 `audit/dimdoors-544-source-commit.json`。
- WDA 已核查源码提交：`Aureljz/WhenDungeonsArise-Forge-main@5d173247111ba44ef34100258465deff3665bce4`；证据 `audit/wda-source-commit.json`。源码分支与发布 JAR 资源不一定完全一致，运行目标以锁定 JAR 为准。
- `work/l13/audit-lib.cjs` 提供只读 ZIP/NBT 解析，可用 `node --test work/l13/audit-lib.test.cjs` 验证。
- `node work/l13/audit-content.cjs work/l13/bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar` 生成内容统计；`audit-schematics.cjs` 审查锁定 DD 模板；其他审查脚本见文件头参数。
- 原始模组 JSON、字节码/反编译全文和下载源码未提交；统计、兼容性结论、针对性几何/接口证据及测试必需夹具已保留。历史文档可能提到本机 `upstream/` 路径，需要时按以上提交重新获取，不应重新上传全文。

本机历史实例为 `C:\Users\hp\AppData\Roaming\.minecraft-forge-3`，早期审查目录为 `C:\mods`。它们是历史来源而非其他机器的默认安装目标。不要运行旧安装/迁移脚本来还原开发环境；不要把 `test-packs/tall-exploration` 或开发世界标记装进正式世界。

## 推送前检查

查看 Git 状态与待提交差异，确认只有当前阶段源码、配置、贴图、文档、必要证据；检查秘密信息、未跟踪依赖与备份排除规则。提交后普通推送并比对远程分支 SHA。系统凭据管理器负责认证，文档/脚本/远程 URL 不保存令牌。其他电脑需自行授权该仓库；本机授权不会随克隆转移。
