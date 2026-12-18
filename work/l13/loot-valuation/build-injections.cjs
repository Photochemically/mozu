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

// Use the audited control flow, including the two branches shadowed by earlier matches.
const assert = require('node:assert/strict');
const sg = require('../silent-gear-review/silent-gear-review.json');
const groups = el.dungeonLootInjection.targetTablesByGroup;
const branches = el.verification.branchChecks;
function build() {
  const tables = {};
  const allTargets = new Set(Object.values(groups).flat());
  const jar = openJar('EnigmaticLegacy-');
  assert.equal(jar.sha256, el.sha256.enigmaticlegacy);
  const spells = [
    ['getMergedAir$EarthenDungeons','mergedAirEarthen'], ['getMergedEnder$EarthenDungeons','mergedEnderEarthen'],
    ['getAirDungeons','air'], ['getEarthenDungeons','earthen'], ['getNetherDungeons','nether'],
    ['getWaterDungeons','water'], ['getEnderDungeons','ender']
  ];
  const uncertain = {};
  for (const table of [...allTargets].sort()) {
    const inGroup = name => groups[name].includes(table);
    const tags = new Set();
    if (inGroup('getWaterDungeons')) tags.add('waterDungeons');
    if (table === 'minecraft:chests/pillager_outpost') tags.add('pillager_outpost');
    if (inGroup('getBastionChests')) tags.add('bastionChests');
    const pools = [];
    const append = (name, pool) => pools.push({...elPoolToEngine(pool,tags), source:'enigmaticlegacy', name});
    const spell = spells.find(([name]) => inGroup(name));
    if (spell) append('spellstones', pc.spellstones[spell[1]]);
    const region = inGroup('getOverworldDungeons') ? 'overworld' : inGroup('getNetherDungeons') ? 'nether' :
      table === branches.end ? 'end' : null;
    if (region) {
      if (table === branches.scrollInsteadOfEpic) append('darkest_scroll', pc.darkestScroll);
      else append('epic', pc.epic[region]);
      // Reference equality for shipwreck_supply cannot be inferred from the JSON ID.
      if (table === branches.literatureReferenceEquality) {
        uncertain[table] = {reason:'reference equality', omitted:'overworldLiterature'};
      } else append(region+'Literature', pc.literature[region]);
    }
    if (inGroup('getLibraries')) {
      append('el_special', pc.libraries.elSpecial);
      append('literature', pc.libraries.literature);
    }
    if (branches.trident.includes(table)) append('el_special', pc.underwaterElSpecial);
    assert(pools.length, table);
    tables[table] = {pools, source:'enigmaticlegacy'};
  }
  assert(groups.getOverworldDungeons.includes(branches.shadowedPyramid));
  const gear = openJar('silent-gear-');
  assert.equal(gear.sha256, sg.sha256.silentgear);
  for (const id of sg.injectTargets.filter(t=>t.startsWith('minecraft:chests/'))) {
    const json = JSON.parse(gear.read('data/silentgear/loot_tables/inject/'+id.replace(':','/')+'.json'));
    assert.equal(json.type, 'minecraft:chest');
    const target = tables[id] ??= {pools:[],source:'silentgear'};
    if (target.pools.length) target.source='enigmaticlegacy+silentgear';
    target.pools.push(...json.pools.map(pool=>({...pool,source:'silentgear'})));
  }
  return {schema:2, sources:{silentgear:gear.sha256, enigmaticlegacy:jar.sha256}, uncertain, tables};
}

if (require.main === module) {
  const result = build();
  fs.writeFileSync(OUTPUT, JSON.stringify(result, null, 2) + '\n');
  console.log(`Wrote ${OUTPUT}: ${Object.keys(result.tables).length} injected tables`);
}
module.exports = { build };
