'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const {sources,batch}=require('./economy.cjs');
const s=sources(),built=assemble(), C='create:', IE='immersiveengineering:', V='minecraft:';
const original=id=>s.read('data/'+id.replace(':','/recipes/')+'.json');
const payload=key=>JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/'+key+'.json').content);
function cost(recipe,inputs,item,n=1){
  const r=batch(recipe);
  assert.deepEqual(r.components.sort(),inputs.slice().sort(),item);
  assert.deepEqual({count:1,...r.result},{item,count:n});
}
const copies=(n,x)=>Array(n).fill(x);

test('factory module has an independent off switch and only adds three processing recipes beyond scripts',()=>{
  const prior=release(36);
  assert.deepEqual(release(37,{factory_stock:false}).files,prior.files);
  const old=require('../../outputs/联动试用版-v0.36.0/文件清单.json').files;
  for(const row of old)if(!row.path.endsWith('.js'))
    assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.deepEqual([...built.files.keys()].filter(k=>!prior.files.has(k)).sort(),
    ['brass','gold','nickel'].map(x=>'kubejs/data/expedition/recipes/press_scrap_'+x+'.json'));
  assert.equal([...built.jeiInfo.keys()].filter(k=>!prior.jeiInfo.has(k)).length,6);
});

test('pressed grain output matches ingot pressing, with real nugget sources and a single die slot',()=>{
  const table=[
    ['gold',V+'gold_nugget',V+'gold_ingot',V+'gold_nugget',C+'golden_sheet'],
    ['brass',C+'crafting/materials/brass_nugget_from_decompacting',C+'brass_ingot',C+'brass_nugget',C+'brass_sheet'],
    ['nickel',IE+'crafting/ingot_nickel_to_nugget_nickel',IE+'ingot_nickel',IE+'nugget_nickel',IE+'plate_nickel']
  ];
  for(const [m,source,ingot,grain,sheet] of table){
    const tag='forge:ingots/'+m;
    assert.deepEqual(s.tags[tag],[ingot]);
    assert.deepEqual(s.tags['forge:nuggets/'+m],[grain]);
    assert(s.tags['forge:plates/'+m].includes(sheet));
    const r=batch(original(source));
    assert.equal(r.components.length,1);
    assert([ingot,'#'+tag].includes(r.components[0]));
    assert.deepEqual(r.result,{item:grain,count:9});
    const kinetic=original(C+'pressing/'+(m==='nickel'?'compat/immersiveengineering/plate_nickel':m+'_ingot'));
    cost(kinetic,['#'+tag],sheet);
    const press=original(IE+'metalpress/plate_'+m);
    assert.deepEqual(press.input,{tag});
    assert.deepEqual(press.result,{tag:'forge:plates/'+m});
    const direct=built.recipes['press_scrap_'+m];
    assert.deepEqual(direct,{type:IE+'metal_press',energy:2400,mold:IE+'mold_plate',
      conditions:[{type:'forge:mod_loaded',modid:'create'}],input:{base_ingredient:{item:grain},count:9},result:{item:sheet}});
    assert.equal(press.energy,direct.energy);
    assert.equal(press.mold,direct.mold);
    const routes=Object.entries(built.recipes).filter(([,x])=>x.type===direct.type && x.mold===direct.mold
      && x.input?.base_ingredient?.item===grain);
    assert.deepEqual(routes.map(([key])=>key),['press_scrap_'+m]);
  }
});

test('pinned application and press code checks held item consumption and mold before lookup',()=>{
  const path=require('node:path');
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const jars=['create-','ImmersiveEngineering-'].map(prefix=>path.join(process.env.MOZU_MODS_DIR,s.files.find(f=>f.startsWith(prefix))));
  const data=require('node:child_process').execFileSync(exe,['-p','-c','-classpath',jars.join(path.delimiter),
    'com.simibubi.create.content.kinetics.deployer.ManualApplicationRecipe',
    'blusunrize.immersiveengineering.api.crafting.MetalPressRecipe',
    'blusunrize.immersiveengineering.api.crafting.BlueprintCraftingRecipe'],{encoding:'utf8',windowsHide:true});
  const body=name=>data.split(/\r?\n  (?=(?:public|private|protected) )/).find(m=>m.split('\n')[0].includes(' '+name+'('));
  assert.match(body('manualApplicationRecipesApplyInWorld'),/shouldKeepHeldItem[^]*?iconst_1[^]*?ItemStack\.m_41774_/);
  assert.match(body('findRecipe'),/getRecipesByMold[^]*?Iterator.next[^]*?Method matches:[^]*?areturn/);
  assert.match(body('getMaxCrafted'),/inputs[^]*?IngredientWithSize/);
  assert.match(body('consumeInputs'),/IngredientWithSize/);
});

