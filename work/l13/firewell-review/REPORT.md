# Born in Chaos 1.7.5 火井与萤火离线兼容审查

2026-12-16 · [证据与指纹](firewell-review.json) · 核查脚本 `audit-firewell.cjs` · 反例测试 `audit-firewell.test.cjs`

只读审查。锁定本地原件 `born_in_chaos_[Forge]1.20.1_1.7.5.jar`（SHA-256 `9F242F4F3330F3D0D985F5F3CE9A92FE09016FF9C6162252F201D17009B28D7D`），复用 `audit-lib.cjs` 读 NBT、`javap` 读字节码，并只读对照桥接 P3 保护源码。不修改桥接、旧审查目录、根文档、配置或实例；本轮不调整玩法。

## 一、结论速览

| 对象 | 建议 | 依据 |
| --- | --- | --- |
| 火井 `firewell` | **原地保留** | 10×8×10 小结构：1 个 `firewell_d` 战利品箱 + 3 只常驻萤火 + 8 块熔岩，独立入池收益有限 |
| 萤火 `firelight` | **附属遭遇**（已入 P3 工程门） | 作为口袋遭遇怪；自然生成仅下界两群系 |
| 萤火 `firelight_not_despawn` | **随火井原地保留** | 结构常驻、非自然刷怪、`removeWhenFarAway=false`；P3 保护已覆盖其死亡写火 |

核心结论：**萤火死亡写的是 FIRE（不是熔岩），且 P3 保护无遗漏**——死亡过程仅一次方块写入且为 FIRE，已被 `FirelightDeathFireGuardMixin` 精确拦截；LAVA 只是粒子（`sendParticles`），点燃攻击者是实体状态（`setSecondsOnFire`），两者都不写方块，本就无需拦截。保护正确限定在「地牢维度 + 带 PocketIdentity 的口袋」，不误伤主世界/下界/非受管世界。

## 二、火井结构（锁定原件）

- 结构集 `firewell`：群系 `#stronghold_biased_to`、`WORLD_SURFACE`、`beard_thin`、spacing 65 / separation 9、salt 2021465820。
- 模板 `firewell` 10×8×10，776 方块。处理器 `minecraft:block_ignore`（忽略 `structure_block`）。
- 实体：`born_in_chaos_v1:firelight_not_despawn`×3（位置 (4.5,2.65,5.5)、(5.5,2.58,5.5)、(7.4,3.0,5.38)）。
- **8 块熔岩**：x=4~5、z=4~5、y=1~2，构成 2×2×2 熔岩池（静态结构方块，非刷怪/扩散源）。
- **1 个箱子** (6,1,5)，`LootTable=minecraft:chests/firewell_d`（非预装，开箱随机）。
- `firewell_d` 战利品 21 条目：`fire_dust`（权重 100 最高）、煤 80、骨 70、岩浆块 60、烈焰粉 50、金锭 35、岩浆膏 35、烈焰棒 35、铁锭 27、阴燃焦木 35、火焰弹 30、煤炭块 20、下界疣 15、经验瓶 15、金苹果 12、破碎头骨 10、暗金属碎片 7、暗金属堆 4、混沌种子 5、暗升级 5、安卢卡门 1；5~10 掷 + 0~3 加成。

## 三、萤火死亡过程（字节码）

`FirelightEntity` 与 `FirelightNotDespawnEntity` **共用**同一死亡链路，均在 `tickDeath()`（SRG `m_6153_`）中：

1. `deathTime`（`f_20919_`）自增，判等 20。
2. `deathTime==20` 时依次：`remove(RemovalReason.KILLED)`（`m_142687_`）→ `dropExperience()`（`m_21226_`）→ `FirelightDeathTimeIsReachedProcedure.execute`。

`FirelightDeathTimeIsReachedProcedure.execute(world, x, y, z)`：

