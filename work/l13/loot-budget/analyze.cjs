'use strict';
// No Minecraft launch, writes to worlds, or changes to the authoritative valuation.
const fs=require('node:fs'), path=require('node:path'), assert=require('node:assert/strict');
const {policy,odds,measure,building,plan,anyHit}=require('./budget.cjs');
const {spread}=require('./spread.cjs');
const stages=require('./stages.cjs');
const previous=require('../loot-valuation/building/estimate.cjs');
const dictionary=require('../loot-valuation/values.json').items;
const more=previous.prices(require('../loot-valuation/building/supplement.json'));
const observed=require('../loot-valuation/building/observed.json').layouts;
const fixtures=require('../loot-valuation/building/layouts.json');
const palace=require('./palace.json');
const baseline=require('../loot-valuation/building/results.json');
const dir=path.join(__dirname,'../bridge/src/main/resources/data/expedition_bridge/expedition_dungeons');
const round=n=>Number(n.toFixed(8));
const span=(rows,f)=>{const a=rows.map(f);assert(a.length && a.every(Number.isFinite));return [round(Math.min(...a)),round(Math.max(...a))];};
const unique=a=>[...new Set(a)].sort();
const readPrice=id=>dictionary[id]?.value??more.get(id);
function additional(spec) {
  assert.equal(spec.schema,1);
  assert(spec.items && typeof spec.items==='object' && !Array.isArray(spec.items));
  const map=new Map();
  for(const [id,row] of Object.entries(spec.items)) {
    assert(/^[a-z0-9_]+:[a-z0-9_/]+$/.test(id) && readPrice(id)===undefined,'Existing or invalid '+id);
    assert(row.value===null || (Number.isFinite(row.value) && row.value>0),id);
    assert(typeof row.reason==='string' && row.reason.trim() && Array.isArray(row.sources) &&
      row.sources.length && row.sources.every(s=>typeof s==='string' && s.trim()),id);
    if(row.value!==null) map.set(id,row.value);
  }
  return id=>readPrice(id)??map.get(id);
}
function sizeOf(name) {
  assert(/^dungeons_arise:[a-z_]+$/.test(name));
  const spec=JSON.parse(fs.readFileSync(path.join(dir,name.split(':')[1]+'.json'),'utf8'));
  assert.equal(spec.target,name);
  assert.deepEqual(spec.tiers,[1,2,3,4,5]);
  assert.equal(spec.tier_weights.length,5);
  assert(spec.tier_weights.every(x=>x>0));
  const size=spec.encounter_size??policy.sizeFallback[name];
  assert(Object.hasOwn(policy.sizeUnits,size),name);
  return size;
}
function layoutRows(get,layout,repair) {
  const counts={...layout.tables};
  if (repair) for(const [id,n] of Object.entries(layout.conditionalRepairs??{})) {
    assert.equal(layout.structure,'dungeons_arise:bandit_towers');
    assert(id.startsWith('dungeons_arise:chests/bandit_towers/') && Number.isSafeInteger(n) && n>0);
    counts[id]=(counts[id]??0)+n;
  }
  const input=building(get,counts);
  const old=previous.evaluate(k=>get(k).items,layout);
  const expected=repair && old.ifRepaired ? old.ifRepaired : old.base;
  assert.equal(input.references,expected.references);
  assert(input.managed+input.points.other+1e-6>=expected.known);
  return {input,tech:old.tech,counts};
}
function chanceOf(row,item) {
  return anyHit(row.input.rows.map(r=>({n:r.n,hit:{item:r.items.get(item)?.atLeastOnce??0}})),'item');
}
function scenario(rows,size,tier,price) {
  const context={kind:'exploration',fresh:true,tier,size};
  const plans=rows.map(({input,tech})=>{
    const cost=tech.byTier[tier-1].expectedSignedValue;
    const off=plan(input,context),on=plan(input,context,{tech:cost});
    // Same synthetic inventory in every placement: isolate capacity from drop RNG.
    const candidates=Array.from({length:input.references},(_,i)=>({key:String(i),
      stacks:[{id:'minecraft:iron_ingot',count:1}]}));
    const points=off.keep.bulk*input.points.bulk;
    const synthetic=spread(candidates,points,price,'stress');
    assert(synthetic.spent<=points && synthetic.touched<=input.references);
    return {off,on,cost,touched:synthetic.touched};
  });
  return {tier,cap:plans[0].off.cap,knownRetained:span(plans,p=>p.off.retained),
    bulkKeep:span(plans,p=>p.off.keep.bulk),oneIronPerSiteStress:span(plans,p=>p.touched),
    after:Object.fromEntries(odds.map(k=>[k,span(plans,p=>p.off.after[k])])),
    missingManagedPrices:unique(plans.flatMap(p=>p.off.missing)),
    techIfAllSigned:span(plans,p=>p.cost),
    withPilotKnownIncludingTech:span(plans,p=>p.on.retained+p.cost),
    pilotOverrun:span(plans,p=>p.on.overrun)};
}

