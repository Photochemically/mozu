# 五级地牢怪物生态（2026-12-12 实现批次，静态交付）

将补刷名册、首次遭遇与点数预算整合为可配置、可扩展的五级怪物生态。正式候选池与自然入口保持关闭；本批未安装、未实机。配置与逻辑分离，后续平衡只改 `expedition_dungeons/settings.json` 与各图预算条目。

## 1. 五级自然补刷系统

### 1.1 三层决策（`InstanceRespawnRoster` + `InstanceSpawnGuard`）

守卫只在 `MobSpawnType.NATURAL` 与地牢/边狱维度生效；刷怪笼、结构预置、召唤、命令与主世界路径完全不经过本层。三层按序：

1. **过滤**：`pocket_by_tier` 是允许名单（旧格式不变）。缺层不过滤；显式空名单禁刷。tier 0（无归属口袋/金门奖励房）继续空名单保持安静。
2. **权重**：新 `pocket_weights_by_tier` 给同层实体相对权重，放行率 = 权重 ÷ 层内最大权重（最高权实体保持全速）。判定是**确定性哈希**（位置⊕类型），同一地点同一怪重进/重载/审计不翻转。缺省权重=全速（旧行为不变）。
3. **并发上限**：新 `respawn_cap`：
   - `max_per_instance` + 可选 `per_tier` 覆盖：每实例（按口袋 bounds）存活的"名册名单内敌对实体"总数上限。
   - 可选 `per_entity`：单类上限（苦力怕 4、女巫 2、末影人 2）。
   - 计数语义 = **名册名单内类型**（Enemy 判定）：首次遭遇小队（预算/替代）、同类型刷怪笼产物与补刷怪共享额度 → 天然防止"预算小队 + 补刷"叠加泛滥；**按口袋计数与玩家数无关，双人不翻倍**。
   - 清怪后计数回落，补刷恢复 → 保留"玩家通过照明和清理建立安全区域"的边界（照明区原生谓词不刷、清怪区额度释放）。

### 1.2 光照研究（不取消光照限制）

实测：二级营地天然光照显著抑制补刷；遮光暗室（方块光 0、遮天光）内 8 只僵尸自然入场。结论：

- 原版 `Monster.checkMonsterSpawnRules` 要求低方块光（配合局部亮度抽值）。黑虚空口袋无天光，建筑内自带光源的区块天然免疫补刷，黑暗区才刷。
- 这**正是既定玩法边界**（照明建立安全区），因此**不修改任何光照判定**：守卫不碰光照，玩家照明区天然安全，暗区产生持续威胁。
- 补充说明：口袋维度 `has_skylight=false`，露天概念不适用；"遮光"主要指遮断方块光与上方实体光。诊断层已有亮度样本记录（PocketSpawnWatch 证据字段）。
- 若后续希望弱化而非取消光照限制，应在数据包侧替换口袋群系生成谓词——本轮不做，避免破坏照明玩法。

### 1.3 双人不重复叠加

- 数量：上限按口袋（非按玩家）→ 两人在场不产生双份上限。
- 强度：地区难度（regional difficulty）会随人数上升——原版机制，口袋补刷的每组数量（minCount/maxCount）不变，威胁随地区难度温和上升；不加倍补丁。
- 实测项：两人同实例对照（同一口袋、同一暗室、计数上限行为）。

## 2. 点数预算与怪物模组联动

### 2.1 角色与预算扩展（`EncounterBudget`）

- 角色扩为六类：`melee`（近战）、`ranged`（远程）、`mobile`（机动）、`control`（控制/压制）、`elite`（精英）、`boss`（首领）。未知角色配置期拒绝。
- **环境适配**：角色可声明 `environments`（default/water/void/interior，缺省=全环境）。`environmentKey(spec)` 按岛面（water/void）与入口模式（interior）推导；不匹配的角色不进抽取 → 水域图不抽地面重装、空中图不抽需要地面的组合。环境排除可导致少刷（绝不强行塞不适配怪）。
- **首领唯一上限**：boss 角色强制 `cap=1`，每实例最多一只；抽取确定性（同种子同小队）。
- **威胁点数**：沿用既有 cost/weight/cap 与"保留敌对模板实体按 melee 成本折减"；不同等级写不同预算/池/组合限制即可（数据驱动）。

### 2.2 BiC / MM / 神化审查结论

字节码级审查（JAR 反编译，2026-12-12）归档于 `audit/monster-ecosystem-review.json`：

