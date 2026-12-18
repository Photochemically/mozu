'use strict';
// B4: trace actual chest inputs, with primary and optional tag scenarios kept separate.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {originals,buildProcessGraph,reach,unique,byName,slot}=require('./processing.cjs');
const {inputs}=require('../loot-budget/stages.cjs');
const {pricing}=require('../loot-budget/large/pricing.cjs');
const {category}=require('../loot-budget/large/allocate.cjs');
const {classify}=require('../loot-budget/budget.cjs');
const {SAMPLES}=require('../external-loot-review/sources.cjs');
const {analyzeTable}=require('../loot-valuation/loot-table.cjs');
const layouts=[...require('../loot-valuation/building/layouts.json'),
  ...require('../loot-valuation/building/observed.json').layouts,require('../loot-budget/palace.json')];
const BASELINE='5400081';
const TARGETS=new Set([
  'silentgear:crimson_steel_ingot','silentgear:crimson_steel_dust','silentgear:crimson_iron_ingot',
  'minecraft:netherite_ingot','minecraft:netherite_scrap','minecraft:ancient_debris',
  'minecraft:netherite_block','minecraft:diamond','minecraft:diamond_block','create:electron_tube',
  'immersiveengineering:component_steel','create:sturdy_sheet','immersiveengineering:component_iron',
  'create:brass_ingot','immersiveengineering:ingot_steel','immersiveengineering:plate_steel'
]);
const round=n=>{assert(Number.isFinite(n));return Number(n.toFixed(8));};
const sortedMap=map=>Object.fromEntries([...map].sort(([a],[b])=>byName(a,b)));
const sum=xs=>xs.reduce((a,b)=>a+b,0);
const span=xs=>[round(Math.min(...xs)),round(Math.max(...xs))];

function scopeTables() {
  const buildings=unique(layouts.flatMap(l=>[...Object.keys(l.tables),...Object.keys(l.conditionalRepairs??{})]));
  const external=SAMPLES.map(s=>s.table);
  const structures=unique(layouts.map(l=>l.structure));
  return {structures,buildingTables:buildings,externalTables:external};
}

function enumerateItems(tables,ids) {
  const sources=new Map(),amounts=new Map();
  for(const id of ids) {
    assert(tables.has(id),'Missing root '+id);
    const row=analyzeTable(tables,id);
    assert(row.complete,id+' '+row.warnings.join(', '));
    amounts.set(id,row.items);
    for(const [item,stats] of row.items) {
      assert(Number.isFinite(stats.expected) && stats.expected>=0,item);
      if(!stats.expected)continue;
      if(!sources.has(item))sources.set(item,[]);
      sources.get(item).push(id);
    }
  }
  return {sources,amounts};
}

// Unit rates assume complete batches, and all other inputs supplied. No division of a block in play.
// Keep both recipes, chance lines, and all costs. A form change after an alloy cannot erase its inputs.
function route(trail,prices) {
  const item=trail[0].input,output=trail.at(-1).output;
  const rate=trail.reduce((n,e)=>n*e.rate,1);
  const status=['disabled','unresolved','conditional'].find(s=>trail.some(e=>e.status===s))??'available';
  const coInputs=trail.some(e=>e.coInputs),upper=trail.some(e=>e.upper);
  const mode=coInputs?'additional':trail.every(e=>e.kind!==null)?'conversion':
    upper?'recovery-bound':trail.some(e=>e.stochastic)?'expected':'processing';
  const inputValue=prices.economic(item);
  const unit=output==='minecraft:netherite_block'?9*prices.value('minecraft:netherite_ingot'):prices.value(output);
  assert(Number.isFinite(unit) && unit>0,output);
  const value=rate*unit;
  // No delta for conditional paths, additional materials, or unpriced inputs. Never sum alternative devices.
  const delta=status!=='available'||coInputs||inputValue==null?null:round(Math.max(0,value-inputValue));
  return {item,via:trail.map(e=>e.id),...(trail.length===2?{middle:trail[0].output}:{}),
    output,status,mode,rate:round(rate),gross:round(value),delta,
    ...(upper?{upper:true}:{}),...(trail.some(e=>e.stochastic)?{probabilistic:true}:{})};
}
function routesFor(sources,graph,prices) {
  const rows=[...sources.keys()].flatMap(id=>reach(graph,id,TARGETS).map(t=>route(t,prices)));
  return rows.sort((a,b)=>(b.delta??-1)-(a.delta??-1)||b.gross-a.gross||a.via.length-b.via.length||
    byName(JSON.stringify(a),JSON.stringify(b)));
}
function bestByInput(routes) {
  const best=new Map();
  for(const r of routes)if(r.delta>0 && r.delta>(best.get(r.item)?.delta??0))best.set(r.item,r);
  return best;
}

