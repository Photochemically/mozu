'use strict';
const {prefix}=require('./settlement-grid.cjs');
// Offline staging only. Every output is new, beneath the ignored bridge build directory.
const fs=require('node:fs'), path=require('node:path'), crypto=require('node:crypto');
const {isDeepStrictEqual:equal}=require('node:util');
const {readNbt}=require('./audit-lib.cjs');
const {cherry,random}=require('./field-landmarks.cjs');
const {audit,worldLayers}=require('./routing-preflight.cjs');
const {execFileSync}=require('node:child_process');
const marker='expedition-routing-pair.json',dev='expedition-development-world.json';
const output=path.join(__dirname,'bridge/build/routing-pairs');
const expected=['catalog_closed','missing_grass','missing_v11','natural_closed'];
function check(condition,reason){if(!condition)throw Error(reason);}
function plain(file,dir=false){
  const s=fs.lstatSync(file);
  check(!s.isSymbolicLink()&&(dir?s.isDirectory():s.isFile()),'unexpected_path_type');
  return file;
}
function stage(){
  for(const key of ['bridge','bridge/build','bridge/build/routing-pairs']){
    const file=path.join(__dirname,key);
    if(!fs.existsSync(file))fs.mkdirSync(file);
    plain(file,true);
  }
  const id=crypto.randomUUID(),dir=path.join(output,id);
  fs.mkdirSync(dir);
  return {id,dir};
}
function write(root,name,obj){
  const file=path.join(root,name);
  fs.mkdirSync(path.dirname(file),{recursive:true});
  fs.writeFileSync(file,JSON.stringify(obj,null,2)+'\n',{flag:'wx'});
}
function pack(){
  const dir=path.join(stage().dir,'mozu-routing-lab');
  write(dir,'pack.mcmeta',{pack:{pack_format:15,description:'mozu 分流对照专用 · 探索口袋 512 格与 15% 分级'}});
  for(const name of ['data/dimdoors/dimension/dungeon_pockets.json',
                     'data/expedition_bridge/dimension_type/tall_exploration.json',
                     'data/expedition_bridge/expedition_tech/tiers.json']){
    const source=name.endsWith('tiers.json')?'loot-budget/tiers/pilot-pack':'test-packs/tall-exploration';
    write(dir,name,JSON.parse(fs.readFileSync(path.join(__dirname,source,name),'utf8')));
  }
  return {dir,installed:false};
}
function inspectSave(data,ledger,profile){
  const gen=data.WorldGenSettings;
  check(typeof gen.seed==='string'&&BigInt.asIntN(64,BigInt(gen.seed)).toString()===gen.seed,'seed_invalid');
  check(typeof data.Time==='string'&&BigInt(data.Time)>=0n&&BigInt(data.Time)<=24000n,'use_fresh_world');
  check(gen.generate_features===1&&gen.dimensions?.['minecraft:overworld']?.generator?.type==='minecraft:noise'
    &&gen.dimensions?.['dimdoors:dungeon_pockets']?.type==='expedition_bridge:tall_exploration','world_settings');
  const lc=profile.replace(/\r/g,'');
  for(const [key,value] of [['selectedProfile','mozu_survival'],['selectedCustomJson','']]){
    const found=lc.split('\n').map(x=>x.trim()).filter(x=>x.startsWith(key));
    check(found.length===1&&found[0].split('=').length===2&&found[0].split('=')[0].trim()===key
      &&found[0].split('=')[1].trim()==='"'+value+'"','profile_mismatch');
  }
  if(ledger!==null){
    check(ledger?.Schema===8||ledger?.Schema===7,'unknown_ledger');
    for(const key of ['Portals','Travel','NaturalPolicies','NaturalAttempts','PendingChunks'])
      check(Array.isArray(ledger[key])&&!ledger[key].length,'prior_entrance_activity');
    check(!ledger.NaturalPolicy,'prior_policy');
  }
  return {gen,packs:data.DataPacks.Enabled,difficulty:data.Difficulty,profile:lc};
}
function inspect(instance,jar,name){
  check(name&&name===path.basename(name)&&!/[\\/:]/.test(name)&&!/[. ]$/.test(name),'save_basename_required');
  const saves=plain(path.join(instance,'saves'),true);
  const dir=plain(path.join(saves,name),true);
  check(path.basename(fs.realpathSync.native(dir))===name,'save_case_mismatch');
  const result=audit(instance,jar,dir);
  check(equal(result.blockers,expected),'pair_prerequisites: '+result.blockers.join(','));
  const data=readNbt(fs.readFileSync(plain(path.join(dir,'level.dat')))).Data;
  const state=path.join(plain(path.join(dir,'data'),true),'expedition_bridge.dat');
  const ledger=fs.existsSync(state)?readNbt(fs.readFileSync(plain(state))).data:null;
  const config=plain(path.join(dir,'serverconfig'),true);
  const profile=fs.readFileSync(plain(path.join(config,'lostcities-server.toml')),'utf8');
  const settings=inspectSave(data,ledger,profile);
  const {layers}=worldLayers(dir);
  check(layers.length===1,'only_combined_lab_pack');
  const layer=layers[0];
  const names=layer.names.filter(f=>!f.endsWith('/')).sort();
  check(equal(names,['data/dimdoors/dimension/dungeon_pockets.json','data/expedition_bridge/dimension_type/tall_exploration.json',
    'data/expedition_bridge/expedition_tech/tiers.json','pack.mcmeta']),'unexpected_pack_files');
  const files=names.map(k=>crypto.createHash('sha256').update(layer.read(k)).digest('hex'));
  return {settings,files,bridge:result.candidateSha256};
}
function scout(seed,careers=false,settlements=false){
  check(typeof seed==='string'&&BigInt.asIntN(64,BigInt(seed)).toString()===seed,'seed_invalid');
  const java=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','java'):'java';
  const farms=settlements?require('./farm-scout.cjs').areas(seed,true).windows:[];
  const targets=farms.map(w=>'farm:'+w.center.map(x=>Math.floor(x/16)).join(':'));
  const text=execFileSync(java,['-cp','bridge/build/classes/java/main','tools/RoutingScout.java',...(careers?['careers']:[]),...(settlements?['settlements',...targets]:[])],
    {cwd:__dirname,encoding:'utf8',input:seed+'\n',timeout:60000,maxBuffer:4*1024*1024,windowsHide:true});
  const windows=[];
  for(const line of text.trim().split(/\r?\n/)){
    const [id,x,z,door,n,wild,extra]=line.split(' ');
    if(id==='CENTER')windows.push({centerX:+x,centerZ:+z,blockX:16*x+8,blockZ:16*z+8,slots:[],careers:[],...(door==='TICKET'?{ticketTargets:[]}:{})});
    else if(id==='CAREER'){
      const window=windows.at(-1),s=window.slots.at(-1),draw=cherry(x),roll=random(x,0x47524156454cn)(10000);
      check(s.door==='CHERRY'&&s.spaced&&draw.job===z&&draw.map===door&&roll===+n,'career_prediction_mismatch');
      const central=Math.max(Math.abs((s.x>>4)-window.centerX),Math.abs((s.z>>4)-window.centerZ))<=5;
      window.careers.push({id:s.id,x:s.x,z:s.z,central,...draw,roll});
    }
    else {
      if(settlements)check((wild==='true'||wild==='false')&&/^p(?:\d+(?:,\d+)*)?$/.test(extra),'ticket_preview');
      windows.at(-1).slots.push({id,x:+x,z:+z,door,spaced:+n>0,alternates:Math.max(0,n-1),
        ...(settlements?{wildTicket:wild==='true',pads:extra.length>1?extra.slice(1).split(',').map(Number):[]}:{})});
    }
  }
  for(const w of windows){
    const nearby=farms.find(f=>f.center[0]===w.blockX&&f.center[1]===w.blockZ);
    if(nearby)w.potentialConflict=nearby;
    if(w.ticketTargets){
      check(settlements&&!nearby,'unexpected_ticket_window');
      for(const s of w.slots){
        if(!s.spaced||!s.wildTicket||Math.max(Math.abs((s.x>>4)-w.centerX),Math.abs((s.z>>4)-w.centerZ))>4)continue;
        w.ticketTargets.push({id:s.id,x:s.x,z:s.z,door:s.door,
          shortPads:prefix(s.pads,s.x,s.z)});
      }
      check(w.ticketTargets.length>0,'ticket_target_missing');
    }
  }
  const targeted=windows.filter(w=>w.ticketTargets).length;
  check(targeted<=2&&windows.length>=3+targeted&&windows.length<=(careers?8:3)+targets.length+targeted&&windows.every(w=>w.slots.length),'layout_preview');
  return windows;
}
function pairMarkers(a,b,control,routed,id,settlements=false){
  check(control.toLowerCase()!==routed.toLowerCase(),'same_save');
  check(equal(a,b),'unequal_pair_settings');
  return Object.entries({control,routed}).map(([side,world])=>({
    format:settlements?'mozu_v11_pair_2':'mozu_v11_pair_1',pair:id,side,world,seed:a.settings.gen.seed
  }));
}
function prepare(instance,jar,control,routed,settlements=false){
  check(control.toLowerCase()!==routed.toLowerCase(),'same_save');
  const a=inspect(instance,jar,control), b=inspect(instance,jar,routed);
  const markers=pairMarkers(a,b,control,routed,crypto.randomUUID(),settlements);
  const windows=scout(a.settings.gen.seed,true,settlements);
  const {dir}=stage();
  write(dir,'layout.json',{schema:1,pair:markers[0].pair,windows,...(settlements?{settlements:2}:{})});
  for(const m of markers){
    const side=m.side;
    write(dir,path.join(side,dev),{schema:1,purpose:'l13_disposable_acceptance',allow_test_entrances:true});
    write(dir,path.join(side,marker),m);
  }
  return {dir,bridge:a.bridge,centers:windows.filter(w=>!w.ticketTargets).map(w=>[w.blockX,w.blockZ]),
    ...(settlements?{targetedOnly:windows.filter(w=>w.ticketTargets).map(w=>[w.blockX,w.blockZ])}:{}),
    installed:false,runtimeAcceptancePassed:false};
}
module.exports={prepare,pack,inspectSave,scout,pairMarkers};
if(require.main===module){
  const [cmd,...args]=process.argv.slice(2);
  if(cmd==='pack'&&!args.length)console.log(JSON.stringify(pack()));
  else if(cmd==='scout'&&args.length===1)console.log(JSON.stringify(scout(args[0]),null,2));
  else if(cmd==='careers'&&args.length===1){
    const windows=scout(args[0],true).map(({blockX,blockZ,careers},i)=>({blockX,blockZ,extra:i>=3,careers}));
    const jobs=new Set(windows.flatMap(w=>w.careers.filter(x=>x.central).map(x=>x.job)));
    const missing=['engineer','machinist','electrician','outfitter','gunsmith'].filter(x=>!jobs.has(x));
    console.log(JSON.stringify({windows,missing,terrainChecked:false,runtimeAcceptancePassed:false},null,2));
  }
  else if(cmd==='scout-settlements'&&args.length===1)console.log(JSON.stringify(scout(args[0],true,true),null,2));
  else if(cmd==='settlements'&&args.length===4)console.log(JSON.stringify(prepare(...args,true)));
  else if(cmd==='prepare'&&args.length===4)console.log(JSON.stringify(prepare(...args)));
  else throw Error('routing-lab.cjs pack | scout <seed> | scout-settlements <seed> | careers <seed> | (prepare|settlements) <instance> <candidate.jar> <control folder name> <routed folder name>');
}
