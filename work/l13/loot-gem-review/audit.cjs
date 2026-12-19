'use strict';
// B4 神化宝石来源、品质与收益审计（静态）。
// 只读锁定 Apotheosis JAR 与已提交证据（loot-injection-review / apo-tower-review），
// 核对宝石候选、品质权重、运气与阶段限制、三个来源的叠加关系，以及升级/拆解/镶嵌成本。
// 不启动游戏、不改实例。输出脱敏 results.json 与命令行摘要。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const { archive } = require('../audit-lib.cjs');
const apoEvidence = require('../loot-injection-review/loot-injection-review.json');
const towerEvidence = require('../apo-tower-review/apo-tower-review.json');

const OUT = path.join(__dirname, 'results.json');
const APO_DEFAULT = 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
const APO_SHA = '5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da';
const POCKET_DIM = 'dimdoors:dungeon_pockets';

// —— 打开锁定 Apotheosis JAR ——
function openApo(file = process.env.MOZU_APO_JAR || APO_DEFAULT) {
  const jar = archive(file);
  assert.equal(jar.sha256, APO_SHA, 'Apotheosis JAR digest mismatch');
  return jar;
}
function readJson(jar, file) { return JSON.parse(jar.read(file).toString('utf8')); }

// —— 宝石定义：data/apotheosis/gems/*.json ——
function readGems(jar) {
  const files = jar.names.filter(n => n.startsWith('data/apotheosis/gems/') && n.endsWith('.json')).sort();
  return files.map(f => {
    const g = readJson(jar, f);
    assert(Number.isInteger(g.weight) && g.weight >= 0, 'Invalid gem weight: ' + f);
    assert(typeof g.quality === 'number', 'Invalid gem quality: ' + f);
    assert(Array.isArray(g.dimensions), 'Invalid gem dimensions: ' + f);
    const bonusTypes = [...new Set((g.bonuses || []).map(b => b.type))];
    const allValues = (g.bonuses || []).flatMap(b => Object.values(b.values || {}));
    return {
      variant: g.variant || path.basename(f, '.json'),
      file: f,
      weight: g.weight,
      quality: g.quality,
      dimensions: g.dimensions,
      unique: !!g.unique,
      minRarity: g.min_rarity || null,
      maxRarity: g.max_rarity || null,
      conditional: (g.conditions || []).map(c =>
        c.type === 'apotheosis:module' ? 'module:' + c.module :
        c.type === 'forge:mod_loaded' ? 'mod_loaded:' + c.modid : c.type),
      stages: g.stages || null,
      bonusTypes,
      bonusValueMin: allValues.length ? Math.min(...allValues) : null,
      bonusValueMax: allValues.length ? Math.max(...allValues) : null,
    };
  });
}

// —— 六档稀有度：data/apotheosis/rarities/*.json ——
function readRarities(jar) {
  const order = ['common', 'uncommon', 'rare', 'epic', 'mythic', 'ancient'];
  return order.map(id => {
    const r = readJson(jar, 'data/apotheosis/rarities/' + id + '.json');
    return { id, ordinal: r.ordinal, weight: r.weight, quality: r.quality };
  });
}

// —— 拆解产量：data/apotheosis/recipes/salvaging/*_gem_dust.json ——
function dustYields(jar) {
  const order = ['common', 'uncommon', 'rare', 'epic', 'mythic', 'ancient'];
  return order.map(id => {
    const r = readJson(jar, 'data/apotheosis/recipes/salvaging/' + id + '_gem_dust.json');
    const o = r.outputs[0];
    assert.equal(o.stack.item, 'apotheosis:gem_dust', 'Unexpected salvage output: ' + id);
    return { rarity: id, min: o.min_count, max: o.max_count, avg: (o.min_count + o.max_count) / 2 };
  });
}

