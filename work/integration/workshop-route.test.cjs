'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {execFileSync}=require('node:child_process');
const {assemble}=require('./build.cjs'),config=require('./config.json'),{plain}=require('./guide.cjs');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const built=assemble();
const read=name=>JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/'+name+'.json').content);
test('the existing workshop page covers inspection and advertises live pricing only when available',()=>{
  const page=b=>b.book.pages.map(plain).find(p=>p.startsWith('成熟工坊\n'));
  const off=id=>assemble({...config,modules:{...config.modules,[id]:false}});
  assert.match(page(built),/\/mozu path mid 查工位、问价。/);
  assert.match(page(off('field_start')),/\/mozu path mid 比路线。/);
  assert.match(page(off('quiet_progress')),/\/mozu path mid 查工位、问价。/);
  assert.match(page(off('field_market')),/\/mozu path mid 查工位。\n/);
  assert(!page(off('field_path')).includes('/mozu path mid'));
  const lines=page(built).split('\n').reduce((n,v)=>n+Math.max(1,Math.ceil([...v].reduce((s,c)=>s+(c.charCodeAt(0)<128?6:10),0)/110)),0);
  assert(lines<=14,page(built));
});
test('all workshop purchases match the actual two-input pocket catalogs',()=>{
  const orders=[...read('careers').orders,...read('farm').orders];
  for(const [job,level,cost,extra,input,output,count,uses,xp] of [
    ['engineer',5,7,3,'create:brass_casing','mechanical_crafter',9,2,15],
    ['machinist',3,3,5,'minecraft:iron_ingot','mechanical_mixer',1,2,10],
    ['electrician',1,2,2,'minecraft:quartz','polished_rose_quartz',2,5,3],
    ['machinist',2,1,4,'minecraft:apple','honeyed_apple',2,2,4],
    ['outfitter',2,1,8,'minecraft:sweet_berries','chocolate_glazed_berries',2,2,4]]){
    const result='create:'+output;
    assert.deepEqual(orders.filter(o=>o.job===job&&o.result.item===result&&o.input.item===input),
      [{job,level,emeralds:cost,input:{item:input,count:extra},result:{item:result,count},uses,xp}]);
  }
  assert.match(java('CareerOrders'),/new MerchantOffer\(new ItemStack\(Items.EMERALD,order.emeralds\(\)\),ingredient,product,\s*order.uses\(\),order.xp\(\),0.05F/);
});
test('native machinist possibilities are pinned to IE 183 and separate from added pocket offers',()=>{
  const file=path.join(process.env.MOZU_MODS_DIR,'ImmersiveEngineering-1.20.1-10.2.0-183.jar');
  assert.equal(crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex'),
    '061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa');
  const name='blusunrize.immersiveengineering.common.world.Villages$';
  const code=execFileSync('javap',['-c','-p','-classpath',file,name+'Events',name+'TradeListing'],{encoding:'utf8'});
  assert.match(code,/708:.*MACHINIST[\s\S]+?808: iconst_1[\s\S]+?821:.*ONE_ITEM_FOR_EMERALDS[\s\S]+?824:.*String components[\s\S]+?826:.*getTypedBlueprint[\s\S]+?833: bipush\s+6\s+835: bipush\s+16[\s\S]+?840: iconst_3\s+841: iconst_5[\s\S]+?845:.*float 0\.2f[\s\S]+?847:.*setMultiplier/);
  assert.match(code,/906: iconst_2[\s\S]+?919:.*ONE_ITEM_FOR_EMERALDS[\s\S]+?922:.*COMPONENT_STEEL[\s\S]+?929: iconst_1\s+930: iconst_3[\s\S]+?934: bipush\s+12\s+936: iconst_5[\s\S]+?940:.*List.add/);
  assert.match(code,/float 0\.05f\s+7: putfield.*priceMultiplier/);
  assert.match(java('MidSupply'),/STEEL_ID,"",2,1,3,12\)[\s\S]*PRINT,"",1,6,16,3\)/);
});
test('live quotes check the current menu after discounts and cannot write trades, cargo or progress',()=>{
  const counter=java('MidCounter');
  assert.match(java('WorkshopPrices'),/menu\.getOffers\(\)!=v\.getOffers\(\)[\s\S]*limited\|=apply[\s\S]*MidCounter\.opened/);
  assert.match(counter,/p\.containerMenu!=menu[\s\S]*requests\.take[\s\S]*MidDesk\.pending[\s\S]*MidProbe\.read\(p,good\.way==Way\.TRIP,false\)[\s\S]*row\.isOutOfStock[\s\S]*row\.getCostA\(\)\.getCount/);
  assert.match(counter,/row\.getClass\(\)!=MerchantOffer\.class[\s\S]*terms\.accepts[\s\S]*if\(found!=null/);
  assert.match(java('MarketDesk'),/MidCounter\.reset\(\)[\s\S]*MidCounter\.leave\(p\)[\s\S]*MidCounter\.leave\(previous\)/);
  assert.match(java('MidProbe'),/local\?WorkScan\.inspect\(p,true\):new WorkFloor/);
  const all=['MidView','MidWorkshop','MidCounter','MidSupply','MidDesk','MidProbe'].map(java).join('\n');
  assert.doesNotMatch(all,/\.getChunk\(|\.award\(|\.increaseUses\(|\.setItem\(|\.shrink\(|\.grow\(|\.openMenu\(|RUN_COMMAND|PlayerTickEvent|\.getCapability\(/);
});
