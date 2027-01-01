'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');

function locked(file,sha){
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return j;
}
const mod=(name,sha)=>locked(path.join(process.env.MOZU_MODS_DIR,name+'.jar'),sha);
const jars={
  create:mod('create-1.20.1-6.0.8','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'),
  immersiveengineering:mod('ImmersiveEngineering-1.20.1-10.2.0-183','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'),
  silentgear:mod('silent-gear-1.20.1-3.6.7','0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a'),
  born_in_chaos_v1:mod('born_in_chaos_[Forge]1.20.1_1.7.5','9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d')
};
const read=(mod,recipe)=>JSON.parse(jars[mod].read('data/'+mod+'/recipes/'+recipe+'.json'));
const current=release(78),previous=release(77);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const fs=require('node:fs'),{execFileSync}=require('node:child_process');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const mc='minecraft:',ie='immersiveengineering:',chips=ie+'dust_wood',water={fluid:mc+'water',amount:250,nbt:{}};
const trees='oak dark_oak spruce birch jungle acacia cherry mangrove'.split(' ');
const data=(mod,file)=>JSON.parse(jars[mod].read('data/'+file+'.json'));
const policy='kubejs/data/expedition/expedition_exchange/orchard.json';
const built=current.recipes;
const raw=item=>({type:'forge:nbt',item});
const output=(item,count=1)=>({item,count});
const v='1.20.1-47.4.10_mapped_official_1.20.1';
const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
function dump(jar,...names){
  return execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-classpath',jar,'-c','-p',...(jar===mapped?[]:['-v']),...names],{encoding:'utf8',maxBuffer:4000000});
}
test('operator samples are five opt-in single barrels with real stock, never an installed resource',()=>{
  const {pack,cases}=require('./orchard-smoke.cjs');
  const files=pack();
  const manual=fs.readFileSync(path.join(__dirname,'EXCHANGE.md'),'utf8');
  assert(!manual.includes('/function workshop078/'));
  assert.equal(JSON.parse(files['pack.mcmeta']).pack.pack_format,15);
  assert.deepEqual(Object.keys(cases),['priority','timber','coast','fruit','care']);
  assert.equal(Object.keys(files).length,6);
  for(const [id,items] of Object.entries(cases)){
    const line=files['data/workshop078/functions/'+id+'.mcfunction'];
    assert(manual.includes('`/function workshop078:'+id+'`'),id);
    assert.match(line,/^give @s minecraft:barrel\{[^\r\n]+\} 1\n$/);
    assert(line.includes('基地分拣'));
    const rows=Array.from(line.matchAll(/Slot:(\d+)b,id:"([a-z0-9_:]+)",Count:(\d+)b/g));
    assert.equal(rows.length,Object.keys(items).length);
    for(const [i,row] of rows.entries()){
      const [,slot,key,count]=row;
      assert.equal(+slot,i);assert(i<27);
      const [mod,name]=key.split(':');
      assert(jars[mod].names.includes('assets/'+mod+'/models/item/'+name+'.json'),key);
      assert.equal(+count,items[mod==='minecraft'?name:key]);
    }
  }
  assert.equal(cases.priority[chips],4);
  assert.equal(cases.timber.oak_planks+6*(cases.timber.oak_log+cases.timber.stripped_oak_log),19);
  assert.equal(cases.coast.kelp-1+cases.coast.dried_kelp,4);
  assert(![...current.files.keys()].some(k=>k.includes('workshop078')));
});
test('0.78 isolates machines from the market and preserves registration and historical recipes',()=>{
  assert.equal(current.files.size,previous.files.size+12);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+7);
  for(const key of ['items','materials','book'])assert.deepEqual(current[key],previous[key]);
  for(const [key,r] of Object.entries(previous.recipes))assert.deepEqual(built[key],r,key);
  const off=release(78,{field_orchard:false,orchard_processing:false});
  assert.deepEqual(off.files,previous.files);assert.deepEqual(off.modules,previous.modules);
  for(const dep of ['field_orchard','field_market','field_care','field_brewing','orchard_processing']){
    const v=release(78,{[dep]:false});
    assert(!v.files.has(policy) && !v.jeiInfo.has(mc+'oak_sapling'));
    assert.equal(Object.keys(v.recipes).filter(k=>k.startsWith('grove_')).length,dep==='orchard_processing'?0:11);
  }
  assert.deepEqual(JSON.parse(current.files.get(policy).content),{schema:1,orchard:[{oak:1,dark:4,apples:4}]});
});
test('only the two orchard species drop apples and the leaf chance is not a yield',()=>{
  for(const tree of trees){
    const leaf=data('minecraft','minecraft/loot_tables/blocks/'+tree+'_leaves');
    const fruit=leaf.pools.flatMap(p=>p.entries).find(e=>e.name===mc+'apple');
    assert.equal(!!fruit,['oak','dark_oak'].includes(tree),tree);
    if(!fruit)continue;
    assert.equal(fruit.conditions.find(c=>c.enchantment===mc+'fortune').chances[0],0.005);
    assert(JSON.stringify(leaf).includes('minecraft:shears'));
  }
});
test('two cloches use reusable seeds, rooted dirt and the scaled block renderer',()=>{
  const base=read('immersiveengineering','cloche/cactus');
  const cloches=jars.immersiveengineering.names.filter(s=>s.startsWith('data/immersiveengineering/recipes/cloche/') && s.endsWith('.json'));
  assert(cloches.length>5);
  for(const tree of ['oak','dark_oak']){
    const r=built['grove_'+tree],item=mc+tree+'_sapling';
    assert.equal(r.type,base.type);
    assert.deepEqual(r.input,{item});assert.deepEqual(r.soil,{item:mc+'rooted_dirt'});
    assert.deepEqual(r.results,[{item:mc+'apple'}]);assert.equal(r.time,1600);
    assert.deepEqual(r.render,{type:'generic',block:item});
    assert(!cloches.some(p=>jars.immersiveengineering.read(p).toString().includes(item)));
  }
  const api='blusunrize.immersiveengineering.';
  const text=dump(path.join(process.env.MOZU_MODS_DIR,'ImmersiveEngineering-1.20.1-10.2.0-183.jar'),
    api+'client.utils.ClocheRenderFunctions',api+'client.utils.ClocheRenderFunctions$RenderFunctionGeneric',
    api+'common.blocks.metal.ClocheBlockEntity',api+'common.blocks.multiblocks.logic.sawmill.SawmillProcess');
  for(const s of ['String generic','RenderFunctionGeneric','REF_invokeStatic blusunrize/immersiveengineering/api/crafting/ClocheRecipe.findRecipe','ClocheRecipe.getOutputs',
    'secondaryStripping','secondaryOutputs','0.3125d','0.8625d'])assert(text.includes(s),s);
});
test('wet peeling plus bare sawing exactly conserves total fibre across all eight species',()=>{
  assert.deepEqual(data('immersiveengineering','forge/tags/items/dusts/wood').values,[chips]);
  for(const t of trees){
    const log=t+'_log',bare='stripped_'+log,board=mc+t+'_planks',cut=built['grove_strip_'+t];
    assert.equal(cut.type,'create:compacting');
    assert.deepEqual(cut.ingredients,[raw(mc+log),water]);
    assert.deepEqual(cut.results,[{item:mc+bare},{item:chips}]);
    const hand=read('minecraft',t+'_planks');
    assert.equal(hand.type,mc+'crafting_shapeless');assert.deepEqual(hand.result,output(board,4));
    assert.deepEqual(hand.ingredients,[{tag:mc+t+'_logs'}]);
    const slab=read('minecraft',t+'_slab');
    assert.deepEqual(slab.key,{'#':{item:board}});
    assert.deepEqual(slab.pattern,['###']);
    assert.deepEqual(slab.result,output(mc+t+'_slab',6));
    assert(data('minecraft','minecraft/tags/items/wooden_slabs').values.includes(slab.result.item));
    const tag=data('minecraft','minecraft/tags/items/'+t+'_logs').values;
    assert(tag.includes(mc+log) && tag.includes(mc+bare));
    for(const stripped of [false,true]){
      const saw=read('immersiveengineering','sawmill/'+(stripped?bare:log));
      assert.equal(saw.type,ie+'sawmill');assert.equal(saw.energy,stripped?800:1600);
      assert.deepEqual(saw.result,output(board,6));
      if(stripped)assert(saw.input.some(i=>i.item===mc+bare));
      else {assert.deepEqual(saw.input,{item:mc+log});assert.deepEqual(saw.stripped,{item:mc+bare});}
      assert.deepEqual(saw.secondaries,(stripped?[false]:[true,false]).map(stripping=>({output:{tag:'forge:dusts/wood'},stripping})));
    }
  }
});
test('one stock of wood dust can become paper or tree fertilizer, never both',()=>{
  const pulp=read('immersiveengineering','crafting/paper_from_sawdust');
  assert.deepEqual(pulp.result,output(mc+'paper',2));
  assert.deepEqual(pulp.ingredients.slice(0,4),Array(4).fill({tag:'forge:dusts/wood'}));
  assert.equal(pulp.ingredients[4].amount,1000);
  assert.deepEqual(built.farm_paper.ingredients,[...pulp.ingredients.slice(0,4),{...water,amount:1000}]);
  assert.deepEqual(built.farm_paper.results,[pulp.result]);
  const r=built.grove_mulch;
  assert.equal(r.type,'create:mixing');
  assert.deepEqual(r.ingredients,[chips,chips,mc+'bone_meal',mc+'bone_meal',mc+'rotten_flesh'].map(raw).concat(water));
  assert.deepEqual(r.results,[{item:'create:tree_fertilizer'}]);
  assert.deepEqual(read('create','crafting/appliances/tree_fertilizer').result,output('create:tree_fertilizer',2));
  assert.deepEqual(read('minecraft','bookshelf').pattern,['###','XXX','###']);
  assert.deepEqual(built.stead_bookcase.ingredients,[...Array(6).fill({tag:mc+'planks'}),...Array(3).fill({item:mc+'book'})]);
  assert.equal(built.stead_shelf.ingredients.filter(i=>i.tag===mc+'wooden_slabs').length,3);
});
test('a real farmer and travelling menu feed the orchard, the apple has three competing uses',()=>{
  const text=dump(mapped,'net.minecraft.world.entity.npc.VillagerTrades');
  const road=text.split('Field TRADES:Ljava/util/Map;').at(-1).split('Field WANDERING_TRADER_TRADES:')[0];
  for(const k of ['OAK_SAPLING','DARK_OAK_SAPLING'])assert(road.includes('Items.'+k+':'));
  assert(text.split('Field TRADES:Ljava/util/Map;').at(-2).includes('Items.APPLE:'));
  const honey=read('create','filling/honeyed_apple');
  assert.deepEqual(honey.ingredients,[{item:mc+'apple'},{amount:250,fluidTag:'forge:honey'}]);
  assert.deepEqual(honey.results,[{item:'create:honeyed_apple'}]);
  const cider=read('immersiveengineering','fermenter/apple');
  assert.deepEqual(cider.input,{item:mc+'apple'});assert.equal(cider.energy,6400);
  assert.deepEqual(cider.fluid,{amount:80,fluid:ie+'ethanol'});
  assert(java('FarmOrders').includes('process("machinist","apple",4,"create:honeyed_apple")'));
  assert(java('MarketDesk').includes('OrchardPlan.order(goal.glass(),!goal.kitchen() && FarmOrders.enabled(catalog()))'));
});
