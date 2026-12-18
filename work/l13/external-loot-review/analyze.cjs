'use strict';
// B4 外部世界战利品基线 · 离线估值驱动。
// 只读复用 ../loot-valuation 的核心引擎与价值字典，扩展原版外部结构与失落城市来源。
// 输出机器可读 results.json；不修改正式掉率、价值字典、实例或任何原件。
const fs = require('node:fs'), path = require('node:path');
const assert = require('node:assert/strict');
const { analyzeTable } = require('../loot-valuation/loot-table.cjs');
const { build } = require('../loot-valuation/build-injections.cjs');
const { openJar } = require('../loot-valuation/sources.cjs');
const {
  SAMPLES, effectiveTables, valueOf,
} = require('./sources.cjs');
const { analyze: analyzeHooks } = require('./hooks.cjs');

const OUTPUT = path.join(__dirname, 'results.json');

function round6(x) { return Math.round(x * 1e6) / 1e6; }

const EQUIPMENT_RE = /(sword|pickaxe|axe|shovel|hoe|helmet|chestplate|leggings|boots|bow|crossbow|trident|elytra|horse_armor)$/;

// 分析单个样本：单箱基础条目估值（幸运 0，不含修饰器/首开/满箱）。
function analyzeSample(tables, sample) {
  const r = analyzeTable(tables, sample.table);
  const items = [], bySource = {};
  let knownValue = 0, unknownCount = 0;
  for (const [id, stat] of r.items) {
    const v = valueOf(id);
    const contribution = v ? stat.expected * v.value : null;
    for (const [src, n] of stat.sources) {
      const row = bySource[src] ??= { knownValue: 0, unknownCount: 0 };
      if (v) row.knownValue += n * v.value; else row.unknownCount += n;
    }
    if (v) knownValue += contribution; else unknownCount += stat.expected;
    items.push({
      item: id,
      expected: round6(stat.expected),
      atLeastOnce: round6(stat.atLeastOnce),
      value: v ? v.value : null,
      tier: v ? v.tier : 'unknown',
      restricted: v ? !!v.restricted : null,
      flags: [...stat.flags].sort(),
      contribution: v ? round6(contribution) : null,
    });
  }
  items.sort((a, b) => (b.contribution ?? 0) - (a.contribution ?? 0) || (b.expected - a.expected));
  const restricted = items
    .filter(i => i.restricted || (i.value != null && i.value >= 12))
    .map(i => ({ item: i.item, value: i.value, tier: i.tier, atLeastOnce: i.atLeastOnce, expected: i.expected }))
    .sort((a, b) => (b.value ?? 0) - (a.value ?? 0) || b.atLeastOnce - a.atLeastOnce);
  const overLevel = items
    .filter(i => (i.tier === 'late' || i.tier === 'endgame') && (i.restricted || EQUIPMENT_RE.test(i.item)))
    .map(i => ({ item: i.item, value: i.value, tier: i.tier, atLeastOnce: i.atLeastOnce }));
  const unpriced = items.filter(i => i.value === null).map(i => i.item);
  return {
    id: sample.id, label: sample.label, table: sample.table,
    dimension: sample.dimension, role: sample.role, danger: sample.danger,
    complete: r.complete,
    knownValue: r.complete ? round6(knownValue) : null,
    unknownCount: r.complete ? round6(unknownCount) : null,
    totalDistinct: r.complete ? items.length : null,
    bySource: Object.fromEntries(Object.entries(bySource).map(([k, v]) => [k, {
      knownValue: round6(v.knownValue), unknownCount: round6(v.unknownCount),
    }])),
    restricted, overLevel, unpriced,
    flaggedEntries: items.filter(i => i.flags.length).map(i => [i.item, i.flags]),
    topItems: items.slice(0, 10),
    warnings: r.warnings.slice(0, 20), missing: [...r.missing], cycles: [...r.cycles],
  };
}

// 跨样本重复获取：同一条目在多个来源出现（限价值 ≥12 或 restricted 的成长/越级项）。
function crossSample(samples) {
  const byItem = new Map();
  for (const s of samples) {
    for (const it of s.restricted) {
      const row = byItem.get(it.item) ?? { item: it.item, value: it.value, tier: it.tier, samples: [] };
      row.samples.push(s.id);
      byItem.set(it.item, row);
    }
  }
  return [...byItem.values()]
    .filter(r => r.samples.length > 1)
    .sort((a, b) => (b.value ?? 0) - (a.value ?? 0));
}

function report(injections = build()) {
  const tables = effectiveTables(injections);
  const samples = SAMPLES.map(s => analyzeSample(tables, s));
  assert(samples.every(s => s.complete), 'Incomplete sample: ' + JSON.stringify(samples.filter(s => !s.complete).map(s => [s.id, s.warnings])));
  const lostcities = openJar('lostcities-');
  return {
    schema: 3,
    baseline: '44b713b',
    note: '外部世界代表性战利品的单箱基础条目估值（幸运 0）。knownValue 为已定价条目期望价值，unknownCount 为未定价条目期望件数（不按零计）。神化转换/词缀/宝石、神秘遗物全局修改器、首次开箱、预装物品与失落城市“基础+补给”包装均分开列出，非整栋概率。',
    reuse: {
      engine: '../loot-valuation/loot-table.cjs',
      values: '../loot-valuation/values.json',
      injections: '../loot-valuation/build-injections.cjs',
      injectionEvidence: ['../enigmatic-loot-review/enigmatic-loot-review.json', '../silent-gear-review/silent-gear-review.json'],
      apotheosis: '../loot-injection-review/loot-injection-review.json',
      lostcitiesSha256: lostcities.sha256,
    },
    lostCitiesHook: analyzeHooks(),
    crossSampleRestricted: crossSample(samples),
    samples,
  };
}

function main() {
  const injections = build();
  assert.deepEqual(injections, require('../loot-valuation/injections.json'), 'Regenerate injections.json first');
  const result = report(injections);
  fs.writeFileSync(OUTPUT, JSON.stringify(result, null, 2) + '\n');
  console.log(`Wrote ${OUTPUT}: ${result.samples.length} samples`);
  for (const s of result.samples) {
    console.log(`${s.label.padEnd(20)} 单箱 ${String(s.knownValue).padStart(8)}  未知 ${String(s.unknownCount).padStart(6)}  项 ${s.totalDistinct}`);
  }
}

if (require.main === module) main();
module.exports = { report, analyzeSample, crossSample };
