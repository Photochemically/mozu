'use strict';
// B4 城市补给与星尘成长路线 · 离线审计。
// 只读复用外部/整栋两份结果、集成模块与锁定原件，追踪星尘→星纤维→钢织星线的来源与加工链，
// 区分直接/间接/仅表名/可选配置/未启用，核对配方、模块开关、进度奖励与 JEI。
// 不改公共脚本、配方、价格、掉率、根文档或实例。不开游戏。
const fs = require('node:fs'), path = require('node:path');
const assert = require('node:assert/strict');

const { analyzeTable } = require('../loot-valuation/loot-table.cjs');
const { openMc } = require('../loot-valuation/sources.cjs');
const { build } = require('../loot-valuation/build-injections.cjs');
const el = require('../enigmatic-loot-review/enigmatic-loot-review.json');
const sg = require('../silent-gear-review/silent-gear-review.json');

const cityModule = require('../../integration/modules/city_supplies.json');
const astralModule = require('../../integration/modules/astral_fiber.json');
const steelModule = require('../../integration/modules/steelwoven_fiber.json');
const progression = require('../../integration/modules/progression.json');
const config = require('../../integration/config.json');
const jei = require('../../integration/modules/jei_information.json');

// —— 1. 星尘在末地城箱的 EL 注入（直接来源）——
function astralDustInEndCity() {
  const injections = build();
  const inj = injections.tables['minecraft:chests/end_city_treasure'];
  assert(inj && inj.pools.length, 'end_city_treasure has no EL injection');
  // 用引擎复算有效表（基础 + 注入）中星尘的至少一次概率。
  const mc = openMc();
  const base = JSON.parse(mc.read('data/minecraft/loot_tables/chests/end_city_treasure.json').toString());
  const tables = new Map([['minecraft:chests/end_city_treasure', { ...base, pools: [...base.pools, ...inj.pools] }]]);
  const r = analyzeTable(tables, 'minecraft:chests/end_city_treasure');
  assert(r.complete && !r.warnings.length, 'end_city_treasure analysis incomplete');
  const dust = r.items.get('enigmaticlegacy:astral_dust');
  assert(dust, 'astral_dust not found in end_city_treasure');
  return { table: 'minecraft:chests/end_city_treasure', expected: dust.expected, atLeastOnce: dust.atLeastOnce };
}

// —— 2. 城市补给 chestloot 条件中末地城子表的候选权重 ——
function cityChestLootCondition() {
  const key = 'kubejs/data/lostcities/lostcities/conditions/chestloot.json';
  const values = cityModule.resources[key].values;
  assert.equal(values.length, 37, 'chestloot should have 37 rows');
  const rows = values.map(v => ({ factor: v.factor, range: v.range || null, inpart: v.inpart || null, value: v.value }));
  const generic = rows.filter(r => !r.range && !r.inpart);
  const genericWeight = generic.reduce((n, r) => n + r.factor, 0);
  const endCity = rows.find(r => r.value === 'expedition:city_wrappers/minecraft/chests/end_city_treasure');
  assert(endCity && !endCity.range && !endCity.inpart, 'end_city_treasure wrapper is a generic row');
  assert.equal(endCity.factor, 1);
  return { genericCount: generic.length, genericWeight, endCityFactor: endCity.factor };
}

// —— 3. 配方核对 ——
function recipeFacts() {
  const astralWeave = astralModule.recipes.astral_fiber_weaving;
  const astralMix = astralModule.recipes.astral_fiber_mixing;
  const steelWeave = steelModule.recipes.steelwoven_fiber_weaving;
  const steelMix = steelModule.recipes.steelwoven_fiber_mixing;
  // 输入集（跨两种设备）与产出。
  const astralInputs = new Set();
  for (const k of Object.values(astralWeave.key)) astralInputs.add(k.item);
  for (const ing of astralMix.ingredients) astralInputs.add(ing.item);
  const steelInputs = new Set();
  for (const k of Object.values(steelWeave.key)) steelInputs.add(k.item || k.tag);
  for (const ing of steelMix.ingredients) steelInputs.add(ing.item || ing.tag);
  return {
    astralFiber: { inputs: [...astralInputs].sort(), output: astralWeave.result, weavingTime: astralWeave.weavingtime, machines: ['dimdoors:shaped_tesselating', 'create:mixing(heated)'] },
    steelwovenFiber: { inputs: [...steelInputs].sort(), output: steelWeave.result, weavingTime: steelWeave.weavingtime, machines: ['dimdoors:shaped_tesselating', 'create:mixing(heated)'] },
  };
}

// —— 4. 进度奖励核对 ——
function progressionRewardFacts() {
  const late = progression.resources['kubejs/data/expedition/advancements/progression/late_tech.json'];
  const reward = progression.resources['kubejs/data/expedition/loot_tables/rewards/late_tech.json'];
  const astralPool = reward.pools.find(p => p.entries.some(e => e.name === 'kubejs:expedition_astral_fiber'));
  assert(astralPool, 'late_tech reward missing astral_fiber');
  const count = astralPool.entries[0].functions.find(f => f.function === 'minecraft:set_count').count;
  return {
    gate: 'expedition:progression/late_tech',
    rewardTable: 'expedition:rewards/late_tech',
    astralFiberCount: count,
    oneTime: true,
    criteriaCount: Object.keys(late.criteria).length,
  };
}

