'use strict';
// B4 跨阶段材料加工审计 · 只读脚本。
// 目标：在六种建筑与外部箱里，找出尚未计入预算的物品，能通过拆解（Silent Gear
// salvaging）、粉碎（Create crushing/milling、IE crusher）、压缩（Create pressing/
// compacting）或熔炼（原版 smelting/blasting）获得高价值材料（深红钢、下界合金、
// 钻石、科技关键件）。最多追两步。
//
// 只读约束：仅读取锁定 JAR 与既有估值/预算数据；默认不写任何文件，显式加 --write
// 才重建本目录的 results.json。不修改公共脚本、桥接、价格、配方、掉率、根文档或实例。
//
// 复算（仓库根目录）：
//   node work/l13/material-bypass-review/audit.cjs            # 只读核对
//   node work/l13/material-bypass-review/audit.cjs --write    # 重建 results.json
//   node --test work/l13/material-bypass-review/audit.test.cjs
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const { tableLoader, openJar, openMc, modsDir } = require('../loot-valuation/sources.cjs');
const { archive } = require('../audit-lib.cjs');
const manifest = require('../../mod-audit/manifest.json');
const { build } = require('../loot-valuation/build-injections.cjs');
const { effectiveTables } = require('../loot-valuation/analyze.cjs');
const { lostcitiesTables } = require('../external-loot-review/sources.cjs');
const { analyzeTable } = require('../loot-valuation/loot-table.cjs');
const values = require('../loot-valuation/values.json').items;
const supplement = require('../loot-valuation/building/supplement.json');
const { prices } = require('../loot-valuation/building/estimate.cjs');
const priceReview = require('../loot-price-review/prices.json').items;
const palace = require('../loot-budget/large/palace-prices.json').items;
const { classify } = require('../loot-budget/budget.cjs');

const layouts = require('../loot-valuation/building/layouts.json');
const observed = require('../loot-valuation/building/observed.json').layouts;
const palaceLayout = require('../loot-budget/palace.json');

const BASELINE = '5400081';

// —— 高价值目标材料（深红钢 / 下界合金 / 钻石 / 科技关键件）——
// 单价沿用 257 项基础字典 + 补充估价，未收录项按 null 标注，不计入影响分。
const TARGET_VALUES = {
  // 深红钢
  'silentgear:crimson_steel_ingot': 20,
  'silentgear:crimson_steel_dust': 20,
  'silentgear:crimson_iron_ingot': 8,
  // 下界合金
  'minecraft:netherite_ingot': 40,
  'minecraft:netherite_scrap': 10,
  'minecraft:ancient_debris': 10,
  'minecraft:netherite_block': 360,
  // 钻石
  'minecraft:diamond': 10,
  'minecraft:diamond_block': 90,
  // 科技关键件（按基础字典暂定价）
  'create:electron_tube': 16,
  'immersiveengineering:component_steel': 20,
  'create:sturdy_sheet': 18,
  'immersiveengineering:component_iron': 12,
  'create:brass_ingot': 7,
  'immersiveengineering:ingot_steel': 10,
  'immersiveengineering:plate_steel': 10,
};
const TARGETS = new Set(Object.keys(TARGET_VALUES));

// —— 价格合并：257 基础 + 99 补充 + 23 补充估价 + 13 宫殿估价 ——
const extras = prices(supplement);
function priceOf(id) {
  if (Object.hasOwn(values, id)) return values[id].value;
  if (extras.has(id)) return extras.get(id);
  if (Object.hasOwn(priceReview, id) && priceReview[id].value !== null) return priceReview[id].value;
  if (Object.hasOwn(palace, id) && palace[id].value !== null) return palace[id].value;
  return undefined;
}
const budgetClass = id => classify(id);
const pricedIds = new Set([
  ...Object.keys(values),
  ...extras.keys(),
  ...Object.keys(priceReview).filter(k => priceReview[k].value !== null),
  ...Object.keys(palace).filter(k => palace[k].value !== null),
]);

