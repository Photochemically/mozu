'use strict';
// B4 神化宝石审计 · 回归测试。
// 单元测试用合成数据（不依赖原件）；真实数据测试在缺少锁定 Apotheosis JAR 时跳过。
const test = require('node:test');
const assert = require('node:assert/strict');

const G = require('./audit.cjs');

// —— 单元测试 ——

test('升级粉尘成本 = 1 + 2 × ordinal（javap 核对）', () => {
  assert.equal(G.upgradeDustCost(0), 1);   // common
  assert.equal(G.upgradeDustCost(1), 3);   // uncommon
  assert.equal(G.upgradeDustCost(2), 5);   // rare
  assert.equal(G.upgradeDustCost(3), 7);   // epic
  assert.equal(G.upgradeDustCost(4), 9);   // mythic
});

test('稀有度分布从权重重算，概率归一', () => {
  const rarities = [
    { id: 'common', ordinal: 0, weight: 400, quality: 0 },
    { id: 'uncommon', ordinal: 1, weight: 320, quality: 5 },
    { id: 'rare', ordinal: 2, weight: 150, quality: 10 },
    { id: 'epic', ordinal: 3, weight: 90, quality: 15 },
    { id: 'mythic', ordinal: 4, weight: 40, quality: 20 },
    { id: 'ancient', ordinal: 5, weight: 0, quality: 0 },
  ];
  const d = G.rarityDistribution(rarities);
  assert.equal(d.totalWeight, 1000);
  assert.equal(d.distributionLuck0.common, 0.4);
  assert.equal(d.distributionLuck0.ancient, 0);
  assert.ok(Math.abs(Object.values(d.distributionLuck0).reduce((a, b) => a + b, 0) - 1) < 1e-9);
});

test('口袋池过滤逻辑：维度为空即全维度可用', () => {
  const gems = [
    { variant: 'a', dimensions: [], weight: 10, quality: 0 },
    { variant: 'b', dimensions: ['overworld'], weight: 5, quality: 1.5 },
    { variant: 'c', dimensions: [], weight: 10, quality: 0 },
  ];
  const core = gems.filter(g => !g.dimensions.length);
  assert.deepEqual(core.map(g => g.variant), ['a', 'c']);
});

test('按品质分档估值单调且锚定拆解下限', () => {
  const dust = [
    { rarity: 'common', min: 1, max: 2, avg: 1.5 },
    { rarity: 'uncommon', min: 1, max: 3, avg: 2 },
    { rarity: 'rare', min: 2, max: 4, avg: 3 },
    { rarity: 'epic', min: 2, max: 5, avg: 3.5 },
    { rarity: 'mythic', min: 3, max: 6, avg: 4.5 },
    { rarity: 'ancient', min: 4, max: 10, avg: 7 },
  ];
  const v = G.valuation(dust);
  const vals = v.rows.map(r => r.proposedValue);
  for (let i = 1; i < vals.length; i++) assert.ok(vals[i] > vals[i - 1], '估值单调');
  for (const r of v.rows) assert.ok(r.proposedValue >= r.dustFloorAvgPoints, '提案不低于拆解下限');
  assert.equal(v.rows[0].dustFloorRangePoints[0], 2); // common 1 尘 × 2
  assert.equal(v.rows[5].dustFloorRangePoints[1], 20); // ancient 10 尘 × 2
});

// —— 真实数据回归（缺原件则跳过）——
let _jar;
function jar() {
  if (_jar === undefined) {
    try { _jar = G.openApo(); } catch { _jar = null; }
  }
  return _jar;
}

test('真实：21 颗宝石，13 核心（口袋）+ 8 维度专属 + 3 条件', (t) => {
  const j = jar();
  if (!j) return t.skip('缺少锁定 Apotheosis JAR，跳过');
  const gems = G.readGems(j);
  assert.equal(gems.length, 21);
  assert.equal(gems.filter(g => !g.dimensions.length).length, 13);
  assert.equal(gems.filter(g => g.dimensions.length).length, 8);
  assert.equal(gems.filter(g => g.conditional.length).length, 3);
  // 核心宝石无稀有度钳制（全档位可掉落）
  for (const g of gems.filter(x => !x.dimensions.length)) {
    assert.equal(g.minRarity, null, g.variant + ' 核心宝石不应有 min_rarity');
    assert.equal(g.maxRarity, null, g.variant + ' 核心宝石不应有 max_rarity');
  }
});

test('真实：六档稀有度权重与拆解产尘吻合', (t) => {
  const j = jar();
  if (!j) return t.skip('缺少锁定 Apotheosis JAR，跳过');
  const rarities = G.readRarities(j);
  assert.deepEqual(rarities.map(r => r.weight), [400, 320, 150, 90, 40, 0]);
  const dust = G.dustYields(j);
  assert.deepEqual(dust.map(d => [d.min, d.max]), [[1, 2], [1, 3], [2, 4], [2, 5], [3, 6], [4, 10]]);
});

test('真实：零运气分布与 apo-tower-review 已提交证据一致', (t) => {
  const j = jar();
  if (!j) return t.skip('缺少锁定 Apotheosis JAR，跳过');
  const dist = G.rarityDistribution(G.readRarities(j));
  const tower = require('../apo-tower-review/apo-tower-review.json');
  assert.deepEqual(dist.distributionLuck0, tower.rarity.distributionLuck0);
});

test('真实：口袋候选 13 与 loot-injection-review 一致，宝石钳制为空', (t) => {
  const j = jar();
  if (!j) return t.skip('缺少锁定 Apotheosis JAR，跳过');
  const gems = G.readGems(j);
  const pool = G.pocketPool(gems);
  assert.equal(pool.length, 13);
  const apo = require('../loot-injection-review/loot-injection-review.json');
  assert.equal(apo.gems.pocket, 13);
  assert.equal(apo.gemClamp, null, '口袋维度 Gem Dimensional Rarities 无额外钳制');
});

test('真实：镶嵌配方（镶嵌符石 3 件、开孔上限 3）', (t) => {
  const j = jar();
  if (!j) return t.skip('缺少锁定 Apotheosis JAR，跳过');
  const r = G.recipes(j);
  assert.equal(r.sigilOfSocketing.result.count, 3);
  assert.equal(r.addSockets.maxSockets, 3);
  assert.equal(r.gemFusedSlate.result.count, 8);
  assert.equal(r.gemFusedSlate.result.item, 'apotheosis:gem_fused_slate');
});
