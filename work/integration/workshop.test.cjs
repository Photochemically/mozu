'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {execFileSync}=require('node:child_process');
const path=require('node:path');
const {assemble}=require('./build.cjs');
const {audit,bounds}=require('./workshop.cjs');
const {sources}=require('./economy.cjs');
const {archive}=require('../l13/audit-lib.cjs');
const config=require('./config.json'),built=assemble(),src=sources(),proof=audit(src,built);
const ids=['advanced_metallurgy','industrial_kits','powder_finishing','affix_salvage','affix_grading','industrial_service'];
const later=["reclaimed_orders","site_recovery","rift_metallurgy","ether_industry","otherworld_parts","scrap_components","scrap_sheets","socket_workshop","thread_press","field_barter","wire_recovery","scrap_parts","woven_shortcut","industrial_returns","arcane_tempering","master_outfits","master_books","relic_workshop","armor_sets","gear_specialties","limbo_trial","relic_forging","master_materials","advanced_crafting","precision_finishing"];
const mod=prefix=>path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith(prefix)));
function bytecode(prefix,...names){
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  return execFileSync(exe,['-p','-c','-classpath',mod(prefix),...names],{encoding:'utf8',maxBuffer:6000000});
}
function rejects(change){
  const candidate=assemble();
  change(candidate);
  assert.throws(()=>audit(src,candidate),{name:'AssertionError'});
}
test('0.5 data and assets are intact and six switches remove only their own contributions',()=>{
  for(const row of require('../../outputs/联动试用版-v0.5.0/文件清单.json').files){
    assert(built.files.has(row.path));
    if(row.path.startsWith('kubejs/data/')||row.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),require('./asset-history.cjs').expected(row),row.path);
  }
  const disable=names=>assemble({...config,modules:{...config.modules,...Object.fromEntries(names.map(id=>[id,false]))}});
  const before=disable([...ids,...later]);
  assert.deepEqual(built.items,before.items);
  assert.deepEqual([before.modules.length,before.files.size,before.book.pages.length,before.jeiInfo.size],[33,139,62,45]);
  assert.equal([...before.jeiInfo.values()].filter(v=>v.module!=='workshop_demand').length,42);
  for(const id of ids){
    const module=built.modules.find(m=>m.id===id), without=disable(id==='powder_finishing'?[id,'master_materials']:[id]);
    for(const entry of without.files.values())assert(!entry.modules.includes(id));
    for(const target of Object.keys(module.resources||{}))assert(!without.files.has(target));
    for(const key of Object.keys(module.recipes||{}))assert(!without.recipes[key]);
    for(const key of Object.keys(module.materials||{}))assert(!without.materials[key]);
    for(const key of Object.keys(module.jeiInfo||{}))assert(!without.jeiInfo.has(key));
    for(const page of module.guidePages)assert(!without.book.pages.map(require('./guide.cjs').content).includes(page));
    for(const keep of ids)if(keep!==id)assert(without.modules.some(m=>m.id===keep));
  }
});
test('industrial Tyrian chain retains four gates and both machine paths charge the same physical inputs',()=>{
  assert.equal(proof.archives,27);
  assert.deepEqual(proof.tyrian,{input:{'minecraft:blaze_rod':2,'minecraft:ender_pearl':1,
    'minecraft:gold_ingot':2,'minecraft:magma_cream':1,'minecraft:netherite_scrap':1,'minecraft:obsidian':1,
    'minecraft:shulker_shell':1,'silentgear:azure_silver_ingot':4,'silentgear:crimson_iron_ingot':4},
    output:4,energy:256000,ticks:400});
  rejects(b=>b.recipes.tyrian_arc.additives.pop());
  rejects(b=>b.recipes.tyrian_superheated.heatRequirement='heated');
  rejects(b=>b.recipes.tyrian_arc.results[0].count++);
  rejects(b=>b.recipes.blaze_gold_arc.additives[0].count--);
  rejects(b=>b.recipes.shell_compacting.results.push({item:'minecraft:shulker_shell'}));
});
test('assembly replaces exactly one alloy cell and never adds charge, grade or free byproducts',()=>{
  for(const kit of Object.values(proof.kits)){
    assert.equal(kit['immersiveengineering:plate_steel'],3);
    assert.equal(kit['minecraft:copper_ingot'],1);
  }
  assert.equal(proof.kits.azure['silentgear:azure_silver_ingot'],16);
  assert.equal(proof.kits.crimson['silentgear:crimson_iron_ingot'],16);
  rejects(b=>b.recipes.assemble_crimson_kit.pattern[2]='CCC');
  rejects(b=>b.recipes.assemble_azure_kit.result.nbt={level:3});
  rejects(b=>b.recipes.assemble_azure_kit.key.X={item:'minecraft:iron_ingot'});
});
test('powder manufacture spends abrasive every batch and cannot multiply metal or salvage the finish',()=>{
  rejects(b=>b.recipes.mill_crimson_steel.ingredients.pop());
  rejects(b=>b.recipes.mill_tyrian_steel.results[0].count++);
  rejects(b=>b.recipes.mill_azure_electrum.results[0].chance=0.5);
  rejects(b=>b.materials.azure_electrum_finish.availability.can_salvage=true);
  rejects(b=>b.materials.tyrian_steel_finish.stats.main={});
  const {crimson_steel_finish:red,azure_electrum_finish:blue,tyrian_steel_finish:purple}=built.materials;
  assert.deepEqual(red.stats.lining,{armor_durability:{mul1:.12},armor_toughness:{add:.25}});
  assert.deepEqual(blue.stats.coating,{enchantment_value:{add:5},repair_efficiency:{mul1:.12},
    durability:{mul2:-.05},armor_durability:{mul2:-.05}});
  assert.deepEqual(purple.stats.coating,{durability:{mul2:.12},armor_durability:{mul2:.12},armor_toughness:{add:1.5}});
  for(const mat of [red,blue,purple]){
    const id=mat.crafting_items.main.item;
    for(const [k,doc] of src.data)if(k.includes('/silentgear_materials/')){
      const item=JSON.parse(doc).crafting_items?.main;
      assert(item?.item!==id&&!src.tags[item?.tag]?.includes(id),k);
    }
  }
});
test('same-id salvage overrides match the originals except for the upper bounds, including damage rounding',()=>{
  assert.deepEqual(proof.salvage.map(t=>t.cost),[[1,0,2],[2,1,5],[2,2,15],[2,4,30],[2,5,50]]);
  assert.deepEqual(proof.salvage.map(t=>t.full.mean),[1,1.5,1.5,1.5,1.5]);
  for(const t of proof.salvage){
    assert.equal(t.old.mean,2.5);
    assert.equal(t.worn.max,1);
    assert.deepEqual(bounds(1,t.full.max,0,0),t.full);
    for(const max of [1,2,31,256,2031])for(let damage=0;damage<=max;damage++){
      const count=bounds(1,t.full.max,max,damage);
      assert(count.max<=t.cost[0]&&count.max>=1);
      if(damage>0)assert.equal(count.max,1);
    }
  }
  const target='kubejs/data/apotheosis/recipes/salvaging/epic_material.json';
  for(const change of [r=>r.outputs[0].max_count=3,r=>r.input.rarity='apotheosis:rare',r=>r.conditions=[]]){
    rejects(b=>{
      const entry=b.files.get(target), recipe=JSON.parse(entry.content);
      change(recipe);
      entry.content=JSON.stringify(recipe);
    });
  }
});
test('lower rarities substitute only expendables, grade tags remain additive and tier five stays empty',()=>{
  const gear=archive(mod('silent-gear-'));
  const parent=JSON.parse(gear.read('data/silentgear/tags/items/grader_catalysts.json'));
  assert.deepEqual(parent.values,[1,2,3,4,5].map(n=>'#silentgear:grader_catalysts/tier'+n));
  assert.deepEqual(proof.grades,{'apotheosis:rare_material':2,'apotheosis:epic_material':3,'apotheosis:mythic_material':4});
  assert.deepEqual(src.tags['silentgear:grader_catalysts/tier5'],[]);
  const target='kubejs/data/silentgear/tags/items/grader_catalysts/tier4.json';
  rejects(b=>b.files.get(target).content=b.files.get(target).content.replace('false','true'));
  rejects(b=>b.recipes.reclaim_blazing_dust.ingredients.splice(1,1));
  rejects(b=>b.recipes.reclaim_glowing_dust.results[0].count++);
  assert(!built.files.has(target.replace('tier4','tier5')));
});
test('pinned Apotheosis implements integer wear scaling and scales material cost per reforge choice',()=>{
  const base='dev.shadowsoffire.apotheosis.adventure.affix.';
  const code=bytecode('Apotheosis-',base+'salvaging.SalvagingMenu',base+'salvaging.SalvagingRecipe$OutputData',
    base+'reforging.ReforgingMenu');
  assert.match(code,/int\[\] getSalvageCounts\([^]*?isub\s+\d+: imul[^]*?idiv\s+\d+: i2f[^]*?Math.round[^]*?Math.max/);
  assert.match(code,/int getSalvageCount\([^]*?iconst_1\s+\d+: iadd[^]*?m_216339_:\(II\)I/);
  assert.match(code,/int getMatCost\(int\);[^]*?iinc\s+1, 1[^]*?imul/);
  for(const m of ['getMin()','getMax()','getStack()'])assert(code.includes(m));
});
test('pinned grader selects catalysts by tier and consumes before attempting the grade',()=>{
  const code=bytecode('silent-gear-','net.silentchaos512.gear.block.grader.GraderTileEntity');
  assert.match(code,/public static int getCatalystTier\([^]*?GRADER_CATALYSTS_TIERS[^]*?m_204117_[^]*?iadd/);
  assert.match(code,/static void tick\([^]*?iconst_1\s+\d+: invokevirtual[^\n]*m_41774_[^]*?tryGradeItem/);
});
test('supported industrial service uses non-native inputs, the target set excludes backtanks and generic gear',()=>{
  const base='blusunrize.immersiveengineering.common.items.';
  const code=bytecode('ImmersiveEngineering-',base+'HammerItem',base+'WirecutterItem',
    base+'SteelArmorItem$SteelArmorMaterial',base+'FaradaySuitItem$FaradayArmorMaterial');
  assert((code.match(/INGOTS_IRON/g)||[]).length>=2);
  assert.match(code,/EnumMetals.STEEL[^]*?MetalTags.ingot/);
  assert.match(code,/EnumMetals.ALUMINUM[^]*?MetalTags.plate/);
  assert.equal(proof.service,14);
  const rules=built.modules.find(m=>m.id==='industrial_service').resources;
  const ids=Object.values(rules)[0].service.flatMap(r=>r.targets);
  assert(!ids.some(id=>id.includes('backtank')||id.startsWith('silentgear:')));
  const targets=require('./arc-probe.cjs').targets();
  for(const id of [...ids,'silentgear:crimson_repair_kit','silentgear:azure_repair_kit'])assert(targets.includes(id));
});
