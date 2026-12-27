'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('./audit-lib.cjs');
const {pinned,origins,inspectCandidate,overlays,natural}=require('./routing-preflight.cjs');
const pins=require('../mod-audit/manifest.json');
const settings='data/expedition_bridge/expedition_dungeons/settings.json';
const dim='data/dimdoors/dimension/dungeon_pockets.json',type='data/expedition_bridge/dimension_type/tall_exploration.json';
const tiers='data/expedition_bridge/expedition_tech/tiers.json';
const defaults=require('./bridge/src/main/resources/'+settings);
const planned={
  [settings]:{...defaults,enabled:true,external_site_batch:'external_sites_v11',field_edition:'grass_v1'},
  [dim]:require('./test-packs/tall-exploration/'+dim),[type]:require('./test-packs/tall-exploration/'+type),
  [tiers]:require('./loot-budget/tiers/pilot-pack/'+tiers)
};
function pack(data){return {names:Object.keys(data),read:k=>Buffer.from(JSON.stringify(data[k]))};}
test('full pinned set rejects missing, changed, extra and duplicate archives',()=>{
  assert.equal(pinned(pins).pinned,25);
  assert.equal(pinned(pins).jei,false);
  assert.throws(()=>pinned(pins.slice(1)),/missing_mod/);
  assert.throws(()=>pinned([...pins.slice(1),{...pins[0],sha256:'0'}]),/changed_mod/);
  assert.throws(()=>pinned([...pins,{...pins[0],file:'addon.jar'}]),/unreviewed_mod/);
  assert.throws(()=>pinned([...pins,{...pins[0],file:pins[0].file.toUpperCase()}]),/duplicate_mod/);
});
test('real structure sets cover 72 origins with a retained farm, 19 graves and 25 houses',()=>{
  const names=pins.filter(p=>/^(Apotheosis-|born_in_chaos_|DungeonsArise-|ImmersiveEngineering-)/.test(p.file));
  const jars=names.map(p=>{
    const z=archive(path.join(process.env.MOZU_MODS||'bridge/libs',p.file));
    assert.equal(z.sha256,p.sha256.toLowerCase());return z;
  });
  assert.deepEqual(origins(jars),{wda:37,bic:31,apotheosis:4,graves:19,careerHouses:25,farmRetained:true});
  const {wda,bic,apo}=require('./routing-preflight.cjs').sourceIndex(jars);
  assert.deepEqual([...wda,...bic,...apo].sort(),require('./routing-sources.json'));
  assert.throws(()=>origins([...jars,jars[0]]),/duplicate_original_resource/);
  assert.throws(()=>origins(jars.slice(1)),/source_count/);
});
test('candidate contains the reviewed hooks, no bundled activation or test overlays',()=>{
  const jar=archive('bridge/build/libs/expedition-dimdoors-bridge-0.3.0-dev.jar');
  const base=inspectCandidate(jar);
  assert.deepEqual(base.defaults,defaults);assert.equal(base.baseMaps,31);
  const names=jar.names.filter(k=>!k.endsWith('/PumpkinFollowersMixin.class'));
  assert.throws(()=>inspectCandidate({...jar,names}),/mixin_class_missing/);
  assert.throws(()=>inspectCandidate({...jar,names:[...jar.names,tiers]}),/test_data_bundled/);
  assert.throws(()=>inspectCandidate({...jar,read:k=>k===settings?pack(planned).read(k):jar.read(k)}),/catalog_drift/);
});
test('the effective config section must contain one explicit boolean',()=>{
  assert.equal(natural('[other]\nenabled = true\n[natural_entrances]\nenabled = false # closed'),false);
  assert.equal(natural('[natural_entrances]\nenabled=true'),true);
  assert.throws(()=>natural('[other]\nenabled=true'),/missing_natural_config/);
  assert.throws(()=>natural('[natural_entrances]\nenabled=false\nenabled=true'),/ambiguous_natural_config/);
});
test('dry overlay uses the baseline plus only grass, v11 and enabled',()=>{
  assert.deepEqual(overlays([pack(planned)],defaults).risks,[]);
  assert.deepEqual(overlays([],defaults).risks.sort(),['catalog_closed','height_unverified','missing_grass','missing_v11','tiers_unverified']);
  const check=(key,value)=>overlays([pack({...planned,[key]:value})],defaults).risks;
  assert.ok(check(settings,{...planned[settings],external_site_batch:'external_sites_v10'}).includes('missing_v11'));
  assert.ok(check(settings,{...planned[settings],respawn_roster:{}}).includes('catalog_override'));
  assert.ok(check(type,{...planned[type],logical_height:256}).includes('height_unverified'));
  assert.ok(check(dim,{...planned[dim],generator:{}}).includes('height_unverified'));
  assert.ok(check(tiers,{schema:1,share_percent:16}).includes('tiers_unverified'));
  assert.throws(()=>check(settings,null),/invalid_settings/);
});
test('pack order, hidden resources, replacement village pools and bridge overrides fail closed',()=>{
  for(const [key,expected] of [[settings,'duplicate_overlay'],['data/minecraft/worldgen/template_pool/village/plains/houses.json','unreviewed_worldgen'],
    ['data/born_in_chaos_v1/structures/infernal_pumpkin.nbt','unreviewed_worldgen'],
    ['data/expedition_bridge/expedition_tech/other.json','bridge_overlay'],
    ['data/minecraft/tags/functions/load.json','automatic_functions'],['pack.mcmeta','pack_filter_or_overlay']]){
    const altered=pack({[key]:{filter:{block:[]}}});
    for(const layers of [[pack(planned),altered],[altered,pack(planned)]])
      assert.ok(overlays(layers,defaults).risks.includes(expected),key);
  }
});

