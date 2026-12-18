'use strict';
// B4 战利品估值分析驱动：加载锁定战利品表 + 注入清单 + 价值模型，
// 计算首批样本的单箱期望价值，输出机器可读 samples.json 与命令行摘要。
// 只读原件与已提交证据，不写实例、不改掉率。
const fs = require('node:fs'), path = require('node:path');
const { analyzeTable } = require('./loot-table.cjs');
const { tableLoader, SAMPLES } = require('./sources.cjs');
const injections = require('./injections.json');
const values = require('./values.json');
const city = require('../../integration/modules/city_supplies.json');

const OUTPUT = path.join(__dirname, 'samples.json');

// KubeJS 城市补给表（expedition 命名空间）。
function cityTables() {
  const out = new Map();
  for (const [rel, json] of Object.entries(city.resources)) {
    const m = rel.match(/^kubejs\/data\/expedition\/loot_tables\/(.+)\.json$/);
    if (m) out.set('expedition:' + m[1], json);
  }
  return out;
}

// 组装“生效表”：基础表 + 注入池追加（不修改基础表，克隆追加）。
function effectiveTables(base, injections) {
  const tables = new Map();
  for (const [id, t] of base) tables.set(id, t);
  for (const [id, inj] of Object.entries(injections.tables || {})) {
    const baseTable = tables.get(id);
    if (!baseTable) { tables.set(id, { type: 'minecraft:chest', pools: [] }); }
    const t = tables.get(id);
    tables.set(id, { ...t, pools: [...(t.pools || []), ...inj.pools] });
  }
  for (const [id, t] of cityTables()) tables.set(id, t);
  return tables;
}

function valueOf(itemId) {
  return values.items[itemId] || null;
}

// 分析单个样本，返回 {expected, atLeastOnce, knownValue, unknownCount, items, ...}
function analyzeSample(tables, sample) {
  const r = analyzeTable(tables, sample.table);
  const items = [];
  let knownValue = 0, unknownCount = 0;
  for (const [id, stat] of r.items) {
    const v = valueOf(id);
    const contribution = v ? stat.expected * v.value : 0;
    if (v) knownValue += contribution; else unknownCount += stat.expected;
    items.push({
      item: id,
      expected: round6(stat.expected),
      atLeastOnce: round6(stat.atLeastOnce),
      value: v ? v.value : null,
      tier: v ? v.tier : 'unknown',
      restricted: v ? !!v.restricted : false,
      contribution: round6(contribution),
    });
  }
  items.sort((a, b) => (b.contribution || 0) - (a.contribution || 0) || (b.expected - a.expected));
  const rareItems = items
    .filter(i => i.restricted || (i.value != null && i.value >= 12))
    .map(i => ({ item: i.item, expected: i.expected, atLeastOnce: i.atLeastOnce, value: i.value, tier: i.tier }))
    .sort((a, b) => (b.value || 0) - (a.value || 0) || b.atLeastOnce - a.atLeastOnce);
  return {
    id: sample.id,
    label: sample.label,
    table: sample.table,
    note: sample.note || null,
    knownValue: round6(knownValue),
    unknownCount: round6(unknownCount),
    topItems: items.slice(0, 15),
    rareItems,
    totalDistinct: items.length,
    warnings: r.warnings.slice(0, 20),
    missing: [...r.missing],
    cycles: [...r.cycles],
  };
}

function round6(x) { return Math.round(x * 1e6) / 1e6; }

function main() {
  const base = tableLoader();
  const tables = effectiveTables(base, injections);
  const samples = SAMPLES.map(s => analyzeSample(tables, s));
  const result = {
    schema: 1,
    note: '单箱期望估值（设计提案，可调整）。knownValue=已知估值项 Σ 期望×估值分；unknownCount=未估值项 Σ 期望数量（不按零计）。atLeastOnce 为近似“至少一次”概率（对稀有项准确）。',
    valueModel: 'values.json',
    injections: 'injections.json',
    samples,
  };
  fs.writeFileSync(OUTPUT, JSON.stringify(result, null, 2) + '\n');
  console.log(`Wrote ${OUTPUT}: ${samples.length} samples`);
  for (const s of samples) {
    console.log(`${s.label.padEnd(18)} 单箱估值 ${String(s.knownValue).padStart(8)}  未知量 ${String(s.unknownCount).padStart(6)}  项数 ${s.totalDistinct}`);
  }
}

if (require.main === module) main();
module.exports = { effectiveTables, analyzeSample, cityTables, valueOf };
