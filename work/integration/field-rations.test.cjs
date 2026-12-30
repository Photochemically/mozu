'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const path=require('node:path'),vm=require('node:vm');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const {expand,ledger,wrap}=require('./field-rations.cjs');
const original=require('./modules/field_rations.json');
const here=release(51);
const rows=JSON.parse(here.files.get(ledger).content).rations;
const script='kubejs/startup_scripts/expedition_items.js';
const guide='kubejs/server_scripts/expedition_guide.js';
const sources=['restless_spirit','glutton_fish','firelight','phantom_creeper_copy'];

function pinned(prefix){
  const pin=require('../mod-audit/manifest.json').find(m=>m.file.startsWith(prefix));
  const file=path.join(process.env.MOZU_MODS_DIR,pin.file);
  const jar=archive(file);
  assert.equal(jar.sha256,pin.sha256.toLowerCase());
  return {file,read:p=>JSON.parse(jar.read(p))};
}
test('archived 0.50 is reproducible and disabling field food restores every earlier file',()=>{
  const {version,modules}=require('../../outputs/联动试用版-v0.50.0/模块清单.json');
  const old=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const manifest=require('../../outputs/联动试用版-v0.50.0/文件清单.json').files;
  assert.equal(old.files.size,manifest.length);
  for(const row of manifest)
    assert.equal(createHash('sha256').update(old.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  const before=release(50);
  assert.deepEqual(release(51,{field_rations:false}).files,before.files);
  assert.equal(here.files.size-before.files.size,13);
  assert.equal(here.items.size-before.items.size,4);
  assert.equal(here.book.pages.length,99);
  assert(here.files.get(guide).content.includes('expeditionGuideV0290'));
  assert(here.files.get(guide).content.includes('/mozu food'));
  assert(!before.files.get(guide).content.includes('/mozu food'));
  assert(![...here.files.keys()].some(key=>key.endsWith('.png')&&!before.files.has(key)));
  for(const [key,value] of before.files)if(!key.endsWith('.js'))assert.deepEqual(here.files.get(key),value,key);
});
test('recipes, registration and art survive a missing survey or JEI module with no new grant or trade',()=>{
  const alone=assemble({version:'0.51.0',modules:{field_rations:true}});
  assert.equal(alone.items.size,4);
  assert.equal(alone.jeiInfo.size,0);
  assert.equal(alone.book,null);
  assert(!alone.files.has('kubejs/client_scripts/expedition_jei.js'));
  assert(![...alone.files.keys()].some(k=>k.startsWith('kubejs/server_scripts/')));
  for(const [key,entry] of alone.files)if(!key.endsWith('.js'))assert.deepEqual(entry,here.files.get(key),key);
  const noKits=release(51,{field_survey:false});
  assert(noKits.files.has(ledger));
  for(const {item} of rows)assert(here.jeiInfo.get(item).lines.some(x=>x.includes('/mozu food')));
});
test('generated startup callbacks build edible single-effect items on the exact pinned API',()=>{
  const js=pinned('kubejs-forge-');
  const tool=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const api=execFileSync(tool,['-p','-c','-classpath',js.file,...['ItemBuilder','FoodBuilder','FoodBuilder$EffectSupplier']
    .map(k=>'dev.latvian.mods.kubejs.item.'+k)],{encoding:'utf8'});
  for(const sig of ['maxStackSize(int)','parentModel(java.lang.String)','food(java.util.function.Consumer<',
    'hunger(int)','saturation(float)','alwaysEdible()','effect(net.minecraft.resources.ResourceLocation, int, int, float)',
    'FoodBuilder.build:', 'MobEffectInstance."<init>":(Lnet/minecraft/world/effect/MobEffect;II)V'])assert(api.includes(sig),sig);
  const built=new Map();
  vm.runInNewContext(here.files.get(script).content,{StartupEvents:{registry(kind,create){
    assert.equal(kind,'item');
    create({create(id){
      const data={};assert(!built.has(id));built.set(id,data);
      const builder={food(fn){fn(builder);return builder;}};
      for(const name of ['displayName','texture','parentModel','maxStackSize','hunger','saturation','alwaysEdible','effect'])
        builder[name]=(...args)=>{assert(!data[name]);data[name]=args;return builder;};
      return builder;
    }});
  }}});
  assert.equal(built.size,9);
  for(const r of rows){
    const id=r.item.slice(7);
    assert.deepEqual(built.get(id),{displayName:[here.items.get(id).name],texture:['minecraft:block/white_wool'],
      parentModel:['expedition:item/ration_'+r.mode],maxStackSize:[16],hunger:[4],saturation:[.4],alwaysEdible:[],
      effect:[r.effect,20*r.seconds,0,1]});
  }
});
test('the four stamps have distinct silhouettes and resolve only existing vanilla block sprites',()=>{
  const client=archive(process.env.MOZU_MC_JAR||path.resolve(__dirname,'../l13/gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(client.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const marks=new Set();
  for(const r of rows){
    const parcel=JSON.parse(here.files.get('kubejs/assets/expedition/models/item/ration_'+r.mode+'.json').content);
    assert(client.read('assets/minecraft/models/'+parcel.parent.slice(10)+'.json').length);
    for(const ref of new Set(Object.values(parcel.textures)))if(!ref.startsWith('#'))
      assert(client.read('assets/minecraft/textures/'+ref.slice(10)+'.png').length);
    const mark=[];
    for(const {from,to,faces} of parcel.elements){
      assert(from.every((v,i)=>0<=v&&v<to[i]&&to[i]<=16));
      for(const {texture} of Object.values(faces))assert(Object.hasOwn(parcel.textures,texture.slice(1)));
      if(faces.up?.texture==='#mark')mark.push(from);
    }
    assert(mark.length>=6);
    marks.add(JSON.stringify(mark));
    assert(client.read('assets/minecraft/models/item/'+r.hand.slice(10)+'.json').length);
  }
  assert.equal(marks.size,4);
});
test('the active mod archives contain upstream processing and a named drop entry for each batch catalyst',()=>{
  const create=pinned('create-'),bic=pinned('born_in_chaos_'),ie=pinned('ImmersiveEngineering-');
  const hemp=ie.read('data/immersiveengineering/loot_tables/blocks/hemp.json');
  assert(JSON.stringify(hemp).includes('"'+wrap+'"'));
  for(const [i,r] of rows.entries()){
    const path=i===3?'compacting/chocolate':'filling/'+r.food.slice(7);
    const upstream=create.read('data/create/recipes/'+path+'.json');
    assert.deepEqual(upstream.results,[{item:r.food}]);
    const inputs=[
      [{item:'minecraft:bread'},{amount:250,fluidTag:'forge:milk'}],
      [{item:'minecraft:sweet_berries'},{amount:250,fluid:'create:chocolate',nbt:{}}],
      [{item:'minecraft:apple'},{amount:250,fluidTag:'forge:honey'}],
      [{amount:250,fluid:'create:chocolate',nbt:{}}]
    ];
    assert.deepEqual(upstream.ingredients,inputs[i]);
    const loot=bic.read('data/born_in_chaos_v1/loot_tables/entities/'+sources[i]+'.json');
    assert(loot.pools.some(pool=>pool.entries.some(entry=>entry.type==='minecraft:item'&&entry.name===r.basin)));
    assert(create.read('assets/create/models/item/'+r.food.slice(7)+'.json'));
    assert(bic.read('assets/born_in_chaos_v1/models/item/'+r.basin.split(':')[1]+'.json'));
  }
});
test('single and double production always consume one Create food per package and use distinct catalysts',()=>{
  assert.deepEqual(rows.map(r=>r.mode),['mine','dive','ruin','path']);
  const products=new Set(rows.map(r=>r.item));
  for(const r of rows){
    const id='ration_'+r.mode,hand=here.recipes[id],mix=here.recipes[id+'_mix'];
    assert.deepEqual(hand,{type:'minecraft:crafting_shaped',category:'misc',pattern:['FC','H '],
      key:{F:{item:r.food},C:{item:r.hand},H:{item:wrap}},result:{item:r.item,count:1}});
    assert.deepEqual(mix,{type:'create:mixing',heatRequirement:'heated',
      ingredients:[r.food,r.food,r.basin,wrap].map(item=>({item})),results:[{item:r.item,count:2}]});
    assert.equal(Object.values(here.recipes).filter(v=>[v.result,...v.results||[]].some(x=>x?.item===r.item)).length,2);
  }
  for(const [key,value] of here.files)if(key.includes('/data/')&&!key.includes('/recipes/ration_')&&key!==ledger)
    for(const item of products)assert(!value.content.includes(item),key);
});
test('overlapping ingredients, malformed bonus data and unknown modes fail at build time',()=>{
  for(const mutation of [{food:rows[1].food},{hand:'forge:crops'},{basin:'minecraft:air'},
    {mode:'others'},{effect:'minecraft:strength'},{seconds:900},{name:''}]){
    const mod=structuredClone(original);
    Object.assign(mod.rations[0],mutation);
    assert.throws(()=>expand(mod));
  }
});
