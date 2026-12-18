'use strict';
// B4 失落城市补给挂接路径分析（只读）。
// 对照 lostcities 原件默认 chestloot 条件与 KubeJS 城市补给模块的 chestloot 覆盖，
// 归纳包装表 → 基础表 + 补给池的挂接、触发条件与叠加关系。
const { openJar } = require('../loot-valuation/sources.cjs');
const city = require('../../integration/modules/city_supplies.json');

function readDefaultChestLoot() {
  const jar = openJar('lostcities-');
  const n = 'data/lostcities/lostcities/conditions/chestloot.json';
  if (!jar.names.includes(n)) throw Error('Missing lostcities default chestloot.json');
  return JSON.parse(jar.read(n).toString());
}

function readModuleChestLoot() {
  const key = 'kubejs/data/lostcities/lostcities/conditions/chestloot.json';
  const json = city.resources[key];
  if (!json) throw Error('Missing module chestloot condition in city_supplies.json');
  return json;
}

function wrapperTarget(moduleValue) {
  // module value 形如 expedition:city_wrappers/<...>；还原被包装的原表 ID。
  const m = moduleValue.match(/^expedition:city_wrappers\/(.+)$/);
  return m ? m[1].replace('lostcities/chests/', 'lostcities:chests/').replace('minecraft/chests/', 'minecraft:chests/') : null;
}

function bonusTableOf(moduleValue) {
  return /raildungeonchest/.test(moduleValue) ? 'expedition:rail_bonus' : 'expedition:city_bonus';
}

// 归纳覆盖条件，返回可复算事实与逐项映射。
function analyze() {
  const def = readDefaultChestLoot().values;
  const mod = readModuleChestLoot().values;
  const rows = mod.map((m, i) => {
    const d = def[i];
    const target = wrapperTarget(m.value);
    const sameCondition = d && d.factor === m.factor && d.range === m.range && d.inpart === m.inpart;
    const kind = m.value.includes('raildungeonchest') ? 'rail'
      : m.value.includes('lostcitychest') ? 'city' : 'vanilla';
    return {
      factor: m.factor, range: m.range || null, inpart: m.inpart || null,
      moduleValue: m.value, defaultValue: d ? d.value : null,
      wrappedTarget: target, bonus: bonusTableOf(m.value), kind,
      conditionPreserved: sameCondition,
    };
  });
  const bonusPools = {};
  for (const [rel, json] of Object.entries(city.resources)) {
    const m = rel.match(/^kubejs\/data\/expedition\/loot_tables\/(city_bonus|rail_bonus)\.json$/);
    if (m) bonusPools[m[1]] = { chance: json.pools[0].conditions?.[0]?.chance ?? 1, entries: json.pools[0].entries.length };
  }
  return {
    defaultCount: def.length, moduleCount: mod.length,
    sameShape: def.length === mod.length,
    allConditionsPreserved: rows.every(r => r.conditionPreserved),
    kinds: { city: rows.filter(r => r.kind === 'city').length, rail: rows.filter(r => r.kind === 'rail').length, vanilla: rows.filter(r => r.kind === 'vanilla').length },
    bonusPools,
    rows,
  };
}

module.exports = { readDefaultChestLoot, readModuleChestLoot, analyze, wrapperTarget, bonusTableOf };
