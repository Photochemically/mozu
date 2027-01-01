'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const path=require('node:path'),vm=require('node:vm');
const {execFileSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {sources,audit,contract,batch,circulation}=require('./economy.cjs');
const probe=require('./arc-probe.cjs');
const config=require('./config.json'),built=assemble(),src=sources(),proof=audit(src,built);
const {orders}=contract(built,'careers'),{demand}=contract(built,'demand');
const c='create:',ie='immersiveengineering:',v='minecraft:',ap='apotheosis:';
const read=key=>src.read('data/'+key.replace(':','/recipes/')+'.json');
const javap=(prefix,...types)=>{
  const jar=path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith(prefix)));
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  return execFileSync(exe,['-p','-c','-classpath',jar,...types],{encoding:'utf8',maxBuffer:6000000});
};

test('all 0.4 data, images, choice identities and existing merchant prices survive',()=>{
  const previous=require('../../outputs/联动试用版-v0.4.0/文件清单.json');
  for(const file of previous.files) {
    assert(built.files.has(file.path),file.path);
    if(file.path.startsWith('kubejs/data/')||file.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(require('./asset-history.cjs').withPublicChat(built,file.path)).digest('hex'),require('./asset-history.cjs').expected(file),file.path);
  }
  const history=require('./asset-history.cjs');
  history.checkItems(built,history.release(4));
});
test('seven new switches remove their complete contributions and enforce blank registration',()=>{
  for(const id of ['workshop_demand','workshop_recovery','sheet_finishing','sigil_workshop','electrum_binding','enduring_lining','sigil_coating']){
    const a=assemble({...config,modules:{...config.modules,[id]:false}});
    const m=built.modules.find(mod=>mod.id===id);
    for(const name of Object.keys(m.resources||{}))assert(!a.files.has(name));
    for(const name of Object.keys(m.recipes||{}))assert(!a.recipes[name]);
    for(const name of Object.keys(m.materials||{}))assert(!a.materials[name]);
    for(const key of Object.keys(m.jeiInfo||{}))assert(!a.jeiInfo.has(key));
    for(const page of m.guidePages)assert(!a.book.pages.map(require('./guide.cjs').content).includes(page));
    for(const file of a.files.values())assert(!file.modules.includes(id));
  }
  assert.throws(()=>assemble({...config,modules:{...config.modules,apotheosis_support:false}}),/requires enabled/);
});
test('twenty-five offers cover every rank and simulated full restocks have finite bounds',()=>{
  assert.equal(proof.archives,27);
  assert.deepEqual(proof.shops.map(j=>[j.maximum,j.baseSpend,j.discountFloor]),[[8,30,10],[8,25,7],[8,32,10],[10,17,9],[8,24,8]]);
  assert.deepEqual(demand.map(d=>[d.goods.item,d.goods.count,d.emeralds]),[
    [c+'andesite_casing',3,1],[ie+'component_iron',2,2],
    [c+'large_cogwheel',6,1],[c+'whisk',1,2],
    [ie+'plate_copper',5,1],[c+'electron_tube',3,2],
    [ie+'hemp_fiber',18,1],['dimdoors:stable_fabric',2,3],
    [ie+'plate_iron',4,1],[c+'brass_hand',1,2]
  ]);
  assert.equal(proof.native.targets,19);
  assert.equal(proof.native.checked,978);
  assert.equal(proof.native.unknownTags,64);
  assert(proof.paths.rules>4000);
  assert(proof.paths.derived.includes(c+'brass_ingot'));
  assert(!proof.paths.derived.includes(v+'emerald'));
});
test('a hidden two-hop route through a tag, a new producer or a free secondary fails the balance check',()=>{
  const bad=assemble();
  bad.recipes.leak={ingredients:[{tag:'forge:ingots/brass'}],results:[{item:c+'andesite_casing'}]};
  assert.throws(()=>circulation(src,bad,orders,demand),/closed return/);
  for(const mutate of [
    b=>b.recipes.recycled_cheap={ingredients:[{item:v+'dirt'}],results:[{item:c+'whisk'}]},
    b=>b.recipes.depot_brass_funnel.ingredients.splice(1,1),
    b=>b.recipes.depot_brass_funnel.results[0].count=3,
    b=>b.recipes.depot_conveyor_extract.ingredients.splice(2,1),
    b=>b.recipes.depot_conveyor_extract.results[0].count=2,
    b=>b.recipes.recycle_brass_funnel.results.push({item:v+'gold_ingot',chance:0.1}),
    b=>b.recipes.recycle_component_steel.results[0].count=9,
    b=>b.recipes.recycle_mechanical_crafter.results[0].count=2,
    b=>b.recipes.bill_component_steel.inputs[0].count=7,
    b=>b.recipes.bill_component_iron.inputs[0].count=15,
    b=>b.recipes.bill_whisk.inputs[0].count=35,
    b=>b.recipes.bill_brass_hand.result.count=2,
    b=>b.recipes.strip_machine_fluid_pump.result.count=2,
    b=>b.recipes.strip_machine_conveyor_extract.ingredients[0].item=ie+'conveyor_basic',
    b=>b.recipes.strip_machine_heavy_engineering.ingredients[0].type='forge:partial_nbt',
    b=>b.recipes.mechanical_iron.result.count=4
  ]) {
    const b=assemble(); mutate(b);assert.throws(()=>audit(src,b),{name:'AssertionError'});
  }
});
test('crusher returns are integer, priced against seventeen fabrication and five component reuse paths and discounted lots',()=>{
  const rows=proof.recovery;
  const sources=rows.flatMap(row=>row.sources);
  assert.equal(sources.length,22);
  assert.deepEqual(sources.find(s=>s.route==='expedition:depot_brass_funnel'),
    {route:'expedition:depot_brass_funnel',metal:'brass',units:9,n:2});
  const reuse=sources.filter(s=>s.route.startsWith('expedition:strip_machine_'));
  assert.equal(reuse.length,5);
  for(const s of reuse)assert.equal(s.units/s.n,18);
  assert.deepEqual(rows.map(row=>row.count),[8,4,16,18,1,2]);
  assert.deepEqual(rows.slice(-2).map(row=>row.returnedPerSale),[9,8]);
  for(const r of rows){
    for(const s of r.sources)assert(r.count*s.n*2<=s.units);
    const recipe=built.recipes['recycle_'+r.input.split(':')[1]];
    assert.deepEqual(recipe.conditions,r.input.startsWith(ie)?[{type:'forge:mod_loaded',modid:'immersiveengineering'}]:undefined);
  }
  const code=javap('ImmersiveEngineering-','blusunrize.immersiveengineering.common.world.Villages$Events');
  const price=code.slice(code.indexOf('.COMPONENT_STEEL:')).split('PriceInterval."<init>"')[0];
  assert.match(price,/iconst_1\s+\d+:\s+iconst_3/);
});
test('a controlled one-way press supplies exact copper and iron plates without widening accepted inputs',()=>{
  for(const m of ['copper','iron']){
    const from=c+m+'_sheet',to=ie+'plate_'+m;
    const r=built.recipes['finish_plate_'+m];
    assert(src.tags['forge:plates/'+m].includes(from)&&src.tags['forge:plates/'+m].includes(to));
    assert.deepEqual(r,{...read(ie+'metalpress/plate_'+m),conditions:[{type:'forge:mod_loaded',modid:'create'}],
      input:{item:from},result:{item:to}});
    assert.deepEqual(read(c+'pressing/'+m+'_ingot').results,[{item:from}]);
    assert.deepEqual(read(ie+'crafting/plate_'+m+'_hammering').result,{item:to});
    assert(demand.some(d=>d.goods.item===to));
    for(const [k,text] of src.data){
      if(!k.includes('/recipes/')||!text.includes('metal_press'))continue;
      const row=JSON.parse(text);
      if(row.type!==r.type||row.mold!==r.mold)continue;
      const input=row.input.base_ingredient??row.input;
      assert(input.item!==from && !src.tags[input.tag]?.includes(from),k);
    }
  }
});
test('discounted polished quartz still needs one actual iron plate per new Create tube',()=>{
  assert.deepEqual(batch(read(c+'crafting/materials/electron_tube')),{
    components:[c+'polished_rose_quartz','#forge:plates/iron'],result:{item:c+'electron_tube'}});
  const polished=orders.find(o=>o.result.item===c+'polished_rose_quartz');
  const tubes=demand.find(o=>o.goods.item===c+'electron_tube');
  assert.equal(polished.result.count,2);
  assert.deepEqual(polished.input,{item:v+'quartz',count:2});
  assert.equal(tubes.goods.count*tubes.uses,6);
  assert.equal(tubes.emeralds*tubes.uses,4);
});
test('native sockets, enhancement and enchantment gates remain intact',()=>{
  const blank='kubejs:expedition_sigil_blank';
  const r=built.recipes.sigil_blank_infusion;
  const native=read(ap+'enchanting/infused_seashelf');
  const gates=read(ap+'sigil_of_enhancement').conditions;
  assert.deepEqual(r,{...native,conditions:[...gates,...native.conditions],input:{item:ap+'gem_fused_slate'},result:{item:blank,count:1}});
  for(const name of ['socketing','enhancement']){
    const base=read(ap+'sigil_of_'+name);
    const machine=built.recipes['mechanical_sigil_'+name];
    assert.deepEqual(machine,{type:c+'mechanical_crafting',conditions:base.conditions,acceptMirrored:false,
      pattern:base.pattern,key:{...base.key,S:{item:blank}},result:base.result});
    assert.deepEqual(batch(machine).components.map(x=>x===blank?r.input.item:x),batch(base).components);
  }
  assert.equal(read(ap+'add_sockets').max_sockets,3);
  assert(!Object.values(built.recipes).some(x=>x.type===ap+'add_sockets'));
  const crafter=javap('create-','com.simibubi.create.content.kinetics.crafter.MechanicalCrafterBlockEntity');
  assert(crafter.includes('hasCraftingRemainingItem') && crafter.includes('getCraftingRemainingItem'));
  const apo=javap('Apotheosis-','dev.shadowsoffire.apotheosis.adventure.socket.AddSocketsRecipe',
    'dev.shadowsoffire.apotheosis.ench.table.EnchantingRecipe','dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper');
  for(const token of ['LootCategory.isNone','getMaxSockets','SocketHelper.getSockets','getRequirements','getMaxRequirements',
    'String affix_data','String sockets','String gems'])assert(apo.includes(token),token);
});
test('parts have complementary uses, reachable source ingredients and no free stat overlap',()=>{
  for(const [id,part,item] of [['electrum_binding','binding',ie+'wire_electrum'],['enduring_lining','lining','dimdoors:enduring_fibers'],
    ['sigil_coating','coating','kubejs:expedition_sigil_blank']]){
    const mat=built.materials[id];
    assert.deepEqual(Object.keys(mat.stats),[part]);
    assert.deepEqual(mat.crafting_items,{main:{item}});
    const recipe=read('silentgear:part/'+part);
    assert(recipe.ingredients.some(i=>i.type==='silentgear:material'&&i.part_type==='silentgear:'+part));
    assert.equal(recipe.result.item,'silentgear:'+part);
    assert.equal(Object.values(built.materials).filter(m=>m.crafting_items.main?.item===item).length,1);
    for(const [key] of src.data)if(key.includes('/silentgear_materials/')){
      const main=src.read(key).crafting_items?.main;
      if(main)assert(main.item!==item&&!src.tags[main.tag]?.includes(item),key);
    }
  }
  const coating=built.materials.sigil_coating;
  assert.deepEqual(coating.stats.coating,{enchantment_value:{add:3},durability:{mul2:-0.08},armor_durability:{mul2:-0.08}});
  assert(!coating.availability.can_salvage);
  assert.equal(built.materials.enduring_lining.stats.lining.magic_armor.add,2);
  assert.equal(built.materials.electrum_binding.stats.binding.repair_efficiency.mul1,0.12);
  assert.equal(batch(read('dimdoors:tesselating/enduring_fibers')).components.filter(x=>x==='dimdoors:infrangible_fiber').length,4);
  const sg=javap('silent-gear-','net.silentchaos512.gear.crafting.recipe.smithing.CoatingSmithingRecipe',
    'net.silentchaos512.gear.util.GearData');
  for(const key of ['ItemStack.m_41777_', 'GearData.addOrReplacePart','GearData.recalculateStats','forceRemoveEnchantments'])
    assert(sg.includes(key),key);
});

