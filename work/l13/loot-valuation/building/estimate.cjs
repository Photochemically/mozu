'use strict';
// One resolved layout = one finite list of surviving loot-table references.
// No table rolls, no world access, and no assumption about frequencies of different layouts.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {analyzeTable}=require('../loot-table.cjs');
const {effectiveTables}=require('../analyze.cjs');
const {SAMPLES,tableLoader}=require('../sources.cjs');
const {pilotScenarios,context}=require('../context.cjs');
const {build}=require('../build-injections.cjs');
const {tagInputs,resolve,prepare}=require('./tags.cjs');
const dictionary=require('../values.json').items;
const supplement=require('./supplement.json');
const layouts=require('./layouts.json'), observed=require('./observed.json');
const round=n=>Number(n.toFixed(6));
const sum=o=>Object.values(o).reduce((a,b)=>a+b,0);
const policy=new Map();
const java=fs.readFileSync(path.resolve(__dirname,'../../bridge/src/main/java/dev/expedition/bridge/domain/TechSupplies.java'),'utf8');
for(const [,name,list] of java.matchAll(/WDA\+"([a-z_]+)",Set\.of\(([^)]+)\)/g))
  policy.set('dungeons_arise:'+name,new Set(JSON.parse('['+list+']').map(k=>'dungeons_arise:chests/'+name+'/'+name+'_'+k)));
const pilot=pilotScenarios();
assert.deepEqual([...policy.keys()].sort(),Object.keys(pilot.limits).sort());