// —— 自建标签解析：读取所有现存 JAR 的 tags/items，递归展开，跳过缺失 JAR ——
function loadTags() {
  const all = new Map();
  function collect(jar) {
    for (const name of jar.names) {
      const m = name.match(/^data\/([a-z0-9_]+)\/tags\/items\/(.+)\.json$/);
      if (!m) continue;
      const id = m[1] + ':' + m[2];
      const raw = JSON.parse(jar.read(name));
      if (raw.replace || raw.remove || raw.conditions) continue;
      const list = all.get(id) ?? [];
      list.push(...(raw.values ?? []));
      all.set(id, list);
    }
  }
  collect(openMc());
  for (const pin of manifest) {
    const f = path.join(modsDir(), pin.file);
    if (!fs.existsSync(f)) continue; // Essential 等资源为空的 JAR 不在本机，跳过
    const jar = archive(f);
    if (jar.sha256 !== pin.sha256.toLowerCase()) throw Error(pin.file + ' changed');
    collect(jar);
  }
  const memo = new Map();
  const malformed = new Set();
  function expand(name, active = []) {
    if (memo.has(name)) return memo.get(name);
    const list = all.get(name) ?? [];
    const out = new Set();
    for (const v of list) {
      const id = typeof v === 'string' ? v : v.id;
      if (typeof id !== 'string' || !/^#?[a-z0-9_]+:[a-z0-9_/]+$/.test(id)) {
        malformed.add(name + ' -> ' + String(id));
        continue;
      }
      if (v && v.required === false) continue;
      if (id.startsWith('#')) {
        if (active.includes(id)) throw Error('Cyclic tag ' + name + ' -> ' + id);
        for (const child of expand(id.slice(1), [...active, name])) out.add(child);
      } else out.add(id);
    }
    const result = [...out].sort();
    memo.set(name, result);
    return result;
  }
  return { expand, names: () => [...all.keys()].sort(), empty: () =>
    [...all.keys()].filter(k => expand(k).length === 0).sort(), malformed: () => [...malformed].sort() };
}

// —— 组装生效表：基础表 + 注入 + 失落城市 + 标签展开 + 条件附魔归一 ——
function assembleTables() {
  let tables = effectiveTables(tableLoader(), build());
  for (const [id, t] of lostcitiesTables()) tables.set(id, t);
  const tags = loadTags();
  const copy = new Map();
  for (const [id, t] of tables) {
    if (!Array.isArray(t.pools)) { copy.set(id, t); continue; }
    const pools = t.pools.map(p => ({
      ...p,
      entries: (p.entries ?? []).flatMap(e => {
        if (e.type === 'minecraft:tag') {
          const members = tags.expand(e.name);
          assert(e.expand === true, 'Unaudited tag without expand ' + e.name);
          return members.map(name => ({
            type: 'minecraft:item', name, weight: e.weight, flags: ['expanded:' + e.name],
          }));
        }
        if (e.functions?.some(f => f.conditions?.length)) {
          // 只归一已审计的随机附魔条件；其它带条件函数（如方块掉落表）保持原样。
          const functions = e.functions.map(f => {
            if (!f.conditions?.length) return f;
            if (f.function === 'minecraft:enchant_with_levels' &&
              f.conditions.every(c => c.condition === 'minecraft:random_chance')) {
              return { ...f, conditions: [] };
            }
            return f;
          });
          return [{ ...e, functions, flags: [...(e.flags ?? []), 'conditional_enchantment'] }];
        }
        return [e];
      }),
    }));
    copy.set(id, { ...t, pools });
  }
  return { tables: copy, tags };
}

