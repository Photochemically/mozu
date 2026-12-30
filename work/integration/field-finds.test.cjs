'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const path=require('node:path'),vm=require('node:vm');
const {createHash}=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const {expand,ledger,modes}=require('./field-finds.cjs');
const original=require('./modules/field_finds.json');
const current=release(52),before=release(51);
const rows=JSON.parse(current.files.get(ledger).content).finds;
function pinned(prefix){
  const pin=require('../mod-audit/manifest.json').find(m=>m.file.startsWith(prefix));
  const jar=archive(path.join(process.env.MOZU_MODS_DIR,pin.file));
  assert.equal(jar.sha256,pin.sha256.toLowerCase());
  return jar;
}
const vanilla=archive(path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),
  'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');

test('0.52 only adds survey supplies, disabling it restores all 0.51 content',()=>{
  const {version,modules}=require('../../outputs/联动试用版-v0.51.0/模块清单.json');
  const old=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const manifest=require('../../outputs/联动试用版-v0.51.0/文件清单.json').files;
  assert.equal(old.files.size,manifest.length);
  for(const row of manifest)
    assert.equal(createHash('sha256').update(old.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.deepEqual(release(52,{field_finds:false}).files,before.files);
  assert.equal(current.files.size-before.files.size,29);
  assert.equal(current.items.size-before.items.size,4);
  assert.equal(current.book.pages.length,99);
  for(const [k,v] of before.files)if(!k.endsWith('.js')||k.includes('guide.js'))assert.deepEqual(current.files.get(k),v,k);
  const extra=[...current.files.keys()].filter(k=>!before.files.has(k));
  for(const key of extra)assert(key===ledger||key.includes('/recipes/powder_')||key.includes('/models/item/powder_'),key);
});

test('standalone startup registers ordinary stackable vials, no food, JEI, wearables or grants required',()=>{
  const bare=assemble({version:'0.52.0',modules:{field_finds:true}});
  assert.equal(bare.jeiInfo.size,0);
  assert.deepEqual(bare.files.get(ledger),current.files.get(ledger));
  const built=new Map();
  vm.runInNewContext(bare.files.get('kubejs/startup_scripts/expedition_items.js').content,{StartupEvents:{registry(kind,create){
    assert.equal(kind,'item');
    create({create(id){
      const data={};assert(!built.has(id));built.set(id,data);
      const builder={};
      for(const name of ['displayName','texture','parentModel','maxStackSize'])
        builder[name]=arg=>{assert(!data[name]);data[name]=arg;return builder;};
      return builder;
    }});
  }}});
  assert.equal(built.size,4);
  for(const mode of modes){
    const id='expedition_powder_'+mode;
    assert.deepEqual(built.get(id),{displayName:bare.items.get(id).name,texture:'minecraft:block/white_wool',
      parentModel:'expedition:item/powder_'+mode,maxStackSize:16});
    assert(current.jeiInfo.get('kubejs:'+id).lines.some(l=>l.includes('/mozu finds '+mode)));
  }
  const tips=new Map();
  vm.runInNewContext(bare.files.get('kubejs/client_scripts/expedition_tooltips.js').content,
    {ItemEvents:{tooltip:fn=>fn({add:(id,lines)=>tips.set(id,lines)})}});
  assert.equal(tips.size,16);
  for(const r of rows)assert(tips.get(r.input)[0].includes('×'+r.count+'  /mozu finds '+r.mode));
});

test('each powder has different relief, complete vanilla sprites and in-bounds geometry',()=>{
  const glyphs=new Set();
  for(const m of modes){
    const {textures,elements}=JSON.parse(current.files.get('kubejs/assets/expedition/models/item/powder_'+m+'.json').content);
    const marks=[];
    for(const e of elements){
      assert(e.from.every((x,i)=>0<=x&&x<e.to[i]&&e.to[i]<=16));
      for(const f of Object.values(e.faces)){
        const sprite=textures[f.texture.slice(1)];
        assert(vanilla.names.includes('assets/minecraft/textures/'+sprite.split(':')[1]+'.png'),sprite);
      }
      if(e.faces.north?.texture==='#ink')marks.push(e.from);
    }
    assert(marks.length>=7);
    glyphs.add(JSON.stringify(marks));
  }
  assert.equal(glyphs.size,4);
});

test('sources exist in locked block, archaeology, guardian and Born in Chaos loot pools',()=>{
  const born=pinned('born_in_chaos_');
  const enemies={rotten_fish:'corpse_fish',sea_terror_stomach:'glutton_fish',spiny_shell:'thornshell_crab',
    monster_flesh:'dread_hound',shattered_skull:'bonescaller',bloody_gadfly_eye:'bloody_gadfly'};
  function contains(obj,item){
    return obj && typeof obj==='object' && (obj.name===item && obj.type==='minecraft:item'
      || Object.values(obj).some(child=>contains(child,item)));
  }
  for(const {input} of rows){
    const [ns,id]=input.split(':'),mod=ns==='minecraft'?vanilla:born;
    assert(mod.names.includes('assets/'+ns+'/models/item/'+id+'.json'),id);
    if(ns!=='minecraft')assert(born.read('net/mcreator/borninchaosv/init/BornInChaosV1ModItems.class').includes(id),id);
    const pools=id==='brick'?['archaeology/trail_ruins_common','archaeology/desert_well']:
      id==='prismarine_shard'?['entities/guardian']:enemies[id]?['entities/'+enemies[id]]:['blocks/'+id];
    for(const pool of pools){
      const file='data/'+ns+'/loot_tables/'+pool+'.json';
      assert(contains(JSON.parse(mod.read(file)).pools,input),file);
    }
  }
  assert(vanilla.read('data/minecraft/loot_tables/blocks/glow_lichen.json').includes('minecraft:shears'));
});

test('alternative native recipes are deterministic sinks and do not feed an exchange or salvage loop',()=>{
  const create=pinned('create-'),ie=pinned('ImmersiveEngineering-');
  const mill=JSON.parse(create.read('data/create/recipes/milling/bone.json'));
  const crusher=JSON.parse(ie.read('data/immersiveengineering/recipes/crusher/clay.json'));
  assert.equal(rows.length,12);
  assert.equal(new Set(rows.map(r=>r.input)).size,12);
  for(const {item,mode,input,count} of rows){
    const key='powder_'+mode+'_'+input.split(':')[1];
    assert.deepEqual(current.recipes[key+'_mill'],{type:mill.type,processingTime:180,ingredients:[{item:input}],results:[{item,count}]});
    assert.deepEqual(current.recipes[key+'_crush'],{type:crusher.type,input:{item:input},energy:crusher.energy,result:{item,count},secondaries:[]});
    assert(!JSON.stringify(before.recipes).includes(item));
    assert(!rows.some(r=>r.input===item));
  }
  assert.deepEqual(rows.map(r=>r.count),[1,1,2,1,2,3,1,1,1,1,2,3]);
});

test('reject overlapping raw pools, cross-mode outputs, wrong counts, stale hints and path injection',()=>{
  for(const action of [
    m=>m.finds.reverse(),m=>m.finds[1].sources.pop(),m=>m.finds[1].sources[1]=m.finds[0].sources[0],
    m=>m.finds[0].sources[1].count=0,m=>m.finds[0].sources[1].count=9,m=>m.finds[0].sources[1].count=1.5,
    m=>m.finds[0].sources[1].input='minecraft:../../x',m=>m.finds[0].sources[1].input='kubejs:expedition_powder_ruin',
    m=>m.tooltips['minecraft:brick']=['×2'],m=>m.recipes={}
  ]){
    const mod=structuredClone(original);action(mod);assert.throws(()=>expand(mod));
  }
});

test('no direct or nested item-tag overlap with existing grinding, wheel or crusher inputs',()=>{
  const tags=new Map(),recipes=[];
  function inspect(file,recipe){
    if(['create:milling','create:crushing','immersiveengineering:crusher'].includes(recipe.type)){
      const input=recipe.input??recipe.ingredients;
      assert(input,file);
      recipes.push([file,input]);
    }
  }
  for(const prefix of [null,'create-','ImmersiveEngineering-','born_in_chaos_','Apotheosis-','silent-gear-',
    'dimdoors-','EnigmaticLegacy-','MutantMonsters']){
    const jar=prefix?pinned(prefix):vanilla;
    for(const file of jar.names){
      const tag=file.match(/^data\/([^/]+)\/tags\/items\/(.+)\.json$/);
      if(tag){
        const key=tag[1]+':'+tag[2];
        if(!tags.has(key))tags.set(key,new Set());
        for(const val of JSON.parse(jar.read(file)).values)
          tags.get(key).add(typeof val==='string'?val:val.id);
      }else if(/^data\/[^/]+\/recipes\/.+\.json$/.test(file)){
        const raw=jar.read(file).toString();
        if(/:(crushing|milling|crusher)"/.test(raw))inspect(file,JSON.parse(raw));
      }
    }
  }
  for(const [key,recipe] of Object.entries(before.recipes))inspect(key,recipe);
  const raw=new Set(rows.map(r=>r.input));
  const unsafe=new Set();
  for(let changed=true;changed;){
    changed=false;
    for(const [key,vals] of tags){
      if(unsafe.has(key))continue;
      if([...vals].some(id=>raw.has(id)||id.startsWith('#')&&unsafe.has(id.slice(1)))){
        unsafe.add(key);changed=true;
      }
    }
  }
  assert(recipes.length>=532);
  assert(unsafe.has('minecraft:stone_bricks'));
  function overlap(obj){
    if(!obj||typeof obj!=='object')return false;
    return raw.has(obj.item)||unsafe.has(obj.tag)||Object.values(obj).some(overlap);
  }
  assert.deepEqual(recipes.filter(([,input])=>overlap(input)),[]);
});