// —— 5. 模块开关与 JEI ——
function moduleFacts() {
  const enabled = config.modules;
  return {
    astral_fiber: { enabled: !!enabled.astral_fiber, requires: astralModule.requires, dependsOn: astralModule.dependsOn || [] },
    steelwoven_fiber: { enabled: !!enabled.steelwoven_fiber, requires: steelModule.requires, dependsOn: steelModule.dependsOn || [] },
    city_supplies: { enabled: !!enabled.city_supplies, requires: cityModule.requires },
    jeiInfo: {
      astral_dust: jei.jeiInfo['enigmaticlegacy:astral_dust'],
      astral_fiber: jei.jeiInfo['kubejs:expedition_astral_fiber'],
      steelwoven_fiber: jei.jeiInfo['kubejs:expedition_steelwoven_fiber'],
      stable_fabric: jei.jeiInfo['dimdoors:stable_fabric'],
    },
  };
}

// —— 6. 组装审计结果 ——
function audit() {
  const dust = astralDustInEndCity();
  const cond = cityChestLootCondition();
  const recipes = recipeFacts();
  const reward = progressionRewardFacts();
  const modules = moduleFacts();

  const citySelection = cond.endCityFactor / cond.genericWeight; // 普通箱选中末地城子表
  const cityAstralDust = citySelection * dust.atLeastOnce; // 城市箱间接星尘（单箱）

  // WDA 是否引用末地城子表（负向证据）。
  const wdaRefsEndCity = Object.hasOwn(el.wda.crossReference.subtableRefs, 'minecraft:chests/end_city_treasure');

  // EL 字节码 livingDrops 引用 ASTRAL_DUST（与设计文档“无实体掉落”的差异，待验证）。
  const elLivingDropRef = el.verification.livingDropsFieldReferences.includes('ASTRAL_DUST');

  return {
    schema: 1,
    baseline: '1adf13a',
    note: '城市补给与星尘成长路线离线审计。区分直接/间接/仅表名/可选配置/未启用来源，单箱概率与整城频率分开。',
    astralDust: {
      value: 20, restricted: true,
      endCity: { kind: 'chest_direct', table: 'minecraft:chests/end_city_treasure', expected: +dust.expected.toFixed(6), atLeastOnce: +dust.atLeastOnce.toFixed(6), reach: '后期/末地' },
      cityIndirect: { kind: 'chest_indirect', via: 'expedition:city_wrappers/minecraft/chests/end_city_treasure', selection: +citySelection.toFixed(6), combinedAtLeastOnce: +cityAstralDust.toFixed(6), reach: '失落城市（可能提前）', note: '城市箱经 chestloot 普通行选中末地城子表，EL 注入随子表保留；不触发末地城顶层首开标记' },
      wdaReferencesEndCity: wdaRefsEndCity,
      elLivingDropRef: { referenced: elLivingDropRef, designDocSaysNoEntityDrop: true, status: '待验证' },
    },
    chain: {
      'dimdoors:stable_fabric': { value: 8, source: 'DD 织造 4×world_thread → 1 stable_fabric（JEI）' },
      'enigmaticlegacy:astral_dust': { value: 20, source: '末地城箱（直接）/ 城市箱间接 / EL 掉落待验证' },
      'kubejs:expedition_astral_fiber': { value: 16, restricted: true, recipes: recipes.astralFiber, sources: ['recipe(2 stable_fabric + 1 astral_dust → 2)', 'late_tech 成就奖励 ×2（一次性）'] },
      'kubejs:expedition_steelwoven_fiber': { value: 22, restricted: true, recipes: recipes.steelwovenFiber, sources: ['recipe(2 astral_fiber + 1 plate_steel → 2)'] },
    },
    progressionReward: reward,
    modules,
    wholeCityCaveat: '单箱 0.47% 不乘城市箱数；整城星尘率需实测每城箱数与楼层/部件分布，离线不可推定。',
  };
}

function main() {
  const result = audit();
  const out = path.join(__dirname, 'results.json');
  fs.writeFileSync(out, JSON.stringify(result, null, 2) + '\n');
  console.log(`Wrote ${out}`);
  console.log(`末地城星尘 单箱 atLeastOnce = ${result.astralDust.endCity.atLeastOnce}`);
  console.log(`城市箱选中末地城子表 = ${result.astralDust.cityIndirect.selection}`);
  console.log(`城市箱间接星尘 单箱 = ${result.astralDust.cityIndirect.combinedAtLeastOnce}`);
}

if (require.main === module) main();
module.exports = { audit, astralDustInEndCity, cityChestLootCondition, recipeFacts, progressionRewardFacts, moduleFacts };
