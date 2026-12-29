'use strict';
const assert=require('node:assert/strict');
const {test}=require('node:test');
const {createHash}=require('node:crypto');
const {release}=require('./asset-history.cjs');
const {sources,batch}=require('./economy.cjs');
const {offers}=require('./circular.cjs');
const s=sources(),built=release(38),r=built.recipes;
const IE='immersiveengineering:',C='create:',V='minecraft:';
const metals=['copper','electrum','steel','aluminum','lead'];
const original=(mod,path)=>s.read('data/'+mod.slice(0,-1)+'/recipes/'+path+'.json');
const craft=id=>original(IE,'crafting/'+id);
const payload=key=>JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/'+key+'.json').content);
function check(recipe,inputs,item,count=1){
  const b=batch(recipe);
  assert.deepEqual(b.components.sort(),inputs.slice().sort(),item);
  assert.deepEqual({count:1,...b.result},{item,count});
}
function recovery(input,amounts,time=180){
  const rec=r['recover_'+input];
  const item=IE+input;
  assert.deepEqual(rec,{type:C+'crushing',conditions:[{type:'forge:mod_loaded',modid:'immersiveengineering'}],
    processingTime:time,ingredients:[{item}],results:Object.entries(amounts).map(([key,count])=>({
      item:key==='iron'?V+'iron_nugget':IE+'nugget_'+key,count}))});
  return rec.results;
}
test('wire module switches off exactly, with no changes to other non-script payloads',()=>{
  const old=release(37);
  assert.deepEqual(release(38,{wire_workshop:false}).files,old.files);
  for(const row of require('../../outputs/联动试用版-v0.37.0/文件清单.json').files)if(!row.path.endsWith('.js'))
    assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  const ids=Object.keys(built.modules.find(x=>x.id==='wire_workshop').recipes);
  assert.equal(ids.length,12);
  assert.deepEqual([...built.files.keys()].filter(k=>!old.files.has(k)).sort(),
    ids.map(id=>'kubejs/data/expedition/recipes/'+id+'.json').sort());
});
test('five wires retain the one-sheet hand cut, the two-wire saw, ingot and nine-grain die',()=>{
  for(const m of metals){
    const name='wire_'+m,wire=IE+name,tag='forge:wires/'+m;
    assert.deepEqual(s.tags[tag],[wire]);
    const manual=craft(name);
    assert.equal(manual.type,V+'crafting_shapeless');
    check(manual,['#forge:plates/'+m,IE+'wirecutter'],wire);
    const saw=original(C,'cutting/compat/immersiveengineering/'+name);
    assert.equal(saw.type,C+'cutting');
    assert.equal(saw.processingTime,50);
    assert.deepEqual(saw.ingredients,[{tag:'forge:plates/'+m}]);
    assert.deepEqual(saw.results,[{item:wire,count:2}]);
    const stamp=original(IE,'metalpress/'+name),bits=r['press_'+name];
    assert.deepEqual(stamp.input,{tag:'forge:ingots/'+m});
    assert.deepEqual(stamp.result,{base_ingredient:{tag},count:2});
    for(const die of [stamp,bits]){
      assert.equal(die.energy,2400);
      assert.equal(die.mold,IE+'mold_wire');
      assert.equal(die.type,IE+'metal_press');
    }
    assert.deepEqual(bits.input,{count:9,base_ingredient:m==='copper'?{tag:'forge:nuggets/copper'}:{item:IE+'nugget_'+m}});
    assert.deepEqual(bits.result,{item:wire,count:2});
    const [back]=recovery(name,{[m]:2});
    assert(back.count*bits.result.count<bits.input.count);
  }
});
test('coil forms retain batch sizes, metal identities, wooden rods, mixed high voltage and signal grids',()=>{
  for(const [name,m,other] of [['copper','copper'],['electrum','electrum'],['steel','steel','#forge:wires/aluminum'],
    ['redstone','aluminum','#forge:dusts/redstone']]){
    const wire='#forge:wires/'+m,coil='wirecoil_'+name,base=craft(coil);
    assert.deepEqual(base.pattern,other?[' w ','asa',' w ']:[' w ','wsw',' w ']);
    assert.equal(base.type,other?IE+'turn_and_copy':V+'crafting_shaped');
    if(other)assert.equal(base.quarter_turn,true);
    check(base,[wire,wire,other||wire,other||wire,'#forge:rods/wooden'],IE+coil,4);
  }
  recovery('wirecoil_redstone',{aluminum:1});
  for(const [voltage,m] of [['lv','copper'],['mv','electrum'],['hv','steel']]){
    const block='coil_'+voltage,coil='wirecoil_'+m;
    check(craft(block),[...Array(8).fill(IE+coil),'#forge:ingots/iron'],IE+block);
    const pieces=recovery(coil,m==='steel'?{steel:1,aluminum:1}:{[m]:1});
    const back=recovery(block,m==='steel'?{steel:4,aluminum:4,iron:3}:{[m]:8,iron:3},300);
    for(const {item,count} of back)assert(count<=(item===V+'iron_nugget'?9:8*pieces.find(x=>x.item===item).count));
  }
});
test('one-for-one stripping never pays back cloth or bypasses stripping through a new recipe',()=>{
  assert.deepEqual(s.tags['forge:fabric_hemp'],[IE+'hemp_fabric']);
  check(craft('hemp_fabric'),[...Array(8).fill('#forge:fiber_hemp'),'#forge:rods/wooden'],IE+'hemp_fabric');
  for(const [m,strip] of [['copper','strip_lv'],['electrum','strip_mv']]){
    const coil=IE+'wirecoil_'+m;
    check(craft('wirecoil_'+m+'_ins'),[...Array(4).fill(coil),...Array(5).fill('#forge:fabric_hemp')],coil+'_ins',4);
    check(craft(strip),[coil+'_ins',IE+'wirecutter'],coil);
    assert.equal(craft(strip).type,V+'crafting_shapeless');
    assert(!Object.values(r).some(x=>x.type===C+'crushing'&&x.ingredients.some(i=>i.item===coil+'_ins')));
  }
});
test('electronics routes retain their own tubes and only recover metals common to real inputs',()=>{
  const basic='component_electronic',adv=basic+'_adv';
  const native=original(IE,'blueprint/'+basic),alt=r.mechanical_electronic;
  assert.equal(native.category,'components');
  assert.deepEqual(native.inputs.map(i=>i.tag),['forge:treated_wood_slab','forge:gems/quartz','forge:dusts/redstone','forge:wires/electrum']);
  assert.deepEqual(native.result,{item:IE+basic});
  assert.deepEqual(alt.pattern,[' T','WS']);
  assert.equal(alt.type,C+'mechanical_crafting');
  check(alt,[C+'electron_tube','#forge:wires/electrum','#forge:treated_wood_slab'],IE+basic);
  const advanced=original(IE,'blueprint/'+adv);
  assert.deepEqual(advanced.inputs,[{tag:'forge:plates/plastic'},{base_ingredient:{item:IE+'electron_tube'},count:2},{tag:'forge:wires/aluminum'}]);
  assert.deepEqual(advanced.result,{item:IE+adv});
  const vacuum=original(IE,'blueprint/electron_tube');
  assert.deepEqual(vacuum.result,{item:IE+'electron_tube',count:3});
  assert.deepEqual(vacuum.inputs.map(i=>i.tag),['forge:glass','forge:plates/nickel','forge:wires/copper','forge:dusts/redstone']);
  recovery(basic,{electrum:1},220);
  recovery(adv,{nickel:1,copper:1,aluminum:1},220);
});
test('no overlapping direct milling or crushing source for each new recycling input in locked mods',()=>{
  const fresh=Object.values(built.modules.find(x=>x.id==='wire_workshop').recipes).filter(x=>x.type===C+'crushing');
  const inputs=new Set(fresh.map(rec=>rec.ingredients[0].item));
  assert.equal(inputs.size,11);
  for(const [path,text] of s.data)if(path.includes('/recipes/') && /"create:(crushing|milling)"/.test(text)){
    const rec=JSON.parse(text);
    for(const ing of rec.ingredients||[])for(const item of ing.item?[ing.item]:s.tags[ing.tag]||[])
      assert(!inputs.has(item),item+' overlaps '+path);
  }
});
test('locked electrician offers have the expected count ranges and stay below one emerald via crushing even at minimum price',()=>{
  const lots=offers(s);
  for(const [key,mode,lo,hi,xp] of [
    ['copperWire','EMERALD_FOR_ITEM',8,16,2],['electrumWire','EMERALD_FOR_ITEM',6,12,5],
    ['aluminumWire','EMERALD_FOR_ITEM',4,8,10],['ELECTRON_TUBE','EMERALD_FOR_ITEM',2,6,10],
    ['WIRE_COILS.COPPER','ITEMS_FOR_ONE_EMERALD',2,4,1],['WIRE_COILS.ELECTRUM','ITEMS_FOR_ONE_EMERALD',1,4,5],
    ['WIRE_COILS.STEEL','ITEMS_FOR_ONE_EMERALD',1,2,10],['COMPONENT_ELECTRONIC','ONE_ITEM_FOR_EMERALDS',1,3,15]
  ])assert.deepEqual(lots.filter(x=>x.key===key&&x.mode===mode),[{mode,key,range:[lo,hi],uses:16,xp,multiplier:0.05}]);
  // Upper bound in eighteenths of an emerald, including the old aluminium and steel floors.
  const value={copper:4,electrum:4,aluminum:4/3,steel:1};
  for(const [kind,n] of [['wirecoil_copper',4],['wirecoil_electrum',4],['wirecoil_steel',2],['component_electronic',1]]){
    const units=r['recover_'+kind].results.reduce((sum,x)=>sum+x.count*value[x.item.split('nugget_')[1]],0);
    assert(units*n<18,kind);
  }
});
test('electrical commissions charge the full second slot in addition to the displayed emeralds',()=>{
  const select=(file,name)=>payload(file).orders.find(o=>o.result.item===IE+name);
  const wire=select('refit','wire_electrum'),basic=select('careers','component_electronic');
  for(const [row,price,kind,count,limit,xp] of [[wire,1,'nugget_electrum',9,4,5],[basic,4,'ingot_electrum',1,3,10]]){
    assert.deepEqual([row.job,row.emeralds,row.input,row.result.count,row.uses,row.xp],
      ['electrician',price,{item:IE+kind,count},2,limit,xp]);
    assert(r['recover_'+row.result.item.split(':')[1]].results[0].count*2<9);
  }
  const tubes=payload('demand').demand.find(o=>o.goods.item===C+'electron_tube');
  assert.deepEqual([tubes.support,tubes.goods.count,tubes.emeralds],[{item:V+'glass',count:6},3,2]);
});
