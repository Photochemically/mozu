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
const current=release(73),previous=release(72);
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
jars.minecraft=locked(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'),
  '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const forge=locked(path.join(cache,'maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1');

const fs=require('node:fs'),{createHash}=require('node:crypto'),{execFileSync}=require('node:child_process');
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const selected=Object.entries(current.recipes).filter(([key])=>key.startsWith('atlas_'));
const row=id=>current.recipes['atlas_'+id];
test('atlas switches are independent and preserve 0.72 recipes, guide and registrations',()=>{
  assert.equal(selected.length,4);
  assert.equal(current.files.size,previous.files.size+5);
  assert.equal(current.jeiInfo.size,previous.jeiInfo.size+6);
  for(const key of ['items','materials','book'])assert.deepEqual(current[key],previous[key]);
  for(const [id,r] of Object.entries(previous.recipes))assert.deepEqual(current.recipes[id],r,id);
  const policy='kubejs/data/expedition/expedition_exchange/atlas.json';
  assert.deepEqual(JSON.parse(current.files.get(policy).content),{schema:1,atlas:[{points:8}]});
  const industrial=release(73,{field_atlas:false}),field=release(73,{chart_press:false});
  assert(!industrial.files.has(policy));assert(!industrial.jeiInfo.has('minecraft:ink_sac'));
  assert.deepEqual(industrial.recipes,current.recipes);
  assert.deepEqual(field.files.get(policy),current.files.get(policy));
  assert.deepEqual(field.recipes,previous.recipes);
  const off=release(73,{chart_press:false,field_atlas:false});
  assert.deepEqual(off.files,previous.files);
  assert.deepEqual(off.modules,previous.modules);
  const old=require('./build.cjs').assemble({version:'0.72.0',guideVersion:'0.29.0',
    modules:Object.fromEntries(previous.modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.72.0/文件清单.json').files;
  assert.equal(old.files.size,files.length);
  for(const f of files)assert.equal(createHash('sha256').update(old.files.get(f.path).content).digest('hex'),f.sha256,f.path);
});
test('only real inputs at vanilla cost, no filled map or manuscript fed to a press',()=>{
  function same(key,items,out){
    const r=row(key);
    assert.deepEqual(r,{
      type:key==='frame'?'create:deploying':'create:compacting',
      ingredients:items.map(({item})=>({type:'forge:nbt',item})),
      results:[{item:out.item,count:1}],
      conditions:['create','silentgear'].map(modid=>({type:'forge:mod_loaded',modid}))
    });
    assert.equal(out.count??1,1);
  }
  const map=read('minecraft','map');
  assert.deepEqual(map.pattern,['###','#X#','###']);
  assert.deepEqual(map.key,{'#':{item:'minecraft:paper'},X:{item:'minecraft:compass'}});
  same('map',[...Array(8).fill(map.key['#']),map.key.X],map.result);
  const book=read('minecraft','writable_book');
  assert.deepEqual(book.ingredients.map(i=>i.item),['minecraft:book','minecraft:ink_sac','minecraft:feather']);
  same('quill',book.ingredients,book.result);
  const native=JSON.parse(jars.silentgear.read('data/minecraft/recipes/feather.json'));
  assert.deepEqual(native,{type:'minecraft:crafting_shapeless',ingredients:[{item:'silentgear:fluffy_feather'}],result:book.ingredients[2]});
  same('plume',[...book.ingredients.slice(0,2),...native.ingredients],book.result);
  const frame=read('minecraft','glow_item_frame');
  same('frame',frame.ingredients,frame.result);
  const haunting=read('create','haunting/glow_ink_sac');
  assert.equal(haunting.ingredients[0].item,'minecraft:ink_sac');
  assert.equal(haunting.results.length,1);
  assert.equal(haunting.results[0].item,'minecraft:glow_ink_sac');
  assert.equal(haunting.results[0].count??1,1);
  const ie=read('immersiveengineering','crafting/survey_tools');
  assert.equal(ie.baseRecipe.key.c.item,book.result.item);
  assert.equal(ie.baseRecipe.result.item,'immersiveengineering:survey_tools');
  for(const [id,m] of current.jeiInfo)if(['field_atlas','chart_press'].includes(m.module)){
    const [ns,item]=id.split(':');
    assert(jars[ns].names.includes('assets/'+ns+'/models/item/'+item+'.json'),id);
  }
});
test('press charges do not admit competing subsets from locked workbenches, the pack or machine recipes',()=>{
  require('./basin-conflicts.cjs').checkBatches(jars,forge,current,selected);
});

test('real IE tool records, Forge trade ordering, strict stack checks, book generations and map accessors',()=>{
  const v='1.20.1-47.4.10_mapped_official_1.20.1';
  const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
  assert(fs.existsSync(mapped));
  const ie=path.join(process.env.MOZU_MODS_DIR,'ImmersiveEngineering-1.20.1-10.2.0-183.jar');
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-classpath',[mapped,ie].join(path.delimiter),'-c','-p',
    'blusunrize.immersiveengineering.common.items.SurveyToolsItem',
    'net.minecraft.world.inventory.MerchantResultSlot','net.minecraft.world.entity.npc.AbstractVillager',
    'net.minecraft.world.entity.npc.VillagerTrades','net.minecraft.world.item.MapItem',
    'net.minecraft.world.item.crafting.BookCloningRecipe','net.minecraftforge.common.crafting.StrictNBTIngredient',
    'net.minecraft.world.inventory.CartographyTableMenu','net.minecraft.world.item.crafting.MapCloningRecipe'
    ],{encoding:'utf8',maxBuffer:4000000});
  const classes=dump.split('Compiled from "');
  function check(name,...tags){
    const c=classes.find(s=>s.startsWith(name+'.java"'));
    assert(c,name);
    let at=-1;
    for(const text of tags){
      at=c.indexOf(text,at+1);
      assert(at>=0,name+' missing or out of order: '+text);
    }
  }
  check('SurveyToolsItem','// String x','BlockPos.m_123341_','// String z','BlockPos.m_123343_',
    '// String hint','// String veinData','// String dimension','// String data');
  check('MerchantResultSlot','MerchantOffer.take:','Merchant.notifyTrade:');
  check('AbstractVillager','void notifyTrade(','MerchantOffer.increaseUses:','TradeWithVillagerEvent');
  check('VillagerTrades','VillagerProfession.LIBRARIAN:','Items.PAPER:','Items.INK_SAC:','Items.WRITABLE_BOOK:',
    'VillagerProfession.CARTOGRAPHER:','Items.PAPER:','Items.MAP:','Items.COMPASS:');
  check('MapItem','getSavedData(java.lang.Integer','Level.getMapData:');
  check('BookCloningRecipe','WrittenBookItem.getGeneration:','iconst_2','if_icmpge','WrittenBookItem.getGeneration:','iadd');
  check('CartographyTableMenu','Items.PAPER:','MapItemSavedData.locked','MapItemSavedData.scale','Items.GLASS_PANE:',
    'MapItemSavedData.locked','Items.MAP:','ItemStack.copyWithCount:');
  check('MapCloningRecipe','Items.FILLED_MAP:','Items.MAP:','ItemStack.copyWithCount:');
  check('StrictNBTIngredient','ItemStack.areShareTagsEqual:');
});
test('manual opt in, limited write path, real offer identity, payload privacy and lifecycle invalidation',()=>{
  const read=java('FieldAtlas'),desk=java('AtlasDesk'),trades=java('AtlasTrades');
  assert.match(java('TradeReceipt'),/v\.getTradingPlayer\(\)!=player[^]*menu\.getOffers\(\)!=v\.getOffers\(\)[^]*contains\(offer\)[^]*AtlasTrades.learnedFrom/);
  assert.match(java('WorkshopPrices'),/pending.take[^]*menu\.getOffers\(\)!=v\.getOffers\(\)[^]*AtlasTrades.opened/);
  assert.match(trades,/getCostA\(\)[^]*getCostB\(\)[^]*getMaxUses\(\)-offer.getUses\(\)/);
  assert.doesNotMatch(trades,/setSpecialPrice|addToSpecialPrice|increaseUses|overrideOffers|\.setUses\(/);
  assert.match(desk,/pending\.claim[^]*!unused\(book\)[^]*before.equals\(draft[^]*copy.setTag\(before.manuscript\(\)\)[^]*setItemInHand\(InteractionHand.OFF_HAND,copy\)/);
  assert.match(desk,/Items\.WRITABLE_BOOK[^]*getCount\(\)==1[^]*blank\(stack.getTag\(\)\)[^]*ForgeCaps/);
  assert.equal((desk.match(/setItemInHand/g)||[]).length,1);
  assert.match(desk,/isExplorationMap\(\)[^]*dimension\.equals[^]*sheet\.contains/);
  assert.match(java('SupplyRefill'),/AtlasDesk.pending.reset[^]*AtlasDesk.pending.forget/);
  assert.match(java('StationSurvey'),/purpose\(\).atlas\(\)[^]*AtlasCraft.routes[^]*AtlasCraft.plan/);
  assert.doesNotMatch(read+desk,/getVeinData\(|getOrCreateTag\(|getString\("hint"\)|group\.getInt|\.getChunk\(|\.addFreshEntity\(|\.giveExperience|\.getOrCreateMap|\.getFreeMapId|\.setDirty\(|\.performCommand\(/);
});
