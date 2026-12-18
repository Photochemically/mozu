'use strict';
// Apply rule matching to the outermost query only. No simulation of stack conversion,
// player state, first-open marks or available inventory slots.
const assert=require('node:assert/strict');
const {openJar}=require('../loot-valuation/sources.cjs');
const {dimMatches,firstMatch,parseRule,clamp}=require('../loot-injection-review/audit-loot-injection.cjs');
const apo=require('../loot-injection-review/loot-injection-review.json');
const el=require('../enigmatic-loot-review/enigmatic-loot-review.json').specialLootModifierBehavior;
const config=apo.bytecode.defaultLists;
const dimensions={overworld:'minecraft:overworld',nether:'minecraft:the_nether',end:'minecraft:the_end'};

function candidateSummary() {
  const jar=openJar('Apotheosis-');
  assert.equal(jar.sha256,apo.sha256.apotheosis);
  const definitions=folder=>jar.names.filter(n=>n.startsWith('data/apotheosis/'+folder+'/') && n.endsWith('.json'))
    .map(n=>JSON.parse(jar.read(n).toString()));
  const gear=definitions('affix_loot_entries'),gems=definitions('gems');
  assert.equal(gear.length,apo.affixEntries.total);
  assert.equal(gems.length,apo.gems.total);
  const ids=[...Object.values(dimensions),'lostcities:lostcity','dimdoors:dungeon_pockets'];
  return Object.fromEntries(ids.map(dim=>{
    function count(rows){return rows.filter(r=>r.weight>0 && dimMatches(r.dimensions,dim)).length;}
    return [dim,{equipment:count(gear),gems:count(gems),
      conversionClamp:clamp(config['Affix Convert Rarities'],dim),
      gemClamp:clamp(config['Gem Dimensional Rarities'],dim)}];
  }));
}
function context(sample) {
  if(sample.role==='base'||sample.role==='bonus')return {scope:'component_only'};
  const id=sample.table;
  const threshold=key=>firstMatch(config[key].map(parseRule),id)?.chance??null;
  assert(!el.suspiciousTables.includes(id));
  return {scope:'root',host:sample.dimension==='host'?'profile_dependent':dimensions[sample.dimension],
    conversionPerEligibleStack:threshold('Affix Convert Loot Rules'),
    extraEquipmentRequest:threshold('Affix Item Loot Rules'),
    gemRequest:threshold('Gem Loot Rules'),
    elVanillaChestPrefix:id.startsWith('minecraft:chests/'),
    elEndCityFirstFlag:id==='minecraft:chests/end_city_treasure',
    elArchaeologyReplacement:false};
}
module.exports={context,candidateSummary};
