'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),path=require('node:path');
const {archive}=require('../l13/audit-lib.cjs');
const {release}=require('./asset-history.cjs');

function locked(file,sha){
  const j=archive(file);
  assert.equal(j.sha256,sha,file);
  return j;
}
const mod=(name,sha)=>locked(path.join(process.env.MOZU_MODS_DIR,name+'.jar'),sha);
const jars={
  create:mod('create-1.20.1-6.0.8','6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'),
  immersiveengineering:mod('ImmersiveEngineering-1.20.1-10.2.0-183','061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa'),
  silentgear:mod('silent-gear-1.20.1-3.6.7','0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a'),
  born_in_chaos_v1:mod('born_in_chaos_[Forge]1.20.1_1.7.5','9f242f4f3330f3d0d985f5f3ce9a92fe09016ff9c6162252f201d17009b28d7d')
};
const read=(mod,recipe)=>JSON.parse(jars[mod].read('data/'+mod+'/recipes/'+recipe+'.json'));
const current=release(76),previous=release(75);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const fs=require('node:fs'),{createHash}=require('node:crypto'),{execFileSync}=require('node:child_process');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');

const swaps={"schema":1,"wandering":[{"emeralds":2,"input":"minecraft:honeycomb","units":2,"output":"minecraft:pufferfish","count":1,"uses":2},{"emeralds":1,"input":"minecraft:honey_bottle","units":1,"output":"minecraft:fermented_spider_eye","count":2,"uses":2}]};
const cfg='kubejs/data/expedition/expedition_exchange/';
const mc='minecraft:';
test('two independent switches, fixed trade terms and exact 0.75 rebuild',()=>{
  assert.equal(current.files.size,previous.files.size+2);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+6);
  assert.deepEqual(JSON.parse(current.files.get(cfg+'market.json').content),{"schema":1,"market":[{"minutes":10,"bottles":5}]});
  assert.deepEqual(JSON.parse(current.files.get(cfg+'wandering.json').content),swaps);
  for(const key of ['field_care','field_brewing','field_market']){
    const no=release(76,{[key]:false});
    assert(!no.files.has(cfg+'market.json'));
    assert(!no.jeiInfo.has('minecraft:carrot'));
    assert.deepEqual(no.files.get(cfg+'wandering.json'),current.files.get(cfg+'wandering.json'));
  }
  const old=release(76,{field_market:false,wandering_barter:false});
  assert.deepEqual(old.files,previous.files);
  assert.deepEqual(old.modules,previous.modules);
  const no=release(76,{wandering_barter:false});
  assert.deepEqual(no.files.get(cfg+'market.json'),current.files.get(cfg+'market.json'));
  assert(!no.files.has(cfg+'wandering.json'));
  assert(!no.jeiInfo.has('minecraft:honeycomb'));
  for(const key of ['items','book','materials','recipes'])assert.deepEqual(current[key],previous[key]);
  const files=require('../../outputs/联动试用版-v0.75.0/文件清单.json').files;
  const rebuilt=require('./build.cjs').assemble({version:'0.75.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  assert.equal(rebuilt.files.size,files.length);
  for(const f of files)assert.equal(createHash('sha256').update(rebuilt.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
test('real downstream routes for the cleric, farmer and traveller',()=>{
  const bottle=read('minecraft','glass_bottle');
  assert.deepEqual(bottle.pattern,['# #',' # ']);assert.equal(bottle.key['#'].item,mc+'glass');
  assert.deepEqual(bottle.result,{item:mc+'glass_bottle',count:3});
  const glass=Object.values(current.recipes).filter(r=>r.results?.some(s=>s.item===mc+'glass_bottle'));
  assert.equal(glass.length,1);
  assert.deepEqual(glass[0].ingredients.map(i=>i.item),Array(3).fill(mc+'glass'));
  assert.deepEqual(glass[0].results,[{item:mc+'glass_bottle',count:3}]);
  const gold=read('minecraft','gold_nugget');
  assert.deepEqual(gold.ingredients,[{item:mc+'gold_ingot'}]);
  assert.deepEqual(gold.result,{item:mc+'gold_nugget',count:9});
  const ie=read('immersiveengineering','crusher/glowstone');
  assert.deepEqual(ie.input,{item:mc+'glowstone'});assert.deepEqual(ie.result,{item:mc+'glowstone_dust',count:4});
  assert.deepEqual(ie.secondaries,[]);assert.equal(ie.energy,3200);
  const wheel=read('create','crushing/glowstone');
  assert.deepEqual(wheel.ingredients,[ie.input]);assert.deepEqual(wheel.results,
    [{item:mc+'glowstone_dust',count:3},{item:mc+'glowstone_dust',chance:0.5}]);
  const eye=read('minecraft','fermented_spider_eye');
  assert(eye.ingredients.some(i=>i.item===mc+'brown_mushroom'));
  assert.equal(eye.result.item,swaps.wandering[1].output);
  assert.equal(read('minecraft','sugar_from_honey_bottle').ingredients[0].item,swaps.wandering[1].input);
  const farm=JSON.parse(current.files.get(cfg+'farm.json').content);
  assert(farm.demand.some(o=>o.support.item===swaps.wandering[0].input && o.goods.item===mc+'cookie'));
  for(const row of swaps.wandering)assert(!farm.demand.some(o=>[o.support.item,o.goods.item].includes(row.output)));
});
const v='1.20.1-47.4.10_mapped_official_1.20.1';
const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
  ['-classpath',mapped,'-c','-p',...['entity.npc.VillagerTrades','entity.npc.VillagerTrades$EmeraldForItems',
  'entity.npc.Villager','entity.npc.AbstractVillager','entity.npc.WanderingTrader','inventory.MerchantMenu',
  'inventory.MerchantResultSlot','item.trading.Merchant','item.trading.MerchantOffer'].map(n=>'net.minecraft.world.'+n),
  'net.minecraft.server.level.ServerPlayer'],{encoding:'utf8',maxBuffer:6000000});
function cls(n){
  const c=dump.split('Compiled from "').find(s=>s.startsWith(n+'.java"'));
  assert(c,n);return c;
}
function body(name,method){
  const text=cls(name),idx=text.indexOf(' '+method+'(');
  assert(idx>0,method);return text.slice(idx).split(/\r?\n\r?\n/)[0];
}
function order(s,...keys){
  let i=0;for(const key of keys){const pos=s.indexOf(key,i);assert(pos>=0,key);i=pos+key.length;}
}
test('locked vanilla trade tables and return thresholds',()=>{
  const text=cls('VillagerTrades');
  function listing(job,id,expected){
    const p=text.indexOf('VillagerProfession.'+job+':');assert(p>0);
    const part=text.slice(p+20).split('VillagerProfession.')[0];
    const i=part.indexOf('.'+id+':');assert(i>0,id);
    const block=part.slice(i).split('invokespecial')[0];
    assert.deepEqual([...block.matchAll(/(?:iconst_|bipush\s+)(\d+)/g)].map(m=>+m[1]),expected);
  }
  listing('LIBRARIAN','GLASS',[1,4,10]);
  listing('CLERIC','GLASS_BOTTLE',[9,12,30]);
  listing('CLERIC','NETHER_WART',[22,12,30]);
  listing('CLERIC','REDSTONE',[1,2,1]);
  listing('CLERIC','GLOWSTONE',[4,1,12,10]);
  listing('FARMER','GOLDEN_CARROT',[3,3,30]);
  listing('FARMER','GLISTERING_MELON_SLICE',[4,3,30]);
  listing('FARMER','CARROT',[22,16,2]);
  order(text,'Items.SUGAR_CANE:','Items.BROWN_MUSHROOM:','Items.PUFFERFISH_BUCKET:','Field WANDERING_TRADER_TRADES:');
  assert(dump.includes('float 0.05f'));
});
test('Forge opens after discounts before transmission, exchange uses the two real inputs then posts',()=>{
  order(body('Villager','startTrading'),'updateSpecialPrices:','setTradingPlayer:','openTradingScreen:');
  order(body('WanderingTrader','mobInteract'),'getOffers:','setTradingPlayer:','openTradingScreen:');
  order(body('Merchant','openTradingScreen'),'openMenu:','getOffers:','sendMerchantOffers:');
  order(body('ServerPlayer','openMenu'),'containerMenu:','PlayerContainerEvent$Open','post:');
  order(body('MerchantOffer','getCostA'),'baseCostA:','demand:','priceMultiplier:','specialPriceDiff:','clamp:');
  order(body('MerchantOffer','take'),'satisfiedBy:','getCostA:','shrink:','getCostB:','shrink:');
  order(body('MerchantResultSlot','onTake'),'MerchantOffer.take:','Merchant.notifyTrade:');
  order(body('AbstractVillager','notifyTrade'),'increaseUses:','TradeWithVillagerEvent','post:');
  order(body('Villager','restock'),'updateDemand:','resetUses:','resendOffersToTradingPlayer:');
  order(body('AbstractVillager','addAdditionalSaveData'),'Offers','createTag:');
  order(body('AbstractVillager','readAdditionalSaveData'),'Offers','MerchantOffers."<init>"');
  assert(!cls('WanderingTrader').includes(' restock('));
});
test('no preview mutates inventory, remote stock, native demand or restock counters',()=>{
  const ui=java('MarketDesk'),plan=java('MarketPlan');
  assert.doesNotMatch(ui+plan,/\.(?:shouldRestock|restock|updateDemand|increaseUses|resetUses|setCanceled|setItem|addItem|shrink|grow|spawnAtLocation|getEntitiesOfClass)\(/);
  const onInteract=ui.slice(ui.indexOf('void expect('),ui.indexOf('boolean bound('));
  assert(!onInteract.includes('getOffers('));
  order(ui,'pending.take(','!bound(p,v,menu)','shop==Shop.ROAD && loaded.wandering()','addStock(v,menu)');
  order(ui,'tag.contains(STAMP)','Swap.collision(','offers.add(new MerchantOffer','tag.putBoolean(STAMP');
  assert(ui.includes('menu.getOffers()==v.getOffers()'));
  assert(ui.includes('v.getTradingPlayer()==p'));
  assert(ui.includes('m.getOffers().get(slot-1)!=raw'));
  assert(ui.includes('p.getInventory().items'));
  assert(java('BrewDesk').includes('MarketDesk.link'));
  assert(java('Exchange').includes('MarketDesk.reset()'));
  assert(!java('MarketVisits').includes('getPersistentData'));
});
