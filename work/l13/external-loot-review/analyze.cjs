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
  SAMPLES, effectiveTables, valueOf, ship, shipScenario,
} = require('./sources.cjs');
const {context,candidateSummary}=require('./modifiers.cjs');
const { analyze: analyzeHooks, choices } = require('./hooks.cjs');

const OUTPUT = path.join(__dirname, 'results.json');

function round6(x) { return Math.round(x * 1e6) / 1e6; }

const EQUIPMENT_RE = /(sword|pickaxe|axe|shovel|hoe|helmet|chestplate|leggings|boots|bow|crossbow|trident|elytra|horse_armor)$/;

// 分析单个样本：单箱基础条目估值（幸运 0，不含修饰器/首开/满箱）。
function analyzeSample(tables, sample) {
  const r = analyzeTable(tables, sample.table);
  const items = [], bySource = {};
  let knownValue = 0, unknownCount = 0, supplementValue = 0;
  for (const [id, stat] of r.items) {
    const v = valueOf(id);
    const contribution = v ? stat.expected * v.value : null;
    for (const [src, n] of stat.sources) {
      const row = bySource[src] ??= { knownValue: 0, unknownCount: 0 };
      if (v) row.knownValue += n * v.value; else row.unknownCount += n;
    }
    if (v) {
      knownValue += contribution;
      if(v.supplement)supplementValue+=contribution;
    } else unknownCount += stat.expected;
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
  const watch = items
    .filter(i => i.restricted || (i.value != null && i.value >= 12))
    .map(i => ({ item: i.item, value: i.value, tier: i.tier, atLeastOnce: i.atLeastOnce, expected: i.expected, restricted:i.restricted }))
    .sort((a, b) => (b.value ?? 0) - (a.value ?? 0) || b.atLeastOnce - a.atLeastOnce);
  const overLevel = items
    .filter(i => (i.tier === 'late' || i.tier === 'endgame') && (i.restricted || EQUIPMENT_RE.test(i.item)))
    .map(i => ({ item: i.item, value: i.value, tier: i.tier, atLeastOnce: i.atLeastOnce }));
  const unpriced = items.filter(i => i.value === null).map(i => i.item);
  return {
    id: sample.id, label: sample.label, table: sample.table,
    dimension: sample.dimension, role: sample.role, danger: sample.danger,
    complete: r.complete, context:r.complete?context(sample):null,
    phaseOneKnown:r.complete?round6(knownValue-supplementValue):null,
    supplementValue:r.complete?round6(supplementValue):null,
    knownValue: r.complete ? round6(knownValue) : null,
    unknownCount: r.complete ? round6(unknownCount) : null,
    totalDistinct: r.complete ? items.length : null,
    bySource: Object.fromEntries(Object.entries(bySource).map(([k, v]) => [k, {
      knownValue: round6(v.knownValue), unknownCount: round6(v.unknownCount),
    }])),
    watch, overLevel, unpriced,
    pending:items.filter(i=>i.value===null).map(({item,expected,atLeastOnce})=>({item,expected,atLeastOnce})),
    flaggedEntries: items.filter(i => i.flags.length).map(i => [i.item, i.flags]),
    topItems: items.slice(0, 10),
    warnings: r.warnings.slice(0, 20), missing: [...r.missing], cycles: [...r.cycles],
  };
}

// 跨样本重复获取：同一条目在多个来源出现（限价值 ≥12 或 restricted 的成长/越级项）。
function crossSample(samples) {
  const byItem = new Map();
  // Only independent vanilla roots: no component vs wrapper duplicates or synthetic city profiles.
  for (const s of samples.filter(x=>x.role==='full')) {
    for (const it of s.watch) {
      const row = byItem.get(it.item) ?? { item: it.item, value: it.value, tier: it.tier, samples: [] };
      row.samples.push(s.id);
      byItem.set(it.item, row);
    }
  }
  return [...byItem.values()]
    .filter(r => r.samples.length > 1)
    .sort((a, b) => (b.value ?? 0) - (a.value ?? 0));
}

function profiles(hook, tables) {
  const alternatives=[false,true].map(include=>shipScenario(tables,include));
  const summaries=new Map();
  for(const row of hook.rows){
    if(summaries.has(row.wrapper))continue;
    const variants=row.target===ship?alternatives:[tables];
    const metrics=variants.map(t=>{
      const sample=analyzeSample(t,{table:row.wrapper,dimension:'host',role:'wrapper'});
      assert(sample.complete,row.wrapper+' '+sample.warnings.join(','));
      assert.deepEqual(sample.context,context({role:'wrapper',dimension:'host',table:hook.rows[0].wrapper}));
      const watch=Object.fromEntries(sample.watch.map(x=>[x.item,x.atLeastOnce]));
      return {known:sample.knownValue,unknown:sample.unknownCount,pending:sample.unpriced,watch};
    });
    summaries.set(row.wrapper,metrics);
  }
  const branches=[['ordinary',0,''],['outerFloor',4,''],['rail',0,'rail_dungeon1'],['railOuterFloor',-3,'rail_dungeon1']];
  const weighted=branches.map(([scenario,floor,part])=>{
    const {rows,total}=choices(hook,floor,part);
    const factor=filter=>rows.filter(filter).reduce((n,r)=>n+r.factor,0);
    const byKind=Object.fromEntries(['city','rail','vanilla'].map(k=>[k,factor(r=>r.kind===k)]));
    const rail=byKind.rail/total;
    const railBonus=rail*hook.bonusPools.rail_bonus.chance;
    const standardBonus=(1-rail)*hook.bonusPools.city_bonus.chance;
    // Mutually exclusive wrapper draws. Do not sum probabilities over alternative roots.
    const scenarios=alternatives.map((_,i)=>{
      let known=0,unknown=0;
      const risks={};
      for(const r of rows){
        const values=summaries.get(r.wrapper);
        const v=values[i]??values[0],p=r.factor/total;
        known+=p*v.known;unknown+=p*v.unknown;
        for(const [item,chance] of Object.entries(v.watch))risks[item]=(risks[item]??0)+p*chance;
      }
      return {shipLiterature:i===1,known:round6(known),unknown:round6(unknown),
        watch:Object.fromEntries(Object.entries(risks).sort().map(([id,n])=>[id,round6(n)]))};
    });
    return {scenario,floor,part,totalWeight:total,weights:byKind,
      simpleDungeon:round6(factor(r=>r.target==='minecraft:chests/simple_dungeon')/total),
      endCity:round6(factor(r=>r.target==='minecraft:chests/end_city_treasure')/total),
      railPoolHit:round6(railBonus),cityPoolHit:round6(standardBonus),
      anyBonusHit:round6(railBonus+standardBonus),scenarios};
  });
  const wrappers=[...summaries].map(([wrapper,variants])=>({wrapper,
    known:variants.map(v=>v.known),unknown:variants.map(v=>v.unknown),pending:variants[0].pending}));
  return {wrappers,weighted};
}

function report(injections = build()) {
  const tables = effectiveTables(injections);
  const samples = SAMPLES.map(s => analyzeSample(tables, s));
  assert(samples.every(s => s.complete), 'Incomplete sample: ' + JSON.stringify(samples.filter(s => !s.complete).map(s => [s.id, s.warnings])));
  const lostcities = openJar('lostcities-');
  const hook=analyzeHooks();
  return {
    schema: 4,
    baseline: '44b713b + f7d4b48 + f73ad12',
    note: '幸运 0，计入原表及加载注入。主样本按一次执行计价。城市加权行以 chestloot 已被调用并通过空箱判断为条件。未知件数、首开与全局修改器独立，非实测入槽。',
    reuse: {
      engine: '../loot-valuation/loot-table.cjs',
      values: '../loot-valuation/values.json',
      supplement: '../loot-valuation/building/supplement.json',
      injections: '../loot-valuation/build-injections.cjs',
      injectionEvidence: ['../enigmatic-loot-review/enigmatic-loot-review.json', '../silent-gear-review/silent-gear-review.json'],
      apotheosis: '../loot-injection-review/loot-injection-review.json',
      lostcitiesSha256: lostcities.sha256,
    },
    dimensionCandidates:candidateSummary(),
    lostCitiesHook:hook,
    cityProfiles:profiles(hook,tables),
    crossSampleWatch:crossSample(samples),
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
    console.log(`${s.label.padEnd(20)} 每次执行 ${String(s.knownValue).padStart(8)}  未知 ${String(s.unknownCount).padStart(6)}  项 ${s.totalDistinct}`);
  }
}

if (require.main === module) main();
module.exports = { report, analyzeSample, crossSample, profiles };
