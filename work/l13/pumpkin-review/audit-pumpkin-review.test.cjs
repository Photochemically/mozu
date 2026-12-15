// 反例与契约测试：只读复核地狱南瓜审查证据。
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node --test work/l13/pumpkin-review/audit-pumpkin-review.test.cjs
// 缺少 BiC 或 Forge 语义原件时，对应活体字节码组跳过，不能视为通过；
// 已提交证据的静态一致性检查始终运行。
'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { scan, inspect, forgeDefault } = require('./audit-pumpkin-review.cjs');

const REPORT = path.join(__dirname, 'pumpkin-review.json');
const REPO = path.join(__dirname, '..', '..', '..');
const bicFile = process.env.MOZU_BIC_JAR;
const forgeBinpatched = process.env.MOZU_FORGE_BINPATCHED_JAR || forgeDefault('binpatched');
const forgeUniversal = process.env.MOZU_FORGE_UNIVERSAL_JAR || forgeDefault('universal');

function jarsAvailable() {
  return !!bicFile && [bicFile, forgeBinpatched, forgeUniversal].every(f => {
    try { return fs.statSync(f).isFile(); } catch { return false; }
  });
}
function manifest() {
  return JSON.parse(fs.readFileSync(path.join(REPO, 'work', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));
}
function evidence() {
  return JSON.parse(fs.readFileSync(REPORT, 'utf8'));
}

test('已提交证据静态一致性（离线可跑）', () => {
  const ev = evidence();
  assert.equal(ev.schema, 1);
  assert.equal(ev.sources.length, 3);
  const bic = ev.sources.find(s => s.role.includes('锁定审查原件'));
  assert.ok(bic, '缺少 BiC 原件来源记录');
  const pin = manifest().find(p => p.file.startsWith('born_in_chaos_'));
  assert.equal(bic.sha256, pin.sha256.toLowerCase(), '证据中的 BiC 指纹必须与清单一致');
  assert.ok(ev.sources.some(s => s.role.includes('破坏路径语义')));
  assert.ok(ev.sources.some(s => s.role.includes('IForgeBlockState')));
  assert.equal(ev.structure.template.triggerBlock, 'born_in_chaos_v1:infernal_evil_pumpkin_s');
  assert.equal(ev.structure.template.candles.length, 8);
  assert.deepEqual(ev.structure.template.entities, []);
  assert.deepEqual(ev.structure.template.spawners, []);
  assert.equal(ev.trigger.breakPaths.length, 9);
  assert.ok(ev.risks.length >= 8, '风险清单不得缺失');
  assert.match(ev.verdict, /暂缓/);
  assert.ok(!JSON.stringify(ev).includes('C:/') && !JSON.stringify(ev).includes('C:\\'), '证据不得包含本机路径');
});

test('结构反例：模板必须只有一处触发方块、无刷怪笼、无预置实体', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.equal(ev.structure.template.palette['born_in_chaos_v1:infernal_evil_pumpkin_s'], 1);
  assert.equal(ev.structure.template.palette['minecraft:candle'], 8);
  assert.equal(ev.structure.template.palette['minecraft:spawner'] ?? 0, 0);
  const live = scan(bicFile, forgeBinpatched, forgeUniversal, manifest());
  assert.deepEqual(live.structure.template.palette, ev.structure.template.palette);
});

test('触发反例：召唤过程不得写方块、不得查难度/游戏规则/玩家', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.equal(ev.trigger.procedure.noBlockWrite, true);
  assert.deepEqual(ev.trigger.procedure.noChecks.sort(), ['已有首领', '维度', '玩家/模式', '游戏规则', '难度'].sort());
  const PROC = 'net.mcreator.borninchaosv.procedures.InfernalEvilPumpkinSKoghdaBlokRazrushienIghrokomProcedure';
  const bic = inspect(bicFile, [PROC]);
  assert.equal(bic.count(PROC, 'execute', 'm_7731_'), 0, '反例：召唤过程一旦写方块即失败');
  assert.equal(bic.count(PROC, 'execute', 'm_6106_'), 0, '反例：召唤过程一旦读 LevelData（冷却/去重迹象）即失败');
  assert.equal(bic.count(PROC, 'execute', 'm_6907_'), 0);
  assert.equal(bic.count(PROC, 'execute', 'EntityType.m_262496_:'), 1, '必须恰好一次真实召唤');
});

test('触发反例：方块类除 onDestroyedByPlayer 外不得有其他破坏挂点', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const BLK = 'net.mcreator.borninchaosv.block.InfernalEvilPumpkinSBlock';
  const bic = inspect(bicFile, [BLK]);
  assert.ok(bic.sig(BLK, 'onDestroyedByPlayer'), '破坏回调必须在');
  for (const extra of ['playerWillDestroy', 'playerDestroy', 'onRemove', 'wasExploded']) {
    assert.equal(bic.count(BLK, null, ' ' + extra + '('), 0, '反例：新增挂点 ' + extra + ' 需重新审查触发面');
  }
});

