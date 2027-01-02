'use strict';
const assert=require('node:assert/strict'),test=require('node:test');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const config=require('./config.json'),{assemble}=require('./build.cjs'),{plain}=require('./guide.cjs');
const pack=assemble(),root='kubejs/data/expedition/',policy=root+'expedition_exchange/first_steps.json';
const data=key=>JSON.parse(pack.files.get(root+key+'.json').content);
const text=(file)=>fs.readFileSync(path.join(__dirname,file),'utf8');
const java=name=>text('exchange/src/main/java/dev/expedition/exchange/'+name+'.java');
const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
const mods=process.env.MOZU_MODS_DIR;
const pinned=(file,sha)=>{
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return key=>JSON.parse(j.read('data/'+key+'.json'));
};
test('disabling the start module reproduces the last release byte for byte, including the grant flag',()=>{
  const prev=require('../../outputs/联动试用版-v0.85.0/文件清单.json').files;
  const old=assemble({...config,version:'0.85.0',modules:{...config.modules,field_start:false}});
  assert.equal(old.files.size,prev.length);
  assert.equal(pack.files.size,old.files.size+1);
  for(const {path:f,sha256} of prev){
    assert.equal(crypto.createHash('sha256').update(old.files.get(f).content).digest('hex'),sha256,f);
    if(f.startsWith('kubejs/data/')||f.startsWith('kubejs/assets/')){
      const now=pack.files.get(f).content;
      if(f.includes('/advancements/progression/')){
        const prior=JSON.parse(old.files.get(f).content);
        prior.display.show_toast=false;
        assert.deepEqual(JSON.parse(now),prior,f);
      }else assert.deepEqual(now,old.files.get(f).content,f);
    }
  }
  assert.equal(pack.book.pages.length,old.book.pages.length);
  const guide=pack.files.get('kubejs/server_scripts/expedition_guide.js');
  assert(guide.modules.includes('field_start'));
  assert.equal((guide.content.match(/event\.player\.give\(/g)||[]).length,0);
  assert.match(guide.content,/expedition:field_notes/);
});
test('no dangling buttons on module cuts, same shortcuts and readable page lengths',()=>{
  for(const off of [[],['field_start'],['field_path'],['progression','milestone_choices'],['field_guide'],
    ['field_departure'],['milestone_choices','field_rations'],['scriptorium']]){
    const p=assemble({...config,modules:{...config.modules,...Object.fromEntries(off.map(k=>[k,false]))}});
    const expected=!off.some(k=>['field_start','field_path','progression'].includes(k));
    assert.equal(p.files.has(policy),expected);
    if(!p.book)continue;
    const revised=p.book.pages.map(plain).filter(page=>page.includes('/mozu start'));
    assert.equal(revised.length,expected?4:0);
    for(const page of revised){
      const lines=page.split('\n').reduce((n,row)=>n+Math.max(1,Math.ceil([...row].reduce((sum,c)=>sum+(c.charCodeAt(0)<128?6:10),0)/110)),0);
      assert(lines<=14,page+' lines '+lines);
    }
  }
});
test('raw logs through bench, pick, mixed cobble, charcoal, torches and bread match locked 1.20.1',()=>{
  const mc=pinned(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
    '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const r=k=>mc('minecraft/recipes/'+k);
  for(const species of ['oak','birch','spruce','jungle','acacia','dark_oak','mangrove','cherry'])
    assert.equal(r(species+'_planks').result.count,4);
  assert.deepEqual(r('crafting_table').pattern,['##','##']);
  assert.deepEqual(r('stick').result,{item:'minecraft:stick',count:4});
  assert.deepEqual(r('wooden_pickaxe').pattern,['XXX',' # ',' # ']);
  assert.deepEqual(r('furnace').pattern,['###','# #','###']);
  assert.equal(r('furnace').key['#'].tag,'minecraft:stone_crafting_materials');
  assert.deepEqual(mc('minecraft/tags/items/stone_crafting_materials').values,
    ['minecraft:cobblestone','minecraft:blackstone','minecraft:cobbled_deepslate']);
  assert.equal(r('charcoal').ingredient.tag,'minecraft:logs_that_burn');
  assert.equal(r('torch').result.count,4);
  assert.deepEqual(r('bread').pattern,['###']);
  const hearth=data('advancements/progression/hearth').criteria;
  assert.deepEqual(hearth.light.conditions.items[0].items,['minecraft:torch','minecraft:lantern']);
  assert.deepEqual(hearth.meal.conditions.items[0].items,['bread','baked_potato','cooked_chicken','cooked_beef','cooked_cod','cooked_salmon'].map(k=>'minecraft:'+k));
});
test('the two one-time choices lead to usable gear, casing or an actual book recipe',()=>{
  const nodes=data('expedition_exchange/choices').nodes;
  const bundle=id=>{const n=nodes.find(n=>n.id===id);return [n.gear.item,n.gear.count,n.materials.item,n.materials.count];};
  assert.deepEqual(bundle('craft'),['create:goggles',1,'create:brass_ingot',2]);
  assert.deepEqual(bundle('field'),['minecraft:shield',1,'immersiveengineering:hemp_fabric',2]);
  const create=pinned(path.join(mods,'create-1.20.1-6.0.8.jar'),'6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0');
  const apply=create('create/recipes/item_application/brass_casing_from_log');
  assert.deepEqual(apply.ingredients,[{tag:'forge:stripped_logs'},{tag:'forge:ingots/brass'}]);
  assert.deepEqual(apply.results,[{item:'create:brass_casing'}]);
  const ie=pinned(path.join(mods,'ImmersiveEngineering-1.20.1-10.2.0-183.jar'),
    '061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa');
  const grass=ie('immersiveengineering/loot_modifiers/hemp_from_grass');
  assert.equal(grass.type,'immersiveengineering:hemp_seed_drops');
  assert(grass.conditions.some(c=>c.block==='minecraft:grass'));
  const book=data('recipes/library_cloth');
  assert.equal(book.type,'create:compacting');
  assert.deepEqual(book.ingredients.map(i=>i.item),[...Array(3).fill('minecraft:paper'),'immersiveengineering:hemp_fabric']);
  assert.deepEqual(book.results,[{item:'minecraft:book',count:1}]);
});
test('only a landed exploration counts and the fixed nine pieces match both real recipes and the next milestone',()=>{
  const transit=text('../l13/bridge/src/main/java/dev/expedition/bridge/portal/ManagedTransit.java');
  assert.match(transit,/atLanding[\s\S]*Outcome\.LIMBO\)portal\.visits\(\)\.entered[\s\S]*if\(portal.kind\(\)!=PortalKind.GOLD\)ProgressionGrants.grantEarlyExpedition/);
  const landing=data('advancements/progression/early_expedition');
  assert.equal(landing.criteria.entered.trigger,'minecraft:impossible');
  assert.deepEqual(landing.rewards.loot,['expedition:rewards/early_expedition']);
  const fixed=data('loot_tables/rewards/early_expedition').pools[0].entries[0];
  assert.equal(fixed.name,'born_in_chaos_v1:pieceofdarkmetal');
  assert.equal(fixed.functions[0].count,9);
  const bic=pinned(path.join(mods,'born_in_chaos_[Forge]1.20.1_1.7.5.jar'),
    '9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d');
  const pile=bic('born_in_chaos_v1/recipes/pileof_dark_metal_d');
  assert.deepEqual(pile.pattern,['aaa','aaa','aaa']);
  assert.equal(pile.key.a.item,fixed.name);
  assert.equal(pile.result.count,1);
  assert(data('advancements/progression/early_crafting').criteria.crafted_any.conditions.items[0].items.includes(pile.result.item));
  const blast=bic('born_in_chaos_v1/recipes/dark_metalngot_k');
  assert.equal(blast.ingredient.item,pile.result.item);
  assert.equal(blast.type,'minecraft:blasting');
  const middle=data('advancements/progression/mid_processing').criteria.materials.conditions.items;
  assert.deepEqual(middle,[{items:['dimdoors:stable_fabric'],count:{min:4}},{items:[blast.result]}]);
  const blank=data('loot_tables/rewards/early_crafting').pools[1].entries[0];
  assert.equal(blank.name,'kubejs:expedition_sigil_blank');
  assert.equal(blank.functions[0].count,2);
  const sigil=data('recipes/sigil_unnaming_mixing');
  assert.equal(sigil.heatRequirement,'heated');
  assert.deepEqual(sigil.ingredients.map(i=>i.item),[...Array(6).fill(blank.name),...Array(3).fill('minecraft:flint')]);
  assert.deepEqual(sigil.results,[{item:'apotheosis:sigil_of_unnaming',count:7}]);
});
test('only active queries inspect carried items or loaded terrain and existing receipts retain priority',()=>{
  const bag=java('FirstBag'),desk=java('FirstDesk'),exchange=java('Exchange');
  assert.match(bag,/getInventory\(\)\.items[\s\S]*getInventory\(\)\.offhand/);
  assert.equal(bag.match(/add\(SPACE/g).length,1);
  assert.match(bag,/RepairWatch.safe[\s\S]*getMaxStackSize[\s\S]*FieldWear.usable[\s\S]*CampMeal.matches[\s\S]*!s.hasTag/);
  assert.match(bag,/getChunkNow/);
  assert.doesNotMatch(bag+desk+java('FirstSteps'),/getMainHandItem|\.give\(|\.deliver\(|\.award\(|\.shrink\(|\.grow\(|setItem\(|setChanged\(|getPersistentData|getCapability\(|getChunk\(|getBlockEntity\(|SubscribeEvent|addRegionTicket/);
  assert.match(exchange,/choice==null && work==null\?FirstDesk.home[\s\S]*if\(choice!=null\)[\s\S]*else if\(work!=null\)[\s\S]*else if\(opening!=null\)/);
  assert.match(exchange,/Claims.deliverTo[\s\S]*if\s*\(result!=Claims.Status.PAID\)[\s\S]*if\(milestone\)[\s\S]*FirstDesk.useful\(player,node\)/);
  assert.match(desk,/pocket\(p\)\?inside\(b,r\)/);
  assert.match(desk,/ModList.get\(\).isLoaded\("expedition_bridge"\)/);
  assert.match(desk,/state==Claims.Status.CLAIMED[\s\S]*Exchange.ledger/);
});