| 实体 | 定位 | 审查结论 |
| --- | --- | --- |
| born_in_chaos_v1:zombie_bruiser | elite/melee | Monster，重装近战，无破坏/召唤/复活 |
| born_in_chaos_v1:decrepit_skeleton | ranged | Monster，远程，无特殊机制 |
| born_in_chaos_v1:siamese_skeletons | ranged | Monster，仅免疫单一伤害类型，无召唤（左/右孪生是独立实体） |
| born_in_chaos_v1:skeleton_demoman | control | Monster，远程爆炸物；死亡覆写仅授予击杀者成就，无死亡爆炸；爆炸方块破坏受桥接口袋环境保护拦截 |
| born_in_chaos_v1:phantom_creeper | mobile/control | 继承 Creeper（隐身+爆炸），无召唤；爆炸方块破坏被环境保护拦截，保留实体伤害 |
| born_in_chaos_v1:door_knight | elite/melee | BreakDoorGoal；桥接口袋内非玩家拆门被 LivingDestroyBlockEvent 拦截 → 机制降级为近战，不威胁结构 |
| born_in_chaos_v1:fallen_chaos_knight | boss | HP/攻击显著（≈40/20），BreakDoorGoal（同上被拦），die 覆写仅掉落战利品，无复活阶段 |
| born_in_chaos_v1:supreme_bonescaller | boss/ranged | ≈65 HP，远程=魔法箭矢抛射物，无召唤（名称误导） |
| born_in_chaos_v1:bone_imp | mobile | 无召唤（BoneImpMinion 是独立实体） |
| born_in_chaos_v1:firelight | mobile | 飞行近战（FloatGoal），无特殊机制 |
| born_in_chaos_v1:nightmare_stalker | elite/boss | BreakDoorGoal（被拦），高属性，无瞬移/召唤 |
| born_in_chaos_v1:skeleton_thrasher | melee | 普通近战 |
| born_in_chaos_v1:restless_spirit | mobile | 浮游近战 |
| **排除**：krampus、spiritof_chaos 等未审查 | — | 不进入白名单（配置期拒绝） |
| **MM 突变四怪** | V 级 boss 候选 | 大体型、召唤/分身（CreeperMinion、EndersoulClone）、地震波等复杂机制；**本轮不纳入**，待口袋内行为实机核对后再审 |

- 预算白名单分层：`REVIEWED_REPLACEMENTS`（1:1 位置替代，仍 {zombie, skeleton}，位置审核严格）与 `REVIEWED_BUDGET_MOBS`（预算池，上述审查清单）。两者都配置期强校验，未审查实体到不了生成。
- **来源分离**：预算只约束首发小队；首领 AI 召唤物、刷怪笼、补刷、结构预置各自独立。补刷上限只数名册名单类型；召唤物不占预算额度但可能占补刷计数（类型在名单内时，保守无害）。
- **神化不叠加**：预算直写路径（EntityType.create + addFreshEntity）不经自然生成管线 → 无词缀/精英/首领转换（既有证据保持）。口袋 NATURAL 补刷的原版怪仍可能吃神化词缀装备（维度首领表不含 dungeon_pockets）——保持单列观察项，不在本轮改动神化配置。

### 2.3 配置样例（settings.json 与夹具）

生产目录继续**不写预算数值**（FormalTierBaselineTest 锁定"生产无预算"）；样例预算在测试夹具 `expedition_dungeons_test/merchant_campsite.json`。settings.json 新写入：

- III~V 权重：zombie 100 / skeleton 70 / spider 40 / cave_spider 25 / creeper 12 / witch 8 / enderman 4（对齐桥接注入权重，权重放行率=权重÷100）。
- 上限：tier 2/3/4/5 = 10/14/16/20；per_entity creeper 4 / witch 2 / enderman 2。
- `by_door`：ember（III~IV）偏近战重装（zombie 120、skeleton 50~60，上限略降）；echo（IV~V）偏远程机动（skeleton 120、enderman 8、creeper 14）。字段级回退：未覆盖字段用普通层。

## 3. 精英与首领机制

