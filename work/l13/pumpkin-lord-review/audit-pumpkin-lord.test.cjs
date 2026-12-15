// 反例与契约测试：只读复核领主南瓜头审查证据。
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node --test work/l13/pumpkin-lord-review/audit-pumpkin-lord.test.cjs
// 缺少原件时活体组跳过（不视为通过），已提交证据的静态一致性始终运行。
'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { scan } = require('./audit-pumpkin-lord.cjs');
const { inspect, forgeDefault } = require('../pumpkin-review/audit-pumpkin-review.cjs');

const REPORT = path.join(__dirname, 'pumpkin-lord-review.json');
const REPO = path.join(__dirname, '..', '..', '..');
const root = 'net.mcreator.borninchaosv.';
const bicFile = process.env.MOZU_BIC_JAR;
const forgeSrg = process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg');

function jarsAvailable() {
  return !!bicFile && [bicFile, forgeSrg].every(f => { try { return fs.statSync(f).isFile(); } catch { return false; } });
}
function manifest() {
  return JSON.parse(fs.readFileSync(path.join(REPO, 'work', 'mod-audit', 'manifest.json'), 'utf8').replace(/^\uFEFF/, ''));
}
function evidence() { return JSON.parse(fs.readFileSync(REPORT, 'utf8')); }

test('已提交证据静态一致性（离线可跑）', () => {
  const ev = evidence();
  assert.equal(ev.schema, 1);
  assert.equal(ev.sources.length, 2);
  const bic = ev.sources.find(s => s.role.includes('锁定审查原件'));
  assert.ok(bic);
  const pin = manifest().find(p => p.file.startsWith('born_in_chaos_'));
  assert.equal(bic.sha256, pin.sha256.toLowerCase());
  assert.equal(ev.trigger.item.registry, 'born_in_chaos_v1:transmuting_elixir');
  assert.deepEqual(ev.trigger.procedure.pumpkins, ['born_in_chaos_v1:infernal_evil_pumpkin', 'born_in_chaos_v1:infernal_evil_pumpkin_s']);
  assert.equal(ev.trigger.procedure.branches, 7);
  assert.equal(ev.bossChain.phase1.attributes.health, 666);
  assert.equal(ev.advancement.id, 'born_in_chaos_v1:pumpkin_lord');
  assert.equal(ev.advancement.xp, 90);
  assert.ok(ev.differencesFromSir.length >= 5);
  assert.ok(ev.risks.length >= 8);
  assert.ok(!JSON.stringify(ev).includes('C:/') && !JSON.stringify(ev).includes('C:\\'), '证据不得包含本机路径');
});

test('药剂反例：消耗先于写入、移除失败不检查、生成失败仅跳过朝向', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.equal(ev.trigger.procedure.consume, 'ItemStack.shrink(1) 无条件先于写入与召唤');
  assert.match(ev.trigger.procedure.replace, /返回值丢弃/);
  const ELIXIR = root + 'item.TransmutingElixirItem';
  const ELIXIR_PROC = root + 'procedures.TransmutingElixirPriShchielchkiePKMPoBlokuProcedure';
  const api = inspect(bicFile, [ELIXIR, ELIXIR_PROC]);
  const el = api.code(ELIXIR_PROC, 'execute');
  // setBlock 结果被 pop 丢弃（无 ifne/ifeq 检查）
  let seenSet = false, popped = false;
  for (let i = 0; i < el.length; i++) {
    if (/m_7731_:/.test(el[i])) seenSet = true;
    else if (seenSet && /^\s+\d+: pop\b/.test(el[i])) { popped = true; break; }
  }
  assert.ok(seenSet && popped, '反例：写空气结果一旦被检查，消耗/移除错配结论需重写');
  assert.equal(api.count(ELIXIR_PROC, 'execute', 'm_262496_:'), 1, '只有南瓜分支生成领主');
  assert.equal(api.count(ELIXIR_PROC, 'execute', 'm_6106_'), 0, '反例：药剂出现冷却/去重（LevelData）即失败');
  assert.equal(api.count(ELIXIR_PROC, 'execute', 'm_6907_'), 0);
});

test('领主反例：五战斗实体持久、五仆从不持久、只有头覆盖 die', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.deepEqual(Object.values(ev.persistence.bossChain), [true, true, true, true, true]);
  assert.deepEqual(Object.values(ev.persistence.minions), [false, false, false, false, false]);
  const head = root + 'entity.LordPumpkinheadHeadEntity';
  const body = root + 'entity.LordPumpkinheadEntity';
  const api = inspect(bicFile, [head, body]);
  assert.ok(api.sig(head, 'm_6667_'), '反例：头必须覆盖 die（否则最终击败无进度）');
  assert.equal(api.count(body, null, ' m_6667_('), 0, '反例：主领主若覆盖 die，最终击败语义变化');
  assert.equal(api.count(head, 'm_6667_', 'Monster.m_6667_:'), 1, '先父类死亡流程');
  assert.equal(api.count(head, 'm_6667_', 'DamageSource.m_7639_:'), 1, '传归属实体（击杀者）');
});