function prices(spec) {
  const out=new Map();
  function add(id,value) {
    assert(!Object.hasOwn(dictionary,id) && !out.has(id) && Number.isFinite(value) && value>=0,id);
    out.set(id,value);
  }
  for(const row of spec.groups)for(const id of row.items)add(id,row.value);
  for(const [id,[source,n,d]] of Object.entries(spec.conversions)) {
    assert(n>0 && d>0 && Number.isInteger(n) && Number.isInteger(d));
    add(id,dictionary[source].value*n/d);
  }
  for(const id of spec.pending)assert(!out.has(id) && !dictionary[id]);
  return out;
}
const extras=prices(supplement);
function trial(structure,counts) {
  const eligible=Object.keys(counts).filter(id=>policy.get(structure)?.has(id))
    .reduce((n,id)=>n+counts[id],0);
  return {eligible,byTier:Array.from({length:5},(_,i)=>{
    const n=Math.min(eligible,pilot.limits[structure]?.[i]??0);
    return n?pilot.tiers[i][n-1]:{signed:0,highGroupChance:0,expectedSignedValue:0};
  })};
}
function resolver(tables) {
  const memo=new Map();
  return id=>{
    if(!memo.has(id)){
      const r=analyzeTable(tables,id);
      if(!r.complete)throw Error(id+': '+r.warnings.join(', '));
      memo.set(id,r.items);
    }
    return memo.get(id);
  };
}
function aggregate(get,counts) {
  const sources={},unpriced={},missLog=new Map(),expected=new Map();
  let core=0,added=0;
  for(const [table,n] of Object.entries(counts)) {
    assert(Number.isSafeInteger(n) && n>0 && n<=4096,'Invalid table count');
    for(const [id,item] of get(table)){
      const value=dictionary[id]?.value??extras.get(id);
      const qty=n*item.expected;
      if(value===undefined)unpriced[id]=(unpriced[id]??0)+qty;
      else {
        if(dictionary[id])core+=value*qty;else added+=value*qty;
        for(const [source,x] of item.sources)sources[source]=(sources[source]??0)+n*x*value;
      }
      if(dictionary[id]?.restricted || id==='minecraft:diamond_chestplate'){
        // At least one hit of this exact ID, not a sum of overlapping risk events.
        assert(item.atLeastOnce>=0 && item.atLeastOnce<=1);
        missLog.set(id,(missLog.get(id)??0)+n*Math.log1p(-item.atLeastOnce));
        expected.set(id,(expected.get(id)??0)+qty);
      }
    }
  }
  const total=core+added;
  assert(Number.isFinite(total) && Math.abs(sum(sources)-total)<1e-6,'Unbalanced attribution');
  const risks={};
  for(const id of [...missLog.keys()].sort())
    risks[id]={atLeastOne:round(-Math.expm1(missLog.get(id))),expectedUnits:round(expected.get(id))};
  return {references:sum(counts),phase1:round(core),additional:round(added),known:round(total),
    unpricedUnits:round(sum(unpriced)),unpricedIds:Object.keys(unpriced).sort(),
    bySource:Object.fromEntries(Object.entries(sources).sort().map(([s,n])=>[s,round(n)])),risks};
}
function evaluate(get,row) {
  const target=row.structure, prefix='dungeons_arise:chests/'+target.split(':')[1]+'/';
  assert(sum(row.tables)>0 && Object.keys(row.tables).every(id=>id.startsWith(prefix)));
  const fixed={...row.tables};
  for(const [id,n] of Object.entries(row.conditionalRepairs??{})){
    assert(target==='dungeons_arise:bandit_towers' && id.startsWith(prefix) && Number.isSafeInteger(n) && n>0);
    fixed[id]=(fixed[id]??0)+n;
  }
  const base=aggregate(get,row.tables), tech=trial(target,row.tables);
  if(row.eligible!==undefined)assert.equal(tech.eligible,row.eligible);
  return {base,ifRepaired:sum(row.conditionalRepairs??{})?aggregate(get,fixed):null,tech};
}
const wda=context({id:'building',table:Object.keys(layouts[0].tables)[0]});
function requestExposure(count) {
  const thresholds=wda.apotheosisThresholds;
  // The conversion path is per eligible stack, so cannot be multiplied by table count.
  assert(Number.isSafeInteger(count) && count>=0);
  return {equipment:round(count*thresholds.equipmentRequest),gems:round(count*thresholds.gemRequest)};
}
const range=a=>[Math.min(...a),Math.max(...a)];
function summarize(entries) {
  return [...new Set(entries.map(x=>x.structure))].sort().map(structure=>{
    const rows=entries.filter(x=>x.structure===structure);
    const metrics=group=>{
      const ids=[...new Set(group.flatMap(x=>Object.keys(x.risks)))].sort();
      const span=fn=>range(group.map(fn));
      const sources=[...new Set(group.flatMap(x=>Object.keys(x.bySource)))].sort();
      return {references:span(x=>x.references),known:span(x=>x.known),
        phase1:span(x=>x.phase1),additional:span(x=>x.additional),
        bySource:Object.fromEntries(sources.map(k=>[k,span(x=>x.bySource[k]??0)])),
        expectedRequestsIfAllPlayerOpened:{
          equipment:span(x=>requestExposure(x.references).equipment),
          gems:span(x=>requestExposure(x.references).gems)
        },
        unpricedUnits:range(group.map(x=>x.unpricedUnits)),
        atLeastOne:Object.fromEntries(ids.map(id=>[id,range(group.map(x=>x.risks[id]?.atLeastOne??0))]))};
    };
    const tech=rows[0].tech.byTier.map((_,i)=>{
      const scenarios=rows.map(row=>row.tech.byTier[i]);
      return {tier:i+1,draws:range(scenarios.map(s=>s.signed)),highGroup:range(scenarios.map(s=>s.highGroupChance)),
        additionalSignedValue:range(scenarios.map(s=>s.expectedSignedValue))};
    });
    return {structure,origin:rows[0].origin,layouts:rows.length,withoutTable:range(rows.map(x=>x.withoutTable)),
      intact:metrics(rows.map(x=>x.base)),
      withConditionalRepairs:rows.some(x=>x.ifRepaired)?metrics(rows.map(x=>x.ifRepaired??x.base)):null,tech};
  });
}
function calculate() {
  const inputs=tagInputs(),tables=effectiveTables(tableLoader(),build());
  const scenarios=[false,true].map(optional=>{
    const tags=resolve(inputs,optional), get=resolver(prepare(tables,tags));
    const entries=[...observed.layouts.map((r,i)=>({...r,variant:i,withoutTable:0,origin:'verifiedLayout'})),
      ...layouts.map(r=>({...r,origin:'rotationFixture'}))].map(r=>({
        structure:r.structure,variant:r.variant,origin:r.origin,withoutTable:r.withoutTable,...evaluate(get,r)
      }));
    const comparison=SAMPLES.map(row=>({id:row.id,...aggregate(get,{[row.table]:1})}));
    const liveIDs=new Set([...observed.layouts,...layouts].flatMap(r=>Object.keys(r.tables)));
    const perTable=Object.fromEntries([...liveIDs].sort().map(id=>[id,aggregate(get,{[id]:1})]));
    const missing=new Set([...comparison,...Object.values(perTable)].flatMap(x=>x.unpricedIds));
    for(const id of missing)assert(supplement.pending.includes(id),'Unreviewed missing price '+id);
    return {optional,tagSizes:Object.fromEntries([...tags].map(([k,v])=>[k,v.length])),
      unpriced:[...missing].sort(),buildings:summarize(entries),entries,perTable,comparison};
  });
  const [required,all]=scenarios;
  for(const [key,t] of Object.entries(required.perTable)){
    assert.deepEqual(context({id:'building',table:key}).apotheosisThresholds,
      wda.apotheosisThresholds);
    if(!key.includes('plague_asylum'))assert.deepEqual(t,all.perTable[key]);
  }
  const result={
    schema:1,unit:'Expected base entries per execution, zero luck. Independent rolls. No final-slot guarantees.',
    scoring:{phase1:Object.keys(dictionary).length,additional:extras.size},
    contexts:{wda,
      tech:'Pilot off by default. Conditional on all eligible draws being signed, never added to the baseline.',
      firstUnpack:'Excluded. No additional EL player chest prefix on WDA root IDs.'},
    samples:required.comparison,
    scenarios:scenarios.map(s=>({includeOptionalTags:s.optional,tagSizes:s.tagSizes,
      unpriced:s.unpriced,buildings:s.optional?s.buildings.filter(r=>r.structure.endsWith(':plague_asylum')):s.buildings})),
    conditionalTables:Object.fromEntries(Object.keys(all.perTable).filter(k=>JSON.stringify(required.perTable[k])!==JSON.stringify(all.perTable[k]))
      .map(id=>[id,{required:required.perTable[id],includingOptional:all.perTable[id]}]))
  };
  return {result,required,all};
}
if(require.main===module){
  const {result,required}=calculate();
  if(process.argv[2]==='--write')fs.writeFileSync(path.join(__dirname,'results.json'),JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,require('./results.json'),'Outdated results.json');
  for(const s of result.scenarios)for(const row of s.buildings)
    console.log(s.includeOptionalTags?'optional':'required',row.structure,row.layouts,row.intact.references,row.intact.known,row.intact.unpricedUnits);
  console.log(required.entries.length,'layouts',Object.keys(required.perTable).length,'table IDs');
}
module.exports={requestExposure,prices,trial,aggregate,resolver,evaluate,calculate,summarize};