test('the in-game arc observer avoids Rhino loop const and the KubeJS hasTag overload',()=>{
  const source=probe.script();
  const start=source.indexOf('while(recipes.hasNext())');
  assert(start>0);
  assert.doesNotMatch(source.slice(start),/\bconst\s+\w+/);
  assert.doesNotMatch(source,/\.hasTag\s*\(\s*\)/);
  assert.match(source,/\.getNbtString\(\)/);
});
test('pinned arc generator sets the power basis and stock observer binds to the real KubeJS startup event',()=>{
  const code=javap('ImmersiveEngineering-','blusunrize.immersiveengineering.common.crafting.ArcRecyclingCalculator',
    'blusunrize.immersiveengineering.common.world.Villages$PriceInterval');
  assert.match(code,/IngredientWithSize\.of:[^\n]+\s+\d+: bipush\s+100\s+\d+: ldc(?:_w)?[^\n]+int 51200\s+\d+: invokespecial[^\n]+ArcRecyclingRecipe/);
  assert.match(code,/isub\s+\d+: iconst_1\s+\d+: iadd\s+\d+: invokeinterface[^\n]+RandomSource/);
  const pins=require('../mod-audit/manifest.json').filter(p=>p.file.startsWith('kubejs-'));
  assert.equal(pins.length,1);
  const jar=path.join(process.env.MOZU_MODS_DIR,pins[0].file);
  assert.equal(createHash('sha256').update(require('node:fs').readFileSync(jar)).digest('hex'),pins[0].sha256.toLowerCase());
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const forge=execFileSync(exe,['-p','-c','-classpath',jar,'dev.latvian.mods.kubejs.forge.BuiltinKubeJSForgePlugin',
    'dev.latvian.mods.kubejs.forge.ForgeEventWrapper'],{encoding:'utf8'});
  for(const word of ['String ForgeEvents','onEvent(java.lang.Object','getStartupScriptManager','class java/lang/CharSequence'])
    assert(forge.includes(word),word);
});

