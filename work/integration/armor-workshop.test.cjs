'use strict';
const test=require('node:test'), assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const path=require('node:path'), {execFileSync}=require('node:child_process');
const {sources,contract,batch}=require('./economy.cjs');
const {assemble}=require('./build.cjs'), config=require('./config.json');
const src=sources(); // verifies Minecraft, Forge and the mod manifest before reading their contents
const built=assemble(), orders=contract(built,'outfits').orders, rules=contract(built,'tempering').rules;
const off=(...ids)=>assemble({...config,modules:{...config.modules,...Object.fromEntries(ids.map(id=>[id,false]))}});
const root='kubejs/data/expedition/expedition_exchange/';
const moduleOf=id=>built.modules.find(m=>m.id===id);

test('0.17 gameplay and art stay intact, both additions work independently',()=>{
  const prev=require('../../outputs/联动试用版-v0.17.0/文件清单.json').files;
  const built=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing');
  const old=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing','master_outfits','arcane_tempering','relic_workshop','master_books','armor_sets','gear_specialties');
  assert.deepEqual([...old.files.keys()].sort(),prev.map(f=>f.path).sort());
  for(const file of prev)if(file.path.startsWith('kubejs/data/')||file.path.endsWith('.png'))
    for(const x of [old,built])
      assert.equal(createHash('sha256').update(x.files.get(file.path).content).digest('hex'),require('./asset-history.cjs').expected(file),file.path);
  assert.deepEqual([...built.files.keys()].filter(p=>!old.files.has(p)).sort(),[root+'manuals.json',root+'outfits.json',root+'relics.json',root+'suits.json',root+'tempering.json',root+'weaves.json']);
  for(const [id,removed,kept] of [['master_outfits','outfits','tempering'],['arcane_tempering','tempering','outfits']]){
    const one=off(id);
    assert(!one.files.has(root+removed+'.json'));
    assert.deepEqual(contract(one,kept),contract(built,kept));
  }
  for(const key of ['items','recipes','materials'])assert.deepEqual(built[key],old[key]);
});

test('master bill B covers every plate or copper ingot of the locked original recipe',()=>{
  const press=src.read('data/immersiveengineering/recipes/metalpress/plate_steel.json');
  assert.deepEqual([press.type,press.input,press.result],['immersiveengineering:metal_press',
    {tag:'forge:ingots/steel'},{tag:'forge:plates/steel'}]);
  assert.equal(orders.length,5);
  const products=new Set(orders.map(o=>o.result.item));
  assert.equal(products.size,5);
  for(const o of orders){
    const copper=o.input.item==='minecraft:copper_ingot';
    if(!copper)assert.equal(o.input.item,'immersiveengineering:ingot_steel');
    const recipe=copper?'create/recipes/crafting/appliances/copper_diving_helmet':
      'immersiveengineering/recipes/crafting/'+o.result.item.split(':')[1];
    const {components,result}=batch(src.read('data/'+recipe+'.json'));
    assert.equal(result.item,o.result.item);
    assert.equal(result.count??1,1);
    assert.deepEqual(components.sort(),Array(o.input.count).fill(copper?'#forge:ingots/copper':'#forge:plates/steel')
      .concat(copper?['#forge:glass']:[]).sort());
    assert.equal(o.level,5);
    assert.equal(o.result.count,1);
    assert.equal(o.uses,1);
    assert.equal(o.rank,3);
    const note=moduleOf('master_outfits').jeiInfo[result.item].join(' ');
    assert(note.includes(' III ')&&note.includes(' '+o.input.count+' 个')&&note.includes(' '+o.emeralds+' 颗'));
  }
  for(const row of contract(built,'demand').demand)
    for(const input of [row.support,row.goods])assert(!products.has(input.item));
});

test('all fifteen paths are deterministic with no second source for a given material and slot',()=>{
  const pairs=rules.flatMap(r=>r.targets.map(item=>[item,r.material,r.enchantment]));
  assert.equal(pairs.length,15);
  for(const index of [1,2])assert.equal(new Set(pairs.map(p=>p[0]+' '+p[index])).size,15);
  assert.equal(new Set(pairs.map(p=>p[0])).size,8);
  for(const [id,,effect] of pairs){
    assert(!id.includes('faraday'));
    if(id.startsWith('create:'))assert.notEqual(effect,'minecraft:aqua_affinity');
  }
  const upgraded=orders.filter(o=>!pairs.some(([item,,effect])=>item===o.result.item && effect===o.enchantment));
  assert.deepEqual(upgraded.map(o=>o.enchantment),['minecraft:projectile_protection']);
});

function bytecode(jar,name){
  const exe=process.platform==='win32'?'javap.exe':'javap';
  return execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',exe):exe,
    ['-p','-c','-classpath',jar,name],{encoding:'utf8',maxBuffer:4*1024*1024}).replaceAll('\r','');
}
const original=prefix=>path.join(process.env.MOZU_MODS_DIR,src.files.find(file=>file.startsWith(prefix)));
test('native Faraday refusal and virtual diving helmet affinity are respected',()=>{
  const ie=original('ImmersiveEngineering-'), pkg='blusunrize.immersiveengineering.common.items.';
  assert.match(bytecode(ie,pkg+'SteelArmorItem'),/SteelArmorItem extends net.minecraft.world.item.ArmorItem/);
  assert.match(bytecode(ie,pkg+'FaradaySuitItem'),/isBookEnchantable\([^\n]+\n\s+Code:\s+0: iconst_0\s+1: ireturn/);
  const helmet=bytecode(original('create-'),'com.simibubi.create.content.equipment.armor.DivingHelmetItem');
  for(const method of ['canApplyAtEnchantingTable','getEnchantmentLevel','getAllEnchantments']){
    const start=helmet.indexOf(' '+method+'(');
    assert(start>=0,method);
    const body=helmet.slice(start).split('\n\n')[0];
    assert.match(body,/Enchantments.f_44971_:/);
    assert.match(body,method==='canApplyAtEnchantingTable'?/iconst_0/:/iconst_1/);
  }
});
test('pinned Forge consumes the output, level and material costs from the same anvil event',()=>{
  const forge=process.env.MOZU_FORGE_JAR||path.resolve(__dirname,
    '../l13/gradle-cache/caches/forge_gradle/maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10',src.files[0]);
  const hooks=bytecode(forge,'net.minecraftforge.common.ForgeHooks');
  const body=hooks.split(' boolean onAnvilChange(')[1].split('\n\n')[0];
  assert.match(body,/AnvilUpdateEvent.getOutput:.*\n[\s\S]*AnvilUpdateEvent.getCost:\(\)I[\s\S]*AnvilUpdateEvent.getMaterialCost:\(\)I/);
});