function summarize(layouts,get,price,repair=false) {
  const name=layouts[0].structure,size=sizeOf(name);
  assert(layouts.every(l=>l.structure===name));
  const rows=layouts.map(l=>layoutRows(get,l,repair));
  const watch=['minecraft:diamond_chestplate','silentgear:crimson_steel_ingot','minecraft:netherite_ingot',
    'minecraft:netherite_chestplate','minecraft:netherite_boots','minecraft:netherite_sword'];
  const before=Object.fromEntries(odds.map(k=>[k,span(rows,r=>anyHit(r.input.rows,k))]));
  const refs=span(rows,r=>r.input.references);
  const missing=unique(rows.flatMap(r=>Object.keys(r.input.pending)));
  const root=baseline.contexts.wda.apotheosisThresholds;
  assert.equal(root.pocketEquipmentCandidates,0);
  return {structure:name,size,layouts:rows.length,conditionalRepairs:repair,references:refs,
    known:span(rows,r=>r.input.managed+r.input.points.other),knownManaged:span(rows,r=>r.input.managed),
    bulk:span(rows,r=>r.input.points.bulk),other:span(rows,r=>r.input.points.other),
    pending:missing,unpricedUnits:Object.fromEntries(missing.map(id=>[id,span(rows,r=>r.input.pending[id]??0)])),
    before,individual:Object.fromEntries(watch.map(k=>[k,span(rows,r=>chanceOf(r,k))]).filter(([,v])=>v[1]>0)),
    expectedGemRequestsIfPlayer:refs.map(n=>round(root.gemRequest*n)),
    tiers:[1,2,3,4,5].map(t=>scenario(rows,size,t,price))};
}

function pilotPreview() {
  const {pilotScenarios}=require('../loot-valuation/context.cjs');
  const proposed=structuredClone(require('../tech-loot/pilot-pack/data/expedition_bridge/expedition_tech/pilot.json'));
  const from='create:brass_ingot',to='immersiveengineering:component_iron',weight=10;
  const option=id=>proposed.tiers[3].find(e=>e.item===id);
  option(from).weight-=weight;
  option(to).weight+=weight;
  const original=pilotScenarios(), revised=pilotScenarios(proposed);
  assert.deepEqual(original.tiers[3].map(x=>x.highGroupChance),revised.tiers[3].map(x=>x.highGroupChance));
  return {tier:4,from,to,weight,original:original.tiers[3],proposed:revised.tiers[3]};
}

function calculate(spec=null) {
  const price=spec?additional(spec):readPrice;
  const maps=stages.inputs();
  const stagesReport=stages.report(...maps);
  const layouts=[...observed,...fixtures,palace];
  const groups=unique(layouts.map(l=>l.structure));
  const results=maps.map((tables,i)=>{
    const get=measure(tables,price);
    const buildings=[];
    for(const name of groups) {
      const group=layouts.filter(l=>l.structure===name);
      buildings.push(summarize(group,get,price));
      if (group.some(l=>Object.keys(l.conditionalRepairs??{}).length)) buildings.push(summarize(group,get,price,true));
    }
    return {includeOptionalTags:i===1,buildings};
  });
  const [main,optional]=results;
  optional.buildings=optional.buildings.filter((b,i)=>
    JSON.stringify(b)!==JSON.stringify(main.buildings[i]));
  if (!spec) for(const row of main.buildings) {
    if(row.structure===palace.structure)continue;
    const ref=baseline.scenarios[0].buildings.find(b=>b.structure===row.structure);
    const original=row.conditionalRepairs?ref.withConditionalRepairs:ref.intact;
    assert.deepEqual(row.known.map(x=>+x.toFixed(6)),original.known,row.structure);
    assert.deepEqual(row.references,original.references);
  }
  return {schema:1,mode:policy.mode,base:'37865dc',previewPrices:!!spec,policy,
    stageEvidence:stagesReport,layoutCount:layouts.length,pilotPreview:pilotPreview(),scenarios:results};
}
function encode(result) {
  // Keep short records and spans on one line, but never bury an entire layout in one line.
  function format(value,indent) {
    const compact=JSON.stringify(value);
    if (compact.length<=170 || !value || typeof value!=='object') return compact;
    const next=indent+'  ',array=Array.isArray(value);
    const rows=Object.entries(value).map(([key,v])=>next+(array?'':JSON.stringify(key)+': ')+format(v,next));
    return (array?'[':'{')+'\n'+rows.join(',\n')+'\n'+indent+(array?']':'}');
  }
  const json=format(result,'')+'\n';
  assert.deepEqual(JSON.parse(json),result);
  return json;
}
if (require.main===module) {
  const args=process.argv.slice(2);
  const preview=args[0]==='--preview' && args.length===2;
  assert(preview || !args.length || args.length===1 && args[0]==='--write','Use --write or --preview prices.json separately');
  const out=calculate(preview?JSON.parse(fs.readFileSync(args[1],'utf8')):null);
  if (preview) process.stdout.write(encode(out));
  else {
    if(args.length)fs.writeFileSync(path.join(__dirname,'results.json'),encode(out));
    else assert.deepEqual(out,require('./results.json'));
    for(const r of out.scenarios[0].buildings) console.log(r.structure,r.conditionalRepairs,r.references,r.known,r.before);
  }
}
module.exports={calculate,encode,readPrice,additional,layoutRows,summarize,sizeOf,chanceOf,pilotPreview};
