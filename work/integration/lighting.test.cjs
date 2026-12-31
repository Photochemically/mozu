'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');
const {audit}=require('./lighting.cjs');
function locked(file,sha){
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return j;
}
const mod=(name,sha)=>locked(path.join(process.env.MOZU_MODS_DIR,name+'.jar'),sha);
const jars={
  create:mod('create-1.20.1-6.0.8','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'),
  immersiveengineering:mod('ImmersiveEngineering-1.20.1-10.2.0-183','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'),
  enigmaticlegacy:mod('EnigmaticLegacy-2.30.1','cf8488350ccb03fdc5e1f3508a30137234b6dc85ea258b9ee37ceaa485f34024')
};
const read=(mod,recipe)=>JSON.parse(jars[mod].read('data/'+mod+'/recipes/'+recipe+'.json'));
const current=release(65);
test('nine distinct routes pay the pinned native bills, including both glass blocks',()=>{
  const result=audit(current,read);
  assert.equal(result.bills.size,9);
  assert.equal(result.outputs.length,9);
  assert.equal(current.book.pages.length,99);
  assert.deepEqual(current.book,release(64).book);
  const native=read('create','mechanical_crafting/crushing_wheel');
  assert.equal(native.type,'create:mechanical_crafting');
  assert.equal(native.pattern.length,5);
  assert.equal(native.acceptMirrored,false);
  assert.equal(native.result.count,2);
  const bulb=read('immersiveengineering','blueprint/light_bulb');
  assert.equal(bulb.category,'components');
  assert.deepEqual(bulb.inputs,[{tag:'forge:glass'},{base_ingredient:[{item:'minecraft:paper'},{item:'minecraft:bamboo'}],
    count:3},{tag:'forge:ingots/copper'}]);
  assert.deepEqual(bulb.result,{count:3,item:'immersiveengineering:light_bulb'});
});
test('two plate suppliers, copper wire and lighting inputs exist in locked tags',()=>{
  const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
  const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
    'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');
  const tags=(j,tag)=>JSON.parse(j.read('data/forge/tags/items/'+tag+'.json')).values;
  const ie=jars.immersiveengineering;
  assert.deepEqual(tags(ie,'plates/iron'),['immersiveengineering:plate_iron']);
  assert.deepEqual(tags(jars.create,'plates/iron'),['create:iron_sheet']);
  assert.deepEqual(tags(ie,'plates/silver'),['immersiveengineering:plate_silver']);
  assert.deepEqual(tags(ie,'wires/copper'),['immersiveengineering:wire_copper']);
  assert(tags(forge,'glass_panes').includes('#forge:glass_panes/colorless'));
  assert(tags(forge,'glass_panes/colorless').includes('minecraft:glass_pane'));
  for(const [tag,item] of [['dusts/glowstone','glowstone_dust'],['ingots/iron','iron_ingot'],['ingots/copper','copper_ingot']])
    assert(tags(forge,tag).includes('minecraft:'+item));
  const plate=read('immersiveengineering','metalpress/plate_iron');
  assert.deepEqual(plate.input,{tag:'forge:ingots/iron'});
  assert.deepEqual(plate.result,{tag:'forge:plates/iron'});
  assert.equal(plate.energy,2400);
  const wire=read('immersiveengineering','metalpress/wire_copper');
  assert.deepEqual(wire.input,{tag:'forge:ingots/copper'});
  assert.deepEqual(wire.result,{base_ingredient:{tag:'forge:wires/copper'},count:2});
});
test('either workshop can be switched off independently, including notes and tooltips',()=>{
  for(const a of [true,false])for(const b of [true,false]){
    const pack=release(65,{industrial_lighting:a,hanging_lights:b});
    const report=audit(pack,read);
    assert.equal(report.outputs.length,3*a+6*b);
    assert.equal(Object.keys(pack.recipes).length,202+3*a+6*b);
    assert.equal(pack.jeiInfo.size,205+3*a+6*b);
    for(const entry of pack.files.values()){
      if(!a)assert(!entry.modules.includes('industrial_lighting'));
      if(!b)assert(!entry.modules.includes('hanging_lights'));
    }
  }
  const noJEI=release(65,{jei_information:false});
  assert.equal(noJEI.jeiInfo.size,0);
  assert.equal(audit(noJEI,read).outputs.length,9);
});
test('corrupt costs, swapped cores, broadened tags and bypassed native conditions all fail',()=>{
  const damage=[
    ['press_ie_floodlight',r=>r.ingredients.splice(r.ingredients.findIndex(i=>i.tag==='forge:plates/silver'),1)],
    ['press_ie_electric_lantern',r=>r.ingredients.pop()],
    ['press_ie_lantern',r=>r.results[0].count++],
    ['press_big_lamp',r=>r.conditions=[]],
    ['press_ie_lantern',r=>r.conditions.shift()],
    ['press_big_shroomlamp',r=>r.conditions.splice(1,1)],
    ['press_big_redstonelamp',r=>r.ingredients[0].tag='forge:plates'],
    ['assemble_massive_lamp',r=>r.pattern[3]='P  '],
    ['assemble_massive_lamp',r=>r.conditions.splice(2,1)],
    ['assemble_massive_shroomlamp',r=>r.conditions.at(-1).item='enigmaticlegacy:massive_lamp'],
    ['assemble_massive_redstonelamp',r=>r.key.L.item='minecraft:glowstone']
  ];
  for(const [id,change] of damage){
    const recipe=structuredClone(current.recipes[id]),files=new Map(current.files);
    change(recipe);
    const key='kubejs/data/expedition/recipes/'+id+'.json';
    files.set(key,{...files.get(key),content:JSON.stringify(recipe)});
    assert.throws(()=>audit({ ...current,recipes:{...current.recipes,[id]:recipe},files },read),assert.AssertionError,id);
  }
});
test('only the original covers and the lossy single-bulb return consume lamps explicitly',()=>{
  const lamps=new Set(audit(current,read).outputs);
  const matches=[];
  function inspect(id,recipe){
    const inputs=[recipe.key,recipe.ingredient,recipe.ingredients,recipe.input,recipe.inputs,recipe.base,recipe.addition];
    const refs=JSON.stringify(inputs);
    for(const lamp of lamps)if(refs.includes(JSON.stringify(lamp)))matches.push([id,lamp]);
  }
  for(const j of Object.values(jars))for(const file of j.names){
    if(!/^data\/[^/]+\/recipes\/.+\.json$/.test(file))continue;
    const bytes=j.read(file);
    if(!bytes.includes('enigmaticlegacy:')&&!bytes.includes('immersiveengineering:'))continue;
    inspect(file,JSON.parse(bytes));
  }
  for(const [id,r] of Object.entries(current.recipes))inspect(id,r);
  const covers=['lamp','redstonelamp','shroomlamp'].map(t=>
    ['data/enigmaticlegacy/recipes/lamps/massive_'+t+'.json','enigmaticlegacy:big_'+t]);
  assert.deepEqual(matches.sort(),[...covers,['strip_machine_electric_lantern','immersiveengineering:electric_lantern']]);
  const strip=current.recipes.strip_machine_electric_lantern;
  assert.deepEqual(strip,release(64).recipes.strip_machine_electric_lantern);
  assert.deepEqual(strip.ingredients,[{type:'forge:nbt',item:'immersiveengineering:electric_lantern'},
    {item:'immersiveengineering:hammer'}]);
  assert.deepEqual(strip.result,{item:'immersiveengineering:light_bulb',count:1});
  const spent=current.recipes.press_ie_electric_lantern.ingredients.map(i=>i.item||i.tag);
  assert.deepEqual(spent.sort(),[strip.result.item,'forge:plates/iron','forge:wires/copper',
    'forge:glass_panes','forge:glass_panes'].sort());
});
