'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const G = require('./audit.cjs');
const jar = G.openApo();
const gems = G.readGems(jar);
const rows = G.readRarities(jar);
const results = require('./results.json');

test('复查锁定原件、方法分支及两份上游证据，结果可逐字段复算', () => {
  const file = path.join(__dirname, 'results.json');
  const before = fs.readFileSync(file);
  const data = G.generate();
  assert.deepEqual(data, results);
  assert.equal(data.evidence.verified.length, 26);
  assert.equal(data.evidence.sha256.apotheosis, jar.sha256);
  assert.deepEqual(fs.readFileSync(file), before);
});

test('原件不符必须失败，不得伪装成缺少依赖的跳过', () => {
  assert.throws(() => G.openApo(process.env.MOZU_MC_JAR ||
    path.resolve(__dirname,'../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar')),
    /digest mismatch/);
});

test('21 种定义，口袋 13 种等权，4 种唯一，另 8 种均有最低档', () => {
  const pool = G.pocketPool(gems);
  assert.equal(gems.length, 21);
  assert.equal(pool.length, 13);
  assert.deepEqual(pool.filter(g=>g.unique).map(g=>g.variant), ['combatant','samurai','slipstream','tyrannical']);
  const excluded = results.dimensionSpecificGems;
  assert.deepEqual(excluded.map(g=>g.minRarity).sort(), ['epic','epic',...Array(6).fill('rare')]);
  assert.equal(excluded.filter(g=>g.conditional.length).length, 3);
  assert(gems.every(g=>g.stages===null));
  assert.equal(results.sources.gemClampPocket, null);
});

test('维度显式匹配也可入围，阶段或加载条件变化时停止沿用原估值', () => {
  const copy = structuredClone(gems);
  copy[0].dimensions = [G.POCKET_DIM];
  assert.equal(G.pocketPool(copy).length, 13);
  copy[0].stages = ['a'];
  assert.throws(() => G.pocketPool(copy), /eligibility/);
  copy[0].stages = null;
  copy[0].conditional = ['module:enchantment'];
  assert.throws(() => G.pocketPool(copy), /eligibility/);
});

test('不同属性分列，负值与结构化流血数据均可回读', () => {
  const byId = id => results.pocketPool.gems.find(g=>g.variant===id).bonuses;
  assert.deepEqual(byId('lunar').find(b=>b.stat==='forge:entity_gravity').range, [-1.04,-0.1]);
  const bleed = byId('tyrannical').find(b=>b.effect==='attributeslib:bleeding');
  assert.deepEqual(bleed.values.ancient, {duration:160, amplifier:1, cooldown:40});
  assert.deepEqual(Object.keys(bleed.values), ['mythic','ancient']);
});

test('零运气逐档比对，正负小数按浮点乘积向零截断，远古权重仍为零', () => {
  const d = G.rarityDistribution(rows);
  assert.equal(d.totalWeight, 1000);
  assert.deepEqual(Object.values(d.distributionLuck0), [0.4,0.32,0.15,0.09,0.04,0]);
  assert.equal(G.distribution(rows, 0.5).mythic, 50/1024);
  assert.equal(G.distribution(rows, -0.5).uncommon, 318/976);
  assert.equal(G.distribution(rows, 9).ancient, 0);
  assert.equal(G.distribution(rows, -10).mythic, 0);
});

test('六档拆解产量和估价分别核算，升级材料没有冒充零成本', () => {
  const v = G.valuation(G.dustYields(jar), G.rarityDistribution(rows).distributionLuck0);
  assert.deepEqual(v.rows.map(d=>d.dustYield), [[1,2],[1,3],[2,4],[2,5],[3,6],[4,10]]);
  assert.deepEqual(v.rows.map(d=>d.proposedValue), [4,6,10,16,24,40]);
  assert.equal(v.dustValue, 2);
  assert.equal(v.expectedSalvageInstead, 4.37);
  assert.equal(v.expectedGem, 7.42);
  assert.equal(v.rows[0].upgrade.inputPointsExcludingMaterial, 10);
  assert.equal(v.rows[5].upgrade, null);
});

