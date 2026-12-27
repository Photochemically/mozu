'use strict';
// Conservative offline check. Never load a mod, evaluate a script, enable a pack or write a save.
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {isDeepStrictEqual:equal}=require('node:util');
const {archive,readNbt}=require('./audit-lib.cjs');
const pins=require('../mod-audit/manifest.json');
const JEI={file:'jei-1.20.1-forge-15.24.0.151.jar',sha256:'11ee21888d321a697a9c6c23a10520eeb78b7962e3f481a28bb23a2fa52667a5'};
const bridge='expedition-dimdoors-bridge-0.3.0-dev.jar';
const catalog='data/expedition_bridge/expedition_dungeons/',settings=catalog+'settings.json';
const dimension='data/dimdoors/dimension/dungeon_pockets.json',type='data/expedition_bridge/dimension_type/tall_exploration.json';
const tiers='data/expedition_bridge/expedition_tech/tiers.json';
const base=path.join(__dirname,'bridge/src/main/resources');
const json=b=>JSON.parse(b.toString('utf8').replace(/^\uFEFF/,''));
const read=(...parts)=>json(fs.readFileSync(path.join(...parts)));
function ensure(ok,code){if(!ok)throw Error(code);}
function real(file,dir=false){
  const stat=fs.lstatSync(file);
  ensure(!stat.isSymbolicLink()&&(dir?stat.isDirectory():stat.isFile()),'unexpected_file_type');
  return file;
}
function files(dir,prefix='',out=[]){
  if(!fs.existsSync(dir))return out;
  for(const entry of fs.readdirSync(real(dir,true),{withFileTypes:true})){
    const absolute=path.join(dir,entry.name),key=prefix+entry.name;
    ensure(!entry.isSymbolicLink(),'linked_data');
    if(entry.isDirectory())files(absolute,key+'/',out);
    else out.push([key,real(absolute)]);
  }
  return out;
}
function pinned(rows){
  const found=new Map();
  for(const row of rows){
    const name=row.file.toLowerCase();
    ensure(!found.has(name),'duplicate_mod');
    found.set(name,row.sha256.toLowerCase());
  }
  for(const pin of [...pins,JEI]){
    const key=pin.file.toLowerCase();
    if(pin===JEI&&!found.has(key))continue;
    ensure(found.has(key),'missing_mod');
    ensure(found.get(key)===pin.sha256.toLowerCase(),'changed_mod');
    found.delete(key);
  }
  const installed=found.get(bridge);
  found.delete(bridge);
  ensure(!found.size,'unreviewed_mod');
  return {pinned:pins.length,jei:rows.some(r=>r.file.toLowerCase()===JEI.file),installed};
}
const owns=name=>/^data\/(?:born_in_chaos_v1|apotheosis|dungeons_arise|immersiveengineering|dimdoors)\/(?:worldgen\/(?:structure_set|structure|template_pool|processor_list)|structures|loot_tables|tags\/worldgen|dimension_type|dimension)\//.test(name);
function sourceIndex(jars){
  const starts=new Map(),houses=new Set(),owned=new Set();
  for(const z of jars)for(const name of z.names){
    if(name.endsWith('/')||!owns(name))continue;
    ensure(!owned.has(name),'duplicate_original_resource');
    owned.add(name);
    if(/^data\/immersiveengineering\/structures\/village\/houses\/.+\.nbt$/.test(name))houses.add(name);
    const match=/^data\/(dungeons_arise|born_in_chaos_v1|apotheosis)\/worldgen\/structure_set\/.+\.json$/.exec(name);
    if(!match)continue;
    const ns=match[1],ids=starts.get(ns)||new Set();
    for(const item of json(z.read(name)).structures){
      ensure(item.structure.startsWith(ns+':')&&item.weight>0,'structure_reference');
      ids.add(item.structure);
    }
    starts.set(ns,ids);
  }
  for(const [ns,ids] of starts)for(const id of ids)
    ensure(owned.has('data/'+ns+'/worldgen/structure/'+id.split(':')[1]+'.json'),'structure_definition_missing');
  const bic=starts.get('born_in_chaos_v1'),wda=starts.get('dungeons_arise'),apo=starts.get('apotheosis');
  ensure(wda?.size===37&&bic?.size===31&&apo?.size===4&&houses.size===25,'source_count');
  const graves=[...bic].filter(x=>x.startsWith('born_in_chaos_v1:grave')).length;
  ensure(graves===19&&bic.has('born_in_chaos_v1:farm')&&bic.has('born_in_chaos_v1:infernal_pumpkin'),'field_partition');
  ensure(equal([...wda,...bic,...apo].sort(),require('./routing-sources.json')),'changed_start_roster');
  ensure(extraWda.every(k=>!wda.has('dungeons_arise:'+k)&&owned.has('data/dungeons_arise/worldgen/structure/'+k+'.json')),
    'missing_pocket_only_definition');
  return {wda,bic,apo,graves,houses};
}
function origins(jars){
  const {wda,bic,apo,graves,houses}=sourceIndex(jars);
  return {wda:wda.size,bic:bic.size,apotheosis:apo.size,graves,careerHouses:houses.size,farmRetained:true};
}
const extraWda=['giant_mushroom','small_prairie_house'];
const manifests=['fleet-v4','foundry-v6','mining-v7','aviary-v8','sky-v9','kayra-v10'].map(x=>x+'.json');
const reviewed=k=>k.startsWith('data/')||k.startsWith('b4/')||manifests.includes(k)||k==='field-v1.tsv'||k==='pack.mcmeta';
function resources(build){
  const actual=build.names.filter(k=>!k.endsWith('/')&&reviewed(k));
  const expected=files(base).filter(([k])=>reviewed(k));
  ensure(actual.length===expected.length&&new Set(actual).size===expected.length,'package_resource_set');
  const included=new Set(actual);
  for(const [key,file] of expected)
    ensure(included.has(key)&&fs.readFileSync(file).equals(build.read(key)),'package_resource_drift');
  return expected.length;
}
// Validate binding to the original archives, not just references in the candidate.
function specialSites(build,jars){
  const pins=new Map(),owners=new Map(),starts=new Set(require('./routing-sources.json'));
  function expect(key,hash){
    ensure(/^[a-f0-9]{64}$/.test(hash)&&(!pins.has(key)||pins.get(key)===hash),'ambiguous_site_pin');
    pins.set(key,hash);
  }
  for(const name of manifests){
    const data=json(build.read(name));
    const groups=name==='sky-v9.json'?['rider','conqueror','challenger'].map(k=>data[k]):[data];
    for(const group of groups)for(const [id,hash] of Object.entries(group.pins)){
      ensure(id.startsWith('dungeons_arise:'),'bad_special_namespace');
      expect('data/'+id.replace(':','/'),hash);
    }
  }
  const structures=pins.size;
  ensure(structures===213,'missing_site_pins');
  const fields=new Set(),jobs=new Set(),graves=new Set();
  for(const line of build.read('field-v1.tsv').toString('utf8').trim().split(/\r?\n/)){
    const parts=line.split('\t'),[id,template,,,,,hash,tier]=parts;
    ensure(parts.length===9&&!fields.has(id),'field_template');
    fields.add(id);
    const house=tier==='0';
    if(house){
      ensure(/^(desert|plains|savanna|snowy|taiga)_(electrician|engineer|gunsmith|machinist|outfitter)$/.test(id)
        &&template==='village/houses/'+id,'invalid_house');
      jobs.add(id);
    }else{
      ensure(id.startsWith('grave')&&starts.has('born_in_chaos_v1:'+id),'invalid_grave');
      graves.add(id);
    }
    expect('data/'+(house?'immersiveengineering':'born_in_chaos_v1')+'/structures/'+template+'.nbt',hash);
  }
  ensure(jobs.size===25&&graves.size===19&&pins.size===257,'field_pin_count');
  for(const jar of jars)for(const name of jar.names)if(pins.has(name)){
    ensure(!owners.has(name),'duplicate_site_origin');
    owners.set(name,jar);
  }
  for(const [name,hash] of pins){
    ensure(owners.has(name),'missing_site_origin');
    ensure(crypto.createHash('sha256').update(owners.get(name).read(name)).digest('hex')===hash,'changed_site_origin');
  }
  return {structures,fields:fields.size,checked:pins.size};
}
function inspectCandidate(z){
  const mix=json(z.read('expedition_bridge.mixins.json'));
  ensure(mix.required===true&&mix.injectors.defaultRequire===1&&equal(mix,read(base,'expedition_bridge.mixins.json')),'weak_mixin_config');
  const names=new Set(z.names),prefix=mix.package.replaceAll('.','/')+'/';
  for(const hook of ['NaturalStructure','CareerVillage','CareerPiece','FieldRestock','FarmWork','PumpkinBreak','PumpkinElixir','PumpkinPhases','PumpkinFinale','PumpkinFollowers','ChillingImpact'])
    ensure(mix.mixins.includes(hook+'Mixin'),'required_mixin_missing');
  for(const hook of [...mix.mixins,...mix.client])ensure(names.has(prefix+hook+'.class'),'mixin_class_missing');
  const pkg='dev/expedition/bridge/';
  for(const name of ['domain/ReleaseSites','portal/FirstVisitWaiters','portal/ManagedTransit',
      'portal/PocketImpact','portal/GarrisonPursuit','portal/GarrisonRoute','portal/PursuitSample',
      'portal/ReturnWindow','portal/EntryApproach','content/wda/AviarySlices',
      'portal/LandingClaim','portal/LivingReturnFallback','portal/SafeLanding','domain/TravelOperation','domain/TravelLedger',
      'content/wda/TechSupplyPilot','content/wda/CrateAccess','content/wda/WdaBuildQueue','content/wda/TowerPreflight',
      'content/wda/KayraLayout','content/wda/SkyLayout','content/wda/AviaryLayout','content/wda/MiningLayout','content/wda/FoundryLayout',
      'portal/PumpkinRecovery','portal/PumpkinSummons','portal/PumpkinFollowers','worldgen/TowerRouting',
      'domain/ExternalSiteBatch','diagnostics/StateAuditCommands','worldgen/RoutingPair','worldgen/RoutingAudit',
      'content/wda/FieldInspection','domain/FieldTrace','storage/FieldTraceNbt','worldgen/VillageHousing',
      'content/wda/ResidentInspection','content/wda/ResidentPlacement','domain/ResidentTrace','storage/ResidentTraceNbt',
      'worldgen/FarmInspection','worldgen/FarmSite','worldgen/FarmWork','worldgen/FarmProcessor'])
    ensure(names.has(pkg+name+'.class'),'bridge_class_missing');
  ensure(z.read(pkg+'domain/ExternalSiteBatch.class').includes('external_sites_v11'),'old_catalog');
  const data=z.names.filter(x=>x.startsWith(catalog)&&x.endsWith('.json'));
  ensure(data.length===33&&data.every(x=>equal(json(z.read(x)),read(base,x))),'catalog_drift');
  const defaults=json(z.read(settings));
  ensure(defaults.enabled===false&&defaults.external_site_batch===undefined&&!defaults.field_edition,'unsafe_defaults');
  ensure(![tiers,type,dimension].some(x=>names.has(x)),'test_data_bundled');
  ensure(z.read(pkg+'worldgen/TowerRouting.class').includes('domain/ReleaseSites')
    &&z.read(pkg+'content/wda/TechSupplyPilot.class').includes('releaseSession'),'missing_release_path');
  for(const owner of ['ManagedTransit','LivingReturnFallback']){
    const body=z.read(pkg+'portal/'+owner+'.class');
    ensure(body.includes('portal/LandingClaim')&&body.includes('available'),'missing_landing_guard');
  }
  for(const [owner,refs] of Object.entries({
    'portal/ManagedTransit':['routeClear','portal/EntryApproach','stillClear','sourceTerrain'],
    'portal/LivingReturnFallback':['connectionClear','returnTerrain','getPrivatePocketExit'],
    'portal/SafeLanding':['portal/ReturnWindow','awayFromGateway'],
    'portal/PocketCensus':['portal/PocketImpact'],
    'portal/PocketImpact':['playerFooting','chillingImpact'],
    'portal/GarrisonPursuit':['stillWalkable','portal/PursuitSample'],
    'mixin/ChillingImpactMixin':['portal/PocketImpact','expedition$impactMove','expedition$impactSync']
  })){
    const body=z.read(pkg+owner+'.class');
    ensure(refs.every(ref=>body.includes(ref)),'missing_safety_path');
  }
  return {defaults,reviewedResources:resources(z),baseMaps:data.length-2,mixins:mix.mixins.length+mix.client.length};
}
function folder(dir){
  const entries=new Map(files(dir));
  return {names:[...entries.keys()],read:k=>fs.readFileSync(entries.get(k))};
}
// Check the actual saved dimension, independently of the overlays currently on disk.
// The 1.20.1 dimension codec drops unused seed=0 fields in both blank and fixed generators.
function savedWorld(data){
  const risks=[],gen=data.WorldGenSettings;
  if(data.Version?.Id!==3465||data.Version?.Name!=='1.20.1'||data.Version?.Snapshot!==0)risks.push('world_version');
  if(gen?.generate_features!==1)risks.push('structures_disabled');
  const dims=gen?.dimensions;
  if(!['overworld','the_nether','the_end'].every(x=>dims?.['minecraft:'+x]))risks.push('missing_source_dimension');
  const saved=dims?.['dimdoors:dungeon_pockets'];
  const ref=read(__dirname,'test-packs/tall-exploration',dimension);
  const actual=saved&&JSON.parse(JSON.stringify(saved));
  for(const node of [ref.generator,ref.generator.biome_source,actual?.generator,actual?.generator?.biome_source])
    if(node?.seed===0||node?.seed==='0')delete node.seed;
  const tall=equal(ref,actual);
  if(!tall)risks.push('saved_pocket_mismatch');
  return {savedTallType:tall,structuresEnabled:gen?.generate_features===1,risks};
}
function naturalLayout(text){
  const rows=new Map(),risks=new Set();
  let inSection=false,seen=false;
  for(const raw of text.split(/\r?\n/)){
    const line=raw.split('#')[0].trim();
    if(!line)continue;
    if(line.startsWith('[')){
      inSection=line==='[natural_entrances]';
      if(inSection&&seen)risks.add('duplicate_natural_section');
      if(inSection)seen=true;
      continue;
    }
    if(!inSection)continue;
    const match=/^([a-z_]+)\s*=\s*(.+)$/.exec(line);
    if(!match||rows.has(match[1])){risks.add('ambiguous_natural_config');continue;}
    rows.set(match[1],match[2]);
  }
  function int(key,min,max){
    const value=rows.get(key);
    if(!/^\d+$/.test(value)||Number(value)<min||Number(value)>max)risks.add('natural_layout_invalid');
    return Number(value);
  }
  const RegionChunks=int('region_chunks',4,64),MinDistance=int('minimum_distance_blocks',16,256);
  const MinAttempts=int('min_attempts',1,4),MaxAttempts=int('max_attempts',MinAttempts,4);
  let weights;
  try{weights=JSON.parse(rows.get('door_weights'));}catch{}
  if(!Array.isArray(weights)||weights.length!==7||!weights.every(n=>Number.isSafeInteger(n)&&n>=0&&n<=1000000)
    ||!weights.some(n=>n>0))risks.add('natural_weights_invalid');
  else if(weights.some(n=>!n))risks.add('door_type_disabled');
  return {risks:[...risks],layout:{RegionChunks,MinDistance,MinAttempts,MaxAttempts,Weights:weights}};
}
function configRisks(text){return naturalLayout(text).risks;}
// Placement uses persisted policy, even when the TOML has since changed.
// Compare the saved cell size once, including the settlement-only one-third transform.
function ledgerRisks(data,config){
  const hazards=new Set(),seen=new Set();
  if(data.Schema!==7||!Array.isArray(data.NaturalPolicies))
    return {risks:['unsupported_ledger'],policies:null,receipts:null};
  const travel=require('./build-review.cjs');
  const trips=travel.transit(data);
  if(trips.issues.length||travel.collisions(data.Portals).length)hazards.add('ledger_conflict');
  if(trips.prepared||trips.landed)hazards.add('pending_travel_review');
  if(data.Portals.some(p=>p.BossDropPermit&&(!Array.isArray(p.DefeatedBosses)
      ||!p.DefeatedBosses.includes(p.BossDropPermit))))hazards.add('boss_settlement_review');
  if(data.Portals.some(p=>p.Phase==='CLOSED'&&(p.Kind==='EXPLORATION'||!p.HasArrived||!p.Participants.length
      ||p.Participants.some(v=>v.State!=='EXITED')||p.ReturnAnchors.some(a=>a.InLivingSpace))))hazards.add('unsafe_closure');
  if(data.Portals.some(p=>p.Phase==='FAILED'))hazards.add('isolated_failure');
  if(data.Portals.some(p=>['PREPARING','RESERVED','GENERATING'].includes(p.Phase)))hazards.add('interrupted_generation');
  if(data.Portals.some(p=>p.Phase==='CLOSING'))hazards.add('pending_closure');
  if(data.Portals.some(p=>!['NEW','PREPARING','RESERVED','GENERATING','READY','FAILED','CLOSING','CLOSED'].includes(p.Phase)))
    hazards.add('unknown_portal_phase');
  const {layout,risks}=naturalLayout(config);
  const weights=new Map([['minecraft:overworld',layout.Weights],
    ['minecraft:the_nether',[150,150,300,250,100,25,25]],['minecraft:the_end',[150,50,250,350,150,25,25]]]);
  for(const {Dimension:d,Policy:p} of data.NaturalPolicies){
    if(!weights.has(d)||seen.has(d)||!p){hazards.add('invalid_pinned_dimension');continue;}
    seen.add(d);
    const settlement=Object.hasOwn(p,'SettlementLayout');
    if(settlement&&(d!=='minecraft:overworld'||p.SettlementLayout!==2))hazards.add('invalid_pinned_layout');
    const chunks=settlement?Math.max(4,Math.floor(layout.RegionChunks/3)):layout.RegionChunks;
    if(risks.length||p.RegionChunks!==chunks||p.MinDistance!==layout.MinDistance||p.MinAttempts!==layout.MinAttempts
      ||p.MaxAttempts!==layout.MaxAttempts||!equal(p.Weights,weights.get(d)))hazards.add('pinned_layout_drift');
  }
  return {risks:[...hazards],policies:seen.size,receipts:trips.prepared+trips.landed};
}
function worldLayers(dir){
  real(dir,true);
  const data=readNbt(fs.readFileSync(real(path.join(dir,'level.dat')))).Data;
  const list=data.DataPacks.Enabled;
  const saved=savedWorld(data);
  if(data.DataPacks.Disabled?.some(id=>list.includes(id)))saved.risks.push('pack_list_conflict');
  ensure(Array.isArray(list)&&new Set(list).size===list.length,'pack_list');
  const layers=[];
  for(const id of list.filter(x=>x.startsWith('file/'))){
    const key=id.slice(5);
    ensure(key&&!/[\\/:]/.test(key)&&key!=='.'&&key!=='..','invalid_pack_name');
    const file=path.join(real(path.join(dir,'datapacks'),true),key);
    const z=key.endsWith('.zip')?archive(real(file)):folder(file);
    ensure(z.names.includes('pack.mcmeta'),'pack_metadata_missing');
    layers.push(z);
  }
  return {layers,saved,mods:list.filter(x=>x.startsWith('mod:')),builtin:list.filter(x=>!x.startsWith('file/')&&!x.startsWith('mod:'))};
}
function natural(text){
  let section='',enabled;
  for(const raw of text.split(/\r?\n/)){
    const line=raw.split('#')[0].trim();
    if(line.startsWith('['))section=line;
    if(section!=='[natural_entrances]'||!/^enabled\s*=/.test(line))continue;
    ensure(enabled===undefined&&/^enabled\s*=\s*(true|false)$/.test(line),'ambiguous_natural_config');
    enabled=line.endsWith('true');
  }
  ensure(enabled!==undefined,'missing_natural_config');
  return enabled;
}
// Account for the known city tables only at their KubeJS installation paths.
// A file pack with the same names must still trip the overlay guard, even for identical JSON.
function kubeLayer(data,hazards){
  const module=read(__dirname,'../integration/modules/city_supplies.json');
  const trusted=new Set();
  for(const [key,value] of Object.entries(module.resources)){
    ensure(/^kubejs\/data\/(?:expedition\/loot_tables\/.*|lostcities\/lostcities\/conditions\/chestloot)\.json$/.test(key),'city_source_layout');
    const name=key.slice('kubejs/data/'.length);
    if(!data.names.includes(name))hazards.add('missing_city_resource');
    else if(!equal(json(data.read(name)),value))hazards.add('changed_city_resource');
    else trusted.add(name);
  }
  ensure(Object.keys(module.resources).length===38,'city_source_count');
  return {names:data.names.filter(n=>!trusted.has(n)).map(n=>'data/'+n),read:n=>data.read(n.slice(5))};
}
// Only allow the three reviewed overlays. Conflicting pack order is not a proof of compatibility.
function overlays(layers,defaults){
  const resources=new Map(),risks=new Set();
  for(const z of layers){
    if(z.names.includes('pack.mcmeta')){
      const meta=json(z.read('pack.mcmeta'));
      if(meta.filter||meta.overlays)risks.add('pack_filter_or_overlay');
      if(meta.pack?.pack_format!==15)risks.add('unreviewed_pack_format');
    }
    for(const key of z.names){
      if(key.endsWith('/')||!key.startsWith('data/'))continue;
      if([settings,dimension,type,tiers].includes(key)){
        if(resources.has(key))risks.add('duplicate_overlay');
        resources.set(key,json(z.read(key)));
      }else if(owns(key)||key.startsWith(catalog)||/^data\/[^/]+\/(?:worldgen\/|tags\/worldgen\/|forge\/(?:biome|structure)_modifier\/|dimension(?:_type)?\/|structures\/)/.test(key))
        risks.add('unreviewed_worldgen');
      else if(key.startsWith('data/expedition_bridge/'))risks.add('bridge_overlay');
      else if(/^data\/[^/]+\/(?:expedition_tech|expedition_dungeons|loot_tables|loot_modifiers|pockets|tags\/items)\//.test(key))
        risks.add('unreviewed_rewards_or_pockets');
      if(key.startsWith('data/lostcities/lostcities/'))risks.add('unreviewed_city_overlay');
      if(/^data\/minecraft\/tags\/functions\/(?:load|tick)\.json$/.test(key))risks.add('automatic_functions');
    }
  }
  const s=resources.has(settings)?resources.get(settings):defaults;
  ensure(s&&typeof s==='object'&&!Array.isArray(s),'invalid_settings');
  const {enabled,external_site_batch:batch,field_edition:field,...other}=s;
  const {enabled:ignored,...expected}=defaults;
  if(!equal(other,expected))risks.add('catalog_override');
  if(enabled!==true)risks.add('catalog_closed');
  if(batch!=='external_sites_v11')risks.add('missing_v11');
  if(field!=='grass_v1')risks.add('missing_grass');
  const height=[dimension,type].every(x=>equal(resources.get(x),read(__dirname,'test-packs/tall-exploration',x)));
  if(!height)risks.add('height_unverified');
  const budget=equal(resources.get(tiers),read(__dirname,'loot-budget/tiers/pilot-pack',tiers));
  if(!budget)risks.add('tiers_unverified');
  return {height512:height,tiers15:budget,catalogEnabled:enabled===true,v11:batch==='external_sites_v11',grass:field==='grass_v1',risks:[...risks]};
}
function audit(instance,candidate,world){
  real(instance,true);
  const mods=real(path.join(instance,'mods'),true);
  const rows=[],jars=[];
  for(const file of fs.readdirSync(mods).filter(x=>/\.jar$/i.test(x))){
    const z=archive(real(path.join(mods,file)));
    rows.push({file,sha256:z.sha256});
    if(file.toLowerCase()!==bridge)jars.push(z);
  }
  const {installed,...inventory}=pinned(rows);
  const source=origins(jars);
  const build=archive(real(candidate));
  const {defaults,...candidateInfo}=inspectCandidate(build);
  const special=specialSites(build,jars);
  const config=fs.readFileSync(real(path.join(instance,'config','expedition-bridge-common.toml')),'utf8');
  const enabled=natural(config);
  const hazards=new Set(configRisks(config));
  if(installed!==build.sha256)hazards.add('candidate_not_installed');
  if(!enabled)hazards.add('natural_closed');
  const layers=[];
  const kube=path.join(instance,'kubejs');
  if(fs.existsSync(kube)){
    real(kube,true);
    const data=folder(path.join(kube,'data'));
    layers.push(kubeLayer(data,hazards));
    // Scripts can register resources dynamically. Pin reviewed server scripts rather than executing them.
    const reviewed=new Map([
      ['server_scripts/expedition_guide.js','0f3a293db5ba032bc1616638d6cf6a30510fbc1f414cf3e6158544fb3d958d6e'],
      ['startup_scripts/example.js','395c96d3ddd178821db851f387e91560e606ea752177f66d2016f12bd0542b8f'],
      ['startup_scripts/expedition_items.js','27cf7c88e6b2fca86baf42335e2542f20e78c792ed46bfad35322be45b6cbccc']
    ]);
    for(const sub of ['server_scripts','startup_scripts'])for(const [file,absolute] of files(path.join(kube,sub))){
      if(!/\.js$/i.test(file))continue;
      const key=sub+'/'+file;
      if(reviewed.get(key)!==crypto.createHash('sha256').update(fs.readFileSync(absolute)).digest('hex'))hazards.add('unreviewed_script');
      reviewed.delete(key);
    }
    if(reviewed.size)hazards.add('missing_script');
  }else hazards.add('missing_kubejs');
  let packs=0,savedTallType=null,structuresEnabled=null,pinnedLayouts=null,travelReceipts=null;
  if(world){
    const active=worldLayers(world);
    const folder=path.join(world,'data');
    if(fs.existsSync(folder)){
      const file=path.join(real(folder,true),'expedition_bridge.dat');
      if(fs.existsSync(file)){
        const history=ledgerRisks(readNbt(fs.readFileSync(real(file))).data,config);
        pinnedLayouts=history.policies;travelReceipts=history.receipts;
        history.risks.forEach(x=>hazards.add(x));
      }
    }
    packs=active.layers.length;
    ({savedTallType,structuresEnabled}=active.saved);
    active.saved.risks.forEach(x=>hazards.add(x));
    layers.push(...active.layers);
    const builtins=new Set(['vanilla','builtin/classic','builtin/default','create:dynamic_data',
      'expedition_wda_resource_aliases','mutantmonsters:biome_modifications','tacz_resources']);
    if(active.builtin.some(k=>!builtins.has(k)))hazards.add('unreviewed_builtin');
    if(!active.builtin.includes('vanilla'))hazards.add('missing_vanilla');
    if(!active.builtin.includes('expedition_wda_resource_aliases'))hazards.add('missing_aliases');
    for(const mod of ['expedition_bridge','dungeons_arise','born_in_chaos_v1','apotheosis','dimdoors','immersiveengineering','kubejs','lostcities','create','forge'])
      if(!active.mods.includes('mod:'+mod))hazards.add('mod_data_missing');
    if(fs.existsSync(path.join(world,'expedition-development-world.json')))hazards.add('development_world');
    if(fs.existsSync(path.join(world,'expedition-tower-routing.json')))hazards.add('trial_marker');
    if(fs.existsSync(path.join(world,'expedition-routing-pair.json')))hazards.add('comparison_marker');
  }else hazards.add('world_unchecked');
  const {risks,...overlay}=overlays(layers,defaults);
  risks.forEach(x=>hazards.add(x));
  return {schema:1,...inventory,source,special,pinnedLayouts,travelReceipts,savedTallType,structuresEnabled,candidateSha256:build.sha256,...candidateInfo,installedMatches:installed===build.sha256,
    naturalEnabled:enabled,worldChecked:!!world,activeFilePacks:packs,...overlay,blockers:[...hazards].sort(),
    offlinePrerequisitesMet:hazards.size===0,runtimeAcceptancePassed:false};
}
module.exports={audit,ledgerRisks,kubeLayer,pinned,origins,sourceIndex,inspectCandidate,overlays,natural,worldLayers,specialSites,savedWorld,configRisks};
if(require.main===module){
  const args=process.argv.slice(2);
  function get(key){const i=args.indexOf(key);if(i>=0){ensure(args[i+1]&&!args[i+1].startsWith('--'),'missing_argument');return args[i+1];}}
  try{
    const keys=new Set();
    for(let i=0;i<args.length;i++){
      const k=args[i];
      ensure(!keys.has(k)&&['--instance','--world','--candidate','--require-ready'].includes(k),'invalid_argument');
      keys.add(k);
      if(k!=='--require-ready')i++;
    }
    ensure(keys.has('--instance')&&keys.has('--candidate'),'missing_argument');
    const report=audit(get('--instance'),get('--candidate'),get('--world'));
    console.log(JSON.stringify(report,null,2));
    if(args.includes('--require-ready')&&!report.offlinePrerequisitesMet)process.exitCode=2;
  }catch(e){
    console.error('Preflight failed',e.code||(/^[a-z_]+$/.test(e.message)?e.message:'invalid_input'));
    process.exitCode=1;
  }
}