// —— 镶嵌/切割配方（只读摘要）——
function recipes(jar) {
  const read = f => readJson(jar, 'data/apotheosis/recipes/' + f + '.json');
  const slate = read('gem_fused_slate');
  const sigil = read('sigil_of_socketing');
  const addSockets = read('add_sockets');
  const cutting = read('gem_cutting_table');
  const salvaging = read('salvaging_table');
  return {
    gemFusedSlate: { result: slate.result, pattern: slate.pattern },
    sigilOfSocketing: { result: sigil.result, pattern: sigil.pattern },
    addSockets: { input: addSockets.input, maxSockets: addSockets.max_sockets },
    gemCuttingTable: { result: cutting.result, pattern: cutting.pattern },
    salvagingTable: { result: salvaging.result },
  };
}

// —— 零运气稀有度分布（从 rarity 权重重算，并对照 apo-tower-review 已提交证据）——
function rarityDistribution(rarities) {
  const total = rarities.reduce((n, r) => n + r.weight, 0);
  const dist = Object.fromEntries(rarities.map(r => [r.id, r.weight / total]));
  assert.deepEqual(
    Object.fromEntries(Object.entries(dist).map(([k, v]) => [k, Math.round(v * 100)])),
    Object.fromEntries(Object.entries(towerEvidence.rarity.distributionLuck0).map(([k, v]) => [k, Math.round(v * 100)])),
    'Rarity distribution drift vs apo-tower-review'
  );
  return { totalWeight: total, distributionLuck0: dist };
}

// —— 口袋宝石池：维度为空的核心宝石 ——
function pocketPool(gems) {
  const core = gems.filter(g => !g.dimensions.length);
  assert.equal(core.length, 13, 'Expected 13 core gems');
  assert.equal(core.length, towerEvidence.gems.pocketCandidates, 'Pocket candidate drift');
  return core;
}

// —— 宝石切割升级成本（字节码静态核对：GemCuttingMenu.getDustCost = 1 + ordinal*2）——
function upgradeDustCost(ordinal) { return 1 + ordinal * 2; }

// —— 按品质分档的独立估价（提案，非原件事实）——
// 锚点：gem_dust 面值 2（values.json 已收录）。下限 = 拆解产尘量；上限档位 = 升级成本递推的成长贡献档。
function valuation(dustYields) {
  const dustValue = 2; // apotheosis:gem_dust 在 values.json 的值
  // 提案档位：与 values.json 锚点一致（4 基础金属 / 6-8 中级 / 10-16 高级 / 20-60 后期 / 100 最高）
  const proposed = { common: 4, uncommon: 6, rare: 10, epic: 16, mythic: 24, ancient: 40 };
  const rows = dustYields.map(d => ({
    rarity: d.rarity,
    dustYield: [d.min, d.max],
    dustFloorAvgPoints: d.avg * dustValue,
    dustFloorRangePoints: [d.min * dustValue, d.max * dustValue],
    proposedValue: proposed[d.rarity],
    note: d.rarity === 'ancient' ? '口袋掉落权重为 0，仅能经切割升级获得' : null,
  }));
  return { dustValue, proposed, rows };
}

// —— 三个来源与叠加关系（复用已提交证据，不重推）——
function sourcesSummary() {
  return {
    source: '复用 loot-injection-review / apo-tower-review 已提交证据',
    wdaExtraGem: {
      path: '神化全局列表 gems 修饰器（Gem Loot Rules）',
      requestThreshold: 'WDA 根表 0.20；原版 chests 0.25；apotheosis:chests/tome_tower 0.20',
      generation: '请求命中后按玩家运气、维度与阶段选候选，经 Gem.clamp；口袋候选 = 13 核心宝石',
      finalInBox: '生成栈追加到开箱清单，受容器空位限制；空箱会掉落在容器旁',
    },
    tomeTowerGem: {
      path: 'apotheosis:chests/tome_tower 原表 random_gem 条目（weight 80、quality 5）',
      generation: 'GemLootPoolEntry 先 findPlayer，找不到玩家直接返回空栈；读取战利品运气，按维度与阶段筛选后再应用稀有度限制',
      stacking: '原表宝石与全局额外宝石可同时出现（同一箱）',
    },
    displayFrameGem: {
      path: 'ItemFrameGemsProcessor（四塔各四框）',
      generation: 'GemRegistry.createRandomGemStack，运气 0 + IDimensional.matches 维度条件；无候选时返回空栈',
      stacking: '独立于原箱，四次调用互相独立，不能预测开箱结果',
    },
    gemClampPocket: apoEvidence.gemClamp, // Gem Dimensional Rarities 对口袋维度的钳制（null = 无额外限制）
    dimension: apoEvidence.dimension,
  };
}

