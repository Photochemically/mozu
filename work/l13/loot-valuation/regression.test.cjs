'use strict';
// 真实表回归：用锁定 JAR 跑完整估值分析，验证已知概率值（SG 1.41%、EL 0.0171%）。
const test = require('node:test');
const assert = require('node:assert/strict');

const fs = require('node:fs');
const sources = require('./sources.cjs');
const engine = require('./loot-table.cjs');
const analyzer = require('./analyze.cjs');
const injections = require('./build-injections.cjs').build();
const tables = analyzer.effectiveTables(sources.tableLoader(), injections);
const report = analyzer.report(injections);
const sample = id => report.samples.find(x=>x.id===id);

function near(a, b, eps) { assert.ok(Math.abs(a - b) < eps, `${a} != ${b}`); }


test('真实表回归：强盗塔 1/38 路径 unholy_grail ≈ 0.0171%', () => {
  const r = engine.analyzeTable(tables, 'dungeons_arise:chests/bandit_towers/bandit_towers_normal');
  const g = r.items.get('enigmaticlegacy:unholy_grail');
  assert.ok(g, 'unholy_grail present');
  near(g.atLeastOnce, (1 - ((230 / 231) + (230 / 231) ** 2) / 2) / 38, 1e-5);
});

test('真实表回归：瘟疫药水箱 SG 深红钢 ≈ 1.41%', () => {
  const r = engine.analyzeTable(tables, 'dungeons_arise:chests/plague_asylum/plague_asylum_potions');
  const c = r.items.get('silentgear:crimson_steel_ingot');
  assert.ok(c, 'crimson_steel present');
  near(c.atLeastOnce, 1 - ((105 / 106) + (105 / 106) ** 2) / 2, 1e-5);
});

test('真实表回归：末地城 astral_dust 来自 end epic', () => {
  const r = engine.analyzeTable(tables, 'minecraft:chests/end_city_treasure');
  const a = r.items.get('enigmaticlegacy:astral_dust');
  assert.ok(a, 'astral_dust present');
  assert.ok(a.expected > 0.5, 'astral_dust expected > 0.5');
});

test('真实表回归：samples.json 覆盖 19 个样本且城市补给无误', () => {
  const samples = report;
  assert.equal(samples.samples.length, 19);
  const city = samples.samples.find(s => s.id === 'city');
  assert.ok(city.knownValue > 0);
  assert.equal(city.unknownCount, 0, 'city supply fully valued');
});


test('从实际原件重算全部注入池与样本，拒绝过期或残缺的结果',()=>{
  assert.deepEqual(injections,require('./injections.json'));
  assert.deepEqual(report,require('./samples.json'));
  assert(report.samples.every(s=>s.complete && !s.warnings.length && !s.missing.length && !s.cycles.length));
  assert.equal(Object.keys(injections.tables).length,25);
  assert.throws(()=>analyzer.effectiveTables(new Map(),injections),/Missing injection target/);
  assert.equal(analyzer.analyzeSample(new Map(),sources.SAMPLES[0]).knownValue,null);
});

test('神殿、堡垒宝箱与沉船文献的分支跟随 EL 原件',()=>{
  const get=id=>engine.analyzeTable(tables,'minecraft:chests/'+id);
  const pyramid=get('desert_pyramid'), treasure=get('bastion_treasure');
  assert(pyramid.complete && treasure.complete);
  assert(!pyramid.items.has('enigmaticlegacy:insignia'));
  assert(!treasure.items.has('enigmaticlegacy:forbidden_fruit'));
  near(treasure.items.get('enigmaticlegacy:darkest_scroll').atLeastOnce,0.5,1e-10);
  assert(get('bastion_other').items.has('enigmaticlegacy:forbidden_fruit'));
  assert(!get('shipwreck_supply').complete);
  assert(!get('pillager_outpost').items.has('enigmaticlegacy:earth_heart'));
  assert(!get('underwater_ruin_big').items.has('enigmaticlegacy:earth_heart'));
});

test('城市补给与可能的修改器分开，DD、WDA、原版按顶层查询 ID 区分',()=>{
  assert.equal(sample('rail').context.scope,'bonus_only');
  const ammo=sample('rail').flaggedEntries.find(([id])=>id==='tacz:ammo')[1];
  assert(ammo.includes('AmmoId=tacz:9mm') && ammo.includes('AmmoId=tacz:556x45'));
  assert.equal(sample('gold_door').context.apotheosisThresholds.gemRequest,null);
  assert.equal(sample('bandit_normal').context.apotheosisThresholds.gemRequest,0.2);
  assert.equal(sample('cage_room').context.apotheosisThresholds.gemRequest,0.25);
  assert.equal(sample('cage_room').context.apotheosisThresholds.pocketEquipmentCandidates,0);
  assert.equal(sample('plague_potions').context.elPlayerChestPrefix,false);
  assert.equal(sample('vanilla_nether').context.elPlayerChestPrefix,true);
  assert(sample('plague_potions').bySource.silentgear.knownValue>0);
  for(const s of report.samples)near(s.knownValue,Object.values(s.bySource).reduce((v,x)=>v+x.knownValue,0),2e-6);
});

test('预装栈与科技试点分别统计，整楼至多一份高档材料',()=>{
  assert.equal(report.wdaTemplateInventory.merchant_campsite.containers,9);
  assert.equal(report.wdaTemplateInventory.thornborn_towers.presetStacks,0);
  assert.equal(report.trial.includedInSampleTotals,false);
  assert.equal(report.trial.tiers[3][1].highGroupChance,0.2256);
  near(report.trial.tiers[4][2].highGroupChance,1-0.67**3,1e-8);
  assert.equal(report.trial.limits['dungeons_arise:merchant_campsite'][4],2);
});

test('价值字典无重复项、无设计师墨水别名，未知项不计为零',()=>{
  const raw=fs.readFileSync(require.resolve('./values.json'),'utf8');
  const values=JSON.parse(raw);
  assert.equal([...raw.matchAll(/"([\w.-]+:[\w./-]+)"\s*:/g)].length,Object.keys(values.items).length);
  assert(!analyzer.valueOf('enigmaticlegacy:designers_ink'));
  assert(analyzer.valueOf('enigmaticlegacy:lore_inscriber'));
  for(const v of Object.values(values.items))assert(Number.isFinite(v.value) && v.value>=0 && values.tiers.includes(v.tier));
  const table='minecraft:chests/test';
  const r=analyzer.analyzeSample(new Map([[table,{pools:[{rolls:1,entries:[{type:'item',name:'mod:unknown'}]}]}]]),{id:'test',table});
  assert.equal(r.topItems[0].contribution,null);
  assert.equal(r.unknownCount,1);
});
