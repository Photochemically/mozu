'use strict';
// 生成 injections.json：把 Silent Gear 注入表与 Enigmatic Legacy 注入池编码为
// “目标表 → 追加池”的可复算清单。只读锁定 JAR 与既有审查证据，不写实例。
// 注入映射依据 silent-gear-review / enigmatic-loot-review 的 REPORT 与证据 JSON。
const fs = require('node:fs'), path = require('node:path');
const { openJar } = require('./sources.cjs');
const el = require('../enigmatic-loot-review/enigmatic-loot-review.json');

const OUTPUT = path.join(__dirname, 'injections.json');
const pc = el.dungeonLootInjection.poolCatalog;

// —— EL 池目录 → 引擎池（rolls:[min,max] 负下限语义由引擎处理）——
function elEntryToEngine(e, tags) {
  if (e.except && e.except.some(t => tags.has(t))) return null;
  if (e.only && !tags.has(e.only)) return null;
  const out = { type: 'minecraft:item', name: e.item, weight: e.weight ?? 1 };
  const flags = [];
  if (e.count) out.functions = [{ function: 'minecraft:set_count', count: { min: e.count[0], max: e.count[1] } }];
  if (e.enchant) flags.push('enchant');
  if (e.damage) flags.push('damage');
  if (e.potion) flags.push('potion');
  if (e.revelation) flags.push('revelation');
  if (flags.length) out.flags = flags;
  return out;
}
function elPoolToEngine(pool, tags) {
  return {
    rolls: { min: pool.rolls[0], max: pool.rolls[1] },
    entries: pool.entries.map(e => elEntryToEngine(e, tags)).filter(Boolean),
  };
}

// 目标表的“组标签”，用于 epic 条目 except/only 过滤。
function tagsFor(table) {
  const t = new Set();
  const id = table.slice('minecraft:chests/'.length);
  if (['underwater_ruin_big', 'underwater_ruin_small'].includes(id)) t.add('waterDungeons');
  if (id === 'pillager_outpost') t.add('pillager_outpost');
  if (['bastion_treasure', 'bastion_other', 'bastion_bridge', 'bastion_hoglin_stable'].includes(id)) t.add('bastionChests');
  return t;
}

// 各池适用表清单（由 REPORT 的 targetTablesByGroup 与分支整理）。
const G = {
  spellstones: {
    mergedAirEarthen: ['desert_pyramid', 'jungle_temple'],
    mergedEnderEarthen: ['stronghold_corridor', 'stronghold_crossing'],
    air: ['village/village_temple'],
    earthen: ['simple_dungeon', 'abandoned_mineshaft', 'village/village_armorer'],
    nether: ['nether_bridge', 'bastion_treasure', 'bastion_other', 'bastion_bridge', 'bastion_hoglin_stable', 'ruined_portal'],
    water: ['underwater_ruin_big', 'underwater_ruin_small', 'shipwreck_treasure', 'buried_treasure'],
    ender: ['end_city_treasure'],
  },
  epic: {
    overworld: ['simple_dungeon', 'abandoned_mineshaft', 'stronghold_crossing', 'stronghold_corridor', 'desert_pyramid', 'jungle_temple', 'igloo_chest', 'woodland_mansion', 'underwater_ruin_small', 'underwater_ruin_big', 'shipwreck_supply', 'pillager_outpost'],
    nether: ['nether_bridge', 'bastion_treasure', 'bastion_other', 'bastion_bridge', 'bastion_hoglin_stable', 'ruined_portal'],
    end: ['end_city_treasure'],
  },
  literature: {
    overworld: ['simple_dungeon', 'abandoned_mineshaft', 'stronghold_crossing', 'stronghold_corridor', 'desert_pyramid', 'jungle_temple', 'igloo_chest', 'woodland_mansion', 'underwater_ruin_small', 'underwater_ruin_big', 'shipwreck_supply', 'pillager_outpost'],
    nether: ['nether_bridge', 'bastion_treasure', 'bastion_other', 'bastion_bridge', 'bastion_hoglin_stable', 'ruined_portal'],
    end: ['end_city_treasure'],
  },
  special: {
    specialPyramidLoot: ['desert_pyramid'],
    darkestScroll: ['bastion_treasure'],
    underwaterElSpecial: ['underwater_ruin_big', 'underwater_ruin_small'],
    libraries: ['stronghold_library', 'shipwreck_map'],
  },
};

function build() {
  const allTargets = new Set();
  for (const list of Object.values(G.spellstones)) for (const t of list) allTargets.add('minecraft:chests/' + t);
  for (const list of Object.values(G.epic)) for (const t of list) allTargets.add('minecraft:chests/' + t);
  for (const list of Object.values(G.special)) for (const t of list) allTargets.add('minecraft:chests/' + t);

  const tables = {};
  for (const table of allTargets) {
    const tags = tagsFor(table);
    const rel = table.slice('minecraft:chests/'.length);
    const pools = [];
    for (const [pool, list] of Object.entries(G.spellstones)) if (list.includes(rel)) pools.push(elPoolToEngine(pc.spellstones[pool], tags));
    for (const [pool, list] of Object.entries(G.epic)) if (list.includes(rel)) pools.push(elPoolToEngine(pc.epic[pool], tags));
    for (const [pool, list] of Object.entries(G.literature)) if (list.includes(rel)) pools.push(elPoolToEngine(pc.literature[pool], tags));
    for (const [pool, list] of Object.entries(G.special)) {
      if (!list.includes(rel)) continue;
      if (pool === 'libraries') { pools.push(elPoolToEngine(pc.libraries.elSpecial, tags), elPoolToEngine(pc.libraries.literature, tags)); }
      else pools.push(elPoolToEngine(pc[pool], tags));
    }
    const flat = pools.filter(p => p.entries && p.entries.length);
    if (flat.length) tables[table] = { pools: flat, source: 'enigmaticlegacy' };
  }

  // SG 注入：读 5 张注入表，追加到目标原版表。
  const sg = openJar('silent-gear-');
  const sgTargets = ['nether_bridge', 'bastion_bridge', 'bastion_other', 'bastion_treasure', 'ruined_portal'];
  for (const t of sgTargets) {
    const json = JSON.parse(sg.read(`data/silentgear/loot_tables/inject/minecraft/chests/${t}.json`).toString());
    const table = 'minecraft:chests/' + t;
    tables[table] = tables[table] || { pools: [], source: 'enigmaticlegacy+silentgear' };
    tables[table].pools = (tables[table].pools || []).concat(json.pools || []);
    tables[table].source = 'enigmaticlegacy+silentgear';
  }

  return { schema: 1, sources: { silentgear: sg.sha256, enigmaticlegacy: el.sha256.enigmaticlegacy }, tables };
}

if (require.main === module) {
  const result = build();
  fs.writeFileSync(OUTPUT, JSON.stringify(result, null, 2) + '\n');
  console.log(`Wrote ${OUTPUT}: ${Object.keys(result.tables).length} injected tables`);
}
module.exports = { build };
