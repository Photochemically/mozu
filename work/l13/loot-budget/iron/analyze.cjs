'use strict';
// Offline paired replay. No reads from worlds, no writes to templates or game config.
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {inputs}=require('../stages.cjs');
const {measure,building}=require('../budget.cjs');
const {sizeOf,encode}=require('../analyze.cjs');
const {pricing}=require('../large/pricing.cjs');
const {sampler,random}=require('../large/draw.cjs');
const {prepare,distribute,treatment}=require('../large/allocate.cjs');
const {materials,policies,route,tally,settle}=require('./model.cjs');
const {sources}=require('./sources.cjs');
const palace=require('../palace.json');
const towers=require('../../loot-valuation/building/layouts.json')
  .filter(l=>l.structure==='dungeons_arise:bandit_towers');
const groups=[{layouts:towers,repaired:false},{layouts:towers,repaired:true},{layouts:[palace],repaired:false}];
const trials=128;
const round=n=>{assert(Number.isFinite(n));return +n.toFixed(6);};
const sum=v=>v.reduce((a,b)=>a+b,0);
function countsOf(layout,repaired) {
  const counts={...layout.tables};
  if(repaired)for(const [k,n] of Object.entries(layout.conditionalRepairs??{}))counts[k]=(counts[k]??0)+n;
  return counts;
}

function validateObservation(o) {
  assert.deepEqual(Object.keys(o).sort(),['opened','structure','tables','tier']);
  assert(Number.isInteger(o.tier) && o.tier>=1 && o.tier<=5);
  const allowed=new Set();
  for(const l of [...towers,palace])if(l.structure===o.structure)
    for(const k of Object.keys(countsOf(l,true)))allowed.add(k);
  assert(allowed.size);
  for(const field of [o.tables,o.opened]) {
    assert(field && typeof field==='object' && !Array.isArray(field));
    for(const [k,n] of Object.entries(field)) {
      assert(allowed.has(k) && Object.hasOwn(o.tables,k) && Number.isSafeInteger(n) &&
        n>0 && n<=o.tables[k],'Invalid observed table count');
    }
  }
  const total=sum(Object.values(o.tables));
  assert(total>0 && total<=512);
  return o;
}

function context() {
  const prices=pricing(),source=sources(prices),yields=materials(prices,source);
  const offers=policies(prices,source,yields);
  return {source,yields,offers,maps:inputs().map(tables=>({
    get:measure(tables,prices.economic),draw:sampler(tables)
  }))};
}

function accumulate(acc,sites,order,source,field,metrics={}) {
  const total=settle(sites,order,source);
  const whole=field?settle(sites,sites.keys(),source):total;
  const row={...metrics,...total};
  if(field)row.wholeSteel=whole.steel;
  else {
    row.quarterSteel=settle(sites,order.slice(0,Math.ceil(order.length/4)),source).steel;
    row.halfSteel=settle(sites,order.slice(0,Math.ceil(order.length/2)),source).steel;
    assert(row.quarterSteel<=row.halfSteel && row.halfSteel<=row.steel);
  }
  for(const [k,v] of Object.entries(row))acc[k]=(acc[k]??0)+v;
}

