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
// MOZU_FORGE_SRG_JAR 可指定完整 Forge SRG 产物。MOZU_CREATE_JAR 默认在 BiC 同目录。
// javap 取自 JAVA_HOME，缺省回落到 PATH。缺少任何原件或指令对不上时报错退出，不得视为通过。
// 脚本不写游戏文件、不执行模组代码，只读 JAR 与字节码。
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { archive, readNbt } = require('../audit-lib.cjs');

const {verifyPaths,checkTrigger,ordered} = require('./verify-pumpkin-paths.cjs');
const REPORT = path.join(__dirname, 'pumpkin-review.json');
const REPO = path.join(__dirname, '..', '..', '..');
const NS = 'born_in_chaos_v1';

function forgeDefault(kind) {
  const base = ['work', 'l13', 'gradle-cache', 'caches', 'forge_gradle'];
  const files = {
    binpatched: ['minecraft_user_repo', 'net', 'minecraftforge', 'forge', '1.20.1-47.4.10', 'forge-1.20.1-47.4.10-binpatched.jar'],
    srg: ['minecraft_user_repo','net','minecraftforge','forge','1.20.1-47.4.10','forge-1.20.1-47.4.10-srg.jar'],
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
    if (line === '  static {};') method = '<clinit>';
    if (m && cls) { method = m[1]; sigs.get(cls).add(method); signatures.get(cls).set(method, line); }
    if (cls && /^\s+\d+:/.test(line)) body.get(cls).push({ method, line });
  }
  for (const name of classes) assert.ok(body.has(name), 'Missing bytecode for ' + name);
  return {
    code(name, key) {
      const lines=body.get(name).filter(row=>row.method===key).map(row=>row.line);
      assert.ok(lines.length, 'Missing instructions for '+name+'.'+key);
      return lines;
    },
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
function extraFiles(bicFile,manifest) {
  const create=manifest.find(p=>p.file==='create-1.20.1-6.0.8.jar');
  assert.ok(create,'Missing Create 6.0.8 pin');
  return {srg: process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg'),
    create:process.env.MOZU_CREATE_JAR || path.join(path.dirname(bicFile),create.file)};
}

function checkPin(kind,actual,expected) {
  assert.match(expected,/^[0-9a-f]{64}$/i);
  assert.equal(actual,expected.toLowerCase(),'Unverified '+kind+' source');
}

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

  const files = {bic:bicFile,...extraFiles(bicFile,manifest)};
  const srg=archive(files.srg),create=archive(files.create);
  checkPin('Forge binpatched',forgeJar.sha256,'839b69b60243ec31a6c53f6ac28d82d8251427a8c8bb946e920129618abdc944');
  checkPin('Forge universal',forgeUni.sha256,'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');
  checkPin('Forge SRG',srg.sha256,'957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f');
  checkPin('Create',create.sha256,manifest.find(p=>p.file==='create-1.20.1-6.0.8.jar').sha256);
  const sources = [
    { file:'forge-1.20.1-47.4.10-srg.jar',sha256:srg.sha256,role:'原生掉落、伤害归属、持久化、天气和破坏路径' },
    { file:'create-1.20.1-6.0.8.jar',sha256:create.sha256,role:'机械手、移动结构与直接破坏' },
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
  assert.equal(elem.projection,'rigid');
  assert.equal(set.placement.separation,6);
  assert.equal(set.structures[0].weight,1);
  assert.equal(st.biomes.length,10);
  assert.deepEqual(elem.processors,{processors:[{processor_type:'minecraft:block_ignore',blocks:[{Name:'minecraft:structure_block'}]}]});
  const nbtFile = 'data/' + NS + '/structures/pumkin_evil.nbt';
  const nbt = readNbt(jar.read(nbtFile));
  assert.ok(nbt.palette && !nbt.palettes, '多调色板模板未审查');
  assert.deepEqual(nbt.size,[5,3,5]);
  assert.ok(nbt.blocks.every(b=>!b.nbt));
  const names = nbt.palette.map(p => p.Name);
  const counts = {};
  for (const b of nbt.blocks) counts[names[b.state]] = (counts[names[b.state]] ?? 0) + 1;
  assert.equal(counts['born_in_chaos_v1:infernal_evil_pumpkin_s'], 1, '触发方块数量');
  assert.equal(counts['minecraft:candle'], 8, '蜡烛方块数');
  assert.equal(counts['minecraft:grass_block'], 25, '草方块数量');
  assert.equal((nbt.entities ?? []).length, 0, '模板无预置实体');
  const triggerPos = nbt.blocks.find(b => names[b.state] === 'born_in_chaos_v1:infernal_evil_pumpkin_s').pos;
  assert.deepEqual(triggerPos, [2, 1, 2], '触发方块位于中央');
  const spawners = nbt.blocks.filter(b => names[b.state] === 'minecraft:spawner');
  assert.equal(spawners.length, 0, '模板无刷怪笼');
  const candleStates=nbt.blocks.filter(b=>names[b.state]==='minecraft:candle').map(b=>nbt.palette[b.state].Properties);
  assert.ok(candleStates.every(s=>s.lit==='true' && s.waterlogged==='false' && /^[1-4]$/.test(s.candles)));
  const candleCounts=candleStates.map(s=>Number(s.candles));
  const candlePos = nbt.blocks.filter(b => names[b.state] === 'minecraft:candle').map(b => b.pos);
  assert.deepEqual(candlePos, [[0, 1, 0], [0, 1, 3], [1, 1, 1], [1, 1, 4], [3, 1, 0], [3, 1, 3], [4, 1, 1], [4, 1, 4]], '八处蜡烛位置');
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
  checkTrigger(bic.code(BLK,'onDestroyedByPlayer'));
  bic.definesNone(BLK, /^(m_5707_|m_6240_|m_6810_|m_7592_|m_6227_|m_6256_|m_6861_|m_6807_|m_49635_|onBlockExploded|getCloneItemStack)$/);
  // 方块属性：光 13（构造器 lambda$new$0 以 bipush 13 给出）
  assert.ok(bic.has(BLK, 'bipush        13'), '发光 13 级（lambda$new$0）');

  // ---- 召唤过程只核对显式分支及服务端尝试 ----
  bic.in(PROC, 'execute', 'String entity.wither.spawn', 2); // 服务端广播 + 客户端本地两处音效
  bic.in(PROC, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.SIR_PUMPKINHEAD:', 1);
  bic.in(PROC, 'execute', 'Field net/minecraft/world/entity/MobSpawnType.MOB_SUMMONED:', 1);
  bic.in(PROC, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 1); // EntityType.spawn 调用，不证明加入成功
  bic.in(PROC, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModParticleTypes.SOUL_FIRE:', 1);
  bic.in(PROC, 'execute', 'Field net/minecraft/core/particles/ParticleTypes.f_123759_:', 1); // POOF 与 SOUL_FIRE 各一组
  // 反例：粒子与音效之外不得直接写方块；不得读取难度/游戏规则/玩家；不得查已存在的首领
  assert.equal(bic.has(PROC, 'm_7731_'), 0, '召唤过程不得写方块（setBlock）');
  assert.equal(bic.has(PROC, 'm_6106_'), 0, '召唤过程不得读 LevelData');
  assert.equal(bic.has(PROC, 'm_6907_'), 0, '召唤过程不得遍历玩家');
  assert.equal(bic.has(PROC, 'Difficulty'), 0, '召唤过程不得查难度');
  assert.equal(bic.has(PROC, 'GameRules'), 0, '召唤过程不得查游戏规则');
  assert.ok(!bic.sig(PROC, 'execute').includes('Player'), '召唤过程签名不接收玩家参数');

  assert.ok(!bic.code(PROC,'execute').some(l=>/m_(46472|46791|6106|6443|46469|5470)_:/.test(l)));
  ordered(bic.code(PROC,'execute'),'String entity.wither.spawn','ParticleTypes.f_123759_:',/bipush\s+14/,
    'ParticleTypes.SOUL_FIRE:',/bipush\s+14/,'ModEntities.SIR_PUMPKINHEAD:', 'EntityType.m_262496_:');

  // ---- Forge 1.20.1 破坏路径语义 ----
  const forge = inspect(forgeBinpatched,
    ['net.minecraft.server.level.ServerPlayerGameMode', 'net.minecraft.world.level.Level', 'net.minecraft.client.multiplayer.MultiPlayerGameMode']);
  forge.defines('net.minecraft.server.level.ServerPlayerGameMode', 'removeBlock');
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'removeBlock', 'BlockState.onDestroyedByPlayer:', 1);
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'ForgeHooks.onBlockBreakEvent:', 1);
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'removeBlock:', 2); // 创造与非创造分支都走 removeBlock
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'Method net/minecraft/server/level/ServerPlayer.m_36187_:', 1); // blockActionRestricted，冒险模式另查权限与工具
  forge.in('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'Method m_9295_:', 1); // isCreative 分支
  // 反例：仅核对 Level.destroyBlock 直接路径。爆炸和 Create 在独立验证器另查。
  assert.equal(forge.count('net.minecraft.world.level.Level', 'm_7740_', 'onDestroyedByPlayer'), 0,
    'Level.destroyBlock 不得直接调用 onDestroyedByPlayer');
  forge.in('net.minecraft.client.multiplayer.MultiPlayerGameMode', null, 'BlockState.onDestroyedByPlayer:', 1); // 客户端预测路径同样接入
  const forgeI = inspect(forgeUniversal,
    ['net.minecraftforge.common.extensions.IForgeBlockState', 'net.minecraftforge.common.extensions.IForgeBlock']);
  forgeI.in('net.minecraftforge.common.extensions.IForgeBlockState', 'onDestroyedByPlayer', 'Block.onDestroyedByPlayer:', 1);
  forgeI.in('net.minecraftforge.common.extensions.IForgeBlock', 'onDestroyedByPlayer', 'Block.m_5707_:', 1); // playerWillDestroy
  forgeI.in('net.minecraftforge.common.extensions.IForgeBlock', 'onDestroyedByPlayer', 'Level.m_7731_:', 1); // 默认实现即移除方块

  ordered(forgeI.code('net.minecraftforge.common.extensions.IForgeBlock','onBlockExploded'),'Level.m_7731_:', 'Block.m_7592_:');

  // ---- 首领一阶段（Sir Pumpkinhead） ----
  const SIR = 'net.mcreator.borninchaosv.entity.SirPumpkinheadEntity';
  const G = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure';
  const PI = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadPiProcedure';
  const SPAVN = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadSpavnProcedure';
  const sir = inspect(bicFile, [SIR, G, PI, SPAVN]);
  sir.in(SIR, 'm_6075_', 'SerPumpkinheadGProcedure.execute:', 1);
  sir.in(SIR, 'm_6469_', 'SerPumpkinheadPiProcedure.execute:', 1);
  sir.in(SIR, 'lambda$init$0', 'SerPumpkinheadSpavnProcedure.execute:', 1); // 自然生成谓词（召唤路径不经过）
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
  ph.in(WHP, 'execute', 'float 20.0f', 1);
  ph.in(WHP, 'execute', 'Method net/minecraft/world/entity/Entity.m_146870_:', 1);
  ph.in(WHP, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.SIR_THE_HEADLESS:', 1);
  ph.in(WHP, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.PUMPKINHEAD:', 1);
  ph.in(WHP, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 2);
  ph.in(WHP, 'execute', 'InterfaceMethod net/minecraft/world/level/LevelAccessor.m_7731_:', 1); // 二阶段同样转魔壤
  ph.in(WTel, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.MR_PUMPKIN:', 1);
  ph.in(WTel, 'execute', 'Method net/minecraft/world/entity/EntityType.m_262496_:', 1); // 每次受伤至多 1 只仆从
  ph.in(THE, null, 'HeadlesPProcedure.execute:', 1);
  ph.in(HEADLESS, 'execute', 'Field net/mcreator/borninchaosv/init/BornInChaosV1ModBlocks.FEL_SOIL:', 1);
  ph.in(HEADLESS, 'execute', 'InterfaceMethod net/minecraft/world/level/LevelAccessor.m_7731_:', 1);
  ph.in(PHE, 'm_6667_', 'PumpkinheadKoghdaSushchnostUmiraietProcedure.execute:', 1);
  ph.in(PHE, 'm_6667_', 'Method net/minecraft/world/damagesource/DamageSource.m_7639_:', 1); // 伤害归属实体
  // 南瓜头死亡回调，父死亡流程取消风险另验
  ph.in(PHD, 'execute', 'String born_in_chaos_v1:pumpkin_sir', 1);
  ph.in(PHD, 'execute', 'Method net/minecraft/server/PlayerAdvancements.m_135988_:', 1);
  ph.in(PHD, 'execute', 'Method net/minecraft/advancements/AdvancementProgress.m_8193_:', 1); // isDone 去重
  assert.equal(ph.has(PHD, 'm_6907_'), 0, '死亡过程不得遍历维度玩家（只授击杀者）');
  ph.in(PHD, 'execute', 'InterfaceMethod net/minecraft/world/level/storage/LevelData.m_5565_:', 1); // setRaining(false)

  // ---- 进度与掉落数据 ----
  const advSir = J('data/' + NS + '/advancements/pumpkin_sir.json');
  assert.deepEqual(advSir.criteria, { pumpkin_sir_0: { trigger: 'minecraft:impossible' } });
  assert.equal(advSir.rewards.experience, 30);
  assert.equal(advSir.display.frame,'goal');
  const advLord = J('data/' + NS + '/advancements/pumpkin_lord.json');
  assert.equal(advLord.rewards.experience, 90);
  const pumpLoot = J('data/' + NS + '/loot_tables/entities/pumpkinhead.json');
  const lootNames = pumpLoot.pools.flatMap(p => p.entries.map(e => e.name)).filter(Boolean);
  assert.deepEqual(lootNames, ['born_in_chaos_v1:soul_cutlass', 'born_in_chaos_v1:holiday_candy', 'born_in_chaos_v1:serpumpkinhead_m', 'born_in_chaos_v1:fel_lamp', 'born_in_chaos_v1:pumpkinstaffa', 'born_in_chaos_v1:bagof_candy', 'born_in_chaos_v1:smoldering_infernal_ember']);
  const {persistence,season,normalLoot}=verifyPaths(inspect,files,pumpLoot);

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
    schema: 2,
    title: 'BiC 1.7.5 地狱南瓜与 Sir Pumpkinhead 首领链离线兼容审查',
    date: '2026-12-15',
    sources,
    structure: {
      set: { id: NS + ':infernal_pumpkin', weight: 1, placement: set.placement, salt: set.placement.salt },
      structure: { biomes: st.biomes, heightmap: st.project_start_to_heightmap, terrainAdaptation: st.terrain_adaptation, spawnOverrides: st.spawn_overrides },
      template: {
        id: elem.location, file: nbtFile, sha256: digest(nbtFile), size: nbt.size,
        palette: Object.fromEntries(Object.entries(counts).sort()), entities: [], spawners: [],
        triggerBlock: 'born_in_chaos_v1:infernal_evil_pumpkin_s', triggerPos, candles: candlePos, candleCounts, totalCandles:candleCounts.reduce((n,c)=>n+c,0),
      },
      triggerLootTable: triggerLoot,
    },
    trigger: {
      blockClass: BLK, callback:'onDestroyedByPlayer',
      order:['super.onDestroyedByPlayer','procedure.execute','return super result'],
      removalSuccessGuard:false, summonType:'MOB_SUMMONED', serverSpawnAttempts:1,
      breakPaths: [
        { path:'survival', outcome:'sir_if_callback', evidence:'ServerPlayerGameMode.destroyBlock → removeBlock' },
        { path:'creative', outcome:'sir_if_callback', evidence:'removeBlock(false)，不保证获得物品' },
        { path:'adventure', outcome:'conditional', evidence:'检查建造权限和工具 CanDestroy，另受 Forge 事件限制' },
        { path:'silk_touch', outcome:'sir_if_callback', evidence:'原方块表无池，无精准采集返还条目，克隆取物与采掘分离' },
        { path:'explosion', outcome:'no_player_callback', evidence:'Explosion.finalizeExplosion → onBlockExploded → setBlock / wasExploded' },
        { path:'piston', outcome:'no_player_callback', evidence:'moveBlocks 走方块写入。该方块实际能否推动待验' },
        { path:'create_contraption', outcome:'no_player_callback', evidence:'Contraption 移出和放回的直接写入路径，实际可搬性待验' },
        { path:'create_breaking', outcome:'no_player_callback', evidence:'BlockBreakingMovementBehaviour → BlockHelper.destroyBlockAs，限此路径' },
        { path:'create_deployer', outcome:'sir_if_callback', evidence:'activateInner → tryHarvestBlock，部分分支调用 onDestroyedByPlayer，受 Forge 事件影响' },
        { path:'direct_remove', outcome:'no_player_callback', evidence:'Level.destroyBlock 或直接替换，命令和其他模组需按实际调用链判断' },
        { path:'replaced_copy', outcome:'conditional', evidence:'另有同一注册方块时再次进入回调，无实例去重' },
        { path:'concurrent', outcome:'unverified', evidence:'未核实多人、假玩家或方块移除失败时的恰好一次语义' },
        { path:'transmuting_elixir', outcome:'lord_attempt', evidence:'物品 useOn 识别两种南瓜，消耗一份，尝试写空气并召 LORD_PUMPKINHEAD' }
      ],
      particles:['POOF','SOUL_FIRE'], noExplicitChecks:['difficulty','gamerule','dimension','prior_boss','player_mode'],
      successConfirmed:false, runtimeVerified:false
    },
    bossChain: {
      phase1:{ entity:NS+':sir_pumpkinhead',maxHealth:160,armor:9,attack:6,thresholdExclusive:30,
        sequence:['discard','felsteed','sir_pumpkinhead_without_horse','lightning_attempt','conditional_setRaining_true'] },
      phase2:{ entity:NS+':sir_pumpkinhead_without_horse',thresholdExclusive:20,
        sequence:['discard','sir_the_headless','pumpkinhead'] },
      phase3:{ entities:[NS+':sir_the_headless',NS+':pumpkinhead'], advancementSource:NS+':pumpkinhead',
        encounterCompletion:'undecided', independentSurvivors:['felsteed','sir_the_headless'] },
      persistence,
      transitions:{callback:'baseTick', oldRemovedBeforeCreation:true, nextSpawnGuaranteed:false,
        fatalHitAndRestartVerified:false},
      minions:{entity:NS+':mr_pumpkin',attemptsPerEligibleHurt:[2,1],effectTicks:200,explicitPopulationCap:false,
        callbackBeforeSuperHurt:true,requiresNotBurning:true,phaseTwoHealth:'health < maxHealth - 5'},
      mobility:{tickWhen:['in_wall','in_lava'],tickChecks:[{probability:0.5,offset:[3,3,0]},{probability:0.5,offset:[0,3,3]}],
        hurtTeleportSites:{SirPumpkinhead:4,SirPumpkinheadWithoutHorse:4,Pumpkinhead:4},hurtAxisOffset:8,
        passengerBoatRemovalRisk:true},
      terrain:{below:['water','lava','kelp_plant','seagrass','tall_seagrass'], permanent:'SirTheHeadless → fel_soil',
        temporary:['SirPumpkinhead','SirPumpkinheadWithoutHorse','Pumpkinhead','Felsteed'],
        destructible:{start:200,scheduledInterval:1,subtract:1,atZero:'destroyBlock(false)'}},
      ranged:{actors:['SirPumpkinheadWithoutHorse','Pumpkinhead'],projectile:'PumpkinStaff2ProjectileEntity',
        effect:'PumpkinStaffSirHitProcedure 区域实体伤害，EXPLOSION 伤害类型。此过程未发现真实世界爆炸调用'},
      lightning:{attempted:true,visualOnlySet:false,actualImpactVerified:false},
      weather:{calls:['conditional_setRaining_true','conditional_setRaining_false'],
        standardNonPrimary:'DerivedLevelData.setRaining 空实现',ddRuntimeVerified:false},
      advancement:{id:NS+':pumpkin_sir',frame:advSir.display.frame,xp:advSir.rewards.experience,
        source:'DamageSource.getEntity / causingEntity',directEntityRequired:false,serverPlayerRequired:true,
        afterSuperclassDeathCall:true,checksDeathAccepted:false,guard:'未完成的玩家进度，非口袋完成凭证'},
      loot:normalLoot
    },
    naturalSpawn:{sirPumpkinhead:sirBio,mrPumpkin:mrBio,sharedPredicate:season,
      directSummonUsesNaturalPredicate:false},
    risks:[
      {id:'R1',level:'high',area:'触发',text:'破坏过程不核对父方法返回值，机械手可进入回调。重复调用与多人竞态需实例登记。'},
      {id:'R2',level:'high',area:'转化',text:'同一方块可改召 Lord，单拦 Sir 破坏路径不够。'},
      {id:'R3',level:'high',area:'阶段与存档',text:'先弃后召、致命伤、拒绝加入、离场和部分保存都可能造成阶段缺失或残留。'},
      {id:'R4',level:'high',area:'奖励',text:'原生实体掉落表有效。父死亡流程被取消后子类仍可能继续发进度，不能按进度补发掉落。'},
      {id:'R5',level:'high',area:'移动和连带损失',text:'逐刻脱困、受击位移、强制下船和附近船只移除需核对边界与财物安全。'},
      {id:'R6',level:'medium',area:'方块',text:'水、熔岩和水生植物可被改写，临时土归零后销毁，原地形不会由这个计数器恢复。'},
      {id:'R7',level:'medium',area:'闪电和天气',text:'真实闪电尝试需审点火与设备。天气调用不能证明实际改变。'},
      {id:'R8',level:'medium',area:'召唤与范围伤害',text:'施加效果不构成总人数上限。需核对仆从归属、跨袋命中与事件改判。'}
    ],
    options:{keepOverworld:'维持当前原生生成规则，记录原有触发面',attached:'先验与宿主首领和机关的相互影响',
      standalone:'建议先用隔离验收门检验双触发、手动破坏、战斗和结算'},
    verdict:'正式接入暂缓，未实现南瓜战斗桥接，未改变主世界或入口配置'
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

module.exports = { scan, inspect, forgeDefault,extraFiles,checkPin };