function runArc(mode){
  const lines=[];
  class Stack {
    constructor(id,count=1){this.id=id;this.count=count;}
    copy(){return Object.assign(new Stack(this.id),this);}
    isDamageableItem(){return mode==='worn';}
    getMaxDamage(){return 100;}
    setDamageValue(n){this.damage=n;}
    getDamageValue(){return this.damage||0;}
    getNbtString(){return mode==='tagged'?'{probe:1b}':'null';}
    isEmpty(){return false;}
    getCount(){return this.count;}
    setCount(n){this.count=n;}
  }
  function iterator(list){
    let i=0;
    return {iterator:()=>({hasNext:()=>i<list.length,next:()=>list[i++]})};
  }
  class Recycling {
    constructor(){this.input={getCount:()=>2,getBaseIngredient:()=>({test:s=>!['empty','clear'].includes(mode)&&s.id==='create:whisk'})};}
    matches(sample){return mode!=='rejected'&&sample.getCount()===2;}
    getId(){return 'example:dynamic';}
    generateActualOutput(s){return iterator(s.damage===99?[]:[new Stack(v+'iron_nugget',s.damage?1:3)]);}
  }
  const types={
    'blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe':{RECIPES:{getRecipes:()=>iterator(mode==='empty'?[]:[{},new Recycling()])},
      findRecipe:(world,s,slots)=>{assert.equal(slots.length,4);return mode==='rejected'?null:mode==='shadowed'?{getId:()=> 'example:other'}:new Recycling();}},
    'blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe':Recycling,
    'net.minecraft.core.NonNullList':{withSize:(n,empty)=>Array(n).fill(empty)}
  };
  vm.runInNewContext(probe.script(),{
    PlayerEvents:{loggedIn:f=>f({server:{overworld:()=>({})}})},
    console:{info:x=>lines.push(x)},Java:{loadClass:k=>types[k]},Item:{of:id=>new Stack(id)}
  });
  return lines.join('\n');
}
test('dynamic IE cache adapter is evidence only and a simulated hit reports actual output',()=>{
  const ids=probe.targets();
  assert.equal(ids.length,82);
  for(const id of ['minecraft:bucket','minecraft:iron_helmet','silentgear:iron_rod','immersiveengineering:wire_aluminum'])assert(ids.includes(id));
  assert.equal(probe.targets(built,false).length,51);
  for(const key of ['steel_slope','alu_slope','stairs_steel_scaffolding_grate_top','slab_alu_scaffolding_wooden_top'])
    assert(ids.includes('immersiveengineering:'+key));
  for(const item of ['immersiveengineering:wirecoil_steel','immersiveengineering:alu_scaffolding_grate_top',
      'create:brass_sheet','silentgear:very_crude_repair_kit'])assert(ids.includes(item));
  assert(ids.includes("silentgear:azure_repair_kit")&&ids.includes("create:copper_diving_helmet"));
  assert.equal(probe.result(runArc('clear')).needsReview,false);
  const report=probe.result(runArc('hit'));
  assert.equal(report.needsReview,true);
  assert.deepEqual(report.hits,[{item:'create:whisk',required:2,recipe:'example:dynamic',max:0,trials:[{damage:0,matches:true,selected:'example:dynamic',tagged:false,returned:[[v+'iron_nugget',3]]}]}]);
  const base='blusunrize.immersiveengineering.';
  const code=javap('ImmersiveEngineering-',base+'api.crafting.ArcFurnaceRecipe',base+'common.crafting.ArcRecyclingRecipe',
    base+'api.crafting.IngredientWithSize');
  for(const id of ['findRecipe(','CachedRecipeList.getRecipes','getBaseIngredient','generateActualOutput','getCount()','boolean matches('])
    assert(code.includes(id),id);
  assert(![...built.files.values()].some(row=>row.content.includes('MOZU_ARC_')));
});
test('dynamic recycling uses selected recipe and real damage, skipping shadow outputs and tagged prices',()=>{
  const book={lots:new Map([['create:whisk',3]]),value:new Map([[v+'iron_nugget',2]])};
  for(const mode of ['shadowed','rejected','tagged']){
    const [row]=probe.reconcile(probe.result(runArc(mode)),book);
    assert.equal(row.state,mode);assert(!('units' in row));
  }
  const sample=runArc('worn');
  assert.deepEqual(probe.reconcile(probe.result(sample),book).map(r=>[r.damage,r.state,r.units]),
    [[0,'review',18],[50,'below',6],[99,'no-output',undefined]]);
  assert.throws(()=>probe.result(sample.replace('"damage":50','"damage":0')),/wear samples/);
  assert.throws(()=>probe.result(sample.replace('"matches":true','"matches":false')),/predicate mismatch/);
});
test('an empty cache, an unfinished second run and a different plan cannot pass the arc probe',()=>{
  const log=runArc('clear');
  assert.throws(()=>probe.result(log+'\n'+runArc('empty')),/missing or not ready/);
  assert.throws(()=>probe.result(log+'\n'+log.split('\n')[0]),/no completed/);
  assert.throws(()=>probe.result(log,probe.targets().slice(1)),/no completed/);
});
