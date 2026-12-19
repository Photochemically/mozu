'use strict';
// These are pressure tests on original entries, never inferred tooltip stats.
const assert=require('node:assert/strict');
const policy=require('./policy.json');
const {stateFor}=require('../../loot-gear-review/audit.cjs');
const gear=require('../../loot-gear-review/results.json');
const injection=require('../../loot-injection-review/loot-injection-review.json');
const {equipmentHint}=require('../../loot-injection-review/audit-loot-injection.cjs');
const {rarity}=require('../../apo-tower-review/apo-tower-review.json');
const levels=rarity.rows.filter(r=>r.weight>0).sort((a,b)=>a.ordinal-b.ordinal);
const eligible=new Set(gear.structures.flatMap(s=>s.tables.flatMap(t=>t.gear.map(r=>r.item))));
const book='minecraft:book';
const overrides=Object.fromEntries(injection.bytecode.defaultLists['Equipment Type Overrides'].map(s=>s.split('|')));
const native=gear.apotheosis.conversionPerEligibleStack;
assert.equal(policy.mode,'offline-proposal');
assert.equal(injection.conversionClamp,null);
assert.equal(gear.apotheosis.pocketEquipmentCandidates,0);
assert.deepEqual(levels.map(r=>r.id),Object.keys(policy.affixPremium));
assert.equal(levels.reduce((a,b)=>a+b.weight,0),rarity.totalWeight);
assert.equal(eligible.size,32);
for(const arr of [policy.maxEnchantRequest,policy.conversionThreshold,policy.bookLimit,Object.values(policy.affixPremium)]) {
  assert(arr.length===5 && arr.every((n,i)=>Number.isFinite(n) && n>=0 && (!i||n>=arr[i-1])));
}
assert(policy.conversionThreshold[4]<=native);
assert.deepEqual(policy.maxConversion,[null,'common','rare','epic','mythic']);

function describe(raw) {
  return (e,id,index,pool)=>{
    // choices() normalizes weight and adds a computed chance. Restore the
    // actual entry fields for the existing conditional-metadata verifier.
    if(!eligible.has(e.name) && e.name!==book) {
      assert(!equipmentHint(e.name,overrides) &&
        !(e.functions||[]).some(f=>f.function.includes('enchant')) &&
        !e.flags?.includes('enchant'),'Review new equipment '+e.name);
      return null;
    }
    const row={...e};
    delete row.chance;
    if(row.flags?.includes('conditional_enchantment')) {
      assert.equal(row.weight,1);
      delete row.weight;
    }
    const {enchant}=stateFor(row,raw,id,index,pool);
    if(!enchant && e.name===book)return null;
    const functions=e.functions||[];
    const count=functions.findIndex(f=>f.function==='minecraft:set_count');
    const convert=functions.findIndex(f=>f.function==='minecraft:enchant_with_levels');
    const reset=e.name===book && count>=0 && count<convert;
    if(reset)assert(enchant.chance===1 && functions.length===2);
    return {enchant,reset,eligible:equipmentHint(e.name,overrides)};
  };
}

function selectRarity(p) {
  assert(Number.isFinite(p) && p>=0 && p<1);
  let cumulative=0;
  for(const r of levels) {
    cumulative+=r.weight;
    if(p<cumulative/rarity.totalWeight)return r.id;
  }
  throw Error('Unreachable rarity');
}

// Use separate draws from the raw loot PRNG. One decision per awarded stack,
// including a single enchantment request if a later set_count duplicates a book.
function annotate(stack,rng) {
  const {meta}=stack;
  if(!meta)return stack;
  let enchant=null;
  const req=meta.enchant;
  if(req && rng()<req.chance) {
    if(req.type==='enchant_randomly') {
      assert(stack.id===book && req.choices==null && stack.count===1);
      enchant={random:true};
    } else {
      assert.equal(req.type,'enchant_with_levels');
      const [lo,hi]=req.levels;
      enchant={level:lo+Math.floor(rng()*(hi-lo+1)),treasure:req.treasureAllowed};
    }
  }
  const roll=meta.eligible?rng():null;
  const affix=roll!=null && roll<native?selectRarity(rng()):null;
  assert(stack.id===book || stack.count===1,'Unexpected equipment stack');
  return {id:stack.id,count:meta.reset?1:stack.count,state:{enchant,roll,affix}};
}

function quote(stack,tier,prices,constrain=true) {
  assert(Number.isInteger(tier)&&tier>=1&&tier<=5);
  if(!stack.state)return null;
  const i=tier-1;
  const {enchant,roll,affix}=stack.state;
  let request=null,bonus=0;
  if(enchant?.random) {
    if(!constrain || tier>=policy.randomBookFromTier) {
      request='random';
      bonus=policy.randomBookPremium;
    }
  } else if(enchant) {
    const level=constrain?Math.min(enchant.level,policy.maxEnchantRequest[i]):enchant.level;
    const treasure=enchant.treasure && (!constrain || tier>=policy.treasureFromTier);
    request={level,treasure};
    const band=policy.enchantBands.find(([max])=>level<=max);
    assert(band,'Unpriced enchantment request');
    bonus=band[1]+(treasure?policy.treasureExtra:0);
  }
  let quality=affix;
  if(affix) {
    assert(Object.hasOwn(policy.affixPremium,affix) && Number.isFinite(roll) && roll>=0 && roll<native);
    const rank=id=>levels.findIndex(r=>r.id===id);
    // Suppress only the conversion. Do not reroll it or pile the overflow into a lower rarity.
    if(constrain && (roll>=policy.conversionThreshold[i] || rank(affix)>rank(policy.maxConversion[i])))quality=null;
  }
  const affixBonus=quality?policy.affixPremium[quality]:0;
  const base=prices.economic(stack.id),wear=prices.replacement(stack.id);
  assert(base>=wear && wear>0,'Missing equipment price '+stack.id);
  // Compare exclusive uses. In particular, an expensive salvage option may
  // already cover the entire proxy value of an enchanted item.
  const unit=Math.max(base,wear+bonus+affixBonus);
  return {request,quality,unit,extra:unit-base};
}
module.exports={describe,selectRarity,annotate,quote,policy};