1. 若 `ServerLevel`：`sendParticles(ParticleTypes.LAVA, x, y, z, count=3, 0.3)` —— **仅粒子，非方块写入**。
2. 取**下方**方块 `(x, y-1, z)` 的 `BlockState.canOcclude()`（`m_60815_`）。
3. `canOcclude()` 成立时：`setBlock((x,y,z), Blocks.FIRE, flags=3)`（`m_7731_`）—— **这是全过程唯一一次方块写入**。

关键区分（字节码核实）：

| 项 | 事实 |
| --- | --- |
| 方块写入 | 仅 `setBlock(FIRE)` 一次 |
| 粒子 | `ParticleTypes.LAVA`（`sendParticles`，无方块影响） |
| 熔岩 | **无**（不写熔岩，不触发熔岩扩散） |
| 实体伤害 | **无**（死亡过程不伤害实体） |
| 音效 | **无**（无 `playSound` 调用） |

## 四、萤火点燃攻击者（字节码）

`FirelightDProcedure` 挂 `LivingAttackEvent`（Forge），独立于死亡过程：

- 攻击者（`getSource().getEntity()`）必须是 `FirelightEntity` 或 `FirelightNotDespawnEntity`。
- 受害者是 `Player` / `Monster` / `Mob`。
- 受害者持盾**格挡**（`isBlocking()`，`m_21254_`）时跳过；否则 `setSecondsOnFire(2)`（`m_20254_`）。
- **不写方块**——这是实体着火状态，不是地形破坏路径，P3 无需也不应拦截。

## 五、萤火两个变种

| 变种 | 来源 | 消散 | 门槛 |
| --- | --- | --- | --- |
| `firelight` | `forge:add_spawns` → `crimson_forest`、`nether_wastes`（**下界**，权重 15，1~3/组） | `removeWhenFarAway` 默认 true | `FIRELIGHTSPAWN` 游戏规则 + 自然生成谓词 |
| `firelight_not_despawn` | 火井结构预置（**主世界**，非自然刷怪） | `removeWhenFarAway=false`（持久常驻） | `PersistenceRequired` |

两变种共用 `tickDeath` 死亡过程、`FirelightDProcedure` 点燃与 `hurt` 免疫（IN_FIRE / FALL / DRAGON_BREATH）。

要点：`firelight` 自然生成在**下界**（非主世界），故主世界 NATURAL 刷怪守卫（`OverworldSpawnGuard`）与其无关；火井的 `firelight_not_despawn` 是结构预置，也非自然刷怪路径，同样不受该守卫影响。

## 六、对照 P3 保护实现（无遗漏、无跨口袋、无误伤）

P3 的 `FirelightDeathFireGuardMixin` 用 `@Redirect` 把 `FirelightDeathTimeIsReachedProcedure.execute` 内的 `LevelAccessor.m_7731_(setBlock)` 重定向到 `SpecialMobEvents.firelightWrite`（SRG `m_7731_` 与开发映射 `setBlock` 双覆盖，`@Group(min=1,max=1)`）。

`firelightWrite` 只在「`state.is(Blocks.FIRE)` **且** `inExpeditionPocket(level,pos)`」时抑制（记录 `FIRE_KEPT`、返回 false），否则走原生 `world.setBlock`。`inExpeditionPocket` 要求 `ModDimensions.DUNGEON` 维度且该位置口袋带 `PocketIdentity` 附加。

核查结论：

- **保护遗漏**：无。死亡过程唯一一次方块写入就是 FIRE `setBlock`，恰被拦截；粒子（`sendParticles`）与点燃（`setSecondsOnFire`）不写方块，本就不需拦截。
- **跨口袋影响**：无。写火位置就是萤火自身位置，`getPocketAt(pos)` 判的是写火位置所在口袋；不会把火写进别的口袋。
- **误伤非受管世界**：无。主世界/下界/不带 PocketIdentity 的口袋都走原生 `setBlock`，萤火死亡仍正常留火。
- **not_despawn 覆盖**：有。两个变种共用同一 `FirelightDeathTimeIsReachedProcedure`，mixin 目标在共享过程上，故 `firelight_not_despawn` 若处于受管口袋，其死亡写火同样被抑制（尽管它未入名册）。