function main() {
  const jar = openApo();
  const gems = readGems(jar);
  const rarities = readRarities(jar);
  const dust = dustYields(jar);
  const dist = rarityDistribution(rarities);
  const pool = pocketPool(gems);

  const out = {
    schema: 1,
    title: 'B4 神化宝石来源、品质与收益审计',
    baseline: process.env.GEM_AUDIT_BASELINE || '524dcb9',
    date: '2026-12-19',
    scope: '神化宝石（Apotheosis 7.4.8）在口袋维度的来源与收益',
    note: [
      '只读锁定 Apotheosis JAR（data/apotheosis/gems|rarities|recipes）与已提交证据 loot-injection-review / apo-tower-review。',
      '按品质分档的独立估价为提案，锚点 = gem_dust 面值 2；下限 = 拆解产尘，上限档位 = 升级成本递推，不叠加装备/词缀/空孔价值。',
      '区分请求概率（Gem Loot Rules 阈值）、实际生成（候选+运气+阶段+钳制）与最终入箱（受空位限制）。',
    ].join(''),
    dimension: POCKET_DIM,
    rarityWeights: Object.fromEntries(rarities.map(r => [r.id, { ordinal: r.ordinal, weight: r.weight, quality: r.quality }])),
    distributionLuck0: dist.distributionLuck0,
    pocketPool: {
      count: pool.length,
      gems: pool.map(g => ({ variant: g.variant, weight: g.weight, quality: g.quality, unique: g.unique, bonusTypes: g.bonusTypes, bonusValueRange: [g.bonusValueMin, g.bonusValueMax] })),
    },
    dimensionSpecificGems: gems.filter(g => g.dimensions.length).map(g => ({
      variant: g.variant, dimensions: g.dimensions, weight: g.weight, quality: g.quality,
      minRarity: g.minRarity, conditional: g.conditional, unique: g.unique,
      note: g.conditional.includes('mod_loaded:twilightforest') ? '需暮色森林模组加载' :
        g.conditional.includes('module:enchantment') ? '需神化附魔模块' : null,
    })),
    dustSalvage: Object.fromEntries(dust.map(d => [d.rarity, { min: d.min, max: d.max }])),
    upgradeDustCost: { formula: '1 + 2 × ordinal', source: 'javap GemCuttingMenu.getDustCost', byRarity: Object.fromEntries(rarities.map(r => [r.id, upgradeDustCost(r.ordinal)])) },
    socketing: recipes(jar),
    valuation: valuation(dust),
    sources: sourcesSummary(),
    pendingFieldTest: [
      '宝石实物在口袋的实际掉率（请求命中后是否受阶段/维度二次否决）',
      '展示框与 tome_tower 原箱的宝石是否同时出现及各自稀有度分布',
      '满箱时额外宝石的落地与拾取行为',
      '切割升级的纯度保留与升级后的实际属性面板',
    ],
  };

  fs.writeFileSync(OUT, JSON.stringify(out, null, 2) + '\n');
  console.log('Wrote ' + OUT);
  console.log('口袋宝石候选: ' + pool.length + '（核心，维度为空）');
  console.log('零运气稀有度分布: ' + JSON.stringify(dist.distributionLuck0));
  console.log('拆解产尘: ' + dust.map(d => d.rarity + '=' + d.min + '-' + d.max).join(', '));
  return out;
}

module.exports = {
  openApo, readJson, readGems, readRarities, dustYields, recipes, rarityDistribution,
  pocketPool, upgradeDustCost, valuation, sourcesSummary, main, APO_SHA, POCKET_DIM,
};
if (require.main === module) main();
