'use strict';
// B4 外部世界战利品基线 · 自动化回归测试。
// 用锁定原件重算全部样本与失落城市挂接事实，断言关键估值、注入拆分与叠加关系。
// 依赖 MOZU_MODS / MOZU_MC_JAR（见 DEPENDENCIES.md）。
const test = require('node:test');
const assert = require('node:assert/strict');

const { report, analyzeSample, crossSample } = require('./analyze.cjs');
const { SAMPLES, effectiveTables, valueOf } = require('./sources.cjs');
const { analyze: analyzeHooks } = require('./hooks.cjs');
const { analyzeTable } = require('../loot-valuation/loot-table.cjs');
const { build } = require('../loot-valuation/build-injections.cjs');

const injections = build();
const tables = effectiveTables(injections);
const result = report(injections);
const sample = id => result.samples.find(s => s.id === id);

function near(a, b, eps = 1e-5) { assert.ok(Math.abs(a - b) < eps, `${a} != ${b}`); }

test('重算结果与 results.json 一致，13 个样本全部完整', () => {
  assert.deepEqual(result, require('./results.json'));
  assert.equal(result.samples.length, 13);
  assert(result.samples.every(s => s.complete && !s.warnings.length && !s.missing.length && !s.cycles.length));
});

test('外部结构已知分与第一阶段共享样本一致', () => {
  near(sample('overworld_dungeon').knownValue, 51.391085);
  near(sample('nether_fortress').knownValue, 59.519815);
  near(sample('end_city').knownValue, 98.90913);
});

test('新增外部结构单箱估值（废弃矿井 / 沙漠神殿 / 要塞图书馆 / 堡垒宝藏）', () => {
  near(sample('overworld_mineshaft').knownValue, 37.800604);
  near(sample('overworld_desert_pyramid').knownValue, 54.761524);
  near(sample('overworld_stronghold_library').knownValue, 39.416667);
  near(sample('nether_bastion_treasure').knownValue, 125.145602);
});

test('神秘遗物把终局条目注入低级主世界结构（越级风险证据）', () => {
  for (const id of ['overworld_dungeon', 'overworld_mineshaft', 'overworld_desert_pyramid']) {
    const s = sample(id);
    const earth = s.restricted.find(r => r.item === 'enigmaticlegacy:earth_heart');
    const grail = s.restricted.find(r => r.item === 'enigmaticlegacy:unholy_grail');
    assert.ok(earth && earth.value === 40, id + ' earth_heart');
    assert.ok(grail && grail.value === 40, id + ' unholy_grail');
    near(earth.atLeastOnce, 0.044995, 1e-4);
    near(grail.atLeastOnce, 0.006484, 1e-4);
  }
});

test('神秘遗物主导要塞图书馆（书库卷轴池），寂静装备主导下界来源', () => {
  near(sample('overworld_stronghold_library').bySource.enigmaticlegacy.knownValue, 33.416667);
  assert(sample('nether_fortress').bySource.silentgear.knownValue > 20);
  assert(sample('nether_bastion_treasure').bySource.silentgear.knownValue > 45);
  assert(sample('end_city').bySource.enigmaticlegacy.knownValue > 30);
});

test('末地城 astral_dust 来自 EL end epic，约 29.1%', () => {
  const a = sample('end_city').restricted.find(r => r.item === 'enigmaticlegacy:astral_dust');
  assert.ok(a && a.value === 20);
  near(a.atLeastOnce, 0.29146, 1e-4);
});

test('堡垒宝藏未定价的高价值条目不按零计（下界合金等）', () => {
  const s = sample('nether_bastion_treasure');
  for (const id of ['minecraft:netherite_ingot', 'minecraft:netherite_scrap', 'minecraft:ancient_debris', 'minecraft:netherite_upgrade_smithing_template']) {
    assert(s.unpriced.includes(id), id + ' should be unpriced');
  }
  assert(s.unknownCount > 20);
});

test('失落城市包装 = 基础表 + 补给池，加法叠加且基础表保留', () => {
  near(sample('lostcity_wrapper').knownValue, sample('lostcity_base').knownValue + sample('lostcity_bonus').knownValue, 1e-6);
  near(sample('raildungeon_wrapper').knownValue, sample('raildungeon_base').knownValue + sample('raildungeon_bonus').knownValue, 1e-6);
  near(sample('lostcity_bonus').knownValue, 5.808);
  near(sample('raildungeon_bonus').knownValue, 11.125);
});

test('失落城市挂接条件与原件默认一致，仅替换为包装表', () => {
  const h = analyzeHooks();
  assert.equal(h.defaultCount, 37);
  assert.equal(h.moduleCount, 37);
  assert.equal(h.sameShape, true);
  assert.equal(h.allConditionsPreserved, true);
  assert.deepEqual(h.kinds, { city: 2, rail: 2, vanilla: 33 });
  assert.equal(h.bonusPools.city_bonus.chance, 0.6);
  assert.equal(h.bonusPools.rail_bonus.chance, 0.75);
});

test('跨来源重复获取清单覆盖越级与成长条目', () => {
  const dup = new Map(crossSample(result.samples).map(d => [d.item, d]));
  assert.equal(dup.get('enigmaticlegacy:earth_heart').samples.length, 3);
  assert(dup.get('minecraft:enchanted_golden_apple').samples.length >= 4);
  assert.equal(dup.get('silentgear:crimson_steel_ingot').samples.length, 2);
  assert(dup.get('minecraft:diamond_chestplate').samples.includes('nether_bastion_treasure'));
});

test('引擎只读复用：未知条目不按零计，且缺失注入目标被跳过而非崩溃', () => {
  const r = analyzeTable(new Map([['t', { pools: [{ rolls: 1, entries: [{ type: 'item', name: 'mod:unknown' }] }] }]]), 't');
  assert(r.complete);
  assert.equal(analyzeSample(new Map(), { id: 'x', table: 'ghost' }).knownValue, null);
  assert.equal(valueOf('minecraft:netherite_ingot'), null);
});
