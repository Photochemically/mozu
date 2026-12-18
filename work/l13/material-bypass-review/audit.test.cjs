'use strict';
// B4 跨阶段材料加工审计 · 回归测试。
// 只读运行：不写 results.json，不修改任何原件/价格/实例。
// 复算：node --test work/l13/material-bypass-review/audit.test.cjs
const assert = require('node:assert/strict');
const test = require('node:test');
const fs = require('node:fs');
const path = require('node:path');

const { calculate, loadTags, buildProcessGraph, TARGETS, TARGET_VALUES } = require('./audit.cjs');

function once() {
  if (!once.cache) once.cache = calculate();
  return once.cache;
}

test('目标材料集合覆盖深红钢/下界合金/钻石/科技关键件', () => {
  assert(TARGETS.has('silentgear:crimson_steel_ingot'));
  assert(TARGETS.has('silentgear:crimson_steel_dust'));
  assert(TARGETS.has('minecraft:netherite_ingot'));
  assert(TARGETS.has('minecraft:netherite_scrap'));
  assert(TARGETS.has('minecraft:ancient_debris'));
  assert(TARGETS.has('minecraft:diamond'));
  assert(TARGETS.has('create:electron_tube'));
  assert(TARGETS.has('immersiveengineering:component_steel'));
  assert(TARGETS.has('create:sturdy_sheet'));
  assert(TARGETS.has('immersiveengineering:component_iron'));
  for (const id of TARGETS) assert(Number.isFinite(TARGET_VALUES[id]), id);
});

test('六种建筑 + 外部箱均能解析，无缺表', () => {
  const r = once();
  assert.deepEqual(r.scope.structures, [
    'dungeons_arise:bandit_towers', 'dungeons_arise:merchant_campsite',
    'dungeons_arise:monastery', 'dungeons_arise:plague_asylum',
    'dungeons_arise:shiraz_palace', 'dungeons_arise:thornborn_towers',
  ]);
  assert.deepEqual(r.scope.missingTables, [], '六建筑与外部箱缺表');
  assert(r.scope.distinctLootItems > 200, '应有足够多去重物品');
});

test('未计价项只有寂静装备箭，且无未计价可加工输入', () => {
  const r = once();
  assert.deepEqual(r.dictionary.unpriced, ['silentgear:arrow']);
  assert.deepEqual(r.dictionary.unpricedInputs, [], '不应有未计价输入经加工产出已计价材料');
});

test('深红钢粉熔炼还原路线已捕获且无开关', () => {
  const r = once();
  const routes = r.routesToTarget.filter(f => f.item === 'silentgear:crimson_steel_dust' &&
    f.output === 'silentgear:crimson_steel_ingot');
  assert(routes.length >= 2, '粉→锭应有熔炼与高炉两条');
  for (const f of routes) {
    assert.equal(f.routeClass, 'new-supply');
    assert.equal(f.switch, undefined);
    assert.equal(f.chance, 1);
  }
});

test('深红钢合金熔炼是稀缺投入 + 关闭的开关，不构成旁路', () => {
  const r = once();
  const alloy = r.routesToTarget.filter(f => f.kind === 'alloy_smelting' &&
    f.output === 'silentgear:crimson_steel_ingot');
  assert(alloy.length > 0);
  for (const f of alloy) {
    assert.equal(f.routeClass, 'scarce-input');
    assert(f.switch?.includes('mod_loaded:silents_mechanisms'), '合金熔炼需 silents_mechanisms');
    assert(f.extra?.length > 0, '合金熔炼需额外投入');
  }
});

test('钻石/下界合金装备拆解路线已分类为 gear/apex 且为确定性新供给', () => {
  const r = once();
  const chest = r.routesToTarget.find(f => f.item === 'minecraft:diamond_chestplate' &&
    f.output === 'minecraft:diamond');
  assert(chest);
  assert.equal(chest.budgetClass, 'gear');
  assert.equal(chest.routeClass, 'new-supply');
  assert.equal(chest.count, 8);
  assert.equal(chest.chance, 1);
  const nboot = r.routesToTarget.find(f => f.item === 'minecraft:netherite_boots' &&
    f.output === 'minecraft:netherite_ingot');
  assert(nboot && nboot.budgetClass === 'apex');
});

