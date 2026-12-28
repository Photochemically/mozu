'use strict';
const test=require('node:test'), assert=require('node:assert/strict');
const path=require('node:path'), {execFileSync}=require('node:child_process'), {createHash}=require('node:crypto');
const {sources,contract,batch}=require('./economy.cjs');
const {assemble}=require('./build.cjs'), config=require('./config.json');
const src=sources(), built=assemble();
const off=(...keys)=>assemble({...config,modules:{...config.modules,...Object.fromEntries(keys.map(k=>[k,false]))}});
const relics=contract(built,'relics'), {books}=contract(built,'manuals');
const root='kubejs/data/expedition/expedition_exchange/';
const slots={helmet:5,chestplate:8,leggings:7,boots:4};
const recipe=id=>src.read('data/'+id.replace(':','/recipes/')+'.json');

test('0.18 gameplay data and reviewed icons match with two separate extensions',()=>{
  const prior=require('../../outputs/联动试用版-v0.18.0/文件清单.json').files;
  const built=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing');
  const old=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing','relic_workshop','master_books','armor_sets','gear_specialties');
  assert.deepEqual([...old.files.keys()].sort(),prior.map(f=>f.path).sort());
  for(const f of prior)if(f.path.startsWith('kubejs/data/')||f.path.endsWith('.png'))
    for(const pack of [old,built])
      assert.equal(createHash('sha256').update(pack.files.get(f.path).content).digest('hex'),require('./asset-history.cjs').expected(f),f.path);
  assert.deepEqual([...built.files.keys()].filter(k=>!old.files.has(k)).sort(),[root+'manuals.json',root+'relics.json',root+'suits.json',root+'weaves.json']);
  for(const [id,file,other] of [['relic_workshop','relics','manuals'],['master_books','manuals','relics']]){
    const reduced=off(id);
    assert(!reduced.files.has(root+file+'.json'));
    assert.deepEqual(contract(reduced,other),contract(built,other));
    for(const id2 in built.modules.find(m=>m.id===id).jeiInfo)assert(!reduced.jeiInfo.has(id2));
  }
  for(const field of ['items','materials','recipes'])assert.deepEqual(old[field],built[field]);
});

test('each industrial input has a concrete native recipe in the pinned archives',()=>{
  const parts=new Set([...relics.sets,...relics.upgrades].map(r=>r.material).concat(books.map(b=>b.input.item)));
  const ie='immersiveengineering:blueprint/',c='create:crafting/kinetics/';
  for(const key of [c+'brass_hand',c+'fluid_pipe',c+'propeller','create:pressing/brass_ingot',
    'create:sequenced_assembly/precision_mechanism','create:sequenced_assembly/sturdy_sheet',
    ie+'component_iron',ie+'component_steel',ie+'component_electronic','dimdoors:tesselating/stable_fabric']){
    const r=recipe(key);
    const id=(r.result??r.results[0]).item;
    assert(parts.delete(id),key+' -> '+id);
  }
  assert.deepEqual([...parts],[]);
});

test('all twelve exact armor pieces exist with their original crafting routes and two distinct modifications',()=>{
  const covered=new Set();
  for(const {family,material} of relics.sets)for(const [slot,quantity] of Object.entries(slots)){
    const item=family+'_'+slot, ether=family==='enigmaticlegacy:etherium', reality=family==='dimdoors:garment_of_reality';
    const r=recipe(ether?item:item.replace(':',':tesselating/'));
    const {components,result}=batch(r);
    assert.equal(result.item,item);
    assert.equal(r.type,ether?'minecraft:crafting_shaped':'dimdoors:shaped_tesselating');
    if(ether)assert.deepEqual(r.conditions,[{type:'enigmaticlegacy:is_enabled',item}]);
    const base=ether?'enigmaticlegacy:etherium_ingot':reality?'dimdoors:stable_fabric':'dimdoors:world_thread';
    assert.deepEqual(components.sort(),Array(quantity).fill(base).concat(reality?['dimdoors:infrangible_fiber']:[]).sort());
    const rules=relics.upgrades.filter(o=>o.slots.includes(slot));
    assert.equal(rules.length,2);
    assert.equal(new Set([material,...rules.map(r=>r.material)]).size,3);
    assert.equal(new Set(rules.map(r=>r.enchantment)).size,2);
    for(const r of rules) {
      assert.equal(r.cap,3);
      assert(r.units>0 && r.levels>0 && r.cap*r.levels+3<40);
      covered.add(item+'+'+r.material);
    }
  }
  assert.equal(covered.size,24);
});