// Per-structure ranges use the actual multiplicity of each placement. Repairs and wrappers are contrasts.
// Additional indicators are source counts only: no credit for an unrelated ingredient or a second device.
function fuelCheck(raw,book,expand,prices) {
  const prefix='immersiveengineering:blastfurnace/';
  const ticks=book.get(prefix+'steel').time;
  assert.equal(book.get(prefix+'steel_block').time,9*ticks);
  const fuels={};
  for(const key of ['coke','charcoal']) {
    const id=prefix+'fuel_'+key;
    const r=raw.recipes.get(id);
    assert.equal(r.type,'immersiveengineering:blast_furnace_fuel');
    assert(!r.conditions && r.time>0);
    const s=slot(r.input,expand);
    assert.equal(s.ids.length,1);assert.equal(s.count,1);
    const item=s.ids[0],cost=prices.value(item);
    assert(cost>0);
    fuels[key]={id,item,ticks:r.time,price:cost,perSteel:ticks/r.time,charge:ticks/r.time*cost};
  }
  return fuels;
}
function exposures(scope,amounts,best,fuels) {
  const monitor=unique([...best.keys(),'minecraft:obsidian','minecraft:ancient_debris','minecraft:magma_cream',
    'silentgear:crimson_iron_ingot','create:zinc_ingot','immersiveengineering:ingot_steel','immersiveengineering:plate_steel']);
  function one(counts) {
    const qty=id=>sum(Object.entries(counts).map(([key,n])=>n*(amounts.get(key).get(id)?.expected??0)));
    const pressure=sum([...best].map(([item,r])=>qty(item)*r.delta));
    const steel=sum([...best].map(([item,r])=>{
      if(!r.via.some(id=>id.startsWith('immersiveengineering:blastfurnace/')))return 0;
      assert.equal(r.output,'immersiveengineering:ingot_steel');
      return qty(item)*r.rate;
    }));
    // Compare identical throughput, even if a fuel makes processing unattractive. Don't add these scenarios.
    const metrics={pressure,steel,coke:pressure-steel*fuels.coke.charge,
      charcoal:pressure-steel*fuels.charcoal.charge};
    return {metrics,stock:monitor.map(qty)};
  }
  const buildings=[];
  for(const name of scope.structures)for(const repair of [false,true]) {
    // Compare the same set of variants, including an unchanged control with no missing table.
    const cases=layouts.filter(l=>l.structure===name);
    if(repair && !cases.some(l=>Object.keys(l.conditionalRepairs??{}).length))continue;
    const rows=cases.map(l=>{
      const counts={...l.tables};
      if(repair)for(const [id,n] of Object.entries(l.conditionalRepairs))counts[id]=(counts[id]??0)+n;
      return one(counts);
    });
    const stock=monitor.map((id,i)=>[id,span(rows.map(r=>r.stock[i]))]).filter(([,s])=>s[1]>0);
    const ranges=Object.fromEntries(Object.keys(rows[0].metrics).map(k=>[k,span(rows.map(r=>r.metrics[k]))]));
    buildings.push({name,repair,layouts:rows.length,...ranges,stock:Object.fromEntries(stock)});
  }
  const external=SAMPLES.map(s=>{
    const row=one({[s.table]:1});
    const metrics=Object.fromEntries(Object.entries(row.metrics).map(([k,v])=>[k,round(v)]));
    return {id:s.id,table:s.table,role:s.role,...metrics,
      stock:Object.fromEntries(monitor.map((k,i)=>[k,round(row.stock[i])]).filter(([,v])=>v>0))};
  });
  return {buildings,external};
}

// Separate diagnostics from the high-value projection. Co-occurrence is not a second copy of an item.
function diagnostics(sources,graph,book,prices) {
  const chances=new Map(),roundTrips=[],sameRoot=[];
  for(const item of unique([...sources.keys()]))for(const e of graph.get(item)??[]) {
    const rec=book.get(e.id);
    if(rec.outputs.some(o=>o.chance<1))chances.set(e.id,rec);
    if(e.status!=='available')continue;
    if(!e.stochastic && !e.coInputs && prices.economic(item)!=null && prices.economic(e.output)!=null) {
      const shared=sources.get(item).filter(id=>sources.get(e.output)?.includes(id));
      if(shared.length)sameRoot.push({item,product:e.output,recipe:e.id,examples:shared.slice(0,1),roots:shared.length});
    }
    for(const back of graph.get(e.output)??[])if(back.output===item && back.status==='available') {
      const rate=round(e.rate*back.rate);
      const kind=e.coInputs || back.coInputs?'additional':e.stochastic || back.stochastic?'expected':
        e.upper || back.upper?'upper':rate===1?'equal-units':'check-ratio';
      roundTrips.push({item,middle:e.output,via:[e.id,back.id],rate,kind});
    }
  }
  return {chances:sortedMap(chances),roundTrips,sameRoot};
}