const {specialSites,savedWorld,configRisks,kubeLayer}=require('./routing-preflight.cjs');
const candidate='bridge/build/libs/expedition-dimdoors-bridge-0.3.0-dev.jar';
test('release candidate matches all audited resources and contains the transit and stock hooks',()=>{
  const z=archive(candidate);
  assert.equal(inspectCandidate(z).reviewedResources,72);
  const drift=k=>({...z,read:n=>n===k?Buffer.from('{}'):z.read(n)});
  assert.throws(()=>inspectCandidate(drift('kayra-v10.json')),/package_resource_drift/);
  assert.throws(()=>inspectCandidate({...z,names:[...z.names,'b4/unexpected.json']}),/package_resource_set/);
  const absent=k=>({...z,names:z.names.filter(n=>!n.endsWith('/'+k+'.class'))});
  for(const k of ['ReleaseSites','ManagedTransit','LandingClaim','LivingReturnFallback','CrateAccess','SkyLayout','AviaryLayout','MiningLayout','FoundryLayout','KayraLayout'])
    assert.throws(()=>inspectCandidate(absent(k)),/bridge_class_missing/,k);
});
test('257 special site pins require one unmodified owner each, including careers and graves',()=>{
  const z=archive(candidate);
  const jars=pins.filter(p=>/^(born_in_chaos_|DungeonsArise-|ImmersiveEngineering-)/.test(p.file))
    .map(p=>archive(path.join(process.env.MOZU_MODS||'bridge/libs',p.file)));
  assert.deepEqual(specialSites(z,jars),{structures:213,fields:44,checked:257});
  for(const lost of jars)assert.throws(()=>specialSites(z,jars.filter(j=>j!==lost)),/missing_site_origin/);
  const ie=jars.find(j=>j.names.some(n=>n.includes('immersiveengineering/structures/village/houses/')));
  assert.throws(()=>specialSites(z,[...jars,ie]),/duplicate_site_origin/);
  const bad={...ie,read:n=>n.endsWith('.nbt')?Buffer.from('changed'):ie.read(n)};
  assert.throws(()=>specialSites(z,jars.map(j=>j===ie?bad:j)),/changed_site_origin/);
});
test('saved generator and source dimensions are required independently of current pack selection',()=>{
  const pocket=structuredClone(planned[dim]);
  delete pocket.generator.seed;pocket.generator.biome_source.seed='0';
  const dimensions={'dimdoors:dungeon_pockets':pocket,'minecraft:overworld':{},'minecraft:the_nether':{},'minecraft:the_end':{}};
  const data={Version:{Id:3465,Name:'1.20.1',Snapshot:0},WorldGenSettings:{generate_features:1,dimensions}};
  assert.deepEqual(savedWorld(data),{savedTallType:true,structuresEnabled:true,risks:[]});
  for(const edit of [p=>p.type='other:tall',p=>p.generator.type='other:blank',p=>p.generator.biome_source.biome='other:void']){
    const changed=structuredClone(data);edit(changed.WorldGenSettings.dimensions['dimdoors:dungeon_pockets']);
    assert.deepEqual(savedWorld(changed).risks,['saved_pocket_mismatch']);
  }
  delete dimensions['minecraft:the_nether'];delete dimensions['dimdoors:dungeon_pockets'];
  data.WorldGenSettings.generate_features=0;data.Version.Snapshot=1;
  assert.deepEqual(savedWorld(data).risks,['world_version','structures_disabled','missing_source_dimension','saved_pocket_mismatch']);
});
test('natural distribution rejects incomplete weights, unreachable doors and invalid spacing',()=>{
  const config=['[natural_entrances]','enabled=true','door_weights=[1,2,3,4,5,6,7]','region_chunks=8',
    'minimum_distance_blocks=48','min_attempts=2','max_attempts=4'].join('\n');
  assert.deepEqual(configRisks(config),[]);
  for(const [bad,code] of [['1,2','natural_weights_invalid'],['0,0,0,0,0,0,0','natural_weights_invalid'],['1,2,3,4,0,1,1','door_type_disabled']])
    assert.ok(configRisks(config.replace('1,2,3,4,5,6,7',bad)).includes(code));
  for(const bad of ['region_chunks=3','minimum_distance_blocks=257','max_attempts=1'])
    assert.ok(configRisks(config.replace(new RegExp(bad.split('=')[0]+'=\\d+'),bad)).includes('natural_layout_invalid'));
  assert.ok(configRisks(config+'\n'+config).includes('duplicate_natural_section'));
});
test('reviewed city rewards are path and content bound to KubeJS, never a blanket exemption',()=>{
  const expected=Object.fromEntries(Object.entries(require('../integration/modules/city_supplies.json').resources)
    .map(([k,v])=>[k.slice('kubejs/data/'.length),v]));
  const risks=new Set();
  assert.deepEqual(kubeLayer(pack(expected),risks).names,[]);assert.equal(risks.size,0);
  const extra='expedition/loot_tables/test.json',city='lostcities/lostcities/conditions/chestloot.json';
  const key='expedition/loot_tables/city_bonus.json';
  const riskOf=data=>overlays([pack(planned),data],defaults).risks;
  assert.ok(riskOf(pack({['data/'+city]:expected[city]})).includes('unreviewed_city_overlay'));
  assert.ok(riskOf(pack({['data/'+key]:expected[key]})).includes('unreviewed_rewards_or_pockets'));
  assert.ok(riskOf(kubeLayer(pack({...expected,[extra]:{}}),risks)).includes('unreviewed_rewards_or_pockets'));
  delete expected[city];expected[key]={};
  kubeLayer(pack(expected),risks);
  assert.deepEqual([...risks].sort(),['changed_city_resource','missing_city_resource']);
});

