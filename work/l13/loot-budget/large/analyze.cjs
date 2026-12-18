'use strict';
// Compare alternative budgets with the same original draws. Never write to a save or to the official tables.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {inputs}=require('../stages.cjs');
const {measure,building,odds,anyHit,policy}=require('../budget.cjs');
const {sizeOf,encode,additional}=require('../analyze.cjs');
const {pricing}=require('./pricing.cjs');
const {sampler,random}=require('./draw.cjs');
const {category,treatment,prepare,distribute}=require('./allocate.cjs');
const {priorityTables,pieces,looseDiamondUnits,diamondWithSalvage}=require('./policy.json');
const palace=require('../palace.json');
const layouts=[...require('../../loot-valuation/building/observed.json').layouts,
  ...require('../../loot-valuation/building/layouts.json'),palace];
const prior=additional(require('../../loot-price-review/prices.json'));
const round=n=>{assert(Number.isFinite(n));return Number(n.toFixed(6));};
const span=(rows,fn)=>{const values=rows.map(fn);return [round(Math.min(...values)),round(Math.max(...values))];};
const sum=a=>a.reduce((x,y)=>x+y,0);
const samples=128;

function description(input,prices) {
  const points={other:0},pending={},delta={extra:0,gold:0,salvage:0};
  let old=0,wear=0;
  for(const row of input.rows)for(const [id,stat] of row.items) {
    const n=row.n*stat.expected;
    if(prices.economic(id)==null) {
      pending[id]=(pending[id]??0)+n;
      continue;
    }
    const k=category(id,prices);
    points[k]=(points[k]??0)+n*prices.economic(id);
    old+=n*(prior(id)??0);
    wear+=n*prices.replacement(id);
    delta.extra+=n*(prices.combined(id)-(prior(id)??0));
    delta.gold+=n*(prices.value(id)-prices.combined(id));
    delta.salvage+=n*(prices.economic(id)-prices.value(id));
  }
  const known=sum(Object.values(points));
  assert(Math.abs(old+sum(Object.values(delta))-known)<1e-7);
  return {points,pending,old,delta,known,wear,managed:known-points.other};
}

function palaceItems(get,prices) {
  const data={},byTable={};
  for(const [table,n] of Object.entries(palace.tables)) {
    const current=get(table);
    const summary=description(building(get,{[table]:n}),prices);
    byTable[table]={n,known:round(summary.known),managed:round(summary.managed),newPoints:round(summary.delta.extra)};
    for(const [id,r] of current.items) {
      if(prior(id)!=null || id==='silentgear:arrow')continue;
      assert(Object.hasOwn(prices.spec.items,id),id);
      const row=data[id]??={units:0,origins:[]};
      row.units+=n*r.expected;
      row.origins.push({table,n,perBox:round(r.atLeastOnce),expected:round(n*r.expected),flags:[...r.flags]});
    }
  }
  assert.deepEqual(Object.keys(data).sort(),Object.keys(prices.spec.items).sort());
  const whole=building(get,palace.tables);
  for(const [id,r] of Object.entries(data)) {
    const rows=whole.rows.map(row=>({n:row.n,hit:{id:row.items.get(id)?.atLeastOnce??0}}));
    r.any=round(anyHit(rows,'id'));
    r.points=round(r.units*prices.value(id));
    r.units=round(r.units);
  }
  return {data,byTable};
}

function simulate(counts,name,prices,get,draw,trials) {
  const size=sizeOf(name),input=building(get,counts);
  const analysis=description(input,prices);
  const ids=Object.keys(counts).sort();
  const refs=ids.flatMap(table=>Array.from({length:counts[table]},(_,i)=>({table,key:table+'#'+i,run:draw(table)})));
  const tiers=Array.from({length:5},(_,i)=>{
    const scope={kind:'exploration',fresh:true,size,tier:i+1};
    return {budget:treatment(input,scope),spent:0,empty:0,uncovered:0,spentMax:0,maxDiamonds:0,hit:Object.fromEntries(odds.map(k=>[k,0])),
      rows:ids.map(()=>({spent:0,empty:0,sites:0}))};
  });
  const order=Object.fromEntries(ids.map((k,i)=>[k,i]));
  const raw=Object.fromEntries(odds.map(k=>[k,anyHit(input.rows,k)]));
  let original=0,initiallyFilled=0;
  const groupKey=JSON.stringify(ids.map(k=>[k,counts[k]]));
  for(let trial=0;trial<trials;trial++) {
    const seed=groupKey+'@'+trial,rng=random(seed,'base');
    const sample=prepare(refs.map(({key,table,run})=>({key,table,stacks:run(rng)})),prices,seed);
    initiallyFilled+=sample.rows.filter(r=>r.stacks.length).length;
    for(const s of sample.items)if(s.group!=='other')original+=s.count*s.cost/36;
    for(const t of tiers) {
      const result=distribute(sample,t.budget);
      const comparison=distribute(sample,t.budget,false);
      t.uncovered+=comparison.filled.filter((x,j)=>!x && sample.rows[j].stacks.length).length;
      assert(result.spent<=t.budget.cap && result.diamonds<=looseDiamondUnits[t.budget.index]);
      assert(result.diamondPotential<=diamondWithSalvage[t.budget.index]);
      t.maxDiamonds=Math.max(t.maxDiamonds,result.diamondPotential);
      t.spent+=result.spent;
      t.spentMax=Math.max(t.spentMax,result.spent);
      for(const k of odds) {
        assert(result.counts[k]<=pieces[k][t.budget.index]);
        if(result.counts[k])t.hit[k]++;
      }
      for(let j=0;j<sample.rows.length;j++) if(!result.filled[j] && sample.rows[j].stacks.length) {
        t.empty++;
        t.rows[order[sample.rows[j].table]].empty++;
      }
      let check=0;
      const productive=new Set();
      for(const s of sample.items) {
        const count=result.kept[s.site][s.index];
        assert(count>=0 && count<=s.count);
        if(s.group==='other')assert.equal(count,s.count);
        else if(count) {
          check+=count*s.cost;
          productive.add(s.site);
          t.rows[order[sample.rows[s.site].table]].spent+=count*s.cost;
        }
      }
      assert.equal(check/36,result.spent);
      for(const site of productive)t.rows[order[sample.rows[site].table]].sites++;
    }
  }
  return {analysis,original:original/trials,refs:refs.length,raw,
    tiers:tiers.map(({budget,spent,spentMax,maxDiamonds,empty,uncovered,hit,rows})=>({
      cap:budget.cap,spent:spent/trials,spentMax,maxDiamonds,empty:empty/trials,
      emptiedFraction:initiallyFilled?empty/initiallyFilled:0,
      priorFraction:initiallyFilled?uncovered/initiallyFilled:0,
      anyUpper:Object.fromEntries(odds.map(k=>[k,raw[k]*budget.gates[k]])),
      productive:sum(rows.map(r=>r.sites))/trials,
      hits:hit,byTable:Object.fromEntries(ids.map((k,i)=>[k,{spent:round(rows[i].spent/(36*trials)),
        emptied:round(rows[i].empty/trials),productive:round(rows[i].sites/trials)}]))
    }))};
}

