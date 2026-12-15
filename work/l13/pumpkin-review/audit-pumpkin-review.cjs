// 地狱南瓜与 Sir Pumpkinhead 首领链离线兼容审查：只读核对锁定原件。
// 追踪：结构链 → 触发方块 → 破坏回调 → 召唤过程 → 首领三阶段 → 奖励与进度，
// 并对照 Forge 1.20.1-47.4.10 的破坏路径语义区分哪些破坏方式会触发召唤。
//
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node work/l13/pumpkin-review/audit-pumpkin-review.cjs           # 与已提交证据逐字段比对
//   ... 同上 ... --write                                              # 重建本目录证据
// Forge 语义原件默认取仓库内 gradle-cache（相对路径），可另指定：
//   MOZU_FORGE_BINPATCHED_JAR  对应 forge-1.20.1-47.4.10-binpatched.jar
//   MOZU_FORGE_UNIVERSAL_JAR   对应 forge-1.20.1-47.4.10-universal.jar
// javap 取自 JAVA_HOME，缺省回落到 PATH。缺少任何原件或指令对不上时报错退出，不得视为通过。
// 脚本不写游戏文件、不执行模组代码，只读 JAR 与字节码。
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { archive, readNbt } = require('../audit-lib.cjs');

const REPORT = path.join(__dirname, 'pumpkin-review.json');
const REPO = path.join(__dirname, '..', '..', '..');
const NS = 'born_in_chaos_v1';

function forgeDefault(kind) {
  const base = ['work', 'l13', 'gradle-cache', 'caches', 'forge_gradle'];
  const files = {
    binpatched: ['minecraft_user_repo', 'net', 'minecraftforge', 'forge', '1.20.1-47.4.10', 'forge-1.20.1-47.4.10-binpatched.jar'],
    universal: ['maven_downloader', 'net', 'minecraftforge', 'forge', '1.20.1-47.4.10', 'forge-1.20.1-47.4.10-universal.jar'],
  };
  return path.join(REPO, ...base, ...files[kind]);
}

