// 反例与契约测试：只读复核领主南瓜头审查证据。
// 运行（在仓库根目录）：
//   MOZU_BIC_JAR=<清单锁定的 born_in_chaos_[Forge]1.20.1_1.7.5.jar> \
//     node --test work/l13/pumpkin-lord-review/audit-pumpkin-lord.test.cjs
// 缺少原件时原件组跳过（不视为通过），已提交证据的静态一致性始终运行。
'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { scan, checkWave, checkElixir, checkMoves, checkAttributes, checkStage, checkTick, checkLoot } = require('./audit-pumpkin-lord.cjs');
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

const ev = evidence();
const {lord_pumpkinhead:lord, lord_pumpkinhead_withouta_horse:foot, lord_pumpkinhead_head:head} = ev.bossChain;
const live = {skip:!jarsAvailable() && '缺少锁定的 BiC 或 Forge SRG 原件'};
const procs = ['TransmutingElixirPriShchielchkiePKMPoBloku','LordPumpkinheadPriRanieniiSushchnosti',
  'LordPumpkinheadhit','LordPumpkinheadHeadhit','LordPumpkinheadPriObnovlieniiTikaSushchnosti',
  'LordPumpkinheadTic','FelsteedPar'].map(n=>root+'procedures.'+n+'Procedure');
const cls = root+'entity.LordPumpkinheadEntity';
let original;
function code(index) {
  original ??= inspect(bicFile,[...procs,cls]);
  return index === 'attributes' ? original.code(cls,'createAttributes') : original.code(procs[index],'execute');
}

// 每个反例都先用完整原件证明正常输入可通过，只改动一条反汇编指令。
function rejectEdit(verify, lines, match, replacement) {
  verify(lines);
  const next = lines.slice();
  const i = next.findIndex(l=>match.test(l));
  assert.notEqual(i,-1,String(match));
  next[i] = next[i].replace(match,replacement);
  assert.notEqual(next[i],lines[i]);
  assert.throws(()=>verify(next),assert.AssertionError);
}

test('证据区分阶段、召唤调用点、单次直接尝试上限与持久化', () => {
  assert.equal(ev.schema,2);
  assert.deepEqual([lord,foot,head].map(b=>[b.summons.preHitLower,b.summons.inclusive,
    b.summons.upperExclusive,b.summons.spawnSites.length,b.summons.directAttemptCeiling]),
    [[40,false,null,7,4],[20,false,'maxHealth - 10',5,2],[30,true,null,1,1]]);
  assert.deepEqual([lord.transition.below,foot.transition.below],[30,20]);
  assert.equal(ev.minions.secondary.bruiserDeath.attempt,'PUMPKIN_DUNCE');
  assert.equal(Object.keys(ev.bossChain).length,5);
  assert.equal(ev.minions.roster.length,5);
  assert.ok(Object.values(ev.bossChain).every(b=>b.persistence.constructorPersistence && b.persistence.refusesDistanceRemoval));
  assert.ok(ev.minions.roster.every(b=>!b.constructorPersistence && b.delegatesSaveAndLoad));
  assert.equal(ev.advancement.id,'born_in_chaos_v1:pumpkin_lord');
  assert.equal(ev.advancement.deathCancellationRechecked,false);
  assert.equal(ev.loot.finalDropsVerified,false);
});

test('七个池的互斥项、权重与零数量必须保留', () => {
  const table = {type:'minecraft:entity',pools:ev.loot.headPools};
  checkLoot(table);
  for (const edit of [
    p=>p[3].entries[1].weight=100,
    p=>p[3].entries[0].functions[0].count.min=1,
    p=>p.push({rolls:1,entries:[p[3].entries.pop()]}),
    p=>p[6].entries[0].weight=100
  ]) {
    const altered = structuredClone(table);
    edit(altered.pools);
    assert.throws(()=>checkLoot(altered),assert.AssertionError);
  }
});

test('从两份锁定原件重建全部证据并逐项比对',live,()=>{
  assert.deepEqual(scan(bicFile,forgeSrg,manifest()),ev);
});

test('两种南瓜共享一次消耗，移除返回值紧随 pop，六条其他转化不能漏掉岩浆块',live,()=>{
  rejectEdit(checkElixir,code(0),/76:\s+pop$/,'76: dup');
  rejectEdit(checkElixir,code(0),/f_50450_/,'f_50075_');
  rejectEdit(checkElixir,code(0),/if_acmpeq\s+50$/,'if_acmpeq 457');
  rejectEdit(checkElixir,code(0),/ifnull\s+148$/,'ifnull 457');
});

test('护甲与攻击力字段对调不能通过',live,()=>{
  rejectEdit(l=>checkAttributes(l,[666,20,12,26]),code('attributes'),/double 20.0d/,'double 12.0d');
});

test('拒绝反向下限、包含边界变化、错误上限及跳到错误出口',live,()=>{
  const wave = i=>l=>checkWave(l,i);
  rejectEdit(wave(0),code(1),/ifle\s+2422$/,'ifge 2422');
  rejectEdit(wave(1),code(2),/ifle\s+2011$/,'iflt 2011');
  rejectEdit(wave(1),code(2),/ifge\s+2011$/,'ifgt 2011');
  rejectEdit(wave(2),code(3),/iflt\s+1288$/,'ifle 1288');
  rejectEdit(wave(0),code(1),/ifle\s+2422$/,'ifle 1361');
  rejectEdit(wave(1),code(2),/ifne\s+2011$/,'ifeq 2011');
});

test('拒绝分流、仆从种类、双次循环次数和循环回跳变化',live,()=>{
  const phase1 = l=>checkWave(l,0);
  rejectEdit(phase1,code(1),/ifge\s+1361$/,'ifge 1675');
  rejectEdit(phase1,code(1),/MRS_PUMPKIN:/,'PUMPKIN_BOMB:');
  rejectEdit(phase1,code(1),/676:\s+iconst_2$/,'676: iconst_3');
  rejectEdit(phase1,code(1),/goto\s+1159$/,'goto 1263');
  rejectEdit(l=>checkWave(l,1),code(2),/goto\s+744$/,'goto 850');
});

test('拒绝把受伤传送距离记成搜船半径或颠倒最后一个落点',live,()=>{
  rejectEdit(l=>checkMoves(l,lord.hurtOffsets),code(1),/1936:(.*)double 10.0d$/,'1936:$1double 7.0d');
  rejectEdit(l=>checkMoves(l,head.hurtOffsets),code(3),/1237:\s+dsub$/,'1237: dadd');
});

test('转阶段须按严格阈值跳过整个替换段，战马写可破坏魔壤',live,()=>{
  rejectEdit(l=>checkStage(l,30,869,'LORDS_FELSTEED','LORD_PUMPKINHEAD_WITHOUTA_HORSE'),
    code(4),/ifge\s+869$/,'ifge 680');
  rejectEdit(l=>checkStage(l,20,563,'LORD_THE_HEADLESS','LORD_PUMPKINHEAD_HEAD'),
    code(5),/ifge\s+563$/,'ifgt 563');
  rejectEdit(l=>checkTick(l,4),code(6),/FEL_SOIL_DESTRUCTIBLE:/,'FEL_SOIL:');
});
