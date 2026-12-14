# 特殊怪物兼容 P1 第一批（2026-12-14）

本批按 [DUNGEON_MONSTER_ECOSYSTEM.md](DUNGEON_MONSTER_ECOSYSTEM.md#special-mob-compat) 的批次计划实施 P1 四种怪物。基线 `4516790`（上一轮三图投放修复），本批代码离线通过，未安装、未启动游戏；正式候选池与自然入口保持关闭，生产目录未引用四种怪物。

## 一、字节码复核结论（钉扎版本）

JAR 指纹与本批代码、契约测试共同锁定：

- Born in Chaos 1.7.5：`born_in_chaos_[Forge]1.20.1_1.7.5.jar`，SHA-256 `9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d`
- Mutant Monsters 8.0.8：`MutantMonsters-v8.0.8-1.20.1-Forge.jar`，SHA-256 `9a1835dd388a04c37acb1384e7c39650804103b3dd9d4b3910fd49022d18a4bf`

原始 javap 导出保留在本机 `work/l13/audit/special-mob-p1-*.txt`（按仓库约定不随源码上传，可重放）；结论摘要见 [审查回执](audit/special-mob-compat-p1-review.json)。

### 1. 孪生骷髅 `born_in_chaos_v1:siamese_skeletons`

- `SiameseSkeletonsEntity.m_6075_`（tick）每刻调用 `SiameseskeletonsticProcedure.execute`。
- 分裂条件：血量 ≤ 10。过程类调用两次 `EntityType.m_262496_`（= `spawn(ServerLevel, BlockPos, MobSpawnType)`，官方映射已核实）以 `MOB_SUMMONED` 直接生成 `siamese_skeletonsleft` / `siamese_skeletonsright`（顺序：先右后左），位置为父体所在方块，朝向复制父体；随后服务端无条件 `discard` 父体，并在非和平、非水中、未燃烧时给父体点 5 秒火。
- 子体不继承血量、装备、NBT 身份；子体为普通 Monster（躲避目标+受击反击），无再分裂路径。
- 结论：分裂是一次性「1 → 2」；父体消失不产生击杀；双子不在任何额度账本中。**兼容点**：家族账本 + 唯一继承人（收据与机制转让）+ 家族容量=双子名单长度。

### 2. 幻影苦力怕 `born_in_chaos_v1:phantom_creeper`

- `PhantomCreeperEntity.m_6469_`（hurt）**先**调用 `PhantomCreeperKoghdaSushchnostRanienaProcedure`，再检查两段免疫、再走 `Creeper.hurt`。因此任何一次 hurt 调用（即使随后免疫/零伤害）都会触发替换。
- 过程类在服务端连续两次以 `MOB_SUMMONED` `spawn` 生成 `phantom_creeper_copy`（偏移 -0.5/+0.5），复制朝向，随后 `discard` 父体。
- `PhantomCreeperCopyEntity.m_6469_` **不再**调用复制过程——副本不会再次复制（递归上限由钉扎字节码保证，代码层再加家族容量防御）。
- 副本为满血 Creeper 子类，其爆炸走原版 Creeper 路径，袋内地形由既有 `EntityMobGriefingEvent` 三层保护拦截。
- 结论：首次受击即「1 → 2 满血」替换；父体消失无击杀。**兼容点**：家族账本 + 继承人 + 副本容量上限 2。

### 3. 突变僵尸 `mutantmonsters:mutant_zombie`

- `LIVES` 同步数据初始 3；`m_7562_`（die）为空重写——前三次倒地**不触发** `LivingDeathEvent`，`dead` 不置位。
- `m_6667_`（die(DamageSource) 重写）：服务端时若在燃烧则 `setLives(0)`（火焰为永久击杀），记录 deathCause、清空目标、广播事件 3、`deathTime += 140`。
- `m_6153_`（tickDeath 重写）：`lives>0` 时 deathTime 计满 140 刻复活（血量=最大生命/4，lives--，deathCause 清空）；`lives<=0` 时 vanishTime 计满 100 后调用父类 `die(deathCause)`（此时 `LivingDeathEvent` 触发、`dead=true`）与父类 tickDeath → `remove(KILLED)`。
- 倒地期间再次受到致死伤害会再次调用 die 重写 → deathTime 再 +140（延长倒地，原生行为）。
- `ZombieResurrection.update`：复活点倒计时结束后按群系选僵尸类型（zombie/husk/drowned/zombie_villager），`EntityType.m_20615_`（create）+ `Zombie.finalizeSpawn(..., MOB_SUMMONED, ...)` + `addFreshEntity`，并挂 `TrackSummonerGoal` 跟随本体。入世界结果被忽略——取消加入不会报错。
- `SeismicWave.affectBlocks(Level, Entity)`：`Level.m_46597_`（setBlock，火焰写入）、`Level.m_46961_`（destroyBlock）、`Level.m_7471_`（removeBlock）直接改方块，不经过爆炸或破坏事件。受保护位置已由既有 `ProtectedBlockReplacementMixin`/`ProtectedBlockDestroyMixin`/`ProtectedBlockRemovalMixin` 兜底，但普通袋内地形会遭破坏。
- 结论：四段致死（3 次倒地复活 + 1 次最终消失）只产生一次 `KILLED` 移除；复活僵尸为无账本召唤；震波直写方块。**兼容点**：每家族复活僵尸上限 3 + 袋内震波地形效果整体拒绝（实体伤害/击退保留）。

### 4. 突变骷髅 `mutantmonsters:mutant_skeleton`

- 目标组：`ShootGoal`（优先级 0）、`MultiShotGoal`（多臂连射，优先级 0）、`ConstrictRibsGoal`、近战与闪避。
- `m_6667_`（die 重写）：先调父类 die（`LivingDeathEvent` 正常触发），随后服务端对 3×2×3 范围所有 LivingEntity 施加 7 点穿甲伤害（退场爆发），并生成 4 个 `MutantSkeletonBodyPart` 部件。
- `MutantSkeletonBodyPart` 继承 `Entity`（非 Mob）：绕开敌意普查、不可被击杀结算、有 despawnTimer 自毁与 WeakReference 主人引用。纯装饰部件，不占预算。
- 无倒地/复活循环：血归零 → tickDeath 默认路径 → `remove(KILLED)`。
- 结论：单体一次击杀结算；部件不需要额度。**兼容点**：原生能力计价（两格全占）+ 碰撞空间沿用现有整组落点预检（按实际碰撞体）。

## 二、兼容架构（为 P2/P3 复用）

新家族模型，与既有预算/机制/援军体系并排，不复制账本：

| 组件 | 位置 | 职责 |
| --- | --- | --- |
| `SpecialMobCompat` | `domain` | 数据注册表：家族根/子体名单、复活僵尸类型、复活上限、原生能力计数、四怪 ID |
| `SpecialMobFamily` | `portal` | 纯标签逻辑：根绑定、子体状态（heir/sibling）、召唤状态、家族判定（可无世界单测） |
| `SpecialMobEvents` | `portal` | 运行时收养：`EntityJoinLevelEvent` 内按类型+位置找最近的已标记根，收养子体/复活僵尸，超容量取消加入 |
| `SeismicWaveGuardMixin` | `mixin` | 袋内震波地形写入整体拒绝（可选依赖门控，签名契约测试钉扎） |
| `ReinforcementEvents.adoptReceipt` | `portal` | 收据转让：继承人以自己的 UUID 承接唯一一张援军收据 |
| 预算/机制侧 | `EncounterPolicy`/`MechanicRegistry`/`mechanics.json` | 解禁两种 BiC、登记四种原生能力与角色资格；原生能力占用每怪最多两项名额 |

**家族规则**（四种怪物通用）：

1. **首发预算**：特殊怪只能经 `reviewedRole` 进入预算角色池；家族定价写入角色成本（双子/双副本比普通近战多 1 点，突变怪按重型精英 7 点），由数据侧配；本批只写入固定工程门。
2. **原生能力入账**：孪生分裂、幻影替换各计 1 项原生；突变僵尸（倒地/复活+震波/复活）、突变骷髅（连射+退场爆发）各计 2 项原生。`nativeCount` 既扣机制名额（普通角色 1 名额、精英 2 名额），也参与守护受护资格判断——原生 2 的突变怪不能受护。
3. **家族容量**：双子/双副本容量=钉扎子体名单长度，超量加入被取消（防御性，钉扎行为只出两个）；复活僵尸每家族最多同时在场 3 只，超量取消加入（模组忽略 addFreshEntity 返回值，安全）。
4. **继承人唯一**：第一只被收养的子体是继承人——复制父体的援军收据（`Unit` 重绑为自己的 UUID）并 `MechanicState.transfer` 已付机制；其余子体为普通家族成员。守护/共生连线不重建（分裂断链，与既有断链语义一致）。
5. **击杀结算**：父体被 `discard` 不产生击杀；继承人 `KILLED` 唯一贡献援军进度（I～III 无援军、IV/V 一波两波上限不变）；子体/复活僵尸不带收据，不可能重复贡献；突变僵尸四段致死只在最终消失时产生一次 `KILLED`。
6. **存档重载**：家族标记写实体 persistent data + scoreboard 标签，子体与根都持久；`loadedFromDisk` 的实体跳过收养（标签自存档恢复）；中途保存不会丢失家族身份。
7. **范围**：所有收养只发生在探索地牢维度、`MOB_SUMMONED`、未从磁盘加载的加入事件；主世界/下界/末地/生活空间/其它模组召唤不受影响。

## 三、定价与投放建议（尚未写入生产目录）

| 怪物 | 建议角色/等级 | 建议单价 | 原生名额 | 建议权重 | 说明 |
| --- | --- | ---: | ---: | --- | --- |
| 孪生骷髅 | melee，III+ | 3 | 1 | 低（2） | 1 普通近战价 + 1 双子溢价；分裂后两半各弱于普通骷髅 |
| 幻影苦力怕 | melee，III+ | 3 | 1 | 低（2） | 首次受击换双满血副本，按双体溢价 |
| 突变僵尸 | elite，IV+ | 7 | 2 | 低（1） | 三段倒地复活+震波+复活召唤，重型精英 |
| 突变骷髅 | elite，IV+ | 7 | 2 | 低（1） | 多臂连射+退场爆发，重型远程精英 |

等待固定门实机后再调价与写生产条目；P2（夜魇、不安之魂、突变末影人）可复用家族模型，P3（爆破工、萤火、突变苦力怕）沿用爆炸/直写路径审查方法。

## 四、固定验收门

四扇工程门（同结构种子 20261104 的商人营地，`expedition_bridge:acceptance/` 命名空间，预算冻结）：

| 门 | 等级/门型 | 种子 | 预算 | 验证要点 |
| --- | --- | --- | ---: | --- |
| `camp_siamese_iii` | III 深色橡木 | 20261001 | 12（melee 孪生 3×2 + ranged 骷髅 2×3） | 血量≤10 分裂、双子收养、继承人收据、共享召唤额度满时不饿死分裂、重载 |
| `camp_phantom_iii` | III 深色橡木 | 20261002 | 12（melee 幻影 3×2 + ranged 骷髅 2×3） | 首击替换双副本、身份继承、副本不再复制、父体消失无击杀、援军进度单次 |
| `camp_mutant_zombie_iv` | IV 诡异 | 20261003 | 15（elite 突变僵尸 7×1 + melee 1×4 + ranged 2×2，一波援军） | 倒地/复活循环、火杀永久、复活僵尸上限 3、震波不破坏地形、单次 KILLED 结算 |
| `camp_mutant_skeleton_iv` | IV 诡异 | 20261004 | 15（elite 突变骷髅 7×1 + melee 1×4 + ranged 2×2，一波援军） | 多臂连射压力、部件退场、退场爆发、单体一次结算 |

实机步骤、成功条件与记录字段待合测时按 [ACCEPTANCE_FIXTURES.md](ACCEPTANCE_FIXTURES.md) 与 NEXT_TASK.md 的合测候选补充。

### 隔离场景预置（固定门命令与成功条件摘要）

每扇门用 `/expedition acceptance <id> <x> <y> <z>` 在隔离开发世界放置（同结构种子 20261104 的商人营地）。四门各自的可复现场景：

1. `camp_siamese_iii`：确认首发名单含孪生骷髅（家族根标记）；把一只打到 ≤10 血，观察同格生成左右双子、父体消失且无击杀广播；打掉两只子体，观察只计一次援军进度归属（III 级无援军，收据继承用 IV 级复验）；返回重进/重启后双子家族标记保留。
2. `camp_phantom_iii`：首次命中幻影苦力怕即观察双副本替换（无击杀）；副本不再分裂（继续击打无新副本）；击杀两只副本只计一次；重载后副本保留家族标记。
3. `camp_mutant_zombie_iv`：观察三段倒地（血量 0、约 7 秒后以 25% 血复活）与第四次消失（唯一 KILLED）；复活点生成的普通僵尸不超过 3 只同时在场；对倒地点火确认永久击杀；震波（砸地）后记录袋内地形不变、玩家仍受击退/伤害；一波援军在击败一名首发后正确触发且不与复活僵尸混淆。
4. `camp_mutant_skeleton_iv`：观察多臂连射与狭窄走廊压力；击杀后确认死亡爆发（近距穿甲伤害）、四只装饰部件退场且不影响击杀结算；重载后部件不残留。

以上步骤只在用户恢复测试、并入一次合并小测时执行；测试前先核对当前安装版本回执。

## 五、限制与未验证项

- 无需新增贴图或特效：四种怪物沿用自身模组模型，家族收养与震波拦截均为服务端逻辑，战斗提示复用既有 `combat_cues_v2` 徽记体系。
- 未启动游戏、未安装桥接；所有结论为字节码+离线验证。Forge 事件在实际整合包中的顺序、模组自身兼容仍需隔离实测。
- 幻影苦力怕在「被护甲完全吸收的一击」上仍会替换（hurt 先于伤害生效）——原生行为，实机记录。
- 突变僵尸倒地期间继续受击会延长倒地（die 重写再 +140）——原生行为；机制伤害管线对倒地实体仍正常结算（血量为 0，无实际生命损失）。
- 分裂断链不重建守护/共生连线；继承人仅继承自含机制（护甲/坚韧/狂乱/强壮/适应/共生）。
- 突变僵尸的复活僵尸不设 persistenceRequired，随原生规则自然消失；家族标记在卸载/重载后保留。
- 震波 Mixin 在 Mutant Monsters 缺失时经插件门控不应用（与 Create 守卫同模式）。