test('切割要求两颗未镶嵌的同种同档宝石、足量粉和一种足量相邻材料', () => {
  const a = {variant:'lunar', rarity:'rare', unsocketed:true};
  const ok = (b,dust=5) => G.canUpgrade(a,b,dust,'rare',3);
  assert(ok({...a}));
  assert(!ok({...a,variant:'solar'}));
  assert(!ok({...a,rarity:'epic'}));
  assert(!ok({...a,unsocketed:false}));
  assert(!ok({...a},4));
  for (const [tier,count] of [['uncommon',9],['rare',3],['epic',1]]) {
    assert(G.canUpgrade(a,{...a},5,tier,count));
    assert(!G.canUpgrade(a,{...a},5,tier,count-1));
  }
  assert(!G.canUpgrade(a,{...a},5,'common',99));
});

test('普通档无低档折抵，远古不再升级', () => {
  assert.deepEqual(rows.slice(0,-1).map(r=>G.upgrade(r.ordinal).dust), [1,3,5,7,9]);
  assert.deepEqual(G.upgrade(0).oneOf, {common:3, uncommon:1});
  assert.equal(G.upgrade(4).to, 'ancient');
  assert.equal(G.upgrade(5), null);
  assert.throws(()=>G.upgrade(6));
});

test('开孔符石按配方键计数，区分每批材料、成品数量与装备孔位上限', () => {
  const r = G.recipes(jar);
  assert.deepEqual(r.sigilOfSocketing.cost, {'apotheosis:gem_dust':4,'minecraft:dragon_breath':1,
    'apotheosis:gem_fused_slate':3,'minecraft:amethyst_shard':1});
  assert.equal(r.sigilOfSocketing.result.count, 3);
  assert.deepEqual(r.gemFusedSlate.cost, {'#apotheosis:deepslate':8,'apotheosis:gem_dust':1});
  assert.equal(r.gemFusedSlate.result.count, 8);
  assert.equal(r.addSockets.maxSockets, 3);
});

test('全局只判顶层，区分未请求、阈值相等、无玩家、成功生成和满箱', () => {
  const root = 'dungeons_arise:chests/merchant_campsite/merchant_campsite_map';
  assert.equal(G.threshold(root),0.2);
  assert.equal(G.threshold('minecraft:chests/simple_dungeon'),0.25);
  const attempt = opts => G.trace('modifier',{root,draw:0.2,player:true,candidates:13,...opts});
  assert.equal(attempt({draw:0.20001}), 'no-request');
  assert.equal(attempt({root:'minecraft:entities/zombie',draw:0}), 'no-request');
  assert.equal(attempt({player:false}), 'no-player');
  assert.equal(attempt({}), 'generated-fill-unconfirmed');
  assert.equal(attempt({full:true}), 'full-container');
});

test('无玩家或无候选的三个入口不同，展示框不要求玩家', () => {
  assert.equal(G.trace('native',{player:false,candidates:13}), 'no-player');
  assert.equal(G.trace('frame',{player:false,candidates:13}), 'frame-stack');
  assert.equal(G.trace('frame',{candidates:0}), 'frame-rejected');
  assert.equal(G.trace('native',{player:true,candidates:0}), 'unguarded-selection');
  assert.equal(G.trace('modifier',{player:true,root:results.sources.tower.table,draw:0,candidates:0}), 'empty-stack');
});

test('神化塔原表按 5 至 9 抽计算，全局追加只判一次，展示框单列', () => {
  const t = results.sources.tower;
  assert.equal(t.totalWeight,870);
  assert.equal(t.extraThreshold,0.2);
  assert(Math.abs(t.meanNativeSelections - 7*80/870)<1e-8);
  assert(Math.abs(t.atLeastOneNativeSelection - 0.48620759)<1e-8);
  assert(Math.abs(t.eligibleChestPointsBeforeFill - (7*80/870+0.2)*7.42)<1e-8);
  assert.equal(t.eligibleFramePoints,29.68);
});

test('六图 43 布局按顶层箱位计压力，原布局分开给范围', () => {
  const w = results.sources.wda;
  assert.equal(w.length,6);
  assert.equal(w.reduce((n,x)=>n+x.layouts,0),43);
  const at = id => w.find(x=>x.structure==='dungeons_arise:'+id);
  assert.deepEqual(at('shiraz_palace').meanRequests,[24.4,24.4]);
  assert.deepEqual(at('shiraz_palace').eligiblePointsBeforeFill,[181.048,181.048]);
  assert.deepEqual(at('bandit_towers').roots,[65,110]);
  assert.throws(()=>G.buildingPressure([{structure:'x',tables:{'minecraft:chests/simple_dungeon':2}}],7.42));
});