test('world audit compares saved policy geometry, settlement size and both dimension profiles',()=>{
  const {ledgerRisks}=require('./routing-preflight.cjs');
  const config=['[natural_entrances]','enabled=true','door_weights=[1,2,3,4,5,6,7]','region_chunks=15',
    'minimum_distance_blocks=48','min_attempts=2','max_attempts=4'].join('\n');
  const rule={RegionChunks:15,MinAttempts:2,MaxAttempts:4,MinDistance:48};
  const data={Schema:7,Portals:[],Travel:[],NaturalPolicies:[
    {Dimension:'minecraft:overworld',Policy:{...rule,Weights:[1,2,3,4,5,6,7],SettlementLayout:2,RegionChunks:5}},
    {Dimension:'minecraft:the_nether',Policy:{...rule,Weights:[150,150,300,250,100,25,25]}},
    {Dimension:'minecraft:the_end',Policy:{...rule,Weights:[150,50,250,350,150,25,25]}}
  ]};
  assert.deepEqual(ledgerRisks(data,config),{risks:[],policies:3,receipts:0});
  const runs=d=>ledgerRisks(d,config).risks;
  assert.deepEqual(runs({...data,Schema:6}),['unsupported_ledger']);
  for(const row of data.NaturalPolicies){
    assert.deepEqual(runs({...data,NaturalPolicies:[row,row]}),['invalid_pinned_dimension']);
    assert.ok(runs({...data,NaturalPolicies:[{...row,Policy:{...row.Policy,Weights:[1]}}]}).includes('pinned_layout_drift'));
  }
  data.NaturalPolicies[0].Policy.RegionChunks=15;
  data.NaturalPolicies[1].Policy.SettlementLayout=2;
  assert.deepEqual(runs(data),['pinned_layout_drift','invalid_pinned_layout']);
});
test('an unresolved failed draw or duplicate space cannot silently pass the release audit',()=>{
  const {ledgerRisks}=require('./routing-preflight.cjs');
  const Id=[1,1,1,1],Player=[1,1,1,2],Site={X:0,Y:80,Z:0,Dimension:'minecraft:overworld'};
  const p={Id,Kind:'EXPLORATION',Phase:'FAILED',Entrance:Site,Exits:[],Participants:[],ReturnAnchors:[{Player,Site}]};
  const data={Schema:7,Portals:[p],Travel:[{Player,Portal:Id,Id:[1,1,1,3],Anchor:Site,Source:Site,
    Outcome:'DESTINATION',State:'PREPARED',Route:'EXPLORATION_ENTER'}],NaturalPolicies:[]};
  assert.deepEqual(ledgerRisks(data,'').risks,['pending_travel_review','isolated_failure']);
  for(const Phase of ['PREPARING','RESERVED','GENERATING','CLOSING','UNSUPPORTED']){
    const result=ledgerRisks({...data,Travel:[],Portals:[{...p,Phase}]},'').risks;
    assert.deepEqual(result,[Phase==='CLOSING'?'pending_closure':Phase==='UNSUPPORTED'?'unknown_portal_phase':'interrupted_generation']);
  }
  data.Portals.push({...p,Phase:'GENERATING'});
  const risks=ledgerRisks(data,'').risks;
  assert.ok(risks.includes('ledger_conflict'));assert.ok(risks.includes('interrupted_generation'));
});

