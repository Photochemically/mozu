'use strict';
const assert=require('node:assert/strict'), test=require('node:test');
const {createHash}=require('node:crypto'),{execFileSync}=require('node:child_process'),path=require('node:path');
const {assemble}=require('./build.cjs'),{sources}=require('./economy.cjs');
const {parity,margins,audit,scan,shop}=require('./flow.cjs');
const {plain,content}=require('./guide.cjs');
const src=sources(),built=assemble(),stock=shop(src,built);
const config=require('./config.json');
const additions=['scrap_components','scrap_sheets','socket_workshop','thread_press',"field_barter","wire_recovery","scrap_parts","woven_shortcut","industrial_returns","arcane_tempering","master_outfits","master_books","relic_workshop","armor_sets","gear_specialties","limbo_trial","relic_forging","master_materials","advanced_crafting","precision_finishing"];
const variant=(off)=>assemble({...config,modules:{...config.modules,...Object.fromEntries(off.map(k=>[k,false]))}});
test('0.7 data and images unchanged, shortcuts require no new item or workstation',()=>{
  const old=variant(additions);
  assert.deepEqual(old.items,built.items);
  assert.equal(old.modules.length,44);
  for(const file of require('../../outputs/联动试用版-v0.7.0/文件清单.json').files) {
    assert(built.files.has(file.path),file.path);
    if(file.path.startsWith('kubejs/data/')||file.path.endsWith('.png'))
      assert.equal(createHash('sha256').update(built.files.get(file.path).content).digest('hex'),require('./asset-history.cjs').expected(file),file.path);
  }
  for(const id of additions){
    const reduced=variant([id]),m=built.modules.find(x=>x.id===id);
    for(const key of Object.keys(m.recipes||{}))assert(!reduced.recipes[key]);
    for(const page of m.guidePages||[])assert(!reduced.book.pages.map(content).includes(page));
  }
});
test('clickable one-based contents and heading return, including every module cut and its dependants',()=>{
  const guide=built.modules.find(m=>m.guide).guide;
  for(const id of [null,...built.modules.map(m=>m.id)]){
    const off=new Set([id].filter(Boolean));
    for(let n=-1;n!==off.size;){
      n=off.size;
      for(const m of built.modules)if(m.dependsOn.some(k=>off.has(k)))off.add(m.id);
    }
    const {modules,book}=variant([...off]);
    if(off.has('field_guide')){assert.equal(book,null);continue;}
    const [first,...body]=book.pages;
    const front=JSON.parse(first),links=front.extra||[];
    assert(plain(first).split('\n').length<=13);
    assert.deepEqual(body.map(content),[...modules.flatMap(m=>m.guidePages||[]),guide.closing]);
    const titles=body.map(p=>JSON.parse(p).extra[0].text);
    assert.deepEqual(links.map(l=>[l.text.trim(),titles[Number(l.clickEvent.value)-2]]),
      guide.shortcuts.filter(([,heading])=>titles.includes(heading)));
    if(!id)assert.equal(links.length,10);
    for(const l of links)assert.equal(l.clickEvent.action,'change_page');
    for(const p of body){
      const [title,,...links]=JSON.parse(p).extra;
      assert.deepEqual(title.clickEvent,{action:'change_page',value:'1'});
      assert.deepEqual(links.map(l=>l.text.slice(3)),(guide.related[title.text]||[]).filter(t=>titles.includes(t)));
      for(const link of links) {
        assert.equal(link.clickEvent.action,'change_page');
        assert.equal(titles[Number(link.clickEvent.value)-2],link.text.slice(3));
      }
      if(links.length) {
        const lines=plain(p).split('\n').reduce((n,row)=>n+Math.max(1,Math.ceil([...row].reduce((sum,k)=>sum+(k.charCodeAt(0)<128?6:10),0)/110)),0);
        assert(lines<=14,title.text+' lines '+lines);
      }
    }
  }
});
test('shortcuts retain the full native solid, heat and fluid bills',()=>parity(src,built));
test('less metal, extra tubes, cheaper sigils and thread duplication are rejected',()=>{
  for(const change of [r=>r.bill_whisk.inputs[0].count--,r=>r.bill_brass_hand.inputs[0].count--,
    r=>r.bill_electron_tubes.result.count++,r=>r.press_scrap_iron.input.count--,
    r=>r.press_scrap_copper.input.base_ingredient.tag='forge:nuggets',
    r=>r.basin_withdrawal.ingredients.at(-1).amount--,r=>r.basin_withdrawal.results[0].count++,
    r=>r.direct_astral_fiber.ingredients.shift(),r=>r.press_stable_fabric.results[0].count++]) {
    const recipes=structuredClone(built.recipes);
    change(recipes);
    assert.throws(()=>parity(src,{recipes}),assert.AssertionError);
  }
});
test('optimistic item graph separates stock, workshop inputs and all externally supplied materials',()=>{
  const {store,workshop,supplied,assembled,fees}=audit(src,built);
  assert.deepEqual([stock.orders.length,stock.lots.size,stock.demand.filter(r=>r.job!=='all').length],[20,10,10]);
  assert.deepEqual(store.goods,['engineer4','electrician2','electrician4','gunsmith2']);
  assert.equal(workshop.goods.length,7);
  assert.equal(stock.demand.filter(r=>r.job==='all').length,1);
  assert.deepEqual(assembled.pairs,['outfitter2']);
  assert.deepEqual(supplied.pairs,['electrician2','outfitter2','gunsmith4']);
  assert.deepEqual(Object.values(fees).map(row=>[row.floor,row.fresh,row.payout]),
    [[11.25,12,1],[2,2,1],[2,2,2],[3,6,2],[2.5,3,2],[4.5,25,2],[1,2,2]]);
});
test('detect a return through two extra processes, with or without a merchant',()=>{
  for(const [item,reason] of [['minecraft:emerald',/direct currency route/],['minecraft:coal',/potential closed sale/]]){
    const recipes={...built.recipes,bonus:{input:{item:'mock:part'},result:{item}},
      extra:{inputs:[{item:'immersiveengineering:plate_iron'}],result:{item:'mock:part'}}};
    assert.throws(()=>scan(src,{recipes},stock),reason);
  }
});
test('a cheaper sale bundle or recovery surplus cannot hide in the original graph',()=>{
  const cheaper=structuredClone(stock);
  cheaper.demand.find(d=>d.goods.item==='create:electron_tube').emeralds=4;
  assert.throws(()=>margins(src,built,cheaper),/undercut/);
  const recipes=structuredClone(built.recipes);
  recipes.recycle_whisk.results[0].count=46;
  assert.throws(()=>margins(src,{recipes},stock),/yield/);
});
function inspect(prefix,...types){
  const jar=path.join(process.env.MOZU_MODS_DIR,src.files.find(f=>f.startsWith(prefix)));
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  return execFileSync(exe,['-p','-c','-classpath',jar,...types],{encoding:'utf8',maxBuffer:6000000});
}
test('locked IE charges sized inputs in blueprint and press and exposes them to the probe',()=>{
  const base='blusunrize.immersiveengineering.api.crafting.';
  const code=inspect('ImmersiveEngineering-',...['BlueprintCraftingRecipe','MetalPressRecipe','IngredientWithSize'].map(k=>base+k));
  assert.match(code,/getMaxCrafted\([^]*IngredientWithSize\.getCount:[^]*consumeInputs\([^]*IngredientWithSize\.getCount:/);
  assert.match(code,/IngredientWithSize\.test:/);
  assert.match(code,/public int getCount\(\)/);
  assert.match(code,/public .*Ingredient getBaseIngredient\(\)/);
});
test('locked Apotheosis uses maximum for automation, random for manual, and native choices for reforge',()=>{
  const base='dev.shadowsoffire.apotheosis.adventure.affix.';
  const auto=inspect('Apotheosis-',base+'salvaging.SalvagingTableTile$SalvagingItemHandler');
  assert.match(auto,/getBestPossibleSalvageResults:/);
  assert.equal((auto.match(/List.iterator:/g)||[]).length,2);
  assert.doesNotMatch(auto,/salvageItem:/);
  const menu=inspect('Apotheosis-',base+'salvaging.SalvagingMenu',base+'reforging.ReforgingMenu');
  assert.match(menu,/salvageAll\(\)[^]*Slot\.m_5852_:/);
  assert.match(menu,/salvageItem\([^]*findMatch:[^]*getSalvageCount:[^]*getBestPossibleSalvageResults\([^]*findMatch:[^]*getSalvageCounts:/);
  assert.match(menu,/LootController\.createLootItem:[^]*choicesInv:[^]*InternalItemHandler\.setStackInSlot:/);
});
