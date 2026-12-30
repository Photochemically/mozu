'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const current=release(56),prior=release(55);
const key='kubejs/data/expedition/expedition_exchange/bestiary.json';
const entries=JSON.parse(current.files.get(key).content).bestiary;
const ids=entries.map(row=>row.entity);
const base=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
function mod(prefix){
  const file=require('../mod-audit/manifest.json').find(m=>m.file.startsWith(prefix));
  const jar=archive(path.join(process.env.MOZU_MODS_DIR,file.file));
  assert.equal(jar.sha256,file.sha256.toLowerCase());
  return jar;
}
const vanilla=archive(path.join(base,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const jars={minecraft:vanilla,born_in_chaos_v1:mod('born_in_chaos_'),mutantmonsters:mod('MutantMonsters-')};

test('removal restores the 0.55 build with original manifests and leaves progression untouched',()=>{
  const {modules,version}=require('../../outputs/联动试用版-v0.55.0/模块清单.json');
  const rebuilt=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.55.0/文件清单.json').files;
  assert.equal(rebuilt.files.size,files.length);
  for(const row of files)assert.equal(createHash('sha256').update(rebuilt.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.deepEqual(release(56,{field_bestiary:false}).files,prior.files);
  assert.equal(current.files.size,prior.files.size+1);
  for(const [name,value] of prior.files)if(!name.endsWith('.js'))assert.deepEqual(current.files.get(name),value,name);
  assert.deepEqual(current.items,prior.items);
  assert.deepEqual(current.recipes,prior.recipes);
  assert.equal(current.book.pages.length,99);
  assert.equal(current.book.pages.filter(p=>p.includes('/mozu notes')).length,1);
  assert(current.files.get('kubejs/server_scripts/expedition_guide.js').content.includes('expeditionGuideV0290'));
});
test('the book can run without logistics, route equipment, ingredients, JEI or the field guide',()=>{
  for(const field_bestiary of [true,false])for(const jei_information of [true,false])for(const field_guide of [true,false]){
    const b=release(56,{field_bestiary,jei_information,field_guide,field_survey:false,field_rations:false,
      field_finds:false,field_departure:false,field_journey:false,field_logistics:false,field_barter:false});
    assert.equal(b.files.has(key),field_bestiary);
    assert.equal(b.jeiInfo.has('minecraft:book'),field_bestiary && jei_information);
    assert.equal(!!b.book,field_guide);
    if(b.book)assert.equal(b.book.pages.some(p=>p.includes('/mozu notes')),field_bestiary);
    assert.equal(b.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('异闻录'),field_bestiary);
  }
});
test('first page keeps its related links within fourteen lines under all trip switches',()=>{
  const flags=['field_rations','field_departure','field_logistics','field_journey'];
  for(let mask=0;mask<16;mask++){
    const built=release(56,Object.fromEntries(flags.map((name,i)=>[name,!!(mask&(1<<i))])));
    const page=built.book.pages.map(require('./guide.cjs').plain).find(p=>p.startsWith('初次进入'));
    assert(page.includes('/mozu notes'));
    const lines=page.split('\n').reduce((n,row)=>n+Math.max(1,Math.ceil([...row].reduce((sum,k)=>sum+(k.charCodeAt(0)<128?6:10),0)/110)),0);
    assert(lines<=14,'flags '+mask+' lines '+lines);
  }
});
test('all twenty species have real names and the fifteen modded types appear in the pinned registry classes',()=>{
  const classes={
    born_in_chaos_v1:'net/mcreator/borninchaosv/init/BornInChaosV1ModEntities.class',
    mutantmonsters:'fuzs/mutantmonsters/init/ModRegistry.class'
  };
  for(const [owner,expected] of Object.entries({minecraft:5,born_in_chaos_v1:11,mutantmonsters:4})){
    const jar=jars[owner],en=JSON.parse(jar.read('assets/'+owner+'/lang/en_us.json').toString());
    const matching=ids.filter(id=>id.startsWith(owner+':'));
    assert.equal(matching.length,expected);
    for(const id of matching){
      assert(en['entity.'+id.replace(':','.')],id);
      if(classes[owner]){
        const text=Buffer.from(id.split(':')[1]);
        const prefix=Buffer.from([1,0,text.length]);
        assert(jar.read(classes[owner]).includes(Buffer.concat([prefix,text])),id);
      }
    }
  }
  for(const item of ['book','writable_book','spyglass'])assert(vanilla.names.includes('assets/minecraft/models/item/'+item+'.json'));
});
test('every material hint occurs in the actual drop table for that exact entity',()=>{
  const desk=src('BestiaryDesk');
  const section=desk.slice(desk.indexOf('static String clue'),desk.indexOf('private static void materials'));
  const hints=new Map();
  for(const [,keys,item] of section.matchAll(/case ([^;]+?) -> "([^"]+)";/g)){
    for(const [,id] of keys.matchAll(/"([^"]+)"/g)){
      assert(ids.includes(id) && !hints.has(id),id);
      hints.set(id,item);
      const [owner,mob]=id.split(':');
      const loot=JSON.parse(jars[owner].read('data/'+owner+'/loot_tables/entities/'+mob+'.json').toString());
      assert(loot.pools.some(p=>p.entries.some(e=>e.type==='minecraft:item' && e.name===item)),id+' / '+item);
    }
  }
  assert.equal(hints.size,10);
  const powders=require('./modules/field_finds.json').finds,food=require('./modules/field_rations.json').rations;
  const barter=JSON.parse(current.files.get('kubejs/data/expedition/expedition_exchange/barter.json').content).support;
  assert.equal(barter.item,'minecraft:bone');
  assert.equal(current.recipes.dark_metal_pile_compacting.ingredients.length,9);
  assert.equal(current.recipes.dark_metal_arc_smelting.input.item,current.recipes.dark_metal_pile_compacting.results[0].item);
  for(const id of new Set(hints.values())){
    if(id.startsWith('minecraft:'))continue;
    assert(food.some(r=>r.basin===id)||JSON.stringify(powders).includes('"'+id+'"')||
      current.recipes.dark_metal_pile_compacting.ingredients.every(x=>x.item===id),id);
  }
});
test('mechanic diagnostics match the actual bridge schema and never chase other entities',()=>{
  const srcRoot=path.resolve(__dirname,'../l13/bridge/src/main/java/dev/expedition/bridge');
  const bridge=fs.readFileSync(path.join(srcRoot,'portal/MechanicState.java'),'utf8');
  const rules=fs.readFileSync(path.join(srcRoot,'domain/MechanicRegistry.java'),'utf8');
  assert(rules.includes('MAX_ACTIVE=2'));
  for(const name of ['expedition_bridge:mechanic_state','expedition_bridge:mechanic_','Portal','Unit','Ids',
    'Native','ArmorPool','FrenzyTriggered','FrenzyWarned','armor','tough','tough_rare','guard','strong','frenzy','symbiosis','adaptation']){
    for(const s of [bridge,src('BestiaryTraits')])assert(s.includes('"'+name+'"'),name);
  }
  assert.doesNotMatch(src('BestiaryTraits'),/put\w*\(|getEntity\(|getLevel\(|getChunk/);
});
test('spyglass mode only runs on the existing reading; no forced loads, damage, player marks or trades',()=>{
  const survey=src('FieldSurvey'),watch=src('BestiaryWatch'),desk=src('BestiaryDesk');
  assert.match(survey,/FieldLens\.DELAY[\s\S]+BestiaryWatch\.observe[\s\S]+FieldFind\.of[\s\S]+marks\.remember/);
  assert.match(watch,/MAIN_HAND[\s\S]+Items\.BOOK[\s\S]+Items\.WRITABLE_BOOK[\s\S]+look\(p,equipped\)/);
  assert.match(watch,/LivingEntity\.class[\s\S]+LIMIT\+1[\s\S]+nearest\([\s\S]+instanceof Mob[\s\S]+isInvisibleTo/);
  assert(watch.includes('getChunkNow') && watch.includes('getWorldBorder()'));
  assert(desk.includes('journal.rank(id)==Rank.STUDIED && item.equals(clue(id))'));
  assert.match(desk,/if\(!present\(id\)\|\|journal\.rank\(id\)==Rank.UNKNOWN\)return fail/);
  for(const body of [watch,desk,src('BestiarySight'),src('Bestiary')]){
    assert.doesNotMatch(body,/getChunk\(|getAllEntities\(|setGlowingTag|setTarget\(|setHealth\(|getAllPlayers\(|setItem\(|\.shrink\(|PlayerTickEvent|addItem\(|giveItem\(/);
  }
});