test('release checks reject stripped guards and helpers even if the catalog still matches',()=>{
  const z=archive(candidate);
  for(const k of ['PocketImpact','PursuitSample','ReturnWindow','EntryApproach','GarrisonRoute','AviarySlices'])
    assert.throws(()=>inspectCandidate({...z,names:z.names.filter(n=>!n.endsWith('/'+k+'.class'))}),/bridge_class_missing/);
  for(const k of ['ChillingImpactMixin','ManagedTransit','LivingReturnFallback','PocketCensus','GarrisonPursuit','SafeLanding'])
    assert.throws(()=>inspectCandidate({...z,read:n=>n.endsWith('/'+k+'.class')?
      Buffer.from('portal/LandingClaim available'):z.read(n)}),/missing_safety_path/);
});

test('a spent permit without a kill and a closed room with a live visitor need review',()=>{
  const {ledgerRisks}=require('./routing-preflight.cjs');
  const Player=[1,2,3,4],Site={Dimension:'minecraft:overworld',X:0,Y:1,Z:0};
  const p={Id:[0,0,0,7],Kind:'UNSTABLE',Phase:'CLOSED',HasArrived:1,Entrance:Site,Exits:[],
    ReturnAnchors:[{Player,Site,InLivingSpace:0}],Participants:[{Player,State:'EXITED'}],
    BossDropPermit:'boss',DefeatedBosses:['boss']};
  const risks=()=>ledgerRisks({Schema:7,Portals:[p],NaturalPolicies:[],Travel:[]},'').risks;
  assert.deepEqual(risks(),[]);
  p.DefeatedBosses=[];assert.deepEqual(risks(),['boss_settlement_review']);
  p.ReturnAnchors[0].InLivingSpace=1;assert.ok(risks().includes('unsafe_closure'));
  p.ReturnAnchors[0].InLivingSpace=0;p.Participants[0].State='DISCONNECTED';
  assert.ok(risks().includes('unsafe_closure'));
});