function scenario(raw,tables,prices,scope,optional) {
  const {sources,amounts}=enumerateItems(tables,[...scope.buildingTables,...scope.externalTables]);
  const {graph,book,expand}=buildProcessGraph(raw,optional,TARGETS);
  const fuels=fuelCheck(raw,book,expand,prices);
  const routes=routesFor(sources,graph,prices);
  const used=unique(routes.flatMap(row=>row.via));
  assert(!routes.some(r=>r.status==='unresolved'),'Unresolved ingredients on selected path');
  const tracked=unique(routes.map(r=>r.item));
  const from=tracked.map(id=>[id,{value:prices.economic(id)??null,base:classify(id),
      large:category(id,prices),tables:sources.get(id)}]);
  const unpriced=unique([...sources.keys()].filter(id=>prices.economic(id)==null));
  const unpricedInputs=unpriced.filter(id=>routes.some(r=>r.item===id) ||
    graph.get(id)?.some(e=>prices.economic(e.output)!=null));
  const best=bestByInput(routes);
  const evidence={
    unpriced,unpricedInputs,
    candidates:sortedMap(from),recipes:Object.fromEntries(used.map(id=>[id,book.get(id)])),
    routes,best:sortedMap(best),fuels,...exposures(scope,amounts,best,fuels),
    diagnostics:diagnostics(sources,graph,book,prices)
  };
  return {evidence,ids:unique([...sources.keys()])};
}
function calculate() {
  const scope=scopeTables(),prices=pricing(),raw=originals();
  const [base,optional]=inputs().map((tables,i)=>scenario(raw,tables,prices,scope,!!i));
  // Optional arrows can dilute an equipment pool without changing the processing graph.
  const {buildings,external,...common}=optional.evidence;
  const {buildings:standard,external:outside,...reference}=base.evidence;
  for(const key of Object.keys(reference))assert.deepEqual(common[key],reference[key],'Optional tag changed '+key);
  assert.deepEqual(external,outside,'Separate optional external samples');
  const optionalBuildings=buildings.filter((row,i)=>JSON.stringify(row)!==JSON.stringify(standard[i]));
  assert(base.ids.every(k=>optional.ids.includes(k)));
  return {schema:2,baseline:BASELINE,mode:'offline-audit',
    scope:{...scope,distinctLootItems:base.ids.length,withOptional:optional.ids.length,
      optionalOnly:optional.ids.filter(id=>!base.ids.includes(id))},
    targets:unique([...TARGETS]),...base.evidence,optionalBuildings};
}
function encode(result) {
  // One record per line for large lists. No divergent copy of recipe metadata in each route.
  const {routes,recipes,diagnostics,...head}=result;
  return JSON.stringify(head,null,2).slice(0,-2)+',\n  "recipes": {\n    '+
    Object.entries(recipes).map(([id,r])=>JSON.stringify(id)+': '+JSON.stringify(r)).join(',\n    ')+
    '\n  },\n  "routes": [\n    '+routes.map(r=>JSON.stringify(r)).join(',\n    ')+
    '\n  ],\n  "diagnostics": {\n    "chances": {\n      '+
    Object.entries(diagnostics.chances).map(([k,v])=>JSON.stringify(k)+': '+JSON.stringify(v)).join(',\n      ')+
    '\n    },\n    "roundTrips": [\n      '+diagnostics.roundTrips.map(r=>JSON.stringify(r)).join(',\n      ')+
    '\n    ],\n    "sameRoot": [\n      '+diagnostics.sameRoot.map(r=>JSON.stringify(r)).join(',\n      ')+
    '\n    ]\n  }\n}\n';
}
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'),'Usage: node audit.cjs [--write]');
  const out=calculate(),file=path.join(__dirname,'results.json');
  if(args.length)fs.writeFileSync(file,encode(out));
  else assert.equal(fs.readFileSync(file,'utf8').replaceAll('\r',''),encode(out),'Outdated results.json');
  console.log('Loot IDs',out.scope.distinctLootItems,out.scope.withOptional,'recipes',Object.keys(out.recipes).length,
    'routes',out.routes.length,'unpriced',out.unpriced,'positive pressure',Object.keys(out.best));
}
module.exports={calculate,enumerateItems,route,bestByInput,encode,TARGETS};