// —— 加工配方图：拆解 / 粉碎 / 压缩 / 熔炼 ——
// 每边：input item -> [{ output, count, chance, kind, recipe, extra, switch }]
// chance 为 1 表示确定产出；extra 表示除主料外还需的额外投入（稀缺投入标记）；
// switch 为配方开关条件（如 forge:mod_loaded），存在即说明该路线默认可能不生效。
function buildProcessGraph(tags) {
  const edges = new Map();
  function add(input, out) {
    if (!input || !out) return;
    if (!edges.has(input)) edges.set(input, []);
    edges.get(input).push(out);
  }
  function resultToOut(result, kind, recipe, chance, extra, cond) {
    const item = typeof result === 'string' ? result : result.item;
    if (!item) return null;
    return {
      output: item, count: result.count ?? 1,
      chance: chance ?? (result.chance ?? 1), kind, recipe, extra: extra ?? [],
      switch: cond?.length ? cond : undefined,
    };
  }
  function conditions(r) {
    return (r.conditions ?? []).map(c => c.type === 'forge:mod_loaded' ? 'mod_loaded:' + c.modid : c.type);
  }
  // 把配方投入（item / tag / values 数组）展开成具体物品 ID；标签用 loadTags 的结果展开。
  function resolveIngredient(x) {
    if (!x) return [];
    if (x.item) return [x.item];
    if (x.tag) return tags.expand(x.tag);
    if (Array.isArray(x.values)) return x.values.flatMap(resolveIngredient);
    if (Array.isArray(x)) return x.flatMap(resolveIngredient);
    return [];
  }
  function allJars() {
    const list = [['minecraft', openMc()]];
    for (const pin of manifest) {
      const f = path.join(modsDir(), pin.file);
      if (!fs.existsSync(f)) continue;
      const jar = archive(f);
      if (jar.sha256 !== pin.sha256.toLowerCase()) throw Error(pin.file + ' changed');
      list.push([pin.file, jar]);
    }
    return list;
  }

  // 1) Silent Gear 拆解（确定性，无 chance）
  const gear = openJar('silent-gear-');
  for (const name of gear.names) {
    const m = name.match(/^data\/silentgear\/recipes\/salvaging\/(.+)\.json$/);
    if (!m || m[1].startsWith('gear/')) continue; // gear/ 是动态合成装备，无静态产物
    const r = JSON.parse(gear.read(name));
    if (r.type !== 'silentgear:salvaging') continue;
    for (const input of resolveIngredient(r.ingredient)) {
      for (const part of r.results ?? []) {
        add(input, resultToOut(part, 'salvaging', 'silentgear:salvaging/' + m[1], 1));
      }
    }
  }

  // 2) 熔炼/高炉：扫描所有命名空间（含 silentgear 的深红钢粉/铁粉还原等）。
  for (const [label, jar] of allJars()) {
    for (const name of jar.names) {
      const m = name.match(/^data\/([a-z0-9_]+)\/recipes\/(.+)\.json$/);
      if (!m) continue;
      const r = JSON.parse(jar.read(name));
      if (r.type !== 'minecraft:smelting' && r.type !== 'minecraft:blasting') continue;
      const kind = r.type === 'minecraft:smelting' ? 'smelting' : 'blasting';
      const ingredients = Array.isArray(r.ingredient) ? r.ingredient : [r.ingredient];
      const result = r.result;
      const cond = conditions(r);
      for (const ing of ingredients) {
        for (const input of resolveIngredient(ing)) {
          add(input, resultToOut(result, kind, m[1] + ':' + m[2], 1, [], cond));
        }
      }
    }
  }

  // 3) Create 粉碎/研磨/压制/压实
  const create = openJar('create-');
  for (const kind of ['crushing', 'milling', 'pressing', 'compacting']) {
    const prefix = 'data/create/recipes/' + kind + '/';
    for (const name of create.names) {
      if (!name.startsWith(prefix) || !name.endsWith('.json')) continue;
      const r = JSON.parse(create.read(name));
      const ingredients = r.ingredients ?? [];
      const inputs = ingredients.flatMap(resolveIngredient);
      if (!inputs.length) continue;
      const cond = conditions(r);
      for (const res of r.results ?? []) {
        const out = resultToOut(res, kind, 'create:' + name.slice(prefix.length, -5), res.chance ?? 1, [], cond);
        if (!out) continue;
        for (let i = 0; i < inputs.length; i++) {
          add(inputs[i], { ...out, extra: inputs.filter((_, j) => j !== i) });
        }
      }
    }
  }

  // 4) Immersive Engineering 粉碎机/电弧炉
  const ie = openJar('ImmersiveEngineering-');
  for (const kind of ['crusher', 'arc_furnace']) {
    const prefix = 'data/immersiveengineering/recipes/' + kind + '/';
    for (const name of ie.names) {
      if (!name.startsWith(prefix) || !name.endsWith('.json')) continue;
      const r = JSON.parse(ie.read(name));
      const inputs = resolveIngredient(r.input);
      if (!inputs.length) continue;
      const cond = conditions(r);
      for (const input of inputs) {
        if (kind === 'crusher') {
          for (const res of [r.result, ...(r.secondaries ?? [])].filter(Boolean)) {
            add(input, resultToOut(res, 'crusher', 'immersiveengineering:' + name.slice(prefix.length, -5), res.chance ?? 1, [], cond));
          }
        } else {
          for (const res of r.results ?? []) {
            add(input, resultToOut(res, 'arc_furnace', 'immersiveengineering:' + name.slice(prefix.length, -5), 1,
              (r.additives ?? []).flatMap(resolveIngredient), cond));
          }
          for (const res of r.secondaries ?? []) {
            add(input, resultToOut(res, 'arc_furnace', 'immersiveengineering:' + name.slice(prefix.length, -5), res.chance ?? 1, [], cond));
          }
        }
      }
    }
  }

  // 5) Silent Gear 合金熔炼（多投入 + mod_loaded 开关）与锤制（ingot ↔ dust 可逆）。
  for (const name of gear.names) {
    const m = name.match(/^data\/silentgear\/recipes\/(.+)\.json$/);
    if (!m) continue;
    const r = JSON.parse(gear.read(name));
    const cond = conditions(r);
    if (r.type === 'silents_mechanisms:alloy_smelting' || r.type === 'silentgear:alloy_smelting') {
      const inputs = (r.ingredients ?? []).flatMap(resolveIngredient);
      for (const input of inputs) {
        add(input, resultToOut(r.result ?? r.results?.[0], 'alloy_smelting', 'silentgear:' + m[1], 1,
          inputs.filter(x => x !== input), cond));
      }
    } else if (r.type === 'silentgear:damage_item') {
      const inputs = (r.ingredients ?? []).flatMap(resolveIngredient);
      for (const input of inputs) {
        add(input, resultToOut(r.result, 'damage_item', 'silentgear:' + m[1], 1,
          inputs.filter(x => x !== input), cond));
      }
    }
  }
  return edges;
}

