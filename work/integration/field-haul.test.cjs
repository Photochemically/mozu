'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {execFileSync}=require('node:child_process');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const current=release(58),prior=release(57);
const key='kubejs/data/expedition/expedition_exchange/haul.json';
function ordered(text,...parts){
  let pos=0;
  for(const part of parts){
    const index=text.indexOf(part,pos);
    assert(index>=0,part);
    pos=index+part.length;
  }
}
test('the optional desk preserves every 0.57 asset, recipe, award, advancement and registration',()=>{
  const {modules,version}=require('../../outputs/联动试用版-v0.57.0/模块清单.json');
  const rebuilt=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.57.0/文件清单.json').files;
  assert.equal(rebuilt.files.size,files.length);
  for(const r of files)assert.equal(createHash('sha256').update(rebuilt.files.get(r.path).content).digest('hex'),r.sha256,r.path);
  assert.deepEqual(release(58,{field_haul:false}).files,prior.files);
  assert.deepEqual([...current.files.keys()].filter(k=>!prior.files.has(k)),[key]);
  for(const [name,value] of prior.files)if(!name.endsWith('.js'))assert.deepEqual(current.files.get(name),value,name);
  for(const field of ['items','recipes','book','materials'])assert.deepEqual(current[field],prior[field]);
});
test('tooltips and JEI require all three switches, without imposing recipes or the two journals',()=>{
  for(let i=0;i<16;i++){
    const field_haul=!!(i&1),field_departure=!!(i&2),field_journey=!!(i&4),jei_information=!!(i&8);
    const b=release(58,{field_haul,field_departure,field_journey,jei_information,
      field_discoveries:false,field_bestiary:false,field_rations:false,field_finds:false,field_logistics:false});
    assert.equal(b.files.has(key),field_haul);
    const on=field_haul&&field_departure&&field_journey;
    assert.equal(b.jeiInfo.has('minecraft:chest'),on&&jei_information);
    assert.equal(b.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('/mozu trip sort'),on);
  }
});
test('only an owned completed receipt is actionable and only exact inventory items are valued',()=>{
  const desk=src('HaulDesk'),bag=src('HaulBag');
  ordered(desk,'JourneyLog.eligible(p)','JourneyDesk.clearHands(p)','data.contains(JourneyBook.LIVE)',
    'JourneyBook.get(data,p.getUUID(),true)','HaulBag.inspect(p,trip)','HaulDeals.catalogBids(haul)');
  ordered(bag,'p.getUUID().equals(trip.owner())','p.getInventory().items','key(s)','new HaulPlan.Planner');
  ordered(bag,'RepairWatch.safe(s)','s.getMaxStackSize()<=1','GradedMarket.quality','GradedMarket.recognized','ItemStack.isSameItemSameTags');
  ordered(bag,'DiscoveryDesk.seen','planner.sample(id)','planner.packed(','planner.lamps(','planner.meals(','planner.powders(');
  assert.match(bag,/BestiaryDesk.matching\(journal,id\)/);
  assert.match(desk,/DiscoveryDesk.link\(site\)/);
  assert.doesNotMatch(bag,/\.armor\b|\.getEnderChestInventory|\.getNearbyEntities/);
});
test('all five return classes remain non-mutating, with no server cache or automation',()=>{
  for(const c of ['HaulPlan','HaulBag','HaulMarket','HaulDesk','HaulDeals']){
    assert.doesNotMatch(src(c),/getChunk\(|setItem\(|getPersistentData\(|\.putString\(|\.putInt\(|\.clearContent\(|\.shrink\(|\.grow\(|\.setCount\(|addItem\(|rollResults\(|\.award\(|\.deliver\(|TickEvent|setSpecialPrice|increaseUses|\.setDemand|\.resetUses|\.setChanged\(|SupplyRefill\.|\.sendToAll|\.getAllPlayers|\.rollOutput\(/,c);
  }
  const y=src('YieldPreview');
  ordered(y,'static Component haul','available<=0','sample.isDamageableItem','Math.min(sample.getMaxStackSize(),available)','sample.copyWithCount(n)');
  assert.match(src('HaulDesk'),/YieldPreview.haul\(p,id,available\)/);
});
test('project buybacks, crossed inputs, tier limits and common barter have live examples',()=>{
  const data=name=>JSON.parse(current.files.get(key.replace('haul.json',name+'.json')).content);
  const {demand}=data('demand');
  assert.equal(demand.length,10);
  for(const item of ['coal','redstone','glass'])assert.equal(demand.filter(d=>d.support.item==='minecraft:'+item).length,2);
  const common=data('barter');
  assert.deepEqual([common.support.item,common.support.count,common.goods.item,common.goods.count,common.emeralds,common.uses],
    ['minecraft:bone',8,'minecraft:rotten_flesh',24,1,3]);
  assert.equal(demand.filter(d=>d.goods.item==='immersiveengineering:hemp_fiber').length,1);
  assert.equal(data('materials').materials.length,5);
  assert.match(src('HaulDeals'),/TradeDesk.rows\(catalog\(\),null\)/);
});
test('actual shop estimates follow owner and price guards and count unsold inventory only',()=>{
  const shop=src('WorkshopPrices'),quotes=src('HaulDeals');
  ordered(shop,'void opening(','v.getTradingPlayer()!=player','menu.getOffers()!=v.getOffers()','limited|=apply(','HaulDeals.opened(');
  ordered(quotes,'var a=offer.getCostA()','var b=offer.getCostB()','TradeDesk.managed','HaulBag.key(a)',
    'offer.isOutOfStock()','offer.getMaxUses()-offer.getUses()','offer.getBaseCostA()');
  ordered(quotes,'p.containerMenu!=menu','root.contains(JourneyBook.LIVE)','JourneyBook.get(root,p.getUUID(),true)',
    'actual(offer','HaulBag.inspect(p,trip)','plan(bids,haul.returned())');
  assert.doesNotMatch(quotes,/\.getTradingPlayer\(|\.getVillager|\.setTradingPlayer\(|getOffers\(\)\.add/);
});
test('pinned vanilla cost A includes demand and discounts, cost B is fixed, uses gate stock',()=>{
  const version='1.20.1-47.4.10_mapped_official_1.20.1';
  const base=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const jar=path.join(base,'caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge',version,'forge-'+version+'.jar');
  const tool=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap';
  const bytes=execFileSync(tool,['-classpath',jar,'-p','-c','net.minecraft.world.item.trading.MerchantOffer'],{encoding:'utf8'});
  const a=bytes.slice(bytes.indexOf(' getCostA();'),bytes.indexOf(' getCostB();'));
  for(const word of ['demand:I','priceMultiplier:F','specialPriceDiff:I','clamp:'])assert(a.includes(word),word);
  assert.match(bytes,/ getCostB\(\);[^]*?Field costB:[^\n]+\n\s*\d+: areturn/);
  assert.match(bytes,/boolean isOutOfStock\(\);[^]*?Field uses:I[^]*?Field maxUses:I/);
});
