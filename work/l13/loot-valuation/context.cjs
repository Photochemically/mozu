'use strict';
// Separate conditional effects from expected counts of loot-table entries.
const assert = require('node:assert/strict');
const path = require('node:path'), fs = require('node:fs');
const apo = require('../loot-injection-review/loot-injection-review.json');
const pilot = require('../tech-loot/pilot-pack/data/expedition_bridge/expedition_tech/pilot.json');
const values = require('./values.json').items;

function threshold(key, id) {
  const [ns, name] = id.split(':');
  for (const rule of apo.bytecode.defaultLists[key]) {
    const [filter, value] = rule.split('|');
    const parts = filter.split(':');
    if (parts.length === 2 && parts[0] !== ns) continue;
    if (new RegExp('^(?:'+parts.at(-1)+')$').test(name)) return Number(value);
  }
  return null;
}
function context(sample) {
  const id = sample.table;
  // Actual root for city rewards is a wrapper, never use the bonus child ID for GLMs.
  if (sample.kind === 'kubejs') return {scope:'bonus_only', rootModifiers:'not modeled: wrapper-dependent'};
  const vanilla = id.startsWith('minecraft:chests/');
  const pocket = !sample.id.startsWith('vanilla_');
  return {
    scope:'table_before_modifiers', dimension:pocket ? apo.dimension : 'vanilla_comparison',
    apotheosisThresholds:{
      conversionPerEligibleStack:threshold('Affix Convert Loot Rules',id),
      equipmentRequest:threshold('Affix Item Loot Rules',id),
      gemRequest:threshold('Gem Loot Rules',id),
      pocketEquipmentCandidates:pocket ? apo.affixEntries.pocket : null,
      pocketGemCandidates:pocket ? apo.gems.pocket : null,
    },
    elPlayerChestPrefix:vanilla, elEndCityFirstFlag:id==='minecraft:chests/end_city_treasure',
    firstUnpack:pocket && !id.startsWith('dungeons_arise:') ? 'DD may unpack before player' : 'unknown'
  };
}

// Values for n signed draws, given n eligible sites. High-tier group disappears after the first hit.
function pilotScenarios(pilotSpec = pilot) {
  const java = fs.readFileSync(path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge/domain/TechSupplies.java'),'utf8');
  const floors = new Map([...java.matchAll(/Map.entry\("([^"]+)",(\d)\)/g)].map(m=>[m[1],Number(m[2])]));
  assert(java.includes('options.removeIf(o->FLOOR.get(o.item())>=4)'));
  assert.equal(pilotSpec.tiers.length,5);
  const tiers = pilotSpec.tiers.map((entries,i)=>{
    const low = {w:0,sum:0}, high = {w:0,sum:0};
    for (const {item,count,weight} of entries) {
      assert(floors.has(item) && floors.get(item)<=i+1 && values[item],item);
      assert(Number.isInteger(count) && count>0 && Number.isInteger(weight) && weight>0);
      const row = floors.get(item)>=4 ? high : low;
      row.w += weight;
      row.sum += weight*count*values[item].value;
    }
    assert(low.w>0);
    const cap = Math.max(...Object.values(pilotSpec.limits).map(a=>a[i]));
    return Array.from({length:cap}, (_,j)=>{
      const n = j+1, hit = 1-(low.w/(low.w+high.w))**n;
      const signedValue = (n-hit)*low.sum/low.w+(high.w ? hit*high.sum/high.w : 0);
      return {signed:n, highGroupChance:+hit.toFixed(8), expectedSignedValue:+signedValue.toFixed(6)};
    });
  });
  return {limits:pilotSpec.limits, tiers, includedInSampleTotals:false};
}
module.exports = {context,pilotScenarios};
