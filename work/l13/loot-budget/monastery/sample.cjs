'use strict';
// Reproduce the same 128 native draws as large/analyze.cjs. Only managed charges reach Java tests.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {pricing}=require('../large/pricing.cjs');
const {category}=require('../large/allocate.cjs');
const {random,sampler}=require('../large/draw.cjs');
const {inputs}=require('../stages.cjs');
const {measure,policy}=require('../budget.cjs');
const {sizeOf}=require('../analyze.cjs');
const {layouts}=require('../../loot-valuation/building/observed.json');
const root=path.join(__dirname,'pilot-pack/data/expedition_bridge/expedition_tech');
const pack=JSON.parse(fs.readFileSync(path.join(root,'monastery.json'),'utf8'));
const old=require('../../tech-loot/pilot-pack/data/expedition_bridge/expedition_tech/pilot.json');
const target='dungeons_arise:monastery';
const map='dungeons_arise:chests/monastery/monastery_map';
function generate() {
  const matches=layouts.filter(l=>l.structure===target);
  assert.equal(matches.length,1);
  const counts=matches[0].tables,ids=Object.keys(counts).sort();
  assert.equal(sizeOf(target),'M');
  const caps=policy.mainChestUpper.slice(2).map(n=>36*n*policy.sizeUnits.M);
  const prices=pricing(),bonus={},legacy={};
  for(const tier of old.tiers.slice(2))for(const {item} of tier) {
    legacy[item]=36*prices.economic(item);
    assert(Number.isSafeInteger(legacy[item]) && legacy[item]>0,item);
  }
  for(const tier of Object.values(pack.tiers))for(const id of [...Object.keys(tier.ordinary),...Object.keys(tier.premium)]) {
    bonus[id]=36*prices.economic(id);
    assert(Number.isSafeInteger(bonus[id]) && bonus[id]>0,id);
  }
  const groupKey=JSON.stringify(ids.map(k=>[k,counts[k]]));
  const fixtures=inputs().map(tables=>{
    const draw=sampler(tables),get=measure(tables,prices.economic),charges={},refs=[];
    for(const table of ids) {
      for(const id of get(table).items.keys()) {
        const cost=category(id,prices)==='other'?0:36*prices.economic(id);
        assert(Number.isSafeInteger(cost) && cost>=0,id);
        if(table!==map)charges[id]=cost;
      }
      for(let i=0;i<counts[table];i++)refs.push({table,run:draw(table)});
    }
    const samples=Array.from({length:128},(_,i)=>{
      const rng=random(groupKey+'@'+i,'base');
      return refs.map(({run})=>run(rng).reduce((sum,{id,count})=>{
        const value=category(id,prices)==='other'?0:36*prices.economic(id);
        assert(Number.isSafeInteger(value) && value>=0,id);
        return sum+value*count;
      },0));
    });
    return {caps,bonus,legacy,charges,sites:refs.map(r=>r.table),samples};
  });
  assert.equal(fixtures.length,2);
  assert.deepEqual(fixtures[0],fixtures[1],'Separate the optional-tag scenario before accepting different charges');
  return fixtures[0];
}
if(require.main===module) {
  const file=path.join(__dirname,'sample.json');
  const result=generate();
  if(process.argv.length===3 && process.argv[2]==='--write') {
    const {samples,...header}=result;
    fs.writeFileSync(file,JSON.stringify(header,null,2).slice(0,-2)+',\n  "samples": [\n    '+
      samples.map(s=>JSON.stringify(s)).join(',\n    ')+'\n  ]\n}\n');
  } else assert.deepEqual(result,JSON.parse(fs.readFileSync(file,'utf8')));
  console.log('Monastery: both tag scenarios agree on',result.samples.length,'sets of draws,',
    Object.keys(result.charges).length,'native IDs and',Object.keys(result.bonus).length,'materials');
}