test('all six casing applications consume the correct coating, logs or wood but no generic plank',()=>{
  for(const [metal,input] of [['andesite',{item:C+'andesite_alloy'}],['brass',{tag:'forge:ingots/brass'}],['copper',{tag:'forge:ingots/copper'}]]){
    for(const [kind,tag] of [['log','forge:stripped_logs'],['wood','forge:stripped_wood']]){
      const r=original(C+'item_application/'+metal+'_casing_from_'+kind);
      assert.deepEqual(r,{type:C+'item_application',ingredients:[{tag},input],results:[{item:C+metal+'_casing'}]});
      assert(!s.tags[tag].includes(V+'oak_planks'));
    }
  }
  const mix=original(C+'mixing/brass_ingot');
  assert.equal(mix.heatRequirement,'heated');
  cost(mix,['#forge:ingots/copper','#forge:ingots/zinc'],C+'brass_ingot',2);
  assert.deepEqual(s.tags['forge:ingots/zinc'],[C+'zinc_ingot']);
});

test('two tube families use separate inputs, batch yields and downstream identities',()=>{
  const tube=C+'electron_tube', vacuum=IE+'electron_tube', polished=C+'polished_rose_quartz';
  cost(original(C+'crafting/materials/electron_tube'),[polished,'#forge:plates/iron'],tube);
  cost(original(C+'crafting/materials/rose_quartz'),['#forge:gems/quartz',...copies(8,'#forge:dusts/redstone')],C+'rose_quartz');
  cost(original(C+'sandpaper_polishing/rose_quartz'),[C+'rose_quartz'],polished);
  cost(built.recipes.bill_electron_tubes,[...copies(3,polished),...copies(27,V+'iron_nugget')],tube,3);
  const tubePlan=original(IE+'blueprint/electron_tube'), component=original(IE+'blueprint/component_electronic_adv');
  for(const r of [tubePlan,component,built.recipes.bill_electron_tubes,built.recipes.bill_whisk]){
    assert.equal(r.category,'components');
    assert.equal(r.type,IE+'blueprint');
  }
  cost(tubePlan,['#forge:glass','#forge:plates/nickel','#forge:wires/copper','#forge:dusts/redstone'],vacuum,3);
  cost(component,['#forge:plates/plastic',vacuum,vacuum,'#forge:wires/aluminum'],IE+'component_electronic_adv');
  assert.deepEqual(built.recipes.workshop_library.key.E,{type:'forge:nbt',item:component.result.item});
  assert.deepEqual(built.recipes.workshop_rectifier.key.E,{type:'forge:nbt',item:tube});
  for(const id of ['library','rectifier'])assert.equal(built.recipes['workshop_'+id].pattern.join('').split('E').length,3);
  assert.equal(built.recipes.mechanical_electronic.key.T.item,tube);
  assert.deepEqual(s.tags['forge:wires/copper'],[IE+'wire_copper']);
  cost(original(C+'cutting/compat/immersiveengineering/wire_copper'),['#forge:plates/copper'],IE+'wire_copper',2);
  const press=original(IE+'metalpress/wire_copper');
  assert.deepEqual(press.input,{tag:'forge:ingots/copper'});
  assert.equal(press.mold,IE+'mold_wire');
  assert.deepEqual(press.result,{base_ingredient:{tag:'forge:wires/copper'},count:2});
});

test('one crafter order pays the same three casings and trades only the other processing steps',()=>{
  const offer=payload('careers').orders.find(o=>o.result.item===C+'mechanical_crafter');
  assert.deepEqual([offer.emeralds,offer.input,offer.result.count],[7,{item:C+'brass_casing',count:3},9]);
  cost(original(C+'crafting/kinetics/mechanical_crafter'),[C+'electron_tube',C+'brass_casing',V+'crafting_table'],offer.result.item,3);
  const demand=payload('demand').demand.find(x=>x.goods.item===C+'electron_tube');
  assert.deepEqual([demand.support,demand.goods.count,demand.emeralds],[{item:V+'glass',count:6},3,2]);
  for(const row of payload('refit').orders.filter(x=>[C+'iron_sheet',C+'brass_sheet'].includes(x.result.item))){
    assert.equal(row.input.count,row.result.count*9);
    assert(row.emeralds>0);
  }
});

test('sheet tags are interchangeable only at generic cells and not in service or fixed merchant outputs',()=>{
  for(const [m,sheet] of [['gold','golden_sheet'],['iron','iron_sheet'],['copper','copper_sheet']]){
    assert.deepEqual(s.tags['forge:plates/'+m],[C+sheet,IE+'plate_'+m]);
  }
  const service=payload('service').service.find(row=>row.targets.includes(IE+'hammer'));
  assert.equal(service.material,C+'iron_sheet');
  const refit=payload('refit').orders.filter(x=>[C+'iron_sheet',C+'brass_sheet'].includes(x.result.item));
  assert.equal(refit.length,2);
  assert.equal(original(C+'crafting/kinetics/item_vault').key.B.tag,'forge:plates/iron');
  assert.equal(original(C+'crafting/kinetics/goggles').key.P.tag,'forge:plates/gold');
  assert.equal(original(C+'crafting/kinetics/wrench').key.G.tag,'forge:plates/gold');
  assert.deepEqual(built.recipes.finish_plate_iron.input,{item:C+'iron_sheet'});
  assert.deepEqual(built.recipes.finish_plate_iron.result,{item:IE+'plate_iron'});
});
