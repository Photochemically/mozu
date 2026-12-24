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
  return {wda,bic,apo,graves,houses};
}
function origins(jars){
  const {wda,bic,apo,graves,houses}=sourceIndex(jars);
  return {wda:wda.size,bic:bic.size,apotheosis:apo.size,graves,careerHouses:houses.size,farmRetained:true};
}
function inspectCandidate(z){
  const mix=json(z.read('expedition_bridge.mixins.json'));
  ensure(mix.required===true&&mix.injectors.defaultRequire===1&&equal(mix,read(base,'expedition_bridge.mixins.json')),'weak_mixin_config');
  const names=new Set(z.names),prefix=mix.package.replaceAll('.','/')+'/';
  for(const hook of ['NaturalStructure','CareerVillage','CareerPiece','FieldRestock','FarmWork','PumpkinBreak','PumpkinElixir','PumpkinPhases','PumpkinFinale','PumpkinFollowers'])
    ensure(mix.mixins.includes(hook+'Mixin'),'required_mixin_missing');
  for(const hook of [...mix.mixins,...mix.client])ensure(names.has(prefix+hook+'.class'),'mixin_class_missing');
  const pkg='dev/expedition/bridge/';
  for(const name of ['portal/PumpkinRecovery','portal/PumpkinSummons','portal/PumpkinFollowers','worldgen/TowerRouting',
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
  return {defaults,baseMaps:data.length-2,mixins:mix.mixins.length+mix.client.length};
}
function folder(dir){
  const entries=new Map(files(dir));
  return {names:[...entries.keys()],read:k=>fs.readFileSync(entries.get(k))};
}
function worldLayers(dir){
  real(dir,true);
  const list=readNbt(fs.readFileSync(real(path.join(dir,'level.dat')))).Data.DataPacks.Enabled;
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
  return {layers,mods:list.filter(x=>x.startsWith('mod:')),builtin:list.filter(x=>!x.startsWith('file/')&&!x.startsWith('mod:'))};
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
// Only allow the three reviewed overlays. Conflicting pack order is not a proof of compatibility.
function overlays(layers,defaults){
  const resources=new Map(),risks=new Set();
  for(const z of layers){
    if(z.names.includes('pack.mcmeta')){
      const meta=json(z.read('pack.mcmeta'));
      if(meta.filter||meta.overlays)risks.add('pack_filter_or_overlay');
    }
    for(const key of z.names){
      if(key.endsWith('/')||!key.startsWith('data/'))continue;
      if([settings,dimension,type,tiers].includes(key)){
        if(resources.has(key))risks.add('duplicate_overlay');
        resources.set(key,json(z.read(key)));
      }else if(owns(key)||key.startsWith(catalog)||/^data\/[^/]+\/(?:worldgen\/|tags\/worldgen\/|forge\/(?:biome|structure)_modifier\/|dimension(?:_type)?\/|structures\/)/.test(key))
        risks.add('unreviewed_worldgen');
      else if(key.startsWith('data/expedition_bridge/'))risks.add('bridge_overlay');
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
  const enabled=natural(fs.readFileSync(real(path.join(instance,'config','expedition-bridge-common.toml')),'utf8'));
  const hazards=new Set();
  if(installed!==build.sha256)hazards.add('candidate_not_installed');
  if(!enabled)hazards.add('natural_closed');
  const layers=[];
  const kube=path.join(instance,'kubejs');
  if(fs.existsSync(kube)){
    real(kube,true);
    const data=folder(path.join(kube,'data'));
    layers.push({names:data.names.map(n=>'data/'+n),read:n=>data.read(n.slice(5))});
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
  let packs=0;
  if(world){
    const active=worldLayers(world);
    packs=active.layers.length;
    layers.push(...active.layers);
    const builtins=new Set(['vanilla','builtin/classic','builtin/default','create:dynamic_data',
      'expedition_wda_resource_aliases','mutantmonsters:biome_modifications','tacz_resources']);
    if(active.builtin.some(k=>!builtins.has(k)))hazards.add('unreviewed_builtin');
    if(!active.builtin.includes('expedition_wda_resource_aliases'))hazards.add('missing_aliases');
    for(const mod of ['expedition_bridge','dungeons_arise','born_in_chaos_v1','apotheosis','dimdoors','immersiveengineering'])
      if(!active.mods.includes('mod:'+mod))hazards.add('mod_data_missing');
    if(fs.existsSync(path.join(world,'expedition-development-world.json')))hazards.add('development_world');
    if(fs.existsSync(path.join(world,'expedition-tower-routing.json')))hazards.add('trial_marker');
    if(fs.existsSync(path.join(world,'expedition-routing-pair.json')))hazards.add('comparison_marker');
  }else hazards.add('world_unchecked');
  const {risks,...overlay}=overlays(layers,defaults);
  risks.forEach(x=>hazards.add(x));
  return {schema:1,...inventory,source,candidateSha256:build.sha256,...candidateInfo,installedMatches:installed===build.sha256,
    naturalEnabled:enabled,worldChecked:!!world,activeFilePacks:packs,...overlay,blockers:[...hazards].sort(),
    offlinePrerequisitesMet:hazards.size===0,runtimeAcceptancePassed:false};
}
module.exports={audit,pinned,origins,sourceIndex,inspectCandidate,overlays,natural,worldLayers};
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