// —— 表 ID → 建筑（结构）归属：外部表归 external ——
function tableToStructure(id) {
  const m = /^dungeons_arise:chests\/([a-z_]+)\//.exec(id);
  if (m) return 'dungeons_arise:' + m[1];
  return 'external';
}

// —— 六种建筑 + 外部箱的表集合 ——
function scopeTables() {
  const buildings = new Set();
  for (const l of [...layouts, ...observed]) {
    for (const k of Object.keys(l.tables)) buildings.add(k);
    for (const k of Object.keys(l.conditionalRepairs ?? {})) buildings.add(k);
  }
  for (const k of Object.keys(palaceLayout.tables)) buildings.add(k);
  const structures = new Set([...layouts, ...observed].map(l => l.structure)).add(palaceLayout.structure);
  const external = [
    'minecraft:chests/simple_dungeon', 'minecraft:chests/abandoned_mineshaft',
    'minecraft:chests/desert_pyramid', 'minecraft:chests/stronghold_library',
    'minecraft:chests/nether_bridge', 'minecraft:chests/bastion_treasure',
    'minecraft:chests/end_city_treasure',
    'lostcities:chests/lostcitychest', 'lostcities:chests/raildungeonchest',
  ];
  return { buildings, external, structures: [...structures].sort() };
}

// —— 枚举：出现在六建筑 + 外部箱的物品，及其所属表 ——
function enumerateItems(tables, ids) {
  const seen = new Map(); // item -> Set(table)
  for (const id of ids) {
    if (!tables.has(id)) continue;
    const r = analyzeTable(tables, id);
    if (!r.complete) continue;
    for (const item of r.items.keys()) {
      if (!seen.has(item)) seen.set(item, new Set());
      seen.get(item).add(id);
    }
  }
  return seen;
}

// —— 两步可达：物品经 ≤2 次加工是否到达目标材料 ——
function reach(graph, item, depth, maxDepth = 2) {
  const out = [];
  const seen = new Set();
  function walk(node, d, trail) {
    if (seen.has(node) || d > maxDepth) return;
    seen.add(node);
    for (const e of graph.get(node) ?? []) {
      const next = trail.concat({ from: node, ...e });
      if (TARGETS.has(e.output)) out.push(next);
      if (d < maxDepth) walk(e.output, d + 1, next);
    }
  }
  walk(item, 1, []);
  return out;
}