function replay(input,ctx,map,n=trials) {
  const {structure,tables,opened,tier}=input;
  const {offers,source,yields}=ctx;
  const ids=Object.keys(tables).sort(),size=sizeOf(structure);
  const refs=ids.flatMap(table=>Array.from({length:tables[table]},(_,i)=>({table,key:table+'#'+i,roll:map.draw(table)})));
  const seedKey=JSON.stringify(ids.map(k=>[k,tables[k]]));
  const buildingInput=building(map.get,tables);
  const budgets=(tier?[tier]:[1,2,3,4,5]).map(level=>treatment(buildingInput,
    {kind:'exploration',fresh:true,size,tier:level}));
  const modes={...offers,utilityFirst:offers.bucketReserve};
  const raw={},plans=Object.fromEntries(Object.keys(modes).map(k=>[k,budgets.map(()=>({}))]));
  const noBuckets=!Object.keys(tables).some(t=>map.get(t).items.has('minecraft:bucket'));
  if(noBuckets)for(const {items} of buildingInput.rows)for(const id of items.keys()) {
    assert.equal(offers.prior.economic(id),offers.bucketReserve.economic(id),'Unexpected repricing '+id);
  }
  let initiallyFilled=0;
  for(let i=0;i<n;i++) {
    const seed=seedKey+'@'+i,rng=random(seed,'base');
    const rolled=refs.map(({key,table,roll})=>({key,table,stacks:roll(rng)}));
    const base=prepare(rolled,offers.prior,seed);
    const order=route(base.rows,seed,opened);
    if(opened)assert.equal(order.length,sum(Object.values(opened)));
    initiallyFilled+=base.rows.filter(row=>row.stacks.length).length;
    accumulate(raw,tally(base,null,yields),order,source,opened);
    const samples=new Map([[offers.prior,base]]);
    for(const [name,prices] of Object.entries(modes)) {
      if(noBuckets && prices===offers.bucketReserve)continue;
      if(!samples.has(prices))samples.set(prices,prepare(rolled,prices,seed));
      const sample=samples.get(prices);
      for(const [j,budget] of budgets.entries()) {
        const r=distribute(sample,budget,true,name==='utilityFirst'?'minecraft:bucket':null);
        assert(r.spent<=budget.cap);
        const emptied=r.filled.filter((ok,s)=>!ok && sample.rows[s].stacks.length).length;
        const sites=tally(sample,r,yields);
        const anyBucket=Number(sites.some(s=>s.arc>0));
        accumulate(plans[name][j],sites,order,source,opened,{wholeSpent:r.spent,wholeEmptied:emptied,anyBucket});
      }
    }
  }
  if(noBuckets)plans.utilityFirst=plans.bucketReserve=plans.prior;
  const mean=row=>Object.fromEntries(Object.entries(row).map(([k,v])=>[k,round(v/n)]));
  return {sites:refs.length,raw:mean(raw),tiers:budgets.map(({index,cap},i)=>{
    const result={tier:index+1,cap};
    for(const [k,rows] of Object.entries(plans)) {
      const row=rows[i];
      result[k]={...mean(row),emptyFraction:initiallyFilled?round(row.wholeEmptied/initiallyFilled):0};
    }
    return result;
  })};
}

// A range compares the sample means of distinct layouts. It is not a probability distribution.
function summarize(group,ctx,map) {
  const {layouts,repaired}=group;
  const structure=layouts[0].structure;
  const runs=layouts.map(l=>replay({structure,tables:countsOf(l,repaired)},ctx,map));
  const span=values=>[Math.min(...values),Math.max(...values)];
  const range=rows=>Object.fromEntries(Object.keys(rows[0]).map(k=>[k,span(rows.map(r=>r[k]))]));
  return {structure,repaired,layouts:runs.length,sites:span(runs.map(r=>r.sites)),
    raw:range(runs.map(r=>r.raw)),tiers:runs[0].tiers.map(({tier,cap},i)=>{
      const result={tier,cap};
      for(const k of [...Object.keys(ctx.offers),'utilityFirst'])result[k]=range(runs.map(r=>r.tiers[i][k]));
      if(structure!==palace.structure) {
        assert.deepEqual(result.prior,result.bucketReserve);
        assert.deepEqual(result.prior,result.utilityFirst);
        delete result.bucketReserve;
        delete result.utilityFirst;
      }
      return result;
    })};
}

function calculate(ctx=context()) {
  const scenarios=ctx.maps.map((map,i)=>({includeOptional:Boolean(i),buildings:groups.map(g=>summarize(g,ctx,map))}));
  scenarios[1].buildings=scenarios[1].buildings.filter((r,i)=>
    JSON.stringify(r)!==JSON.stringify(scenarios[0].buildings[i]));
  const {fuels,cycles}=ctx.source;
  return {schema:1,mode:'offline-proposal',trials,fuels,cycles,scenarios};
}

function observed(o,ctx) {
  validateObservation(o);
  ctx??=context();
  return {mode:'conditional-replay',trials,opened:sum(Object.values(o.opened)),
    scenarios:ctx.maps.map((map,i)=>({includeOptional:Boolean(i),...replay(o,ctx,map)}))};
}
if(require.main===module) {
  const args=process.argv.slice(2);
  if(args.length===2 && args[0]==='--observed') {
    const data=fs.readFileSync(args[1],'utf8').replace(/^\uFEFF/,'');
    process.stdout.write(encode(observed(JSON.parse(data))));
  } else {
    assert(!args.length || (args.length===1 && args[0]==='--write'));
    const report=calculate();
    const file=path.join(__dirname,'results.json');
    if(args.length)fs.writeFileSync(file,encode(report));
    else assert.deepEqual(report,JSON.parse(fs.readFileSync(file)));
    for(const s of report.scenarios)for(const b of s.buildings)
      console.log(s.includeOptional,b.structure,b.repaired,b.raw.steel,b.tiers.map(t=>t.prior.steel));
  }
}
module.exports={calculate,context,observed,validateObservation,countsOf};
