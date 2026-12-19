'use strict';
// Offline counterfactual. Actual vanilla fill never trims ordinary equipment or reopens a site.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {tableLoader}=require('../../loot-valuation/sources.cjs');
const {inputs}=require('../stages.cjs');
const {encode}=require('../analyze.cjs');
const {measure}=require('../budget.cjs');
const {pricing}=require('../large/pricing.cjs');
const {distribute}=require('../large/allocate.cjs');
const {random,sampler}=require('../large/draw.cjs');
const {describe}=require('../quality/model.cjs');
const {replay}=require('../quality/analyze.cjs');
const {threshold}=require('../../loot-gem-review/audit.cjs');
const gem=require('../../loot-gem-review/results.json');
const profile=require('./pilot-pack/data/expedition_bridge/expedition_tech/gems.json');
const layouts=[...require('../../loot-valuation/building/layouts.json')
  .filter(l=>l.structure==='dungeons_arise:bandit_towers'),require('../palace.json')];
const round=x=>+x.toFixed(5);
const tiers=gem.valuation.rows.map(r=>({value:r.proposedValue,p:gem.distributionLuck0[r.rarity]}));
const chances=new Map();
function offer(sites,seed) {
  const rng=random(seed,'apoGem');
  return sites.map(({table})=>{
    if(!chances.has(table))chances.set(table,threshold(table));
    const limit=chances.get(table);
    assert.equal(limit,0.2);
    if(rng()>limit)return -1;
    let u=rng();
    for(let i=0;i<tiers.length;i++)if((u-=tiers[i].p)<0)return i;
    throw Error('Unknown rarity');
  });
}
function settle(offers,tier,cap) {
  assert(Number.isInteger(tier)&&tier>=1&&tier<=5&&cap>=0);
  const out={raw:0,overTier:0,overBudget:0,kept:0,paid:0};
  for(const rank of offers) {
    if(rank===-1)continue;
    assert(Number.isInteger(rank)&&rank>=0&&rank<tiers.length);
    const price=tiers[rank].value;
    out.raw+=price;
    if(rank>=tier)out.overTier++;
    else if(out.paid+price>cap)out.overBudget++;
    else {out.kept++;out.paid+=price;}
  }
  return out;
}

function run(count=128) {
  assert(Number.isInteger(count)&&count>0&&count<=1024);
  assert(profile.schema===1 && Number.isInteger(profile.share_percent) && profile.share_percent>=10 && profile.share_percent<=25);
  const prices=pricing(), raw=tableLoader(), scenarios=[];
  for(const map of inputs()) {
    const get=measure(map,prices.economic), draw=sampler(map,describe(raw)), buildings={};
    for(const layout of layouts) {
      const rows=Array.from({length:5},()=>({}));
      replay(layout,prices,get,draw,count,({seed,sites,tier,adjusted,budget,retained})=>{
        const allowance=Math.floor(budget.cap*profile.share_percent/100);
        const data=settle(offer(sites,seed),tier,allowance);
        assert.equal(budget.charged,0);
        assert.equal(budget.units,budget.cap*36);
        // Replay the same underlying items and gates. Never subtract the entire reserve or a mean.
        const other=distribute(adjusted,{...budget,units:budget.units-data.paid*36});
        const combined=other.spent+data.paid;
        assert(combined<=budget.cap+1e-8 && data.paid<=allowance);
        const row=rows[tier-1];
        for(const [k,v] of Object.entries({...data,cap:budget.cap,allowance,
              priorPlusRaw:retained.spent+data.raw,priorPlusPaid:retained.spent+data.paid,combined,
              emptied:other.filled.filter((ok,j)=>!ok && adjusted.rows[j].stacks.length).length}))
          row[k]=(row[k]||0)+v/count;
      });
      (buildings[layout.structure]??=[]).push(rows);
    }
    const ranges={};
    for(const [name,all] of Object.entries(buildings))ranges[name]=all[0].map((row,i)=>
      Object.fromEntries(Object.keys(row).map(k=>{
        const a=all.map(r=>r[i][k]);
        return [k,[round(Math.min(...a)),round(Math.max(...a))]];
      })));
    scenarios.push(ranges);
  }
  return {schema:1,mode:'offline-full-eligible',count,layouts:layouts.length,sharePercent:profile.share_percent,
    required:scenarios[0],optional:scenarios[1]};
}
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const data=run(),file=path.join(__dirname,'results.json');
  if(args.length)fs.writeFileSync(file,encode(data));
  else assert.deepEqual(data,JSON.parse(fs.readFileSync(file)));
  console.log(data.layouts*data.count*2,'building samples; five tiers each');
}
module.exports={run,settle};
