'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const path=require('node:path');
const fs=require('node:fs');
const {execFileSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const config=require('./config.json');
const {originals}=require('./materials.cjs');
const src=originals(), build=assemble();
const get=(f,a=build)=>JSON.parse(a.files.get('kubejs/data/expedition/'+f+'.json').content);
const {orders}=get('expedition_exchange/careers'),{nodes}=get('expedition_exchange/choices');
const ie='immersiveengineering:',c='create:',v='minecraft:',dd='dimdoors:';
const recipe=(name,mod='create')=>src.read('data/'+mod+'/recipes/'+name+'.json');
const native=name=>recipe(name,'immersiveengineering');
const mat=name=>src.read('data/silentgear/silentgear_materials/'+name+'.json');
const sorted=items=>items.slice().sort();
const bill=r=>{
  const entries=r.pattern ? [...r.pattern.join('')].filter(x=>x!==' ').map(x=>r.key[x]):r.inputs||r.ingredients;
  return sorted(entries.flatMap(i=>{
    let unit=i.base_ingredient||i;
    assert(!!unit.item!==!!unit.tag);
    return Array(i.count??1).fill(unit.item||'#'+unit.tag);
  }));
};
const jobs=['engineer','machinist','electrician','outfitter','gunsmith'];
const tree='advancements/progression/';
const javap=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
function disassemble(file,classes){
  return execFileSync(javap,['-p','-c','-classpath',file,...classes],{encoding:'utf8',maxBuffer:6e6});
}
test('0.3.0 recipe, advancement, reward and world data stay identical with original chat settings',()=>{
  const prev=require('../../outputs/联动试用版-v0.3.0/文件清单.json');
  for(const row of prev.files){
    assert(build.files.has(row.path));
    if(row.path.startsWith('kubejs/data/')||row.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(require('./asset-history.cjs').withPublicChat(build,row.path)).digest('hex'),require('./asset-history.cjs').expected(row),row.path);
  }
  const history=require('./asset-history.cjs');
  history.checkItems(build,history.release(3));
});
test('every new contribution can be disabled without leaving exchange data, guide or JEI entries',()=>{
  for(const id of ['career_orders','milestone_choices','workshop_assembly','woven_transport','rose_tip','sturdy_lining']){
    const reduced=assemble({...config,modules:{...config.modules,[id]:false,...(id==='sturdy_lining'?{master_materials:false}:{}),...(id==='career_orders'?{master_outfits:false,master_books:false,precision_supply:false,farm_orders:false}:{})}});
    const m=build.modules.find(m=>m.id===id);
    for(const key of Object.keys(m.resources||{}))assert(!reduced.files.has(key));
    for(const key of Object.keys(m.jeiInfo||{}))assert(!reduced.jeiInfo.has(key));
    for(const key of Object.keys(m.recipes||{}))assert(!reduced.recipes[key]);
    for(const key of Object.keys(m.materials||{}))assert(!reduced.materials[key]);
    for(const page of m.guidePages)assert(!reduced.book.pages.map(require('./guide.cjs').content).includes(page));
    for(const file of reduced.files.values())assert(!file.modules.includes(id));
  }
});
test('IE bytecode confirms five professions and all 19 direct emerald buy instructions',()=>{
  const jar=path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith('ImmersiveEngineering-')));
  const code=disassemble(jar,['blusunrize.immersiveengineering.common.world.Villages$Events']);
  const professions=[...code.matchAll(/world\/Villages\.(\w+):Lnet\/minecraft\/resources\/ResourceLocation;/g)].map(m=>m[1].toLowerCase());
  assert.deepEqual(professions,jobs);
  // Pinned class uses a field literal followed by the quantity interval, stock and XP.
  const buys=code.split('Villages.EMERALD_FOR_ITEM:').slice(1).map(part=>{
    const block=part.split('InterfaceMethod java/util/List.add')[0];
    const field=block.match(/Field [\w/$]+\.(\w+):/)[1];
    const limits=[...block.matchAll(/\b(?:iconst_|bipush\s+)(\d+)/g)].map(m=>Number(m[1]));
    return [field,...limits.slice(0,2)];
  });
  assert.deepEqual(buys.map(row=>row[0]),('treatedWood ironRod ironRod CONNECTOR_STRUCTURAL CONCRETE INSULATING_GLASS DUROPLAST coalCoke STEEL ENGINEERING_LIGHT copperWire electrumWire aluminumWire ELECTRON_TUBE HEMP_FABRIC SILVER GOLD EMPTY_CASING EMPTY_SHELL').split(' '));
  for(const row of [['STEEL',3,6],['HEMP_FABRIC',8,12],['ELECTRON_TUBE',2,6],['electrumWire',6,12]])
    assert.deepEqual(buys.find(b=>b[0]===row[0]),row);
});
test('commissions use the career resident marker and all five job templates, not the native residents',()=>{
  const bridge=path.resolve(__dirname,'../l13/bridge/src/main');
  const files=fs.readFileSync(path.join(bridge,'resources/field-v1.tsv'),'utf8').trim().split(/\r?\n/);
  for(const job of jobs)assert.equal(files.filter(l=>l.split('\t')[0].endsWith('_'+job)).length,5);
  const field=path.join(bridge,'java/dev/expedition/bridge/content/wda');
  const marker=fs.readFileSync(path.join(field,'FieldOffers.java'),'utf8').match(/String RESIDENT="([^"]+)"/)[1];
  assert(fs.readFileSync(path.join(field,'FieldAnnex.java'),'utf8').includes('villager.addTag(FieldOffers.RESIDENT)'));
  const adapter=fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/CareerOrders.java'),'utf8');
  assert(adapter.includes('"'+marker+'"') && !adapter.includes('wda_villager'));
});
test('orders spend two inputs and cannot feed a new order or mint any direct IE buy item',()=>{
  assert.equal(orders.length,15);
  const seen=new Set(),outputs=new Set(orders.map(x=>x.result.item));
  assert.equal(outputs.size,15);
  assert.deepEqual([...outputs].filter(x=>!x.startsWith(c)).sort(),sorted([dd+'world_thread_boots',ie+'component_electronic',ie+'earmuffs']));
  const formats=['crafting/kinetics/gearbox','crafting/kinetics/item_vault','crafting/kinetics/mechanical_crafter',
    'crafting/kinetics/wrench','crafting/kinetics/mechanical_mixer','crafting/kinetics/mechanical_arm',
    'sandpaper_polishing/rose_quartz','blueprint/component_electronic','crafting/logistics/brass_funnel',
    'crafting/kinetics/goggles','crafting/kinetics/belt_connector','tesselating/world_thread_boots',
    'crafting/kinetics/super_glue','crafting/earmuffs','crafting/appliances/copper_backtank'];
  for(const [i,o] of orders.entries()){
    assert.equal(o.job,jobs[Math.floor(i/3)]);
    assert.equal(o.level,[1,3,5][i%3]);
    assert(o.emeralds>=1 && o.input.count>=1 && !outputs.has(o.input.item));
    assert(!seen.has(o.job+o.input.item));
    seen.add(o.job+o.input.item);
    const r=recipe(formats[i],o.result.item.split(':')[0]);
    const result=r.result||r.results[0];
    assert.equal(result.item,o.result.item);
    assert.equal(o.result.count%(result.count||1),0);
    assert(o.uses>=1&&o.uses<=[5,4,2][i%3]);
  }
  assert.deepEqual(orders[2].input,{item:c+'brass_casing',count:3});
  assert.equal(orders[2].result.count,9);
  assert.deepEqual(orders[5].input,{item:c+'precision_mechanism',count:1});
  assert.deepEqual(orders[11].input,{item:dd+'world_thread',count:4});
  assert.deepEqual(orders[14].input,{item:v+'copper_block',count:1});
  assert(!orders.some(x=>x.result.item.includes('precision_mechanism')));
});
test('all decision paths resolve with only resonance overlapping its own shared reward',()=>{
  const ids=new Set(), overlap=[];
  for(const n of nodes){
    assert(!ids.has(n.id)); ids.add(n.id);
    for(const key of n.requirements.flat()){
      const advancement=get('advancements/'+key.slice('expedition:'.length));
      assert(advancement.display.title.translate && advancement.requirements.length>0);
      for(const criterion of Object.values(advancement.criteria)){
        for(const entry of criterion.conditions?.items||[]){
          for(const reward of [n.gear,n.materials])if(entry.items.includes(reward.item)) overlap.push([n.id,key,reward.item]);
        }
      }
    }
    assert.equal(n.gear.count,1);
    assert(n.materials.count>=2 && n.gear.item!==n.materials.item);
  }
  assert.deepEqual([...ids],['craft','field','works','master']);
  assert.deepEqual(overlap,[['master','expedition:progression/resonance','kubejs:expedition_steelwoven_fiber']]);
  assert.equal(nodes[3].materials.item,'kubejs:expedition_steelwoven_fiber');
});
test('new inventory milestones retain cumulative criteria, both language keys and no automatic payout',()=>{
  for(const [id,rows] of Object.entries({
    arcana:[['dimdoors:rift_pearl'],['apotheosis:gem_cutting_table','apotheosis:salvaging_table']],
    mysticism:[['apotheosis:sigil_of_socketing'],['apotheosis:sigil_of_enhancement','apotheosis:reforging_table'],['kubejs:expedition_astral_fiber','enigmaticlegacy:enchanter_pearl']],
    assembly:[[c+'electron_tube'],[ie+'component_iron',ie+'component_steel']],
    resonance:[['kubejs:expedition_steelwoven_fiber'],[c+'sturdy_sheet'],['silentgear:crimson_steel_ingot','silentgear:azure_electrum_ingot']]
  })){
    const a=get(tree+id);
    assert.equal(a.rewards,undefined);
    assert.deepEqual(a.requirements,Object.keys(a.criteria).map(k=>[k]));
    assert.deepEqual(Object.values(a.criteria),rows.map(items=>({trigger:'minecraft:inventory_changed',conditions:{items:[{items}]}})));
    for(const code of ['zh_cn','en_us']){
      const lang=JSON.parse(build.files.get('kubejs/assets/expedition/lang/'+code+'.json').content);
      for(const key of ['title','description'])assert(lang[a.display[key].translate]);
    }
  }
});
test('the optional routes extend only two named alternatives and keep the entire 0.16 data set',()=>{
  const prior=require('../../outputs/联动试用版-v0.16.0/文件清单.json').files;
  const build=require('./asset-history.cjs').release(33);
  const paths=new Set(prior.map(row=>row.path));
  const extras=[tree+'arcana',tree+'mysticism','expedition_exchange/routes','expedition_exchange/tempering','expedition_exchange/outfits',
    'expedition_exchange/relics','expedition_exchange/manuals','expedition_exchange/suits','expedition_exchange/weaves','expedition_exchange/materials','expedition_exchange/limbo',
    ...['crimson_steel','azure_electrum','tyrian_steel','rose_quartz'].flatMap(k=>['recipes/finish_'+k+'_mixing','recipes/finish_'+k+'_blueprint'])];
  assert.deepEqual([...build.files.keys()].filter(k=>!paths.has(k)).sort(),
    extras.map(k=>'kubejs/data/expedition/'+k+'.json').concat(
      ['super_magnet_ring','ender_ring','mining_charm','extradimensional_eye','etherium_helmet','etherium_leggings','etherium_chestplate','etherium_boots'].map(k=>'kubejs/data/enigmaticlegacy/recipes/'+k+'.json')).sort());
  for(const row of prior){
    assert(build.files.has(row.path),row.path);
    if(row.path.includes('/data/') || row.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(require('./asset-history.cjs').withPublicChat(build,row.path)).digest('hex'),require('./asset-history.cjs').expected(row),row.path);
  }
  const routes=get('expedition_exchange/routes');
  assert.deepEqual(routes,{schema:1,works:'expedition:progression/arcana',master:'expedition:progression/mysticism'});
  for(const [id,parent,node,anchor] of [['arcana','root','works','assembly'],['mysticism','arcana','master','resonance']]){
    const a=get(tree+id);
    assert.equal(a.parent,'expedition:progression/'+parent);
    assert(get(tree+parent).display);
    const n=nodes.find(n=>n.id===node);
    assert.equal(n.requirements.filter(group=>group.includes('expedition:progression/'+anchor)).length,1);
    const items=Object.values(a.criteria).flatMap(c=>c.conditions.items.flatMap(p=>p.items));
    assert(items.includes(a.display.icon.item));
    assert(!items.some(k=>[n.gear.item,n.materials.item].includes(k)));
    assert(!items.some(k=>/^(create|immersiveengineering):/.test(k)));
  }
  for(const id of ['gem_cutting_table','salvaging_table','reforging_table']){
    const note=build.jeiInfo.get('apotheosis:'+id);
    assert.equal(note.module,'milestone_choices');
    assert(note.lines.join(' ').includes('/mozu rewards '+(id==='reforging_table'?'master':'works')));
  }
});
test('arcane paths have original acquisition routes with stated module conditions and endgame costs',()=>{
  const originals=require('./economy.cjs').sources();
  const read=(mod,name)=>originals.read('data/'+mod+'/recipes/'+name+'.json');
  const pearl=read('dimdoors','tesselating/rift_pearl');
  assert.equal(pearl.type,'dimdoors:shaped_tesselating');
  assert.equal(pearl.result.item,'dimdoors:rift_pearl');
  assert.deepEqual(pearl.key,{O:{item:'minecraft:ender_pearl'},X:{item:'dimdoors:stable_fabric'}});
  const inputs={gem_cutting_table:{G:{item:'apotheosis:gem_dust'}},salvaging_table:{G:{item:'apotheosis:gem_dust'}},
    sigil_of_socketing:{D:{item:'minecraft:dragon_breath'}},
    sigil_of_enhancement:{P:{item:'apotheosis:mythic_material'}},
    reforging_table:{N:{tag:'forge:ingots/netherite'},G:{item:'apotheosis:epic_material'},E:{item:'apotheosis:simple_reforging_table'}}};
  for(const [name,keys] of Object.entries(inputs)){
    const r=read('apotheosis',name);
    assert.equal(r.type,'minecraft:crafting_shaped');
    assert.deepEqual(r.conditions,[{type:'apotheosis:module',module:'adventure'}]);
    assert.equal(r.result.item,'apotheosis:'+name);
    for(const [letter,input] of Object.entries(keys)){
      assert.deepEqual(r.key[letter],input);
      assert(r.pattern.join('').includes(letter));
    }
  }
  const relic=read('enigmaticlegacy','enchanter_pearl');
  assert.equal(relic.type,'minecraft:crafting_shaped');
  assert.deepEqual(relic.conditions,[{type:'enigmaticlegacy:is_enabled',item:'enigmaticlegacy:enchanter_pearl'}]);
  assert.equal(relic.result.item,'enigmaticlegacy:enchanter_pearl');
  assert.equal(relic.key.E.item,'enigmaticlegacy:evil_essence');
  const fiber=build.recipes.astral_fiber_weaving;
  assert.equal(fiber.type,'dimdoors:shaped_tesselating');
  assert.deepEqual(fiber.pattern,['SAS']);
  assert.deepEqual(fiber.key,{S:{item:'dimdoors:stable_fabric'},A:{item:'enigmaticlegacy:astral_dust'}});
  assert.equal(fiber.result.item,'kubejs:expedition_astral_fiber');
});
test('mechanical crafter sits exactly between IE hand and blueprint costs',()=>{
  for(const name of ['iron','steel']){
    const r=build.recipes['mechanical_'+name];
    const hand=native('crafting/component_'+name),blue=native('blueprint/component_'+name);
    assert.deepEqual(r.result,blue.result); assert.deepEqual(r.result,hand.result);
    const plate='#forge:plates/'+name;
    assert.deepEqual(bill(hand),sorted([...bill(r),plate]));
    assert.deepEqual(bill(r),sorted([...bill(blue),plate]));
    assert.deepEqual(r.pattern,[' P ','PCP']);
  }
  for(const [key,r] of Object.entries(build.modules.find(m=>m.id==='workshop_assembly').recipes)){
    assert.equal(r.type,recipe('mechanical_crafting/crushing_wheel').type,key);
    assert.equal(r.acceptMirrored,false);
    assert.deepEqual(r.conditions,[{type:'forge:mod_loaded',modid:'immersiveengineering'}]);
    assert(r.pattern.every(s=>s.length===r.pattern[0].length));
    for(const ref of Object.values(r.key))if(ref.tag)assert(src.tags[ref.tag]?.length,ref.tag);
  }
});
test('electronics require a processed tube and keep the board and wire inputs',()=>{
  const r=build.recipes.mechanical_electronic,ref=native('blueprint/component_electronic');
  assert.deepEqual(r.result,ref.result);
  assert.deepEqual(bill(r),sorted(['#forge:treated_wood_slab','#forge:wires/electrum',c+'electron_tube']));
  assert.deepEqual(bill(ref),sorted(['#forge:treated_wood_slab','#forge:wires/electrum','#forge:gems/quartz','#forge:dusts/redstone']));
  assert.deepEqual(bill(recipe('crafting/materials/electron_tube')),sorted([c+'polished_rose_quartz','#forge:plates/iron']));
  assert.deepEqual(bill(recipe('crafting/materials/rose_quartz')),['#forge:gems/quartz',...Array(8).fill('#forge:dusts/redstone')].sort());
});
test('weaving spends the original hemp, and the two conveyor types never convert into each other',()=>{
  const r=build.recipes;
  for(const [recipe,time] of [[r.woven_belt,240],[r.woven_hemp,160]]){
    assert.equal(recipe.type,dd+'shaped_tesselating');assert.equal(recipe.weavingtime,time);
    assert(recipe.pattern.length<=3&&recipe.pattern.every(l=>l.length===recipe.pattern[0].length&&l.length<=3));
  }
  assert.deepEqual(bill(r.woven_hemp),sorted([...Array(8).fill(src.tags['forge:fiber_hemp'][0]),v+'stick']));
  assert.deepEqual(r.woven_hemp.result,native('crafting/hemp_fabric').result);
  assert.deepEqual(bill(r.woven_belt),sorted([...Array(4).fill(v+'dried_kelp'),ie+'hemp_fabric']));
  assert.deepEqual(r.woven_belt.result,recipe('crafting/kinetics/belt_connector').result);
  assert.deepEqual(bill(recipe('crafting/kinetics/belt_connector')),Array(6).fill(v+'dried_kelp'));
  const conveyor=native('crafting/conveyor_basic');
  assert.deepEqual(r.mechanical_conveyor.result,conveyor.result);
  assert.deepEqual(bill(r.mechanical_conveyor),bill(conveyor).map(v=>v==='#forge:leather'?ie+'hemp_fabric':v).sort());
});
test('part inputs exist in the original assembly chain and only provide the intended slot',()=>{
  const sheet=recipe('sequenced_assembly/sturdy_sheet');
  assert.deepEqual(sheet.sequence.map(x=>x.type),[c+'filling',c+'pressing',c+'pressing']);
  assert.equal(sheet.sequence[0].ingredients[1].amount,500);
  assert.equal(sheet.sequence[0].ingredients[1].fluid,v+'lava');
  const a=build.materials.rose_tip,b=build.materials.sturdy_lining;
  assert.equal(a.crafting_items.main.item,recipe('sandpaper_polishing/rose_quartz').results[0].item);
  assert.equal(b.crafting_items.main.item,sheet.results[0].item);
  assert.deepEqual(Object.keys(a.stats),['tip']); assert.deepEqual(Object.keys(b.stats),['lining']);
  assert.equal(a.stats.tip.durability.add,mat('iron').stats.tip.durability.add/4);
  assert(a.stats.tip.harvest_speed.add>mat('iron').stats.tip.harvest_speed.add && a.stats.tip.harvest_speed.add<mat('diamond').stats.tip.harvest_speed.add);
  assert(b.stats.lining.magic_armor.add===mat('fine_silk_cloth').stats.lining.magic_armor.add/2);
  assert(b.stats.lining.armor_toughness.add<build.materials.dark_plate.stats.lining.armor_toughness.add);
  for(const part of ['tip','lining']){
    const nativePart=recipe('part/'+part,'silentgear');
    assert(nativePart.ingredients.some(i=>i.type==='silentgear:material'&&i.part_type==='silentgear:'+part));
  }
});