// —— 可逆储存判定：9↔1 或 1↔9 的块/粒压缩 ——
const REVERSIBLE_PAIRS = new Set([
  'minecraft:gold_nugget', 'minecraft:gold_ingot', 'minecraft:gold_block',
  'minecraft:iron_nugget', 'minecraft:iron_ingot', 'minecraft:iron_block',
  'minecraft:diamond', 'minecraft:diamond_block',
  'minecraft:emerald', 'minecraft:emerald_block',
  'minecraft:coal', 'minecraft:coal_block',
  'minecraft:copper_ingot', 'minecraft:copper_block',
  'minecraft:netherite_ingot', 'minecraft:netherite_block',
  'minecraft:redstone', 'minecraft:redstone_block',
  'minecraft:lapis_lazuli', 'minecraft:lapis_block',
]);
function isReversible(e) {
  return REVERSIBLE_PAIRS.has(e.output) && (e.kind === 'pressing' || e.kind === 'compacting' ||
    e.kind === 'smelting' || e.kind === 'blasting');
}
function routeClass(e) {
  if (e.extra?.length) return 'scarce-input';
  if (isReversible(e)) return 'reversible-storage';
  return 'new-supply';
}

function calculate() {
  const { tables, tags } = assembleTables();
  const graph = buildProcessGraph(tags);
  const scope = scopeTables();
  const ids = [...scope.buildings, ...scope.external];
  const items = enumerateItems(tables, ids);

  // 未计价项
  const unpriced = [...items.keys()].filter(id => !pricedIds.has(id)).sort();
  const missingTables = ids.filter(id => !tables.has(id)).sort();

  // 逐物品的加工路线（拆解/粉碎/压缩/熔炼一步可达 + 两步到目标）
  const findings = [];
  const routesToTarget = [];
  for (const [item, tablesSet] of items) {
    const direct = graph.get(item) ?? [];
    for (const e of direct) {
      const isTarget = TARGETS.has(e.output);
      const targetVal = TARGET_VALUES[e.output];
      const value = priceOf(e.output);
      const record = {
        item, itemPrice: priceOf(item) ?? null, budgetClass: budgetClass(item),
        kind: e.kind, recipe: e.recipe, output: e.output, count: e.count,
        chance: e.chance, extra: e.extra, switch: e.switch, appearsIn: [...tablesSet].sort(),
        buildings: [...new Set([...tablesSet].map(tableToStructure))].sort(),
        outputPrice: value ?? null, target: isTarget ? e.output : null,
        reversible: isReversible(e), routeClass: routeClass(e),
        // 影响分：确定产出按 count*value；概率产出按 count*value*chance
        impact: isTarget && targetVal != null ? e.count * targetVal * (e.chance ?? 1) : 0,
      };
      findings.push(record);
      if (isTarget) routesToTarget.push(record);
    }
    // 两步可达（仅记录终点为目标、且第一步输出非目标的情况）
    if (reach.length) {
      for (const trail of reach(graph, item, 1)) {
        if (trail.length < 2) continue; // 一步已在上方记录
        const last = trail[trail.length - 1];
        const mid = trail[0];
        if (TARGETS.has(mid.output)) continue;
        if (last.output === item) continue; // 自环（如粉↔锭可逆对），非新增供给
        routesToTarget.push({
          item, itemPrice: priceOf(item) ?? null, budgetClass: budgetClass(item),
          kind: 'two-step', recipe: trail.map(t => t.recipe).join(' -> '),
          output: last.output, count: last.count, chance: last.chance, extra: last.extra,
          switch: last.switch, appearsIn: [...tablesSet].sort(),
          buildings: [...new Set([...tablesSet].map(tableToStructure))].sort(),
          outputPrice: TARGET_VALUES[last.output] ?? null,
          target: last.output, reversible: false, routeClass: last.extra?.length ? 'scarce-input' : 'new-supply',
          impact: TARGET_VALUES[last.output] != null
            ? last.count * TARGET_VALUES[last.output] * (last.chance ?? 1) : 0,
          intermediates: trail.slice(0, -1).map(t => ({ item: t.output, kind: t.kind, recipe: t.recipe })),
        });
      }
    }
  }

  // 重复计价：物品与其加工产物同时出现在箱表且都计价
  const doubleCounted = [];
  const byItem = new Map(items);
  for (const f of findings) {
    if (f.chance < 1) continue; // 概率副产物不构成确定重复
    if (!pricedIds.has(f.item) || !pricedIds.has(f.output)) continue;
    if (byItem.has(f.output) && byItem.get(f.item) && hasCommon(byItem.get(f.item), byItem.get(f.output))) {
      doubleCounted.push({ item: f.item, product: f.output, kind: f.kind, recipe: f.recipe });
    }
  }

  // 循环转换：A -> B 且 B -> A（非可逆块/粒）。
  // dust ↔ ingot 经 damage_item(锤制) + smelting/blasting 的可逆对标记为 reversible。
  const circular = [];
  const isReversibleRoundtrip = (e, back) =>
    isReversible(e) || (e.kind === 'damage_item' && back.kind === 'smelting' || back.kind === 'blasting') ||
    (back.kind === 'damage_item' && e.kind === 'smelting' || e.kind === 'blasting');
  for (const [a, list] of graph) {
    for (const e of list) {
      if (e.chance < 1) continue;
      const back = graph.get(e.output) ?? [];
      const ret = back.find(b => b.output === a && b.chance === 1);
      if (ret && !isReversible(e)) {
        circular.push({ a, b: e.output, viaA: e.recipe, viaB: ret.recipe,
          reversible: isReversibleRoundtrip(e, ret) });
      }
    }
  }

  // 未计价输入（出现在箱表、可加工、且加工产物已计价）
  const unpricedInputs = unpriced.filter(id => (graph.get(id) ?? []).some(e =>
    pricedIds.has(e.output) || TARGETS.has(e.output)));

  // 只保留值得复核的发现：到达目标的路线 / 概率副产物。
  const notableFindings = findings.filter(f => f.target || f.chance < 1);
  const routesToTargetSorted = routesToTarget.sort((a, b) => (b.impact - a.impact) ||
    (a.item < b.item ? -1 : 1));
  return {
    schema: 1, baseline: BASELINE, mode: 'offline-audit',
    scope: {
      structures: scope.structures,
      buildingTables: scope.buildings.size,
      externalTables: scope.external.length,
      missingTables,
      distinctLootItems: items.size,
    },
    tags: { empty: tags.empty(), malformed: tags.malformed(), resolved: tags.names().length },
    dictionary: { priced: pricedIds.size, unpriced, unpricedInputs },
    targets: [...TARGETS].sort(),
    findings: notableFindings,
    routesToTarget: routesToTargetSorted,
    doubleCounted,
    circular,
  };
}