- I 级安全探索为主（名册空、NPC 保留）；II 级普通敌人（zombie+skeleton 补刷）；III 级组合+少量精英（spider/cave_spider + 预算 elite 角色）；IV 级双人配合与精英遭遇（witch/creeper 补刷 + 预算 elite/mobile/control）；V 级高威胁组合与适量首领（enderman 补刷 + 预算 boss 角色）。
- **首领身份与完成持久化**：boss 角色实体生成时打持久标签 `expedition_bridge:boss_budget_boss_<draw>`（`BossEncounter`，同种子同抽序稳定）；新增 `BossDefeatEvents`（LivingDeathEvent，LOWEST）把该标签的最终死亡记入 `PortalRecord.defeatedBosses`（幂等、已随存档持久化）。重进/重载不重抽小队，完成状态不丢。
- **特殊死亡阶段**：BiC 审查显示本批 boss 候选无复活覆写；以死亡事件为完成判定。若实机发现阶段/复活（如末影龙式多阶段），完成判定改为"最终死亡"后复核——模组机制待实机核对。
- **召唤物**：来源是实体 AI（非 NATURAL），守卫不拦截、预算不计数；数量风险由 per-entity 上限与口袋规模约束，实机观察后调。
- **一次性奖励**：B4 内容。本轮只完成状态持久化与判定挂接；奖励表、领取界面与成长材料均不实现。
- **避免强化叠加**：见 2.2 神化条目；精英/首领来自预算直写路径，不叠加神化与地区难度转换。

## 4. 余烬/回响专属门生态

- 复用 Codex 已入库的门型身份（`PortalRecord.door()`）、专属池（illager_fort/scorched_mines、bandit_towers/thornborn_towers）与存档（schema 8 typedDoors），**不重复开发门方块/模型/动画/音效**。
- 独立生态配置能力 = `respawn_roster.by_door`（权重/上限字段级覆盖）+ 专属池地图各自的预算条目（按 tier 配置）。余烬主题（重装/防御/火焰压力）：补刷偏近战、上限收紧；回响主题（机动/远程/控制）：补刷偏远程机动。专属池地图的预算角色池可配置 boss/elite/mobile 侧重——当前只预留能力，生产数值待样例验证后写入。

## 5. 跨维度怪物审查补充

- **灵魂沙峡谷**：8 种 BiC 空间相容候选（bonescaller 11、supreme_bonescaller 1、baby_skeleton 25、siamese_skeletons 16、decrepit_skeleton 20、restless_spirit 20、skeleton_demoman 12、skeleton_thrasher 8）与原版骷髅/恶魂共存（NETHER_END_SPAWN_REVIEW 数据）。其中 5 种已在预算白名单（supreme_bonescaller/siamese/decrepit/demoman/thrasher/restless）。日常遇敌参数仍待样本（§4 建议保留）。
- **绯红森林**：火光（firelight）是唯一 BiC 空间相容候选（15），已入预算白名单（mobile）。
- **末地城**：shulker 等来自结构专属生成表，属结构预置路径（范围外），NATURAL 守卫不涉及；末地中型岛屿幻影苦力怕已有自然来源证据。
- **BiC 原生入侵预警排查**（对应主岛观测后出现的 minibosseswarning）：字节码级核查确认——
  - `BadFeelingactivationProcedure` 由 `BadFeelingMobEffect.applyEffectTick` 调用；触发=BiC 游戏规则 `theappearanceofthenightmarestalker` 开启 + 世界时间 60500~60700 + 玩家持有 bad_feeling 效果。
  - 该过程**零实体生成**（无 addFreshEntity/爆炸），只播放 stalker_roar_distant 音效并发送 stalkerwarning / minibosseswarning 消息——是"夜魇出没"氛围提示，不证明首领入场。
  - 效果的施加路径仅 `WarningSoundProcedure`（同窗口内给实体加效果），其在锁定 JAR 中无被引用调用点（MCreator 未接线或经生成事件桥），实际触发路径待实机核对。
  - 处置：**无需桥接改动**；与猩红门 BAD_FEELING 广播分开记录（桥接走 `CrimsonDoorEvents`，此链走 BiC 效果 tick），实机时分别观察。
- **末地主岛**：已取得 72 次原生拒绝、0 入场的对照证据（既有记录），保持。

## 6. 验证与限制

- 新增测试：RespawnEcosystemRulesTest（5）、EncounterEcosystemTest（5）、BossEncounter（并入前者）。既有 InstanceRespawnRosterTest/PocketRespawnConfigTest/EncounterBudgetTest 全部保持通过（旧格式与 1:1 替代语义未破坏）。
- 全量回归（最终计数随构建回执）；编译、jar、reobfJar 成功。未安装、未实机，正式池与自然入口关闭。
- 存档兼容：本批无存档格式变更；schema 8（typedDoors，Codex 批次）不受影响。
- 待实机：权重放行率实际比例、每实例上限在真实补刷节奏下的行为、双人上限对照、暗室光照结论复现、boss 死亡记录与重进持久化、ember/echo 覆盖生效、BiC 预警触发路径。
- 待样例调校：III~V 权重与上限初值、per_entity 上限、ember/echo 覆盖数值、环境角色池的生产写入。
