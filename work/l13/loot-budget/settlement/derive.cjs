'use strict';
// Compile immutable v1 rates for newly opted-in buildings. Never read Node scripts at game runtime.
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {inputs}=require('../stages.cjs');
const {policy,measure,odds}=require('../budget.cjs');
const {category}=require('../large/allocate.cjs');
const {pricing}=require('../large/pricing.cjs');
const {encode}=require('../analyze.cjs');
const allocation=require('../large/policy.json'), quality=require('../quality/policy.json');
const layouts=[...require('../../loot-valuation/building/layouts.json')
    .filter(l=>l.structure==='dungeons_arise:bandit_towers'),require('../palace.json')];
const target=path.resolve(__dirname,'../../bridge/src/main/resources/b4/settlement-v1.json');
function derive() {
  const prices=pricing(), sources=inputs().map(t=>measure(t,prices.economic));
  const roots=[...new Set(layouts.flatMap(x=>Object.keys(x.tables)))].sort();
  assert.equal(roots.length,14);
  const ids=new Set([...policy.growth,...Object.keys(policy.convertibleSources)]);
  const tables={};
  for(const root of roots) {
    const alternatives=sources.map(get=>get(root));
    for(const row of alternatives)for(const id of row.items.keys())ids.add(id);
    const hit=Object.fromEntries(odds.map(k=>[k,Math.max(...alternatives.map(r=>r.hit[k]))]));
    tables[root]={priority:allocation.priorityTables.includes(root),hit};
  }
  const items={};
  for(const id of [...ids].sort()) {
    const group=category(id,prices);
    if(group==='other' && id!=='minecraft:chainmail_chestplate')continue;
    const value=prices.economic(id),wear=prices.replacement(id);
    const salvage=prices.recovered.get(id)?.materials['minecraft:diamond']??0;
    assert([value,wear].every(n=>n>0 && Number.isSafeInteger(n*36)),id);
    assert(value>=wear && Number.isInteger(salvage) && salvage>=0,id);
    items[id]={group,cost:value*36,wear:wear*36,salvage};
  }
  assert(items['minecraft:book'] && items['minecraft:diamond'] && !items['minecraft:map']);
  const {pieces,looseDiamondUnits,diamondWithSalvage}=allocation;
  const {bookLimit,maxConversion,affixPremium}=quality;
  return {version:1,scale:36,tables,items,ceilings:policy.anyHitCeiling,pieces,
    looseDiamondUnits,diamondWithSalvage,bookLimit,maxConversion,affixPremium};
}
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const result=derive();
  if(args.length) {
    fs.mkdirSync(path.dirname(target),{recursive:true});
    fs.writeFileSync(target,encode(result));
  } else assert.deepEqual(result,JSON.parse(fs.readFileSync(target)));
  console.log(Object.keys(result.items).length,'rates and',Object.keys(result.tables).length,'tables');
}
module.exports={derive,target};