test('远古残骸熔炼/高炉到碎片，概率副产物（粉碎）也被区分', () => {
  const r = once();
  const debris = r.routesToTarget.filter(f => f.item === 'minecraft:ancient_debris' &&
    f.output === 'minecraft:netherite_scrap');
  assert(debris.length >= 2, '熔炼与高炉');
  for (const f of debris) assert.equal(f.chance, 1);
  // 粉碎带概率副产物：镶金黑石 → 金粒保底 + 概率副产物。
  const gilded = r.findings.filter(f => f.item === 'minecraft:gilded_blackstone');
  assert(gilded.some(f => f.chance < 1), '镶金黑石粉碎存在概率副产物');
  // 钻石马铠粉碎 3 钻石是 0.1 概率副产物，不计确定重复。
  const crushDiamond = r.findings.find(f => f.item === 'minecraft:diamond_horse_armor' &&
    f.kind === 'crushing' && f.count === 3 && f.output === 'minecraft:diamond');
  assert(crushDiamond && crushDiamond.chance === 0.1);
});

test('循环转换区分可逆粉锭对与真实粉碎循环', () => {
  const r = once();
  const nonRev = r.circular.filter(c => !c.reversible);
  const pairs = nonRev.map(c => [c.a, c.b].sort().join('<->'));
  assert.deepEqual([...new Set(pairs)], ['minecraft:granite<->minecraft:red_sand']);
  assert(r.circular.some(c => c.reversible), '应记录可逆的粉↔锭对');
});

test('空标签与异常标签引用被记录', () => {
  const r = once();
  assert(Array.isArray(r.tags.empty) && r.tags.empty.length > 0);
  assert(r.tags.empty.every(t => typeof t === 'string'));
  assert(r.tags.malformed.includes('apotheosis:spearfishing_drops -> #fishes'));
});

test('重复计价：装备与其拆解产物同现于箱表且均计价', () => {
  const r = once();
  const has = (item, product) => r.doubleCounted.some(d => d.item === item && d.product === product);
  assert(has('minecraft:diamond_chestplate', 'minecraft:diamond'));
  assert(has('minecraft:netherite_boots', 'minecraft:netherite_ingot'));
  assert(has('minecraft:ancient_debris', 'minecraft:netherite_scrap'));
  // 概率副产物不计重复：钻石马铠粉碎 3 钻石（0.1）不在此列。
  for (const d of r.doubleCounted) {
    assert(d.chance === undefined, 'doubleCounted 仅记录确定性路线');
  }
});

test('结果中每条到达目标的路线都有合法目标与影响分', () => {
  const r = once();
  for (const f of r.routesToTarget) {
    assert(TARGETS.has(f.output), f.output);
    assert(Number.isFinite(f.impact) && f.impact >= 0);
    assert(['new-supply', 'reversible-storage', 'scarce-input'].includes(f.routeClass), f.routeClass);
  }
});

test('标签解析自身不产生空展开（核心四个战利品标签非空）', () => {
  const tags = loadTags();
  for (const t of ['minecraft:arrows', 'minecraft:fishes', 'minecraft:music_discs',
    'minecraft:creeper_drop_music_discs']) {
    assert(tags.expand(t).length > 0, '核心标签非空 ' + t);
  }
  assert(tags.expand('minecraft:arrows').includes('silentgear:arrow'));
});

test('默认只读：--write 之外不重写 results.json', () => {
  const file = path.join(__dirname, 'results.json');
  const before = fs.readFileSync(file, 'utf8');
  const r = once();
  const after = fs.readFileSync(file, 'utf8');
  assert.equal(before, after, '审计不应改写 results.json');
  assert(r.schema === 1 && r.baseline === '5400081');
});