function hasCommon(a, b) {
  for (const x of a) if (b.has(x)) return true;
  return false;
}

function encode(result) {
  return JSON.stringify(result, null, 2) + '\n';
}

if (require.main === module) {
  const args = process.argv.slice(2);
  assert(!args.length || (args.length === 1 && args[0] === '--write'), 'Usage: node audit.cjs [--write]');
  const out = calculate();
  const file = path.join(__dirname, 'results.json');
  if (args.length) fs.writeFileSync(file, encode(out));
  else {
    assert(fs.existsSync(file), 'results.json missing; run with --write first');
    // JSON.stringify 会丢弃 undefined 字段，比较前对内存结果做一次 JSON 往返，
    // 避免 switch:undefined 等可选字段造成假差异。
    assert.deepEqual(JSON.parse(fs.readFileSync(file)), JSON.parse(JSON.stringify(out)), 'Outdated results.json');
  }
  console.log('structures:', out.scope.structures.join(', '));
  console.log('distinct loot items:', out.scope.distinctLootItems);
  console.log('priced dictionary:', out.dictionary.priced);
  console.log('unpriced items:', out.dictionary.unpriced.join(', ') || '(none)');
  console.log('unpriced processable inputs:', out.dictionary.unpricedInputs.join(', ') || '(none)');
  console.log('routes to target:', out.routesToTarget.length);
  console.log('double counted:', out.doubleCounted.length, '| circular:', out.circular.length, '| empty tags:', out.tags.empty.length);
}
module.exports = { calculate, loadTags, assembleTables, buildProcessGraph, priceOf, budgetClass, TARGETS, TARGET_VALUES };
