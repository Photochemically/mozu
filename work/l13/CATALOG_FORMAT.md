# L13 统一探索目录：开发格式

2026-11-06。格式已编译，尚无已批准并启用的建筑分级／权重配置，未做游戏加载验收。当前随 JAR 提供的唯一目录资源是 `enabled=false` 的设置；不是可玩地牢池。

2026-11-29 更新：Codex 首版五级权重基线已按本格式写入 29 座可交付地图的候选条目与竹门 `unstable_tier_weights [15,25,30,20,10]`，10 座待验地图留候选清单；`enabled` 仍为 false，自然入口关闭。数值与依据见 [FORMAL_TIERS.md](FORMAL_TIERS.md#2026-11-29-实现批次首版基线写入候选配置静态交付)，校验由 FormalTierBaselineTest 以强制 enabled 构造逐图逐级断言。

## 资源位置

- 全局设置：`data/expedition_bridge/expedition_dungeons/settings.json`。
- 候选：`data/<namespace>/expedition_dungeons/<path>.json`，候选标识为 `<namespace>:<path>`。同标识的数据包覆盖遵循 Minecraft 资源优先级。
- 此目录与主世界自然入口密度／门类型权重分开；这里只管理一扇已存在探索门的内容选择。自然生成器与开关已单独实现，见 [自然入口说明](NATURAL_ENTRANCES.md)。两者当前均关闭。

## 设置字段

| 字段 | 类型与约束 | 含义 |
|---|---|---|
| schema | 整数1 | 目录格式版本，不是存档版本 |
| enabled | 布尔值 | 当前为 false；开启前必须补齐所有等级候选和明确的不稳定等级权重 |
| unstable_tier_weights | 五个0～1000000的整数，合计大于0 | 依次对应I～V，相对权重；关闭时可省略，没有内置玩法默认值 |

## 每项候选字段

| 字段 | 类型与约束 | 含义 |
|---|---|---|
| schema | 整数1 | 候选格式版本 |
| provider | `wda` 或 `native` | 保留独立提供者，统一参与同级加权抽取 |
| target | 资源标识 | WDA为 `dungeons_arise:<结构名>`；原生为 `dimdoors:<生成器路径>` |
| tiers | 非空、无重复的1～5整数数组 | 可出现的等级；暂不提供擅自定案的分配表 |
| weight | 1～1000000整数 | 在每个兼容等级内的相对权重，不是百分比 |
| exits | WDA为1～4，原生为0 | WDA的perimeter模式按东、西、北、南选择岛缘出口，start_room／start_deck模式从起始房间和其他原房间选择，start_ladder使用梯脚主入口及其他原船体出口，start_mine使用已验证步行路线的地面入口及其他原组件出口，start_well使用原熔岩井沿外的地面入口及其他原地下房间出口，shore_dive按要求使用1～4处原建筑外干岸出口；原生0表示自动审查原裂隙：保留有效内部连接、改接外部出口，不是无出口 |
| environment | WDA必填，原生不允许 | 见下表；原生保留自带空间 |
| encounters | 可选；按等级 1～5 键控的 token 数组，每层非空，token 目前仅 `hostile_only` 与 `hostile_replace` | 等级遭遇覆盖：`hostile_only` 在首次生成时移除友好/中立/被动清单内实体（未知 ID 保留，刷怪笼与后续补刷不动）；`hostile_replace` 必须在同层与 `hostile_only` 成对且同层有 `encounter_replacements` 名册，表示在被移除实体位置 1:1 生成名册怪 |
| encounter_replacements | 可选；按等级键控的实体 ID 数组，每层非空 | 替代名册：每位置用 种子⊕坐标 确定性抽怪，整批落点预检（边界/脚下支撑/实际碰撞/无流体/互不重叠）全部通过才写世界，失败回滚并隔离实例；只允许已审查类型（当前 zombie/skeleton），名册随选择快照持久化，重进不重复生成 |
| encounter_size | 可选，S/M/L/X | 按地图档位分别增加 0/2/6/10 点，只在读取目录时计算。分档与选图概率相互独立。L/X 的 IV、V 需要能负担固定近战、远程、双精英和 V 首领。只给已核对布局的遗骸与宫殿提供独立分区站位，其他图仍依赖可替换位置 |
| encounter_budget | 按等级键控。分档条目使用 battle_points，旧格式使用 budget。潜在角色为 melee、ranged、mobile、elite、boss | 每级需 hostile_only 且不能混用固定替代。角色配置包括 cost、weight、cap、entities。等级限定可选角色和物种，实际名册可更窄。原生敌人按 retained_cost 先扣费 |
| encounter_sites | 可选的有序分区数组，每区 1～4 个整数三元组 `[x,y,z]`，表示相对结构锚点的脚位。随选择快照保存 | 仅限有对应等级预算的干地外围堡垒。两翼各限一区，不得重叠或侵占门廊。省略时沿用原站位来源，显式空数组或非法坐标拒绝加载。见[堡垒试点](ECOSYSTEM_EXTENSION.md#fort-sites) |
| reinforcement_waves | 单个 encounter_budget 档内的可选整数，默认 0。I～III 只能为 0，IV 最多 1，V 最多 2 | 每波预留 3 点，要求该级有 1 点近战僵尸和 2 点远程骷髅。首发可用点数为 battle_points + 档位加成 − 预留。快照只写结算后的首发 budget、size_bonus 和波次数，不再次加点。详见[生态配置](ECOSYSTEM_EXTENSION.md) |
| respawn_roster | 可选的目录条目补刷覆盖 | 仅用于自然补刷，过滤、权重和各上限独立继承，见[名册优先级](ECOSYSTEM_EXTENSION.md) |

| environment字段 | 约束 | 含义 |
|---|---|---|
| first_free_y | -64与320之间的整数，不含端点 | 规划地表上方第一层；真正口袋仍须通过完整高度检查，此范围不保证可生成 |
| padding | 4～64整数 | 建筑外平坦支撑范围，给出口留位置 |
| rim | 1～64整数 | 外缘渐薄范围 |
| foundation_depth | 4～128整数 | 基础厚度；地下建筑仍须核对原模板完整范围 |
| surface | `grass`、`rock`、`water` 或 `void` | 草地／岩地／有实体底部与干岸的水域；void保留悬空原建筑，不生成地形 |
| water_depth | `water`必填2～64整数；其他表层省略或0 | 水面第一层为first_free_y，海床第一层为first_free_y-water_depth；随选择快照保存，没有正式默认水深 |
| boarding | 可选布尔值，默认false；仅water可为true | 完整原建筑放置后补建干岸至原船体的栈道；无合适路线时保留并隔离实例，不拆墙或换建筑 |
| entry_mode | perimeter（默认）、start_room（要求rock）、start_deck（必须与void成对）、start_ladder（仅小飞艇、grass/rock干地）、start_mine（仅蘑菇矿井、grass/rock干地）、start_well（仅灼热矿井、rock干地）、shore_dive（仅typhon、water且boarding=false） | 依次使用岛缘、地下原通道、空中原平台、原梯脚、已验证步行路线的地面入口、原熔岩井沿外入口、海床建筑干岸潜水入口。机械巢穴专用原闸门外桥面；其他原组件选择额外出口。找不到全部要求位置时拒绝开放 |

WDA出口支持岛屿边缘、地下原房间和空中原平台选址，不能当作所有大型建筑内部路线已完成。原生候选必须能解析到同标识的单 schematic 生成器与模板；不会把不支持的生成器默默替换成其他房间。新增建筑模组需要新增受检查的提供者，不能只伪造命名空间绕过接口约束。

水域先建底部／侧壁再放水，入口与出口位于干岸；施工期间暂存本实例水流更新，原结构完整放置后按预算释放。原WDA的水面／海床高度查询保持区别。具体边界、海洋建筑原定义及未完成的登船路线见[水域环境模块](WATER_ENVIRONMENTS.md)，不能只切换water就认定建筑已适配。旧干燥候选／保存快照省略water_depth时保持原行为。

登船模块的 `boarding: true` 随首次选择固定；先完成原建筑与栈道，再恢复水流、安装出口并激活。旧快照缺少boarding时保持false。栈道普通可拆改，重进不重铺。搜索边界、正常一格跳跃和原船体静态检查见[登船路线](SHIP_BOARDING.md)，未自动确定正式船只候选或等级。

## 选择、重载与失败处理

地下入口的 `entry_mode: "start_room"` 随首次选择保存，先完成原建筑，再从原水平通道寻找安全平台。首次与再次进入使用同一起始房间入口；出口数量不足时保留并隔离实例。实际模板证据、岩层限制及未适配矿井见[地下入口](UNDERGROUND_ENTRIES.md)。

先保存每名玩家本次进入的边狱结果。分流时不选内容、不分配地牢；正常分支第一次选择会固定实际等级、候选、目标、权重与环境／出口快照。资源重载只改变尚未选择的入口，不能重置已选或已生成实例。

同实例共享一份选择，各玩家保留自己的操作与锚点。生成失败保留预留及快照并隔离，不自动换房间、重放建筑或删除区块。切换出口重试不能重抽未完成的离开结果。已生成实例不依赖当前候选仍存在才允许返回。

资源加载先校验整份新目录，再替换旧快照；非法条目使本次目录加载失败。尚未验证与整包 `/reload` 事件顺序的兼容性。开启目录不代表自然入口、战斗、奖励与保护系统都已完成，不能单独作为发布开关。

空中 `void`／`start_deck` 的细则见[模块说明](AERIAL_ENVIRONMENTS.md)。仍保留旧环境字段格式，但first_free_y、padding、rim、foundation_depth在此模式下不生成地基；原建筑完整范围与16格隔离余量不变。机械巢穴使用[专用桥侧入口](MECHANICAL_BRIDGE_ENTRY.md)，找不到合格原桥平台仍拒绝开放；小飞艇使用[专用梯脚入口](SMALL_BLIMP_ENTRY.md)，原规划的first_free_y仍供原生成器使用，施工地面第一空层改由实际最低梯子推导；不改变原组件高度关系，不自动加入可用池。旧快照保留已有到达点，新规划拒绝为小飞艇使用其他模式。

蘑菇矿井的 `start_mine` 规则见[稀疏空间与地表入口](MUSHROOM_MINE_ENTRY.md)。原规划first_free_y仍供生成器使用，施工地面第一空层由完整主体最低Y推导，地基不进入任何原组件。新规划不允许用perimeter/start_room代替，旧快照仍可读取并保留既有位置。完整八件、原接口、真实路线和出口数量都必须通过后才开放。

灼热矿井的 `start_well` 规则见[原熔岩井沿入口](SCORCHED_WELL_ENTRY.md)。保留原规划和全部组件坐标，施工地面第一空层取原井底加13；核对完整原井／四件大厅、原熔岩、井沿路线与竖井。施工暂存本实例水与熔岩tick，完工后按预算恢复；不删除危险或保证安全下井。新规划不允许用其他模式代替，旧快照可读；保存格式仍为5。

海床建筑 typhon 使用 shore_dive。原件相对海床的偏移固定，水深须覆盖双格潜水路线（4～64）。环境从候选显式读取，正式值待定。主门和附加门都位于经过检查的干岸，施工后核对原危险和水道。详见[海床与干岸潜水入口](TYPHON_DIVE_ENTRY.md)。

灯塔 lighthouse 使用 grass 或 rock、perimeter 和关闭的 boarding。firstFreeY 传给原生规划器。新实例施工采用实际塔底（规划首个空层减 2）推导地面以保留原台阶，出口和保存方式沿用岛缘规则。详见[灯塔入口](LIGHTHOUSE_ENTRY.md)。

掠夺者风车 illager_windmill 沿用干地 perimeter，关闭 boarding。草地开发案例地表为 96，原塔底为 93。沿用原生刚性塔身与 terrain_matching 农田，施工后检查所有指定出口到原石阶的旱路。详见[风车入口](WINDMILL_ENTRY.md)。

商人营地 merchant_campsite 沿用干地 perimeter 和关闭的 boarding。草地案例为规划首个空层 96、地基深度 16。生成后检查所有指定出口、每顶原帐篷以及中央地图箱。见[商人营地入口](MERCHANT_CAMP_ENTRY.md)。

掠夺者营地 illager_campsite 使用干地 perimeter，关闭 boarding。桥接沿实际地面搜索所有指定出口、原帐篷内部和火圈外的一处落脚点，保留围住地图箱的四处信号营火及原遭遇点。见[掠夺者营地](ILLAGER_CAMP_ENTRY.md)。

草原小屋和蘑菇小屋使用干地 perimeter。桥接按原件拼装结果核对两种草原门道、废墟机关或蘑菇屋云杉台阶，再检查岛缘出口到屋外的路线。[小屋入口与配置范围](GROUND_HOUSE_ENTRIES.md)。

浴场 bathhouse 使用干地 perimeter。桥接在完整模板外从原岛面搭设垂直脚手架，按所选中层从西侧或东侧进门，保留原池水。已占用且会覆盖战利品箱的屋顶接口在规划时拒绝。见[浴场入口](BATHHOUSE_ENTRY.md)。

渔屋 fishing_hut 使用 perimeter，支持干地或 water 水深 2、3。水域 boarding=true 在岸与可达原码头之间补一块橡木板；关闭时保留水道。更深水会使原云杉柱脚悬空。[渔屋入口与水线](FISHING_HUT_ENTRY.md)。

许愿井采用 grass 或 rock 的 perimeter，boarding 关闭。WDA 默认起始池要求完整效果件；显式重新指定其独立无效果池时才接受无云主体。[许愿井的起始池与井沿](WISHING_WELL_ENTRY.md)。

巨型蘑菇 giant_mushroom 采用 grass 或 rock 的 perimeter，boarding 关闭。红色要求四件主体和一个原骷髅附件，双生要求八件主体和两个附件。地面出口连接首段原菌柄。[巨型蘑菇入口](GIANT_MUSHROOM_ENTRY.md)。

丛林树屋 jungle_tree_house 使用 grass 或 rock 的 perimeter，boarding 关闭。施工地面为实际主体原点上方 6 格；若原生首件为根部，则相对目录名义地面增加 16 格。[丛林树屋的地面对齐](TREE_HOUSE_ENTRY.md)。

废弃神庙 abandoned_temple 使用 grass 或 rock 的 perimeter，boarding 关闭。根原点为名义地面首个空层减 3；原道路通过 terrain_matching 放在地面下一格，刚性灯饰与敌人沿原接口连接。入口为原石阶或墙外五格脚手架。[废弃神庙入口](ABANDONED_TEMPLE_ENTRY.md)。

绿林酒馆 greenwood_pub 使用 grass 或 rock 的 perimeter，boarding 关闭。施工首个空层为实际主体原点加 20，比目录名义首个空层高一格；原图坐标保持不变。必须保留原地下首段楼梯，处理器严格匹配原三条规则。[绿林酒馆入口](GREENWOOD_PUB_ENTRY.md)。

蘑菇村庄 mushroom_village 使用 grass 或 rock 的 perimeter，boarding 关闭。地面保持名义高度，主体原点低一格；各附属通过主体的 12 个原接口拼接。原半砖坡及全部生成房屋入口必须与指定出口连通。[蘑菇村庄入口](MUSHROOM_VILLAGE_ENTRY.md)。

山贼村庄 bandit_village 使用 grass 或 rock 的 perimeter，boarding 关闭。道路保留 terrain_matching，地块与遭遇保留 rigid；不改变原池权重。检查原入口与全部外侧通路，house_1 和 house_4 各允许一块经过空位检查的外侧垫步。deco_3 沿用已批准替代。[山贼村庄入口](BANDIT_VILLAGE_ENTRY.md)。

掠夺者堡垒 illager_fort 使用 grass 或 rock 的 perimeter，boarding 关闭。地面保持名义高度，底层主体原点低 8 格；要求完整八件主体和真实连接的原房间/敌人。原主体外的五格支撑脚手架接入可达的西侧或东侧原通道，检查全部指定出口。原池权重不变。[堡垒入口](ILLAGER_FORT_ENTRY.md)。

山贼高塔 bandit_towers 使用 grass 或 rock 的 perimeter，boarding 关闭。原绝对起点 135，经原生 groundLevelDelta 后首件 Y=134；施工首个空层取全部原组件最低 Y，不填入稀疏模板空气。要求真实完整的塔身上下端和横桥连接；从安全断桥末端以支撑脚手架接入原平台。原房间空项、池权重及刷怪装备不变。[山贼高塔入口](BANDIT_TOWERS_ENTRY.md)。

斗兽场 coliseum 使用 grass 或 rock 的 perimeter，boarding 关闭。名义地面经原生 −3 偏移和 groundLevelDelta 后，主体原点低 4 格；施工首个空层为主体原点加 2，保留原拱廊地板上方空气。完整四象限、11 个骷髅附件和 1 个幻翼刷怪件均需实际存在；通过原拱门到达外圈拱廊，保留 beard_box 的完整预留范围。[斗兽场入口](COLISEUM_ENTRY.md)。

修道院 monastery 使用 grass/rock 的 perimeter，boarding 关闭。施工首个空层取原 start 原点加 4（名义值加 3），保留四间底层房间、完整屋顶及原生选择的全部翼楼/居民附件。先走原地面通路；没有外门时在原楼梯房窗台两侧的空气位置添加五格有支撑脚手架。保留桥段两个原入口造成的一格高差、农园水位/作物及原村民和铁傀儡，保留 beard_thin 预留范围。此适配不等于正式难度分级。[修道院入口](MONASTERY_ENTRY.md)。

刻律涅牝鹿的尸骨 ceryneian_hind 使用 grass/rock 的 perimeter，boarding 关闭，保持名义岛面及原 −16 高度偏移。三件完整骨架必须存在；通路到各段露出骨架旁，不自动挖出原地下宝箱。分批核对 4523 条原非连接方块记录，保留旋转骨轴、黄金与原战利品。池文件内部 aquatic 名称不决定环境；原注册资源路径和群系为沙漠。[尸骨遗迹入口](HIND_ENTRY.md)。

蚀败之楼 infested_temple 使用 grass/rock 的 perimeter，boarding 关闭。保留原高处根节点及完整四层外壳、12 层内部和选中房间/刷怪附件；背景首个空层取原基座加 1（名义值减 10）。经原西侧两级台阶进入底层外廊，不自动拆墙或改建内部通路。核对原宝箱和刷怪配置，实际随机图及完整上下层探索待验收。[蚀败之楼入口](INFESTED_TEMPLE_ENTRY.md)。

瘟疫疯人院 `dungeons_arise:plague_asylum` 必须用 `rock/start_room`。原绝对起点及 bury 扩展保留，完整范围上方至少四格岩层；不套用地表入口。正式等级/权重与地表高度仍需另行配置，不因本批适配而自动纳入正式池。见 [地下原房间入口](PLAGUE_ASYLUM_ENTRY.md)。

繁花之宫 `dungeons_arise:shiraz_palace` 使用 grass/rock 的 perimeter，boarding 关闭。保留原 +16 高度图偏移，岛面首个空层派生为基座 +33（名义值 +16），经两端支撑的九格脚手架桥连接原北侧花园。正式环境/等级仍未定案；原目录 42 模板中只有 41 份在池，不自动启用 husk_elite_0。见 [繁花之宫入口](SHIRAZ_PALACE_ENTRY.md)。

荆棘城堡 thornborn_towers 采用 grass/rock + perimeter、boarding=false。保持原绝对根 Y=129，背景首个空层按全部选中组件最低 Y 派生；从原断桥或原封口侧边接入，不填埋下层塔身。沿用原 medium_terminator 的 2→3 资源别名；不是新替代。见 [荆棘城堡入口](THORNBORN_TOWERS_ENTRY.md)。
