'use strict';
// B4 战利品估值分析驱动：加载锁定战利品表 + 注入清单 + 价值模型，
// 计算首批样本的单箱期望价值，输出机器可读 samples.json 与命令行摘要。
// 只读原件与已提交证据，不写实例、不改掉率。
const fs = require('node:fs'), path = require('node:path');
const { analyzeTable } = require('./loot-table.cjs');
const { tableLoader, SAMPLES } = require('./sources.cjs');
const {build} = require('./build-injections.cjs');
const {context,pilotScenarios} = require('./context.cjs');
const {readNbt} = require('../audit-lib.cjs');
const {openJar} = require('./sources.cjs');
const assert = require('node:assert/strict');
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
    const t = tables.get(id);
    if (!t || !Array.isArray(t.pools)) throw Error('Missing injection target '+id);
    tables.set(id, {...t, pools:[...t.pools,...inj.pools], uncertain:injections.uncertain?.[id]});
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
  const items = [], bySource = {};
  let knownValue = 0, unknownCount = 0;
  for (const [id, stat] of r.items) {
    const v = valueOf(id);
    const contribution = v ? stat.expected * v.value : null;
    for (const [src,n] of stat.sources) {
      const row = bySource[src] ??= {knownValue:0,unknownCount:0};
      if (v) row.knownValue += n*v.value; else row.unknownCount += n;
    }
    if (v) knownValue += contribution; else unknownCount += stat.expected;
    items.push({
      item: id,
      expected: round6(stat.expected),
      atLeastOnce: round6(stat.atLeastOnce),
      value: v ? v.value : null,
      tier: v ? v.tier : 'unknown',
      restricted: v ? !!v.restricted : null,
      flags:[...stat.flags].sort(),
      contribution: v ? round6(contribution) : null,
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
    complete:r.complete, context:context(sample),
    knownValue:r.complete ? round6(knownValue) : null,
    unknownCount:r.complete ? round6(unknownCount) : null,
    bySource:Object.fromEntries(Object.entries(bySource).map(([k,v])=>[k,{
      knownValue:round6(v.knownValue),unknownCount:round6(v.unknownCount)}])),
    unknownItems:items.filter(i=>i.value===null).map(i=>i.item),
    flaggedEntries:items.filter(i=>i.flags.length).map(i=>[i.item,i.flags]),
    topItems: items.slice(0, 15),
    rareItems,
    totalDistinct: r.complete ? items.length : null,
    warnings: r.warnings.slice(0, 20),
    missing: [...r.missing],
    cycles: [...r.cycles],
  };
}

function round6(x) { return Math.round(x * 1e6) / 1e6; }

// Count preset stacks separately. A table reference and a saved item list are not two rewards.
function presetAudit() {
  const jar = openJar('DungeonsArise-'), rows = {};
  for (const s of SAMPLES) {
    if (!s.table.startsWith('dungeons_arise:')) continue;
    const group = s.table.split('/')[1];
    rows[group] ??= {templates:0,containers:0,withTable:0,presetStacks:0,withBoth:0};
  }
  for (const name of jar.names) {
    const m = name.match(/^data\/dungeons_arise\/structures\/([^/]+)\/.+\.nbt$/);
    if (!m || !Object.hasOwn(rows,m[1])) continue;
    const row = rows[m[1]], raw = readNbt(jar.read(name));
    row.templates++;
    for (const b of raw.blocks) {
      if (!/^minecraft:(chest|barrel|trapped_chest)$/.test(raw.palette[b.state].Name)) continue;
      row.containers++;
      const n = (b.nbt?.Items || []).filter(x=>x.id && x.id!=='minecraft:air' && x.Count>0).length;
      if (b.nbt?.LootTable) {row.withTable++; if(n) row.withBoth++;}
      row.presetStacks+=n;
    }
  }
  for (const row of Object.values(rows)) assert(row.templates>0);
  return rows;
}

function report(injections = build()) {
  const base = tableLoader();
  const tables = effectiveTables(base, injections);
  const samples = SAMPLES.map(s => analyzeSample(tables, s));
  assert(samples.every(s=>s.complete), 'Incomplete sample: '+JSON.stringify(samples.filter(s=>!s.complete).map(s=>[s.id,s.warnings])));
  return {
    schema:2,
    note:'每次执行指定表的基础条目估值。城市只算额外池。unknownCount 为未知估值物品的期望数量，未计入已知分。全局修改器、装备效果、试点签发与预装物品单列。各层均非实测入槽。',
    trial:pilotScenarios(), wdaTemplateInventory:presetAudit(),
    valueModel: 'values.json',
    injections: 'injections.json',
    samples,
  };
}

function main() {
  const injections = build();
  assert.deepEqual(injections,require('./injections.json'),'Regenerate injections.json first');
  const result = report(injections), samples = result.samples;
  fs.writeFileSync(OUTPUT, JSON.stringify(result, null, 2) + '\n');
  console.log(`Wrote ${OUTPUT}: ${samples.length} samples`);
  for (const s of samples) {
    console.log(`${s.label.padEnd(18)} 单箱估值 ${String(s.knownValue).padStart(8)}  未知量 ${String(s.unknownCount).padStart(6)}  项数 ${s.totalDistinct}`);
  }
}

if (require.main === module) main();
module.exports = { report, effectiveTables, analyzeSample, cityTables, valueOf };
