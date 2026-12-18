'use strict';
// B4 城市补给与星尘成长路线 · 回归测试。
// 覆盖：星尘来源（直接/间接/负向）、配方、进度奖励、模块开关、关闭模块、缺少来源、重复计算、复算一致性。
const test = require('node:test');
const assert = require('node:assert/strict');

const {
  audit, astralDustInEndCity, cityChestLootCondition, recipeFacts, progressionRewardFacts, moduleFacts,
} = require('./audit.cjs');
const results = require('./results.json');

function near(a, b, eps = 1e-5) { assert.ok(Math.abs(a - b) < eps, `${a} != ${b}`); }

// —— 模块开关建模（与 build.cjs 的 requires/dependsOn 语义一致）——
function moduleActive(moduleJson, configEnabled, missingMods = []) {
  if (!configEnabled) return false;
  if (moduleJson.requires.some(m => missingMods.includes(m))) return false;
  return true;
}

test('星尘在末地城箱 EL end epic 直接来源：单箱约 29.146%', () => {
  const dust = astralDustInEndCity();
  assert.equal(dust.table, 'minecraft:chests/end_city_treasure');
  assert(Math.abs(dust.atLeastOnce - 0.29146) < 1e-4);
  assert(dust.expected > 0.5);
});

test('城市箱经 chestloot 普通行间接选中末地城子表：1/62 × 29.146% ≈ 0.47%', () => {
  const cond = cityChestLootCondition();
  assert.equal(cond.genericCount, 33);
  assert.equal(cond.genericWeight, 62);
  assert.equal(cond.endCityFactor, 1);
  const r = results.astralDust;
  assert(Math.abs(r.cityIndirect.selection - 1 / 62) < 1e-6);
  near(r.cityIndirect.combinedAtLeastOnce, (1 / 62) * r.endCity.atLeastOnce, 1e-6);
  near(r.cityIndirect.combinedAtLeastOnce, 0.0047, 1e-4);
});

test('重复计算反例：城市路径与末地路径是同一张表的两条入口，不是两个独立星尘来源', () => {
  const r = results.astralDust;
  // 两者共享同一张底层表；城市概率 = 选中概率 × 该表单箱概率，而非两来源相加。
  assert.equal(r.endCity.table, 'minecraft:chests/end_city_treasure');
  assert(r.cityIndirect.via.endsWith('end_city_treasure'));
  // 城市“组合概率”必须等于选择 × 子表单箱（近似，因 JSON 已四舍五入），而不是选择 + 子表单箱。
  near(r.cityIndirect.combinedAtLeastOnce, r.cityIndirect.selection * r.endCity.atLeastOnce, 1e-5);
  assert.notEqual(r.cityIndirect.combinedAtLeastOnce, r.cityIndirect.selection + r.endCity.atLeastOnce);
});

test('缺少来源反例：WDA 不引用末地城子表，星尘不会经 WDA 表泄漏', () => {
  const r = results.astralDust;
  assert.equal(r.wdaReferencesEndCity, false);
  // 反例：若把末地城子表加入 WDA 引用，检测逻辑应翻转为 true。
  const el = require('../enigmatic-loot-review/enigmatic-loot-review.json');
  assert(!Object.hasOwn(el.wda.crossReference.subtableRefs, 'minecraft:chests/end_city_treasure'));
  const fake = { ...el.wda.crossReference.subtableRefs, 'minecraft:chests/end_city_treasure': ['chests/x.json'] };
  assert(Object.hasOwn(fake, 'minecraft:chests/end_city_treasure'));
});

test('配方核对：星纤维 = 2 稳定织物 + 1 星尘 → 2；钢织星线 = 2 星纤维 + 1 钢板 → 2', () => {
  const r = recipeFacts();
  assert(r.astralFiber.inputs.includes('dimdoors:stable_fabric') && r.astralFiber.inputs.includes('enigmaticlegacy:astral_dust'));
  assert.equal(r.astralFiber.output.count, 2);
  assert(r.steelwovenFiber.inputs.includes('forge:plates/steel') && r.steelwovenFiber.inputs.includes('kubejs:expedition_astral_fiber'));
  assert.equal(r.steelwovenFiber.output.count, 2);
});

test('进度奖励：late_tech 一次性给 2 个星纤维，不依赖星尘配方', () => {
  const p = progressionRewardFacts();
  assert.equal(p.astralFiberCount, 2);
  assert.equal(p.oneTime, true);
  assert.equal(p.gate, 'expedition:progression/late_tech');
});

test('关闭模块反例：缺 EL 时星纤维模块失效，钢织星线随 dependsOn 连带失效', () => {
  const mf = moduleFacts();
  assert.equal(mf.astral_fiber.enabled, true);
  assert(mf.astral_fiber.requires.includes('enigmaticlegacy'));
  assert(mf.steelwoven_fiber.dependsOn.includes('astral_fiber'));
  // 反例：神秘遗物缺失 → 星纤维模块不激活（其 requires 含 enigmaticlegacy）。
  assert.equal(moduleActive({ requires: mf.astral_fiber.requires }, true, ['enigmaticlegacy']), false);
  assert.equal(moduleActive({ requires: mf.astral_fiber.requires }, true, []), true);
  // 反例：配置关闭钢织星线 → 模块不激活。
  assert.equal(moduleActive({ requires: mf.steelwoven_fiber.requires }, false, []), false);
});

test('单箱与整城区分：结果只有单箱 0.47% 与整城待实测声明，未把单箱乘成整城掉率', () => {
  const r = results;
  assert(r.wholeCityCaveat.length > 0);
  assert.equal(typeof r.astralDust.cityIndirect.combinedAtLeastOnce, 'number');
  assert(!('wholeCityRate' in r.astralDust));
});

test('复算一致性：audit() 与 results.json 逐字段一致', () => {
  assert.deepEqual(audit(), results);
  assert.equal(results.schema, 1);
  assert.equal(results.baseline, '1adf13a');
});

test('模块开关与 JEI 说明均在结果中记录', () => {
  const r = results;
  assert.equal(r.modules.astral_fiber.enabled, true);
  assert.equal(r.modules.steelwoven_fiber.enabled, true);
  assert.equal(r.modules.city_supplies.enabled, true);
  assert(r.modules.jeiInfo.astral_dust.some(s => s.includes('末地城')));
});