// ---------- javap 字节码读取（只读） ----------
function inspect(file, classes) {
  const exe = process.env.JAVA_HOME
    ? path.join(process.env.JAVA_HOME, 'bin', process.platform === 'win32' ? 'javap.exe' : 'javap')
    : 'javap';
  const out = execFileSync(exe, ['-J-Duser.language=en', '-c', '-p', '-classpath', file, ...classes],
    { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
  const body = new Map(); // class -> [{method, line}]
  const sigs = new Map(); // class -> Set(method names)
  const signatures = new Map(); // class -> method -> signature line
  let cls = null, method = null;
  for (const line of out.split(/\r?\n/)) {
    const header = line.match(/^(?:\w+ )*(?:class|interface|enum) ([\w.$]+)/);
    if (header) { cls = header[1]; method = null; body.set(cls, []); sigs.set(cls, new Set()); signatures.set(cls, new Map()); continue; }
    const m = line.match(/^  (?! )[^()]*?([\w$]+)\(/);
    if (m && cls) { method = m[1]; sigs.get(cls).add(method); signatures.get(cls).set(method, line); }
    if (cls && /^\s+\d+:/.test(line)) body.get(cls).push({ method, line });
  }
  for (const name of classes) assert.ok(body.has(name), 'Missing bytecode for ' + name);
  return {
    // 类内出现某标记的指令行数
    has: (name, needle) => body.get(name).filter(r => r.line.includes(needle)).length,
    // 指定方法（null = 全类）内出现某标记的次数，不断言
    count: (name, method, needle) => body.get(name).filter(r => (!method || r.method === method) && r.line.includes(needle)).length,
    // 指定方法内出现某标记的次数；count 为 null 时只要求存在
    in: (name, method, needle, count) => {
      const hits = body.get(name).filter(r => (!method || r.method === method) && r.line.includes(needle));
      const where = [name, method, needle].join(' ');
      if (count == null) assert.ok(hits.length > 0, where);
      else assert.equal(hits.length, count, where);
      return hits.length;
    },
    // 方法签名行
    sig: (name, method) => assert.ok(signatures.get(name).get(method), name + '.' + method) || signatures.get(name).get(method),
    // 类定义了指定方法（覆盖）
    defines: (name, method) => assert.ok(sigs.get(name).has(method), name + ' defines ' + method),
    // 类没有定义任何匹配方法（反例：未来版本新增挂点会在此失败）
    definesNone: (name, pattern) => {
      const hits = [...sigs.get(name)].filter(s => pattern.test(s));
      assert.deepEqual(hits, [], name + ' unexpectedly defines ' + hits.join(','));
    },
  };
}

// ---------- 扫描 ----------
function scan(bicFile, forgeBinpatched, forgeUniversal, manifest) {
  const pin = manifest.find(p => p.file.startsWith('born_in_chaos_'));
  assert.ok(pin, 'manifest 缺少 born_in_chaos 锁定条目');
  const jar = archive(bicFile);
  assert.equal(jar.sha256, pin.sha256.toLowerCase(), 'BiC JAR 指纹与清单不一致');
  const forgeJar = archive(forgeBinpatched);
  const forgeUni = archive(forgeUniversal);
  assert.ok(fs.statSync(forgeBinpatched).isFile() && fs.statSync(forgeUniversal).isFile(),
    '缺少 Forge 语义原件，破坏路径核对未完成');
  const J = f => JSON.parse(jar.read(f));
  const digest = f => crypto.createHash('sha256').update(jar.read(f)).digest('hex');

  const sources = [
    { file: pin.file, sha256: jar.sha256, role: '锁定审查原件（work/mod-audit/manifest.json 指纹）' },
    { file: 'forge-1.20.1-47.4.10-binpatched.jar', sha256: forgeJar.sha256, role: '1.20.1 Forge 破坏路径语义（ServerPlayerGameMode/Level/MultiPlayerGameMode 补丁后字节码）' },
    { file: 'forge-1.20.1-47.4.10-universal.jar', sha256: forgeUni.sha256, role: 'Forge IForgeBlockState/IForgeBlock 默认实现' },
  ];

  // ---- 结构链与模板 ----
  const set = J('data/' + NS + '/worldgen/structure_set/infernal_pumpkin.json');
  assert.equal(set.structures.length, 1);
  assert.equal(set.structures[0].structure, NS + ':infernal_pumpkin');
  const st = J('data/' + NS + '/worldgen/structure/infernal_pumpkin.json');
  assert.equal(st.type, 'minecraft:jigsaw');
  assert.equal(st.start_pool, NS + ':infernal_pumpkin');
  assert.equal(st.project_start_to_heightmap, 'WORLD_SURFACE');
  assert.deepEqual(st.spawn_overrides, {});
  const pool = J('data/' + NS + '/worldgen/template_pool/infernal_pumpkin.json');
  assert.equal(pool.fallback, 'minecraft:empty');
  assert.equal(pool.elements.length, 1);
  const elem = pool.elements[0].element;
  assert.equal(elem.element_type, 'minecraft:single_pool_element');
  assert.equal(elem.location, NS + ':pumkin_evil');
  const nbtFile = 'data/' + NS + '/structures/pumkin_evil.nbt';
  const nbt = readNbt(jar.read(nbtFile));
  assert.ok(nbt.palette && !nbt.palettes, '多调色板模板未审查');
  const names = nbt.palette.map(p => p.Name);
  const counts = {};
  for (const b of nbt.blocks) counts[names[b.state]] = (counts[names[b.state]] ?? 0) + 1;
  assert.equal(counts['born_in_chaos_v1:infernal_evil_pumpkin_s'], 1, '触发方块数量');
  assert.equal(counts['minecraft:candle'], 8, '蜡烛数量');
  assert.equal(counts['minecraft:grass_block'], 25, '草方块数量');
  assert.equal((nbt.entities ?? []).length, 0, '模板无预置实体');
  const triggerPos = nbt.blocks.find(b => names[b.state] === 'born_in_chaos_v1:infernal_evil_pumpkin_s').pos;
  assert.deepEqual(triggerPos, [2, 1, 2], '触发方块位于中央');
  const spawners = nbt.blocks.filter(b => names[b.state] === 'minecraft:spawner');
  assert.equal(spawners.length, 0, '模板无刷怪笼');
  const candlePos = nbt.blocks.filter(b => names[b.state] === 'minecraft:candle').map(b => b.pos);
  assert.deepEqual(candlePos, [[0, 1, 0], [0, 1, 3], [1, 1, 1], [1, 1, 4], [3, 1, 0], [3, 1, 3], [4, 1, 1], [4, 1, 4]], '八根蜡烛位置');
  const triggerLoot = J('data/' + NS + '/loot_tables/blocks/infernal_evil_pumpkin_s.json');
  assert.deepEqual(triggerLoot, { type: 'minecraft:block', random_sequence: NS + ':blocks/infernal_evil_pumpkin_s' }, '触发方块掉落表无池');

  // ---- 触发方块类 ----
  const BLK = 'net.mcreator.borninchaosv.block.InfernalEvilPumpkinSBlock';
  const PROC = 'net.mcreator.borninchaosv.procedures.InfernalEvilPumpkinSKoghdaBlokRazrushienIghrokomProcedure';
  const bic = inspect(bicFile, [BLK, PROC]);
  bic.defines(BLK, 'onDestroyedByPlayer');
  bic.in(BLK, 'onDestroyedByPlayer', 'Block.onDestroyedByPlayer:', 1); // 调用 Forge 默认实现（playerWillDestroy + 移除方块）
  bic.in(BLK, 'onDestroyedByPlayer', 'InfernalEvilPumpkinSKoghdaBlokRazrushienIghrokomProcedure.execute:', 1);
  // 反例：除 onDestroyedByPlayer 外不得有其他破坏/交互挂点
  bic.definesNone(BLK, /^(playerWillDestroy|playerDestroy|onRemove|wasExploded|use|attack|neighborChanged|onPlace)$/);
  // 方块属性：光 13（构造器 lambda$new$0 以 bipush 13 给出）
  assert.ok(bic.has(BLK, 'bipush        13'), '发光 13 级（lambda$new$0）');

  // ---- 召唤过程：无门槛、无写方块、无条件召唤 ----
  bic.in(PROC, 'execute', 'String entity.wither.spawn', 2); // 服务端广播 + 客户端本地两处音效
  bic.in(PROC, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.SIR_PUMPKINHEAD:', 1);
  bic.in(PROC, 'execute', 'Field net/minecraft/world/entity/MobSpawnType.MOB_SUMMONED:', 1);
  bic.in(PROC, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 1); // EntityType.spawn：真实加入世界
  bic.in(PROC, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModParticleTypes.SOUL_FIRE:', 1);
  bic.in(PROC, 'execute', 'Field net/minecraft/core/particles/ParticleTypes.f_123759_:', 1); // 灵魂火粒子 ×2 组
  // 反例：粒子与音效之外不得直接写方块；不得读取难度/游戏规则/玩家；不得查已存在的首领
  assert.equal(bic.has(PROC, 'm_7731_'), 0, '召唤过程不得写方块（setBlock）');
  assert.equal(bic.has(PROC, 'm_6106_'), 0, '召唤过程不得读 LevelData');
  assert.equal(bic.has(PROC, 'm_6907_'), 0, '召唤过程不得遍历玩家');
  assert.equal(bic.has(PROC, 'Difficulty'), 0, '召唤过程不得查难度');
  assert.equal(bic.has(PROC, 'GameRules'), 0, '召唤过程不得查游戏规则');
  assert.ok(!bic.sig(PROC, 'execute').includes('Player'), '召唤过程签名不接收玩家参数');

  // ---- Forge 1.20.1 破坏路径语义 ----
  const forge = inspect(forgeBinpatched,
    ['net.minecraft.server.level.ServerPlayerGameMode', 'net.minecraft.world.level.Level', 'net.minecraft.client.multiplayer.MultiPlayerGameMode']);
  forge.defines('net.minecraft.server.level.ServerPlayerGameMode', 'removeBlock');
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'removeBlock', 'BlockState.onDestroyedByPlayer:', 1);
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'ForgeHooks.onBlockBreakEvent:', 1);
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'removeBlock:', 2); // 创造与非创造分支都走 removeBlock
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'Method net/minecraft/server/level/ServerPlayer.m_36187_:', 1); // blockActionRestricted：冒险拦截
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'Method m_9295_:', 1); // isCreative 分支
  // 反例：爆炸等走 Level.destroyBlock 的路径不得触发 onDestroyedByPlayer
  assert.equal(forge.count('net.minecraft.world.level.Level', 'm_7740_', 'onDestroyedByPlayer'), 0,
    'Level.destroyBlock 不得调用 onDestroyedByPlayer（爆炸/机械路径不触发）');
  forge.in('net.minecraft.client.multiplayer.MultiPlayerGameMode', null, 'BlockState.onDestroyedByPlayer:', 1); // 客户端预测路径同样接入
  const forgeI = inspect(forgeUniversal,
    ['net.minecraftforge.common.extensions.IForgeBlockState', 'net.minecraftforge.common.extensions.IForgeBlock']);
  forgeI.in('net.minecraftforge.common.extensions.IForgeBlockState', 'onDestroyedByPlayer', 'Block.onDestroyedByPlayer:', 1);
  forgeI.in('net.minecraftforge.common.extensions.IForgeBlock', 'onDestroyedByPlayer', 'Block.m_5707_:', 1); // playerWillDestroy
  forgeI.in('net.minecraftforge.common.extensions.IForgeBlock', 'onDestroyedByPlayer', 'Level.m_7731_:', 1); // 默认实现即移除方块

  // ---- 首领一阶段（Sir Pumpkinhead） ----
  const SIR = 'net.mcreator.borninchaosv.entity.SirPumpkinheadEntity';
  const G = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure';
  const PI = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadPiProcedure';
  const SPAVN = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadSpavnProcedure';
  const sir = inspect(bicFile, [SIR, G, PI, SPAVN]);
  sir.in(SIR, 'm_6075_', 'SerPumpkinheadGProcedure.execute:', 1);
  sir.in(SIR, 'm_6469_', 'SerPumpkinheadPiProcedure.execute:', 1);
  sir.in(SIR, 'lambda$init$0', 'SerPumpkinheadSpavnProcedure.execute:', 1); // 自然生成谓词（召唤路径不经过）
  sir.definesNone(SIR, /^(m_6084_|m_6095_|m_21209_)$/); // 无 checkDespawn/持久化/掉落表覆盖
  assert.ok(sir.has(SIR, 'double 160.0d'), '一阶段生命 160');
  // 一阶段逐刻：阈值 30 转阶段
  sir.in(G, 'execute', 'float 30.0f', 1);
  sir.in(G, 'execute', 'Method net/minecraft/world/entity/Entity.m_146870_:', 1); // discard 旧体
  sir.in(G, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.FELSTEED:', 1);
  sir.in(G, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.SIR_PUMPKINHEAD_WITHOUT_HORSE:', 1);
  sir.in(G, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 2); // 双召唤
  sir.in(G, 'execute', 'Field net/minecraft/world/entity/EntityType.f_20465_:', 1); // LIGHTNING_BOLT
  sir.in(G, 'execute', 'Method net/minecraft/server/level/ServerLevel.m_7967_:', 1); // 闪电真实加入
  sir.in(G, 'execute', 'InterfaceMethod net/minecraft/world/level/storage/LevelData.m_5565_:', 1); // setRaining(true)
  sir.in(G, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModBlocks.FEL_SOIL_DESTRUCTIBLE:', 1);
  sir.in(G, 'execute', 'InterfaceMethod net/minecraft/world/level/LevelAccessor.m_7731_:', 1); // 地形写入
  sir.in(G, 'execute', 'Method net/minecraft/world/entity/Entity.m_6021_:', 2); // 传送跳跃
  // 一阶段受伤：召唤 Mr. Pumpkin 仆从（MAGIC_DEPLETION 200 刻门槛，无数量上限）
  sir.in(PI, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.MR_PUMPKIN:', 2);
  sir.in(PI, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 2);
  sir.in(PI, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModMobEffects.MAGIC_DEPLETION:', 2); // 查效果 + 施加效果
  assert.ok(sir.has(PI, 'm_21023_') > 0, '受伤过程需查魔力枯竭效果');
  assert.ok(sir.has(PI, 'm_7292_') > 0, '受伤过程需添加魔力枯竭效果');
  // 自然生成谓词：游戏规则 + 真实日历 + 群系（召唤路径全部跳过）
  sir.in(SPAVN, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModGameRules.SERPUMPKINHEADSPAWN:', 1);
  sir.in(SPAVN, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModGameRules.SEASONAL_EVENTS:', 1);
  sir.in(SPAVN, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModGameRules.HALLOWEEN_EVENT:', 1);
  sir.in(SPAVN, 'execute', 'Method java/util/Calendar.getInstance:', null);
  sir.in(SPAVN, 'execute', 'String deep_dark', 1);
  sir.in(SPAVN, 'execute', 'String mushroom_fields', 1);
  sir.in(SPAVN, 'execute', 'String minecraft:is_overworld', 1);

  // ---- 首领二阶段（无马）与三阶段（无头 + 南瓜头） ----
  const WH = 'net.mcreator.borninchaosv.entity.SirPumpkinheadWithoutHorseEntity';
  const WHP = 'net.mcreator.borninchaosv.procedures.WithoutHorsePProcedure';
  const WTel = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadWTelProcedure';
  const THE = 'net.mcreator.borninchaosv.entity.SirTheHeadlessEntity';
  const HEADLESS = 'net.mcreator.borninchaosv.procedures.HeadlesPProcedure';
  const PHE = 'net.mcreator.borninchaosv.entity.PumpkinheadEntity';
  const PHD = 'net.mcreator.borninchaosv.procedures.PumpkinheadKoghdaSushchnostUmiraietProcedure';
  const MR = 'net.mcreator.borninchaosv.entity.MrPumpkinEntity';
  const ph = inspect(bicFile, [WH, WHP, WTel, THE, HEADLESS, PHE, PHD, MR]);
  ph.in(WH, 'm_6075_', 'WithoutHorsePProcedure.execute:', 1);
  ph.in(WH, 'm_6469_', 'SerPumpkinheadWTelProcedure.execute:', 1);
  ph.definesNone(WH, /^(m_6084_|m_6095_|m_21209_)$/);
  ph.in(WHP, 'execute', 'float 20.0f', 1);
  ph.in(WHP, 'execute', 'Method net/minecraft/world/entity/Entity.m_146870_:', 1);
  ph.in(WHP, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.SIR_THE_HEADLESS:', 1);
  ph.in(WHP, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.PUMPKINHEAD:', 1);
  ph.in(WHP, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 2);
  ph.in(WHP, 'execute', 'InterfaceMethod net/minecraft/world/level/LevelAccessor.m_7731_:', 1); // 二阶段同样转魔壤
  ph.in(WTel, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.MR_PUMPKIN:', 1);
  ph.in(WTel, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 1); // 每次受伤至多 1 只仆从
  ph.definesNone(THE, /^(m_6084_|m_6095_|m_21209_)$/);
  ph.in(THE, null, 'HeadlesPProcedure.execute:', 1);
  ph.in(HEADLESS, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModBlocks.FEL_SOIL:', 1);
  ph.in(HEADLESS, 'execute', 'InterfaceMethod net/minecraft/world/level/LevelAccessor.m_7731_:', 1);
  ph.in(PHE, 'm_6667_', 'PumpkinheadKoghdaSushchnostUmiraietProcedure.execute:', 1);
  ph.in(PHE, 'm_6667_', 'Method net/minecraft/world/damagesource/DamageSource.m_7639_:', 1); // 击杀者实体
  ph.definesNone(PHE, /^(m_6084_|m_6095_|m_21209_)$/);
  ph.definesNone(MR, /^(m_6084_|m_6095_|m_21209_)$/); // 仆从同样无持久化
  // 最终死亡：只授击杀者（若是玩家），且只授一次；清雨
  ph.in(PHD, 'execute', 'String born_in_chaos_v1:pumpkin_sir', 1);
  ph.in(PHD, 'execute', 'Method net/minecraft/server/PlayerAdvancements.m_135988_:', 1);
  ph.in(PHD, 'execute', 'Method net/minecraft/advancements/AdvancementProgress.m_8193_:', 1); // isDone 去重
  assert.equal(ph.has(PHD, 'm_6907_'), 0, '死亡过程不得遍历维度玩家（只授击杀者）');
  ph.in(PHD, 'execute', 'InterfaceMethod net/minecraft/world/level/storage/LevelData.m_5565_:', 1); // setRaining(false)

  // ---- 进度与掉落数据 ----
  const advSir = J('data/' + NS + '/advancements/pumpkin_sir.json');
  assert.deepEqual(advSir.criteria, { pumpkin_sir_0: { trigger: 'minecraft:impossible' } });
  assert.equal(advSir.rewards.experience, 30);
  const advLord = J('data/' + NS + '/advancements/pumpkin_lord.json');
  assert.equal(advLord.rewards.experience, 90);
  const pumpLoot = J('data/' + NS + '/loot_tables/entities/pumpkinhead.json');
  const lootNames = pumpLoot.pools.flatMap(p => p.entries.map(e => e.name)).filter(Boolean);
  assert.deepEqual(lootNames, ['born_in_chaos_v1:soul_cutlass', 'born_in_chaos_v1:holiday_candy', 'born_in_chaos_v1:serpumpkinhead_m', 'born_in_chaos_v1:fel_lamp', 'born_in_chaos_v1:pumpkinstaffa', 'born_in_chaos_v1:bagof_candy', 'born_in_chaos_v1:smoldering_infernal_ember']);
  // 孤儿掉落表：无类、无 JSON 引用（文件自身 random_sequence 不算；只认带命名空间的资源定位）
  const lootRefs = [];
  for (const n of jar.names) {
    if (!(n.endsWith('.class') || n.endsWith('.json'))) continue;
    if (n === 'data/' + NS + '/loot_tables/entities/pumpkinhead.json') continue;
    if (jar.read(n).includes(Buffer.from('born_in_chaos_v1:entities/pumpkinhead'))) lootRefs.push(n);
  }
  assert.deepEqual(lootRefs, [], 'pumpkinhead 掉落表不得被任何代码或数据引用（孤儿掉落）');

  // ---- 群系注入与结构放置 ----
  const sirBio = J('data/' + NS + '/forge/biome_modifier/sir_pumpkinhead_biome_modifier.json');
  assert.equal(sirBio.type, 'forge:add_spawns');
  assert.equal(sirBio.spawners.type, NS + ':sir_pumpkinhead');
  assert.equal(sirBio.spawners.weight, 4);
  const mrBio = J('data/' + NS + '/forge/biome_modifier/mr_pumpkin_biome_modifier.json');
  assert.equal(mrBio.spawners.type, NS + ':mr_pumpkin');
  assert.equal(mrBio.spawners.weight, 15);
  assert.equal(set.placement.type, 'minecraft:random_spread');
  assert.equal(set.placement.spacing, 36);
  assert.equal(set.placement.salt, 563587936);

  return {
    schema: 1,
    title: 'BiC 1.7.5 地狱南瓜与 Sir Pumpkinhead 首领链离线兼容审查',
    date: '2026-12-15',
    sources,
    structure: {
      set: { id: NS + ':infernal_pumpkin', weight: 1, placement: set.placement, salt: set.placement.salt },
      structure: { biomes: st.biomes, heightmap: st.project_start_to_heightmap, terrainAdaptation: st.terrain_adaptation, spawnOverrides: st.spawn_overrides },
      template: {
        id: elem.location, file: nbtFile, sha256: digest(nbtFile), size: nbt.size,
        palette: Object.fromEntries(Object.entries(counts).sort()), entities: [], spawners: [],
        triggerBlock: 'born_in_chaos_v1:infernal_evil_pumpkin_s', triggerPos, candles: candlePos,
      },
      triggerLootTable: triggerLoot,
    },
    trigger: {
      blockClass: BLK + '.class',
      hook: 'onDestroyedByPlayer（Forge IForgeBlock 默认实现的类级覆盖）',
      hookChain: 'ServerPlayerGameMode.removeBlock → BlockState.onDestroyedByPlayer(IForgeBlockState 默认) → Block.onDestroyedByPlayer(虚分发到方块覆盖) → super（playerWillDestroy + 移除方块）→ 召唤过程',
      breakPaths: [
        { path: '生存挖掘', triggers: true, evidence: 'destroyBlock 非创造分支 → removeBlock(pos,canHarvest)', confidence: 'verified' },
        { path: '创造挖掘', triggers: true, evidence: 'destroyBlock isCreative 分支 → removeBlock(pos,false)', confidence: 'verified' },
        { path: '冒险模式', triggers: false, evidence: 'blockActionRestricted(m_36187_) 提前返回', confidence: 'verified' },
        { path: '精准采集', triggers: true, evidence: '回调照常；掉落表无池，丝滑经 getCloneItemStack 保留方块', confidence: 'verified; 实际掉落待实机' },
        { path: '爆炸（TNT/苦力怕等）', triggers: false, evidence: 'Level.destroyBlock(m_7740_) 不调用 onDestroyedByPlayer；方块类无 wasExploded 覆盖', confidence: 'verified' },
        { path: '活塞/Create 搬运', triggers: false, evidence: 'removeBlock(m_7471_)/setBlock 路径无该回调；触发方块可被整体搬走后再挖', confidence: 'verified' },
        { path: '命令/流水/自然移除', triggers: false, evidence: '不经过 ServerPlayerGameMode 破坏路径', confidence: 'verified' },
        { path: '重新放置', triggers: true, evidence: '丝滑/创造获得方块后放置再挖即再次召唤；过程无冷却、无去重', confidence: 'verified' },
        { path: '多人同时触发', triggers: '同一方块只有一次破坏生效；多结构/复制方块可各自召唤，无实例或全局去重', evidence: '过程无状态检查', confidence: 'verified' },
      ],
      procedure: {
        class: PROC + '.class',
        sound: 'entity.wither.spawn（召唤前播放，不检查召唤结果）',
        particles: 'SOUL_FIRE 与 ParticleTypes.f_123759_ 各 14 个',
        summon: 'EntityType.spawn(m_262496_, SIR_PUMPKINHEAD, MOB_SUMMONED) 一次，服务端，无任何条件检查',
        noBlockWrite: true,
        noChecks: ['难度', '游戏规则', '维度', '已有首领', '玩家/模式'],
      },
      forgeSemantics: {
        serverPatch: 'ServerPlayerGameMode.removeBlock 为 Forge 47.4.10 补丁方法，调用 BlockState.onDestroyedByPlayer',
        ifaceDefault: 'IForgeBlockState 默认 → Block.onDestroyedByPlayer；IForgeBlock 默认 = playerWillDestroy + setBlock(流体空气)',
        explosionNegative: 'Level.destroyBlock 无该回调',
        clientPrediction: 'MultiPlayerGameMode 同样接入（仅客户端表现，服务端过程只跑一次）',
      },
    },
    bossChain: {
      phase1: {
        entity: 'born_in_chaos_v1:sir_pumpkinhead', maxHealth: 160, attack: 9, armor: 6,
        threshold: 30, transition: 'baseTick 检测 health<30 → discard 自己 + 召 FELSTEED + 召 SIR_PUMPKINHEAD_WITHOUT_HORSE + 真实闪电 + setRaining(true)',
        perTick: 'ANIM_FIRE 粒子；脚下自然方块转 fel_soil_destructible(setBlock)；离地时 50% 概率 moveTo ±3 传送',
        onHurt: '魔力枯竭 200 刻门槛；对自身加速；至多 2 只 Mr. Pumpkin(MOB_SUMMONED)',
      },
      phase2: {
        entity: 'born_in_chaos_v1:sir_pumpkinhead_without_horse',
        threshold: 20, transition: 'baseTick 检测 health<20 → discard 自己 + 召 SIR_THE_HEADLESS + 召 PUMPKINHEAD + 图腾音',
        perTick: '同样魔壤转化与传送跳跃',
        onHurt: '魔力枯竭门槛；至多 1 只 Mr. Pumpkin',
      },
      phase3: {
        entities: ['born_in_chaos_v1:sir_the_headless', 'born_in_chaos_v1:pumpkinhead'],
        theHeadless: '受伤/逐刻走 HeadlesPProcedure：fel_soil 转化 + 传送；无死亡钩子、无进度、无掉落表覆盖',
        pumpkinhead: '远程怪；die() 时向击杀者（damageSource.getEntity，须为 ServerPlayer）授予 pumpkin_sir，并 setRaining(false)',
        finalDefeat: '进度以 PUMPKINHEAD 死亡为准；SIR_THE_HEADLESS 死亡不计',
      },
      minions: { type: 'born_in_chaos_v1:mr_pumpkin', gate: 'MAGIC_DEPLETION 200 刻', cap: '无数量上限', persistence: '无覆盖（按原版规则消失）' },
      terrain: { writes: ['fel_soil_destructible（带容器方块实体与 destructible 计数器，逐刻递减；消耗点未找到，待验）', 'fel_soil'], intercept: 'setBlock 直写，不在桥接既有三层事件拦截范围内' },
      lightning: { real: true, effect: '真实 LightningBolt 加入世界（点火、伤害、铜/避雷针变化），非视觉闪电' },
      weather: { phase1to2: 'setRaining(true)', finalDeath: 'setRaining(false)', scope: '当前维度 LevelData（DD 口袋共享维度时影响其他口袋，待实机）' },
      advancement: { id: NS + ':pumpkin_sir', frame: 'goal', xp: 30, grant: '击杀者（直接来源实体）且仅一次；远程击杀时 getEntity 为弹射物，待实机核对是否漏授' },
      loot: { file: 'entities/pumpkinhead.json', referenced: false, effect: '南瓜头未覆盖 getLootTable，掉落表为孤儿数据；静态结论为无物品掉落，待实机' },
      persistence: { overrides: '无 checkDespawn/isPersistenceRequired 覆盖；阶段实体普通 Monster 消失规则；存档只存 Texture 动画字段，无阶段进度', saveData: 'phase 实体仅存动画 Texture 字段' },
    },
    naturalSpawn: {
      sirPumpkinhead: { biomeModifier: sirBio, gatedBy: ['serPumpkinheadSpawn', 'seasonalEvents', 'halloweenEvent 游戏规则', '真实日历 10-25 至 11-05', 'deep_dark/mushroom_fields/主世界标签'] },
      mrPumpkin: { biomeModifier: mrBio },
      note: '破坏召唤路径不经过上述任何门槛',
    },
    risks: [
      { id: 'R1', level: 'high', area: '重复触发', text: '触发方块可丝滑/创造获得并反复放置-挖掘；召唤无冷却、无去重、无已有首领检查；一个首领存活期间仍可再召。' },
      { id: 'R2', level: 'high', area: '重载/断线', text: '首领链四个实体与仆从均无持久化覆盖，按普通怪物消失；触发方块一次性（挖掉即无），玩家离场/断线后首领可能消失且无法再触发；阶段无存档字段，重载只能保留“恰好还活着”的实体。' },
      { id: 'R3', level: 'medium', area: '地形破坏', text: 'fel_soil/fel_soil_destructible 由 setBlock 直写，绕开桥接三层事件拦截；destructible 为带 BE 的容器方块，逐刻 randomTick 计数器（消费点待验）。' },
      { id: 'R4', level: 'medium', area: '闪电与火', text: '转阶段生成真实闪电，可点火、伤及玩家与设备；口袋内火方块写入同样不被三层拦截。' },
      { id: 'R5', level: 'medium', area: '天气', text: 'setRaining(true/false) 修改所在维度 LevelData；DD 口袋共享一个维度，跨口袋天气影响待实机。' },
      { id: 'R6', level: 'medium', area: '奖励', text: '进度只授直接击杀来源（须为玩家实体）；弹射物/环境击杀可能漏授（待实机）；掉落表为孤儿，静态无物品掉落；进度 isDone 去重保证每人至多一次。' },
      { id: 'R7', level: 'low', area: '和平/难度', text: 'EntityType.spawn 不做难度检查，和平难度也能召唤；和平下敌对怪随后按原版规则消失。' },
      { id: 'R8', level: 'low', area: '音效', text: '召唤音在召唤前播放，召唤失败（如实体创建为 null）仍会响。' },
    ],
    options: {
      keepOverworld: { verdict: '不建议（维持原结构生成但不作为口袋内容）', notes: '主世界任意玩家可触发首领战；魔壤/闪电/天气写入主世界；进度可在主世界由任意击杀者获得，与“模组敌怪进探索口袋”边界冲突。' },
      attached: { verdict: '可行但需配套改造', notes: '作为大型建筑口袋的附属小结构；需处理魔壤/闪电/天气/离场消失/一次性触发/奖励。' },
      standalone: { verdict: '可行但需配套改造', notes: '独立小岛口袋（5×3×5 结构需战斗场地预留）；复用 BicPilot 固定门模式；同样需上述配套改造。' },
    },
    recommendation: '本轮不下结论、不实现、不上线。若未来接入，建议独立或附属口袋 + 固定验收门；先解决一次性触发与离场消失（实例账本记录已触发/已完成），再决定是否拦截魔壤、闪电与天气；奖励保留原生进度授予并实机验证远程击杀，掉落表按需由桥接补一次性结算或接受无物品掉落。',
    verdict: 'infernal_pumpkin 维持“暂缓”，与 structure-review 结论一致；本目录只做审查，不改任何游戏配置。',
  };
}

if (require.main === module) {
  const bicFile = process.env.MOZU_BIC_JAR;
  if (!bicFile) throw Error('Set MOZU_BIC_JAR to the pinned local born_in_chaos jar');
  const forgeBinpatched = process.env.MOZU_FORGE_BINPATCHED_JAR || forgeDefault('binpatched');
  const forgeUniversal = process.env.MOZU_FORGE_UNIVERSAL_JAR || forgeDefault('universal');
  for (const f of [bicFile, forgeBinpatched, forgeUniversal]) {
    assert.ok(fs.statSync(f).isFile(), 'Missing artifact: ' + f);
  }
  const manifest = JSON.parse(fs.readFileSync(path.join(REPO, 'work', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));
  const result = scan(bicFile, forgeBinpatched, forgeUniversal, manifest);
  if (process.argv.length === 3 && process.argv[2] === '--write') {
    fs.writeFileSync(REPORT, JSON.stringify(result, null, 2) + '\n');
    console.log('written:', REPORT);
  } else if (process.argv.length === 2) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(REPORT, 'utf8')), 'evidence mismatch');
    console.log('evidence matches committed file');
  } else throw Error('Expected no options (check) or --write');
  console.log('pumpkin review ok | sources:', result.sources.length, '| break paths:', result.trigger.breakPaths.length, '| risks:', result.risks.length);
}

module.exports = { scan, inspect, forgeDefault };