## 七、死亡取消、存档重载、熔岩扩散

- **死亡取消**：写火在 `tickDeath()` 内 `deathTime==20` 触发，而 `tickDeath` 仅在 `deathTime>0` 时被 `baseTick()` 调用，`deathTime` 由 `die()` 置 1。若 `LivingDeathEvent` 被取消，`die()` 提前返回，`deathTime` 保持 0，死亡动画不启动，**不写火**（静态推断，待实机）。
- **存档重载**：`deathTime` 是原版持久化字段（火井实体 NBT 中确有 `DeathTime`），死亡动画中的萤火卸载重载后恢复 `deathTime` 续播；写火在服务端（`ServerLevel` 判断）执行，重载后照常（静态推断，待实机）。
- **熔岩扩散**：萤火死亡**不写熔岩**，只写 FIRE；`canOcclude()` 门槛 + P3 袋内抑制，袋内不落火。火井的 8 块熔岩是静态结构方块，其与邻近可燃方块的火势扩散属原版结构行为，非萤火死亡路径（待实机核对结构级火灾）。

## 八、建议

1. **火井原地保留**（主世界 `#stronghold_biased_to`）。体量小、无刷怪笼/首领，独立入地牢池收益有限；保留其战利品箱、熔岩与常驻萤火的原生行为。主世界萤火死亡写火是原生表现，无需 P3 干预。
2. **萤火作为附属遭遇**（已入 P3 工程门 `camp_firelight_iii/iv`），不单独作为建筑；保留下界自然生成与 `FIRELIGHTSPAWN` 游戏规则开关。
3. 若未来把火井迁入口袋，其 `firelight_not_despawn` 死亡写火已由 P3 保护覆盖（共享死亡过程），无需额外处理；只需注意 8 块静态熔岩与口袋环境防火的既有规则一致。

## 九、待实机项（静态无法定案，标待验）

1. 萤火死亡写火的实机表现（死亡动画 20 刻后、`canOcclude` 门槛、FIRE 落点）。
2. `LivingDeathEvent` 取消后不写火的实机确认。
3. 死亡动画中途卸载/重载后 `deathTime` 续播并写火的实际行为。
4. 萤火点燃攻击者（2 秒、持盾格挡跳过）的实机表现。
5. P3 写火拦截在真实口袋中的 `FIRE_KEPT` 计数（已有 `camp_firelight_iii/iv` 工程门，合并低频合测）。
6. 火井静态熔岩池与邻近可燃方块的火势扩散（结构级，非萤火路径）。
7. 火井 `#stronghold_biased_to` 主世界生成密度与战利品实际抽取。

## 十、核查与复跑

环境：`JAVA_HOME=D:\Tools\jdk-17`、`MOZU_MODS_DIR=/c/mods`。在仓库根目录运行：

```text
node work/l13/firewell-review/audit-firewell.cjs --write     # 重建证据（仅本目录）
node work/l13/firewell-review/audit-firewell.cjs             # 与已提交 JSON 逐字段比对
node --test work/l13/firewell-review/audit-firewell.test.cjs # 反例测试
```

- 反例测试 **21 项全部通过、0 失败、0 跳过**（5 项纯逻辑反例 + 16 项 jar/源码事实核对）。
- 纯逻辑反例覆盖：P3 保护只拦「FIRE 且地牢口袋」、死亡写火非熔岩、点燃非方块写入、格挡免点燃、静态熔岩与死亡写火两条路径。
- jar/源码核对覆盖：BiC 原件 SHA-256、scan 确定性、火井结构/战利品/群系注入、死亡过程与顺序、两变种共用 tickDeath、点燃攻击者、P3 Mixin 目标与 `firelightWrite`/`inExpeditionPocket` 条件、模板与过程指纹。

**未启动游戏、未安装、未修改桥接或任何既有审查产物。** 本轮仅新增 `work/l13/firewell-review/` 下的四份文件。
