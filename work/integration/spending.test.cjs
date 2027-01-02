'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs'),config=require('./config.json'),{plain}=require('./guide.cjs');
const pack=assemble(),data=id=>JSON.parse(pack.files.get('kubejs/data/expedition/'+id+'.json').content);
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const probe=java('SpendProbe');
const load=(file,hash)=>{
  const a=archive(file);
  assert.equal(a.sha256,hash);
  return id=>JSON.parse(a.read('data/'+id+'.json'));
};
const mod=(prefix,hash)=>{
  const dir=process.env.MOZU_MODS_DIR;
  const jars=fs.readdirSync(dir).filter(name=>name.toLowerCase().startsWith(prefix)&&name.endsWith('.jar'));
  assert.equal(jars.length,1);
  return load(path.join(dir,jars[0]),hash);
};
test('each starter armour and water bill uses the exact original 3-column silhouette including blanks',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const raw=load(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
    '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  for(const [id,n] of Object.entries({iron_helmet:5,iron_chestplate:8,iron_leggings:7,iron_boots:4,bucket:3})){
    const r=raw('minecraft/recipes/'+id);
    assert.equal(r.type,'minecraft:crafting_shaped');
    assert.equal(r.result.item,'minecraft:'+id);
    assert.deepEqual(Object.values(r.key),[{item:'minecraft:iron_ingot'}]);
    const pattern=r.pattern.join('').replace(/[^ ]/g,'i');
    assert.equal(pattern.trim().replaceAll(' ','').length,n);
    assert(probe.split('\n').some(line=>line.includes(id)&&line.includes('"'+pattern+'"')),id);
  }
  assert.match(probe,/getItemBySlot\(slot\).isEmpty\(\)\|\|carried\(id\)/);
});
test('dark armour plate uses the same five ingots and four hides in both verified recipes',()=>{
  const raw=mod('born_in_chaos','9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d');
  const table=raw('born_in_chaos_v1/recipes/armor_plate_from_dark_metal_k'),press=data('recipes/dark_plate_compacting');
  assert.equal(table.key.a.item,'born_in_chaos_v1:monster_skin');
  assert.equal(table.key.b.item,'born_in_chaos_v1:dark_metal_ingot');
  assert(probe.includes('"'+table.pattern.join('').replaceAll('a','s').replaceAll('b','i')+'"'));
  assert.deepEqual(press.ingredients.map(x=>x.item).sort(),Array.from(table.pattern.join(''),c=>table.key[c].item).sort());
  assert.equal(press.results.length,1);
  assert.equal(press.results[0].item,table.result.item);
  assert.equal(press.results[0].chance??1,1);
  assert.match(probe,/fixed\(p,"dark_plate_compacting",PLATE,DARK,5,SKIN,4\)/);
  const rule=data('expedition_exchange/tempering').rules.find(x=>x.material===table.key.b.item);
  assert.deepEqual([rule.units,rule.levels,rule.cap,rule.enchantment],[1,4,3,'minecraft:protection']);
  assert.match(probe,/wear.band\(\)>0[\s\S]+ArmorBench.plan\(item.copy\(\),rule,0\)[\s\S]+q.units\(\)/);
});
test('shop estimates include emeralds, secondary payment and exact catalogue output',()=>{
  const funnel=data('expedition_exchange/careers').orders.find(r=>r.input.item==='create:brass_ingot');
  assert.deepEqual([funnel.job,funnel.level,funnel.emeralds,funnel.input.count,funnel.result.item,funnel.result.count],
    ['electrician',5,5,2,'create:brass_funnel',4]);
  const book=data('expedition_exchange/manuals').books.find(r=>r.job==='outfitter');
  assert.deepEqual([book.input.item,book.input.count,book.emeralds,book.enchantment,book.rank],
    ['dimdoors:stable_fabric',3,16,'minecraft:feather_falling',4]);
  assert.match(probe,/TradeDesk.rows\(catalog,null\)[\s\S]*ArmorBench.product\(row.result\(\),row.mark\(\)\)[\s\S]*Map.of\(a.item\(\),a.count\(\),b.item\(\),b.count\(\)\)/);
});
test('research is a possession milestone and the two later uses have different real costs',()=>{
  const r=data('advancements/progression/mid_processing').criteria.materials;
  assert.equal(r.trigger,'minecraft:inventory_changed');
  assert.deepEqual(r.conditions.items,[{items:['dimdoors:stable_fabric'],count:{min:4}},{items:['born_in_chaos_v1:dark_metal_ingot']}]);
  const raw=mod('dimdoors','ee8193a36d07827e52d540a81d07460e3b47a0bda6366adef1873d9b02a83b52');
  const pearl=raw('dimdoors/recipes/tesselating/rift_pearl');
  assert.deepEqual(Array.from(pearl.pattern.join(''),k=>pearl.key[k].item),['dimdoors:stable_fabric','minecraft:ender_pearl']);
  const fabric=data('recipes/astral_fiber_weaving'),mixer=data('recipes/astral_fiber_mixing');
  assert.deepEqual(Array.from(fabric.pattern.join(''),k=>fabric.key[k].item).sort(),mixer.ingredients.map(i=>i.item).sort());
  assert.deepEqual(fabric.result,mixer.results[0]);
  assert.equal(fabric.result.count,2);
  assert.equal(mixer.heatRequirement,'heated');
  assert.match(probe,/MidDesk.pending[\s\S]*MidProbe.valid\(p,MidRecipe.PEARL\)[\s\S]*MasterProbe.verified\(p,MasterCraft.STAR_LOOM\)[\s\S]*MasterProbe.verified\(p,MasterCraft.STAR_MIX\)/);
});
test('live brass application and tube bills accept verified tag members only',()=>{
  const read=mod('create-','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0');
  for(const [part,tag] of [['log','logs'],['wood','wood']]){
    const app=read('create/recipes/item_application/brass_casing_from_'+part);
    assert.deepEqual(app.ingredients,[{tag:'forge:stripped_'+tag},{tag:'forge:ingots/brass'}]);
    assert.deepEqual(app.results,[{item:'create:brass_casing'}]);
  }
  const tube=read('create/recipes/crafting/materials/electron_tube');
  assert.deepEqual(tube.pattern.map(k=>tube.key[k]),[{item:'create:polished_rose_quartz'},{tag:'forge:plates/iron'}]);
  assert.match(probe,/parts.get\(1\).test\(ForgeGuide.sample\(BRASS\)\)[\s\S]*parts.get\(0\).test\(ForgeGuide.sample\(id\)\)/);
});
test('advice is optional, does not grant or remove anything, and does not register tick work',()=>{
  for(const off of [[],['field_start'],['field_path'],['progression','milestone_choices'],['field_journey'],['career_orders','master_books','master_outfits','farm_orders','precision_supply'],['arcane_tempering']]){
    const built=assemble({...config,modules:{...config.modules,...Object.fromEntries(off.map(k=>[k,false]))}});
    const pages=built.book.pages.map(plain).filter(p=>p.includes('怎么花'));
    assert.equal(pages.length,off.some(k=>['field_start','field_path','progression'].includes(k))?0:1);
  }
  const ui=java('SpendDesk'),desk=java('ReturnDesk');
  assert.match(desk,/clearHands\(p\)[\s\S]+JourneyBook.LIVE[\s\S]+stock.uncertain\(\)[\s\S]+new SpendProbe\(p,stock\)/);
  assert.match(probe,/SupplyJob.read\(Exchange.ledger\(p\),p.getUUID\(\)\)/);
  assert.match(probe,/Math.min\(before.left\(k.id\(\)\),n\)[\s\S]*before.care\(repairs\)/);
  assert.match(ui,/HaulBag.key\(p.getMainHandItem\(\)\)/);
  assert.doesNotMatch(ui+probe+java('SpendPlan'),/getChunk\(|\.getCapability\(|\.setItem\(|\.setCount\(|\.grow\(|\.shrink\(|\.give\(|\.deliver\(|\.award\(|\.putString\(|SubscribeEvent|TickEvent|\.setChanged\(|\.getPersistentData\(|\.getOffers\(|\.setDamageValue\(/);
});
test('no new content, recipe, reward or class of resources in the pack',()=>{
  const was=require('../../outputs/联动试用版-v0.87.0/文件清单.json').files;
  assert.equal(pack.files.size,was.length);
  const changed=was.filter(f=>crypto.createHash('sha256').update(require('./asset-history.cjs').withLegacyToast(pack,f.path)).digest('hex')!==f.sha256);
  assert.deepEqual(changed.map(f=>path.basename(f.path)).sort(),['expedition_guide.js','expedition_items.js','expedition_jei.js','expedition_tooltips.js']);
});
