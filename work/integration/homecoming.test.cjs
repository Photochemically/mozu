'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const path=require('node:path'),fs=require('node:fs'),crypto=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs'),config=require('./config.json'),{plain}=require('./guide.cjs');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const built=assemble();
const recipe=id=>JSON.parse(built.files.get('kubejs/data/expedition/recipes/'+id+'.json').content);
const old=require('../../outputs/联动试用版-v0.86.0/文件清单.json');
test('the return shelf changes no historical game data, registration, image, payout or recipe',()=>{
  assert.equal(built.files.size,old.files.length);
  const diff=[];
  for(const f of old.files){
    const value=built.files.get(f.path);
    assert(value,f.path);
    if(crypto.createHash('sha256').update(require('./asset-history.cjs').withLegacyToast(built,f.path)).digest('hex')!==f.sha256)diff.push(f.path);
  }
  assert.deepEqual(diff.sort(),['kubejs/client_scripts/expedition_jei.js','kubejs/client_scripts/expedition_tooltips.js',
    'kubejs/server_scripts/expedition_guide.js','kubejs/startup_scripts/expedition_items.js']);
});
test('the pack-only page works without a record, sale, destination, JEI or recipe module',()=>{
  for(const keys of [[],['field_haul'],['field_journey'],['field_departure'],['scriptorium'],['jei_information'],
    ['field_discoveries','field_bestiary','field_rations','field_finds'],['field_start'],['field_path'],
    ['progression','milestone_choices'],['field_guide']]){
    const book=assemble({...config,modules:{...config.modules,...Object.fromEntries(keys.map(k=>[k,false]))}}).book;
    if(!book){assert(keys.includes('field_guide'));continue;}
    const pages=book.pages.map(plain).filter(p=>p.includes('/mozu start sort'));
    assert.equal(pages.length,keys.some(k=>['field_start','field_path','progression'].includes(k))?0:1);
    for(const page of pages){
      assert.match(page,/没记行程/);
      assert.doesNotMatch(page,/trip sort brief/);
      const lines=page.split('\n').reduce((n,v)=>n+Math.max(1,Math.ceil([...v].reduce((s,c)=>s+(c.charCodeAt(0)<128?6:10),0)/110)),0);
      assert(lines<=14,page);
    }
  }
});
test('fixed compacting and cooking bills match the installed assets and the exact vanilla build',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const client=archive(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(client.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  for(const metal of ['iron','gold','copper'])for(const method of ['smelting','blasting']){
    const id=metal+'_ingot_from_'+method+'_raw_'+metal;
    const r=JSON.parse(client.read('data/minecraft/recipes/'+id+'.json'));
    assert.equal(r.type,'minecraft:'+method);
    assert.deepEqual(r.ingredient,{item:'minecraft:raw_'+metal});
    assert.equal(r.result,'minecraft:'+metal+'_ingot');
    assert(r.cookingtime>0);
  }
  for(const [key,ingredients,item] of [
    ['library_cloth',['minecraft:paper','minecraft:paper','minecraft:paper','immersiveengineering:hemp_fabric'],'minecraft:book'],
    ['dark_metal_pile_compacting',Array(9).fill('born_in_chaos_v1:pieceofdarkmetal'),'born_in_chaos_v1:pileof_dark_metal'],
    ['press_stable_fabric',Array(4).fill('dimdoors:world_thread'),'dimdoors:stable_fabric']]){
    const r=recipe(key);
    assert.equal(r.type,'create:compacting');
    assert.equal(r.heatRequirement,undefined);
    assert.deepEqual(r.ingredients,ingredients.map(item=>({item})));
    assert.equal(r.results.length,1);
    assert.equal(r.results[0].item,item);
    assert.equal(r.results[0].count??1,1);
    assert.equal(r.results[0].chance??1,1);
  }
});
test('a closed personal log is required for the gain view, only the index can fall back to backpack',()=>{
  const desk=java('ReturnDesk'),haul=java('HaulDesk'),bag=java('HaulBag');
  assert.match(java('FirstDesk'),/ReturnDesk.commands\(false\)/);
  assert.match(haul,/ReturnDesk.commands\(true\)/);
  assert.match(haul,/trip==null && kind.equals\("all"\) && page==1 && id==null && FirstDesk.enabled\(p\)\)return ReturnDesk.bag/);
  assert.match(desk,/clearHands\(p\)[\s\S]*data.contains\(JourneyBook.LIVE\)[\s\S]*JourneyBook.get\(data,p.getUUID\(\),true\)[\s\S]*receipt && trip==null[\s\S]*HaulBag.atHome\(p\)[\s\S]*HaulBag.inspect\(p,trip\)/);
  assert.match(desk,/data.contains\(SupplyJob.KEY\)/);
  assert.match(bag,/trip==null && next==null\)samples.keySet\(\).forEach\(planner::sample\)/);
  assert.match(java('JourneyDesk'),/boolean current=page==1 && \(!closed \|\| !ledger\(p\).contains\(LIVE\)\)[\s\S]*closed && current && HaulDesk.enabled\(\)[\s\S]*ReturnDesk.LAST/);
});
test('new UI and projections cannot grant, sell, move, arm, tick, save or load chunks',()=>{
  const all=['ReturnPlan','ReturnProbe','ReturnDesk'].map(java).join('\n');
  assert.doesNotMatch(all,/getChunk\(|getBlockEntity\(|getCapability\(|getPersistentData|setChanged\(|getEnderChestInventory|\.grow\(|\.shrink\(|\.setItem\(|\.setCount\(|\.putString\(|\.award\(|\.give\(|\.deliver\(|HaulDeals|SupplyRefill|\.rollResults\(|TickEvent|SubscribeEvent|addRegionTicket/);
  assert.match(java('ReturnProbe'),/getFluidIngredients\(\).isEmpty[\s\S]*getFluidResults\(\).isEmpty[\s\S]*HeatCondition.NONE[\s\S]*getChance\(\)[\s\S]*isSameItemSameTags/);
  assert.match(java('ReturnProbe'),/WorkScan.inspect\(p\)/);
  assert.match(java('WorkScan'),/getChunkNow/);
  assert.match(java('ReturnPlan'),/receipt\?Math.min\(stock,haul.raw\(id\)\):stock/);
});
