'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {randomUUID}=require('node:crypto');
const fs=require('node:fs'),path=require('node:path');
const ids=require('./routing-sources.json');
const {compare,locate}=require('./routing-pair.cjs');
const {inspectSave,pack,prepare,scout,pairMarkers}=require('./routing-lab.cjs');
const {overlays}=require('./routing-preflight.cjs');
const farm='born_in_chaos_v1:farm',grave='born_in_chaos_v1:gravecarrionexe';
const pub='dungeons_arise:greenwood_pub',tower='apotheosis:tower_main',village='minecraft:village_plains';
const view=r=>r.towerRouting.comparison,cell=r=>view(r).chunks[0],door=r=>cell(r).slots[0];
function triplet(){
  const pair=randomUUID(),seedGroup=randomUUID(),id=randomUUID();
  function build(side,reload=false){
    const routed=side==='routed';
    function row(name){
      const seen=!reload&&[farm,grave,pub,tower].includes(name),deny=routed&&name!==farm;
      return {lastStartChunks:seen?[[-1,0]]:[],validStarts:+seen,suppressedStarts:+(seen&&deny),
        startStates:seen?[deny?'ABSENT':'PRESENT']:[]};
    }
    const sources=Object.fromEntries(ids.filter(x=>!x.startsWith('dungeons_arise:')&&!x.startsWith('born_in_chaos_v1:grave')&&x!==farm)
      .map(x=>[x,{...row(x),gate:x,target:x,preflight:true}]));
    const s={id,x:-8,z:5,door:'CHERRY',spaced:true,alternates:2,predictedTier:1,
      predictedMap:'dungeons_arise:merchant_campsite',job:'machinist',attempted:routed,
      pendingChunk:false,decision:!routed||reload?'UNOBSERVED':'SHIFTED'};
    if(routed)Object.assign(s,{matches:true,placedX:-5,placedY:75,placedZ:5,physical:'INTACT',phase:'NEW'});
    const comparison={schema:1,pair,side,seedGroup,session:randomUUID(),centerX:-1,centerZ:0,radius:8,maps:51,cityPreset:true,
      careerOffers:reload?0:12,careerFiltered:routed&&!reload?12:0,
      policy:{regionChunks:12,minAttempts:1,maxAttempts:2,minDistance:48,weights:[150,300,300,150,50,25,25]},
      chunks:[{x:-1,z:0,fresh:!reload,slots:[s],careerPieces:routed?0:1,starts:routed?[farm,village]:[farm,grave,pub,tower,village]}]};
    return {source:'current_server_memory',reportSchema:2,scope:'all_instances',ledgerLoadId:randomUUID(),
      runtimeAcceptancePassed:false,catalogEnabled:false,naturalEntrancesEnabled:false,towerRouting:{
        mode:routed?'REDIRECT_SITES':'OBSERVE_SITES',expired:false,probe:{chunkX:-1,chunkZ:0,loaded:true},
        comparison,sources,wda:reload?{}:{[pub]:{...row(pub),functionalExemption:!routed,fieldStarts:+routed}},
        fieldSites:reload?{}:{[farm]:{...row(farm),functionalExemption:true},[grave]:{...row(grave),functionalExemption:false}}}};
  }
  return [build('control'),build('routed'),build('routed',true)];
}
test('same home chunks prove interception separately from active farm, village piece and reloaded physical entrance',()=>{
  const r=compare(...triplet());
  assert.equal(r.fresh,1);assert.equal(r.moved,1);assert.equal(r.placed,1);
  assert.deepEqual(r.jobs,{machinist:1});assert.equal(r.verifiedAfterReload,1);
  for(const id of [farm,grave,pub,tower])assert.equal(r.paired[id],1);
  assert.equal(r.careerPieces,1);assert.deepEqual(r.missing,['camp','monastery']);
  assert.equal(r.runtimeAcceptancePassed,false);
});
test('locator reports the actual site and flags differences in vanilla or unclassified starts separately',()=>{
  const [a,b]=triplet();
  const row=locate(b).doors[0];
  assert.deepEqual(row.position,[-5,75,5]);assert.equal(row.forecast.job,'machinist');
  assert.throws(()=>locate(a));
  cell(a).starts.push('minecraft:igloo');cell(b).starts.push('example:site');
  const result=compare(a,b);
  assert.deepEqual(result.vanilla.onlyControl,{'minecraft:igloo':1});
  assert.deepEqual(result.vanilla.shared,{[village]:1});
  assert.ok(result.missing.includes('review_vanilla_differences'));
  assert.deepEqual(result.otherOrigins,['example:site']);
});
test('changed seed group, side, draw, preset, gate, policy or stale session cannot compare',()=>{
  for(const mutate of [
    r=>view(r).seedGroup=randomUUID(),r=>view(r).pair=randomUUID(),r=>view(r).side='control',
    r=>view(r).cityPreset=false,r=>r.towerRouting.expired=true,r=>r.catalogEnabled=true,
    r=>view(r).policy.minDistance=12,r=>door(r).job='electrician',r=>r.towerRouting.sources[tower].preflight=false,
    r=>delete r.towerRouting.sources[tower],r=>r.towerRouting.sources[tower].gate='other',r=>r.scope='filtered'
  ]){
    const [a,b]=triplet();mutate(b);assert.throws(()=>compare(a,b));
  }
  const [a,b,c]=triplet();c.ledgerLoadId=b.ledgerLoadId;
  assert.throws(()=>compare(a,b,c),/same_session/);
});
test('retention, counters, structures and candidate filtering must all agree',()=>{
  for(const mutate of [
    r=>r.towerRouting.fieldSites[farm].suppressedStarts=1,r=>cell(r).starts.shift(),
    r=>r.towerRouting.fieldSites[grave].startStates=['PRESENT'],r=>cell(r).starts.push(pub),
    r=>cell(r).careerPieces=1,r=>view(r).careerFiltered=11,r=>r.towerRouting.wda[pub].functionalExemption=true,
    r=>cell(r).starts.push('dimdoors:enclosed_mud_gateway'),
    r=>r.towerRouting.sources[tower].suppressedStarts=0,r=>cell(r).starts.push('born_in_chaos_v1:grave_orion')
  ]){
    const [a,b]=triplet();mutate(b);assert.throws(()=>compare(a,b));
  }
  const [a,b]=triplet();door(a).pendingChunk=true;
  assert.throws(()=>compare(a,b),/control_wrote/);
});
test('unloaded or old chunks, pending slots, filtered offers and a missing reload never prove a sample',()=>{
  const [a,b]=triplet();
  a.towerRouting.fieldSites[farm].startStates=['UNLOADED'];cell(a).careerPieces=0;
  Object.assign(door(b),door(a),{pendingChunk:true,decision:'WAIT_ROOF'});
  for(const k of ['phase','placedX','placedY','placedZ','matches','physical'])delete door(b)[k];
  const result=compare(a,b);
  assert.equal(result.placed,0);assert.equal(result.unresolved,1);
  for(const k of ['farm','reload','pending_or_unobserved','career_piece_comparison','cherry_assignment'])assert.ok(result.missing.includes(k));
  cell(b).fresh=false;cell(b).starts.push('dungeons_arise:monastery');
  assert.deepEqual(compare(a,b).legacy,['-1,0']);assert.equal(compare(a,b).fresh,0);
});
test('a duplicate, misplaced, interrupted or missing door is detected even after reloading',()=>{
  for(const mutate of [r=>door(r).phase='FAILED',r=>door(r).matches=false,r=>door(r).physical='NO_RIFT',
    r=>door(r).placedZ++,r=>door(r).placedY++,r=>door(r).decision='WRITING',r=>cell(r).slots.length=0,
    r=>cell(r).fresh=true,r=>cell(r).starts.shift(),r=>cell(r).starts.push(grave),
    r=>cell(r).slots.push({...door(r)}),r=>cell(r).slots.push({...door(r),id:randomUUID()})]){
    const [a,b,c]=triplet();mutate(c);assert.throws(()=>compare(a,b,c));
  }
});
test('a terminal structure refusal cannot become a placement on reload',()=>{
  const [a,b,c]=triplet();
  Object.assign(door(b),{decision:'STRUCTURE'});
  for(const k of ['phase','placedX','placedY','placedZ','matches','physical'])delete door(b)[k];
  assert.throws(()=>compare(a,b,c),/changed_attempt_after_reload/);
  cell(c).slots=structuredClone(cell(b).slots);door(c).decision='UNOBSERVED';
  assert.equal(compare(a,b,c).reasons.STRUCTURE,1);
});
test('fresh worlds use exact signed 64-bit seeds, saved height and a clean ordinary city generator',()=>{
  const d={Time:'22',DataPacks:{Enabled:[]},WorldGenSettings:{seed:'-9223372036854775808',generate_features:1,
    dimensions:{'minecraft:overworld':{generator:{type:'minecraft:noise'}},'dimdoors:dungeon_pockets':{type:'expedition_bridge:tall_exploration'}}}};
  const profile='selectedProfile = "mozu_survival"\r\nselectedCustomJson = ""';
  const ledger={Schema:8,Travel:[],Portals:[],NaturalPolicies:[],NaturalAttempts:[],PendingChunks:[]};
  assert.equal(inspectSave(d,ledger,profile).gen.seed,d.WorldGenSettings.seed);
  for(const key of Object.keys(ledger).slice(1))assert.throws(()=>inspectSave(d,{...ledger,[key]:[{}]},profile));
  assert.throws(()=>inspectSave(d,null,profile.replace('_',' _')));
  assert.throws(()=>inspectSave({...d,Time:'24001'},null,profile));
  for(const mutate of [g=>g.seed='9223372036854775808',g=>g.generate_features=0,g=>delete g.dimensions['dimdoors:dungeon_pockets'],
    g=>g.dimensions['minecraft:overworld'].generator.type='minecraft:flat']){
    const copy=structuredClone(d);mutate(copy.WorldGenSettings);assert.throws(()=>inspectSave(copy,null,profile));
  }
  assert.throws(()=>prepare('none','none','a','A'),/same_save/);
  assert.throws(()=>prepare('none','none','..','B'),/basename/);
});
test('staged pack contains only height and tier overlays and never turns on production',()=>{
  const {dir,installed}=pack();
  assert.equal(installed,false);
  const names=fs.readdirSync(dir,{recursive:true}).filter(f=>fs.statSync(path.join(dir,f)).isFile()).map(f=>f.replaceAll('\\','/'));
  assert.equal(names.length,4);
  const result=overlays([{names,read:f=>fs.readFileSync(path.join(dir,f))}],
    require('./bridge/src/main/resources/data/expedition_bridge/expedition_dungeons/settings.json'));
  assert.ok(result.height512&&result.tiers15);
  assert.deepEqual(result.risks.sort(),['catalog_closed','missing_grass','missing_v11']);
});
test('offline Java planner returns separated windows using the real signed layout generator',()=>{
  const windows=scout('-9303127');
  assert.equal(windows.length,3);
  assert.deepEqual(windows.map(w=>[w.blockX,w.blockZ,w.slots.length]),[[4232,5512,4],[3336,3080,4],[4616,2952,6]]);
  for(const [i,w] of windows.entries()){
    assert.ok(w.slots.some(s=>s.spaced&&s.door==='CHERRY'));
    for(const p of windows.slice(0,i))assert.ok(Math.max(Math.abs(p.centerX-w.centerX),Math.abs(p.centerZ-w.centerZ))>=36);
  }
});
test('folder-bound markers share exactly one pair, identical resources and unrounded seed',()=>{
  const seed='9223372036854775807',id=randomUUID();
  const a={settings:{gen:{seed},packs:['vanilla','mod:example'],difficulty:2},files:['one'],bridge:'candidate'};
  const make=b=>pairMarkers(a,b,'对照','分流',id);
  assert.deepEqual(make(structuredClone(a)),[
    {format:'mozu_v11_pair_1',pair:id,side:'control',world:'对照',seed},
    {format:'mozu_v11_pair_1',pair:id,side:'routed',world:'分流',seed}]);
  for(const change of [b=>b.settings.gen.seed='9223372036854775806',b=>b.files.push('unknown'),b=>b.settings.difficulty++,
    b=>b.settings.packs.reverse(),b=>b.bridge='prior']){
    const b=structuredClone(a);change(b);assert.throws(()=>make(b),/unequal_pair_settings/);
  }
});
test('missing slots on both sides are detected by an independent pre-visit plan',()=>{
  const [a,b,c]=triplet();
  const {id,x,z,door:type,spaced,alternates}=door(a);
  const plan={schema:1,pair:view(a).pair,windows:[{centerX:-1,centerZ:0,slots:[{id,x,z,door:type,spaced,alternates}]}]};
  assert.ok(compare(a,b,c,plan).comparedOfflineLayout);
  cell(a).slots=[];cell(b).slots=[];
  assert.throws(()=>compare(a,b,null,plan),/offline_layout_mismatch/);
});