test('领主反例：两阶段阈值与召唤顺序、三道闪电、魔壤直写', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.equal(ev.bossChain.phase1.transition.includes('3×真实闪电'), true);
  assert.equal(ev.bossChain.phase2.transition.includes('LORD_THE_HEADLESS'), true);
  const p1 = root + 'procedures.LordPumpkinheadPriObnovlieniiTikaSushchnostiProcedure';
  const p2 = root + 'procedures.LordPumpkinheadTicProcedure';
  const api = inspect(bicFile, [p1, p2]);
  assert.equal(api.count(p1, 'execute', 'float 30.0f'), 1, '阶段一阈值 30');
  assert.equal(api.count(p1, 'execute', 'Entity.m_146870_:'), 1, '反例：旧体不丢弃会叠首领');
  assert.equal(api.count(p1, 'execute', 'EntityType.f_20465_:'), 3, '反例：闪电数量变化需重审 R4');
  assert.equal(api.count(p1, 'execute', 'LevelData.m_5565_:'), 1, '一转二强制下雨');
  assert.equal(api.count(p1, 'execute', 'FEL_SOIL:'), 1, '反例：魔壤直写消失则地形风险不成立');
  assert.equal(api.count(p2, 'execute', 'float 20.0f'), 1, '阶段二阈值 20');
  assert.equal(api.count(p2, 'execute', 'LORD_PUMPKINHEAD_HEAD:'), 1);
  assert.equal(api.count(p2, 'execute', 'LORD_THE_HEADLESS:'), 1);
});

test('奖励反例：进度只授击杀者、死亡取消不复查、掉落只在头', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.match(ev.advancement.grant, /damageSource.getEntity/);
  assert.equal(ev.advancement.deathCancellation.includes('取消死亡仍会授进度'), true);
  assert.equal(ev.loot.onlyHeadDrops, true);
  const ded = root + 'procedures.LordPumpkinheadDedProcedure';
  const api = inspect(bicFile, [ded]);
  assert.equal(api.count(ded, 'execute', 'm_6907_'), 0, '反例：死亡过程若遍历玩家，跨玩家授予风险重开');
  assert.equal(api.count(ded, 'execute', 'm_135988_:'), 1, '授予入口');
  assert.equal(api.count(ded, 'execute', 'm_8193_:'), 1, '反例：去掉 isDone 去重会重复授予');
  assert.equal(api.count(ded, 'execute', 'String born_in_chaos_v1:pumpkin_lord'), 1);
});

test('反例：领主与爵士不共用阶段实体、进度与掉落', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.notEqual(ev.bossChain.phase1.registry, 'born_in_chaos_v1:sir_pumpkinhead');
  assert.notEqual(ev.bossChain.phase3.head.registry, 'born_in_chaos_v1:pumpkinhead');
  assert.notEqual(ev.advancement.id, 'born_in_chaos_v1:pumpkin_sir');
  assert.notEqual(ev.loot.headTable, 'data/born_in_chaos_v1/loot_tables/entities/pumpkinhead.json');
  const diff = ev.differencesFromSir;
  assert.ok(diff.some(d => /最终击败 lord_pumpkinhead_head/.test(d)));
  assert.ok(diff.some(d => /fel_soil（无 BE）/.test(d)), '地形差异（fel_soil 无 BE vs destructible）');
});

test('反例：受伤门槛用自定义效果而非魔力枯竭，仆从五类', { skip: !jarsAvailable() && '缺少锁定原件' }, () => {
  const ev = evidence();
  assert.deepEqual(ev.minions.roster, ['born_in_chaos_v1:mrs_pumpkin', 'born_in_chaos_v1:pumpkin_bomb',
    'born_in_chaos_v1:pumpkin_bruiser', 'born_in_chaos_v1:pumpkin_dunce', 'born_in_chaos_v1:senor_pumpkin']);
  assert.equal(ev.minions.sites.phase1Hurt, 7);
  const p1 = root + 'procedures.LordPumpkinheadPriRanieniiSushchnostiProcedure';
  const api = inspect(bicFile, [p1]);
  assert.equal(api.count(p1, 'execute', 'MAGIC_DEPLETION:'), 0, '反例：领主受伤若改用魔力枯竭，门槛结论需更新');
  assert.ok(api.count(p1, 'execute', 'BLOCK_BREAK:') >= 1, '领主受伤门槛用 BLOCK_BREAK 效果');
});