function group(name,repair,prices,get,draw,trials) {
  const cases=layouts.filter(l=>l.structure===name).map(l=>{
    const counts={...l.tables};
    if(repair)for(const [k,n] of Object.entries(l.conditionalRepairs??{}))counts[k]=(counts[k]??0)+n;
    return simulate(counts,name,prices,get,draw,trials);
  });
  const missing=[...new Set(cases.flatMap(c=>Object.keys(c.analysis.pending)))].sort();
  assert(missing.every(id=>id==='silentgear:arrow'));
  const range=f=>span(cases,f);
  return {name,size:sizeOf(name),repair,layouts:cases.length,refs:range(c=>c.refs),missing,
    oldKnown:range(c=>c.analysis.old),newPrices:range(c=>c.analysis.delta.extra),
    goldAdjustment:range(c=>c.analysis.delta.gold),equipmentAdjustment:range(c=>c.analysis.delta.salvage),
    wearOnlyKnown:range(c=>c.analysis.wear),known:range(c=>c.analysis.known),
    unscaledKnown:range(c=>c.analysis.points.other),managed:range(c=>c.analysis.managed),
    sampleManaged:range(c=>c.original),
    tiers:cases[0].tiers.map((first,i)=>{
      const rows=cases.map(c=>c.tiers[i]);
      return {tier:i+1,cap:first.cap,meanSpent:span(rows,r=>r.spent),peak:round(Math.max(...rows.map(r=>r.spentMax))),
        peakDiamondPotential:Math.max(...rows.map(r=>r.maxDiamonds)),
        meanSitesWithManagedLoot:span(rows,r=>r.productive),
        meanEmptied:span(rows,r=>r.empty),maxMeanEmptiedFraction:round(Math.max(...rows.map(r=>r.emptiedFraction))),
        priorMaxMeanEmptiedFraction:round(Math.max(...rows.map(r=>r.priorFraction))),
        upper:Object.fromEntries(odds.map(k=>{
          const upper=Math.max(...rows.map(r=>r.anyUpper[k]));
          assert(upper<=policy.anyHitCeiling[k][i]+1e-10);
          return [k,round(upper)];
        })),
        ...(name===palace.structure?{observedHits:first.hits,byTable:first.byTable}:{})};
    })};
}

function calculate(trials=samples) {
  assert(Number.isSafeInteger(trials) && trials>0 && trials<=4096);
  const prices=pricing(),maps=inputs();
  const groups=[...new Set(layouts.map(l=>l.structure))].sort();
  assert(priorityTables.every(k=>layouts.some(l=>Object.hasOwn(l.tables,k))));
  const results=maps.map((tables,i)=>{
    const get=measure(tables,prices.economic),draw=sampler(tables);
    const buildings=[];
    for(const name of groups) {
      buildings.push(group(name,false,prices,get,draw,trials));
      if(layouts.some(l=>l.structure===name && Object.keys(l.conditionalRepairs??{}).length))
        buildings.push(group(name,true,prices,get,draw,trials));
    }
    return {includeOptional:!!i,palace:palaceItems(get,prices),buildings};
  });
  // Evaluate the full graphs first, including nested tables, then omit identical results.
  results[1].buildings=results[1].buildings.filter((row,i)=>
    JSON.stringify(row)!==JSON.stringify(results[0].buildings[i]));
  return {prices:prices.spec,report:{schema:1,mode:'offline-proposal',trials,layouts:layouts.length,
    equipment:prices.equipment,scenarios:results}};
}
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const out=calculate();
  for(const [name,obj] of [['palace-prices.json',out.prices],['results.json',out.report]]) {
    const file=path.join(__dirname,name);
    if(args.length)fs.writeFileSync(file,encode(obj));
    else assert.deepEqual(JSON.parse(fs.readFileSync(file)),obj);
  }
  for(const row of out.report.scenarios[0].buildings)
    console.log(row.name,row.repair,row.known,row.unscaledKnown,row.tiers.map(t=>t.maxMeanEmptiedFraction));
}
module.exports={calculate,description,palaceItems,simulate};