test('破坏路径反例：爆炸与机械搬运不得触发，创造必须触发，冒险被拦', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  const byPath = Object.fromEntries(ev.trigger.breakPaths.map(p => [p.path, p.triggers]));
  assert.equal(byPath['爆炸（TNT/苦力怕等）'], false, '反例：Level.destroyBlock 引入回调会改变结论');
  assert.equal(byPath['活塞/Create 搬运'], false);
  assert.equal(byPath['生存挖掘'], true);
  assert.equal(byPath['创造挖掘'], true, '反例：创造分支移除会改变结论');
  assert.equal(byPath['冒险模式'], false);
  assert.equal(byPath['重新放置'], true, '反例：若过程加了冷却/去重，此结论需同步更新');
  const forge = inspect(forgeBinpatched,
    ['net.minecraft.server.level.ServerPlayerGameMode', 'net.minecraft.world.level.Level']);
  assert.equal(forge.count('net.minecraft.world.level.Level', 'm_7740_', 'onDestroyedByPlayer'), 0);
  assert.equal(forge.count('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'removeBlock:'), 2);
  assert.equal(forge.count('net.minecraft.server.level.ServerPlayerGameMode', 'm_9280_', 'm_36187_:'), 1);
});

test('首领反例：四实体与仆从均不得覆盖持久化/掉落表，阶段用弃旧召新', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.equal(ev.bossChain.persistence.overrides, '无 checkDespawn/isPersistenceRequired 覆盖；阶段实体普通 Monster 消失规则；存档只存 Texture 动画字段，无阶段进度');
  const PHE = 'net.mcreator.borninchaosv.entity.PumpkinheadEntity';
  const SIR = 'net.mcreator.borninchaosv.entity.SirPumpkinheadEntity';
  const bic = inspect(bicFile, [PHE, SIR]);
  for (const [cls, method] of [[PHE, 'm_6667_'], [SIR, 'm_6075_']]) {
    assert.ok(bic.sig(cls, method), cls + '.' + method + ' 必须在');
  }
  assert.ok(bic.count(PHE, null, ' m_6084_(') === 0 && bic.count(PHE, null, ' m_6095_(') === 0 && bic.count(PHE, null, ' m_21209_(') === 0,
    '反例：南瓜头若获得持久化覆盖，重载/离场风险结论需重写');
  assert.equal(bic.count(PHE, 'm_6667_', 'DamageSource.m_7639_:'), 1, '最终死亡必须传击杀者实体');
});

test('首领反例：转阶段必须真实写入（闪电、天气、魔壤）且旧体丢弃', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.equal(ev.bossChain.lightning.real, true, '反例：闪电若改为视觉型，风险 R4 降级');
  assert.equal(ev.bossChain.terrain.intercept, 'setBlock 直写，不在桥接既有三层事件拦截范围内');
  assert.equal(ev.bossChain.phase1.threshold, 30);
  assert.equal(ev.bossChain.phase2.threshold, 20);
  const G = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadGProcedure';
  const bic = inspect(bicFile, [G]);
  assert.equal(bic.count(G, 'execute', 'float 30.0f'), 1);
  assert.equal(bic.count(G, 'execute', 'Entity.m_146870_:'), 1, '反例：旧体不丢弃会叠首领');
  assert.equal(bic.count(G, 'execute', 'EntityType.f_20465_:'), 1);
  assert.equal(bic.count(G, 'execute', 'LevelData.m_5565_:'), 1);
  assert.equal(bic.count(G, 'execute', 'LevelAccessor.m_7731_:'), 1, '反例：魔壤转化消失则地形风险不成立');
});

test('奖励反例：进度只授击杀者、每人一次；掉落表为孤儿', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.match(ev.bossChain.advancement.grant, /击杀者/);
  assert.match(ev.bossChain.advancement.grant, /仅一次/);
  assert.equal(ev.bossChain.loot.referenced, false, '反例：掉落表一旦被引用，无物品掉落结论失效');
  const PHD = 'net.mcreator.borninchaosv.procedures.PumpkinheadKoghdaSushchnostUmiraietProcedure';
  const bic = inspect(bicFile, [PHD]);
  assert.equal(bic.count(PHD, 'execute', 'm_6907_'), 0, '反例：死亡过程若遍历维度玩家，跨玩家授予风险重开');
  assert.equal(bic.count(PHD, 'execute', 'm_135988_:'), 1);
  assert.equal(bic.count(PHD, 'execute', 'm_8193_:'), 1, '反例：去掉 isDone 去重会重复授予');
});

test('自然生成反例：召唤路径必须绕过游戏规则与日历门槛', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.equal(ev.naturalSpawn.sirPumpkinhead.biomeModifier.spawners.weight, 4);
  assert.ok(ev.naturalSpawn.sirPumpkinhead.gatedBy.some(s => /10-25/.test(s)));
  assert.equal(ev.naturalSpawn.note, '破坏召唤路径不经过上述任何门槛');
  const SPAVN = 'net.mcreator.borninchaosv.procedures.SerPumpkinheadSpavnProcedure';
  const bic = inspect(bicFile, [SPAVN]);
  assert.equal(bic.count(SPAVN, 'execute', 'SERPUMPKINHEADSPAWN'), 1);
  assert.equal(bic.count(SPAVN, 'execute', 'Calendar.getInstance:'), 6, '日历月份/日期检查');
});