test('five specialist books have unique payment paths distinct from existing and buyback offers',()=>{
  const old=['careers','refit','outfits'].flatMap(key=>contract(built,key).orders);
  const buys=[...contract(built,'demand').demand,contract(built,'barter')];
  assert.equal(books.length,5);
  assert.equal(new Set(books.map(b=>b.input.item)).size,5);
  assert.deepEqual(books.map(b=>[b.job,b.enchantment.split(':')[1],b.rank,b.input.count,b.emeralds]),[
    ['engineer','silk_touch',1,1,18],['machinist','efficiency',4,2,16],['electrician','respiration',3,2,14],
    ['outfitter','feather_falling',4,3,16],['gunsmith','blast_protection',4,2,16]]);
  for(const book of books){
    const same=old.filter(o=>o.job===book.job);
    assert(same.some(o=>o.level===5 && o.enchantment));
    assert(same.every(o=>o.input.item!==book.input.item && o.result.item!=='minecraft:enchanted_book'));
    assert(buys.every(o=>o.goods.item!=='minecraft:enchanted_book' && o.support.item!=='minecraft:enchanted_book'));
  }
});

function code(prefix,name){
  const archive=path.join(process.env.MOZU_MODS_DIR,src.files.find(file=>file.startsWith(prefix)));
  const exe=process.platform==='win32'?'javap.exe':'javap';
  return execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',exe):exe,
    ['-p','-c','-classpath',archive,name],{encoding:'utf8'}).replaceAll('\r','');
}
test('DD and Etherium really use the vanilla armor class and separate native repair ingredients',()=>{
  const dd=code('dimdoors-','org.dimdev.dimdoors.item.ModItems');
  assert.equal((dd.match(/ArmorItem\."<init>":/g)||[]).length,8);
  const material=code('dimdoors-','org.dimdev.dimdoors.item.ModArmorMaterials');
  for(const field of ['INFRANGIBLE_FIBER','WORLD_THREAD'])assert(material.includes('ModItems.'+field+':'));
  const ether=code('EnigmaticLegacy-','com.aizistral.etherium.items.EtheriumArmor');
  assert.match(ether,/EtheriumArmor extends net.minecraft.world.item.ArmorItem/);
  assert.match(ether,/EnigmaticArmorMaterials.ETHERIUM:/);
  assert.doesNotMatch(ether,/isBookEnchantable|canApplyAtEnchantingTable/);
});

test('the locked salvage routine does integer wear scaling before rounding, and the range query never rolls',()=>{
  const codeText=code('Apotheosis-','dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu');
  const range=codeText.split(' static int[] getSalvageCounts(')[1].split('\n\n')[0];
  assert.doesNotMatch(range,/RandomSource|salvageItem/);
  assert.match(range,/OutputData.min:[\s\S]+OutputData.max:[\s\S]+m_41763_:[\s\S]+isub[\s\S]+imul[\s\S]+idiv[\s\S]+Math.round:[\s\S]+Math.max:/);
  for(const tier of ['common','uncommon','rare','epic','mythic']){
    const data=JSON.parse(built.files.get('kubejs/data/apotheosis/recipes/salvaging/'+tier+'_material.json').content);
    const [{min_count:min,max_count:max,stack}]=data.outputs;
    assert.equal(stack.item,'apotheosis:'+tier+'_material');
    assert.equal(min,1);
    assert.equal(max,tier==='common'?1:2);
    for(const health of [165,195,225,240,1452,1716,1980,2112])for(let loss=1;loss<=health;loss++)
      assert.equal(Math.max(min,Math.floor(max*(health-loss)/health)),1);
  }
});
