'use strict';
// 真实表回归：用锁定 JAR 跑完整估值分析，验证已知概率值（SG 1.41%、EL 0.0171%）。
// 缺原件时自动跳过（换机无 JAR 不影响其它测试）。只读，不写实例。
const test = require('node:test');
const assert = require('node:assert/strict');

let sources, engine, analyzer;
let available = true, skipReason = '';
try {
  sources = require('./sources.cjs');
  engine = require('./loot-table.cjs');
  analyzer = require('./analyze.cjs');
} catch (e) {
  available = false; skipReason = String(e && e.message || e);
}

function near(a, b, eps) { assert.ok(Math.abs(a - b) < eps, `${a} != ${b}`); }

const doSkip = () => { throw new Error('unused'); };

test('真实表回归：强盗塔 1/38 路径 unholy_grail ≈ 0.0171%', { skip: !available ? skipReason : false }, () => {
  const base = sources.tableLoader();
  const tables = analyzer.effectiveTables(base, require('./injections.json'));
  const r = engine.analyzeTable(tables, 'dungeons_arise:chests/bandit_towers/bandit_towers_normal');
  const g = r.items.get('enigmaticlegacy:unholy_grail');
  assert.ok(g, 'unholy_grail present');
  near(g.atLeastOnce, (1 - ((230 / 231) + (230 / 231) ** 2) / 2) / 38, 1e-5);
});

test('真实表回归：瘟疫药水箱 SG 深红钢 ≈ 1.41%', { skip: !available ? skipReason : false }, () => {
  const base = sources.tableLoader();
  const tables = analyzer.effectiveTables(base, require('./injections.json'));
  const r = engine.analyzeTable(tables, 'dungeons_arise:chests/plague_asylum/plague_asylum_potions');
  const c = r.items.get('silentgear:crimson_steel_ingot');
  assert.ok(c, 'crimson_steel present');
  near(c.atLeastOnce, 1 - ((105 / 106) + (105 / 106) ** 2) / 2, 1e-5);
});

test('真实表回归：末地城 astral_dust 来自 end epic', { skip: !available ? skipReason : false }, () => {
  const base = sources.tableLoader();
  const tables = analyzer.effectiveTables(base, require('./injections.json'));
  const r = engine.analyzeTable(tables, 'minecraft:chests/end_city_treasure');
  const a = r.items.get('enigmaticlegacy:astral_dust');
  assert.ok(a, 'astral_dust present');
  assert.ok(a.expected > 0.5, 'astral_dust expected > 0.5');
});

test('真实表回归：samples.json 覆盖 19 个样本且城市补给无误', { skip: !available ? skipReason : false }, () => {
  const samples = require('./samples.json');
  assert.equal(samples.samples.length, 19);
  const city = samples.samples.find(s => s.id === 'city');
  assert.ok(city.knownValue > 0);
  assert.equal(city.unknownCount, 0, 'city supply fully valued');
});

// 占位：node:test 要求文件内至少一个非 skip 测试时仍可运行；此文件全 skip 也合法。
void doSkip;
