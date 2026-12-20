'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const path=require('node:path'),fs=require('node:fs'),crypto=require('node:crypto');
const {archive}=require('../../audit-lib.cjs');
const {inspect}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const {scan}=require('./sources.cjs');
const sites=require('./sites.json');
const source=name=>fs.readFileSync(path.resolve(__dirname,'../../bridge/src/main/java/dev/expedition/bridge/content/wda/'+name+'.java'),'utf8')
  .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'').replace(/\s+/g,'');
const order=(body,...needles)=>{
  let i=0;
  for(const token of needles){
    const n=body.indexOf(token,i);
    assert(n>=0,token);
    i=n+token.length;
  }
};

test('recompute all 631 candidate templates, retain slot identity, exclude raw entity data',()=>{
  const result=scan();
  assert.deepEqual(result,sites);
  assert.equal(result.slots.length,60);
  assert.equal(new Set(result.slots.map(r=>r.item)).size,27);
  assert.equal(new Set(result.slots.map(r=>[r.template,r.index,r.origin].join('/'))).size,60);
  assert.equal(result.slots.filter(r=>r.entity==='minecraft:glow_item_frame').length,10);
  assert.equal(result.slots.filter(r=>r.entity==='minecraft:armor_stand').length,16);
  assert(!/uuid|Paper\.|Spigot|Bukkit/i.test(JSON.stringify(result)));
});
test('invisible frame, three priced slots on one stand and the actual glow frame gold block',()=>{
  const hoe=sites.slots.find(x=>x.item==='minecraft:netherite_hoe');
  assert(hoe.invisible);assert.equal(hoe.rotation,5);
  assert.deepEqual(sites.slots.filter(x=>x.template==='bathhouse_middle_3' && x.index===16)
    .map(x=>x.origin).sort(),['chest','head','legs']);
  assert(sites.slots.some(x=>x.item==='minecraft:gold_block' && x.entity==='minecraft:glow_item_frame'));
});
test('locked Forge class files confirm template admission, frame data update, armor slot write and success mark',()=>{
  const file=process.env.MOZU_FORGE_SRG_JAR||path.resolve(__dirname,'../../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-srg.jar');
  const forge=archive(file);
  const pins={
    'world/entity/decoration/ItemFrame':'c4862b316f4d1910c4b1364fb261cbacaf4ce2307dc91b364157fc29e9e5a579',
    'world/entity/decoration/ArmorStand':'1aaa86567031ebb146bdc9fece1d1d08cc85de99051c6c61acfd04cfc57aa308',
    'server/level/ServerLevel':'aeecf1ee8b33c9eb8a2a0c46a185464d1e02c3258e2e7cbfe96430fee3e06031',
    'world/level/levelgen/structure/templatesystem/StructureTemplate':'f5edb3e17b29c8f469cc3d3873eb9ada93a16cf61af7a258346ead28f27fc5a5'
  };
  for(const [key,hash] of Object.entries(pins))
    assert.equal(crypto.createHash('sha256').update(forge.read('net/minecraft/'+key+'.class')).digest('hex'),hash,key);
  const names=Object.keys(pins).map(k=>'net.minecraft.'+k.replaceAll('/','.'));
  const [frame,stand,level,template]=names;
  const api=inspect(file,names);
  assert(api.has(template,'ServerLevelAccessor.m_47205_:')>0);
  order(api.code(frame,'m_31789_').join('\n'),'ItemStack.m_255036_:','SynchedEntityData.m_135381_:','iload_2','ifeq');
  assert.equal(api.count(stand,'m_8061_','NonNullList.set:'),2);
  order(api.code(level,'m_8872_').join('\n'),'PersistentEntitySectionManager.m_157533_:','ifeq','Entity.onAddedToWorld:','iconst_1','ireturn');
});
test('both add routes hold managed template entities before admission and publish only after verification',()=>{
  const region=source('IslandPlacementRegion'), placement=source('DisplayPlacement'),capture=source('MaterialCapture');
  order(region,'!entityFilter.test(entity)','materials.defer(entity,afterAdded)','target.addFreshEntity(entity)','materials.accepted(entity)');
  order(region,'parts.stream().filter(entityFilter)','materials.defer(part,afterAdded)','target.addFreshEntity(part)','materials.accepted(part)');
  order(capture,'returnpolicy.settle()&&displays.defer(','if(!policy.settle())DisplayPlacement.observe(',
    'account.prepare(','displays.plan(','if(checks.isEmpty())returndisplays.step(world);');
  order(placement,'verify(pending,false);','replace(entity,decision);','verify(pending,true);',
    '!world.addFreshEntity(entity)','!entity.isAddedToWorld()','pending.after.accept(entity);','verify(pending,true);','it.remove()');
  assert(placement.includes('.setItem(replacement,false)'));
  assert(placement.includes('if(replacement.isEmpty()&&frame.isInvisible())frame.setInvisible(false);'));
  assert.equal(placement.split('.setInvisible(').length,2);
  assert(!/\.discard\(|\.getEntity\(|\.setRotation\(|\.setDropChance\(|\.spawnAtLocation\(/.test(placement));
  assert(!/ServerLevel|\.setItem\(|\.addFreshEntity\(/.test(source('MaterialReceipt')));
});
test('every replacement has an original vanilla item model, no added resource pack',()=>{
  const file=process.env.MOZU_MC_JAR||path.resolve(__dirname,'../../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar');
  const mc=archive(file);
  assert.equal(mc.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const choices=[...source('DisplayRewards').matchAll(/(?:frame|register)\([^;]*?,[123],"([a-z_]+)"\);/g)].map(x=>x[1]);
  assert(choices.length>=15);
  for(const item of new Set(choices))mc.read('assets/minecraft/models/item/'+item+'.json');
});
test('packaged SRG bridge calls the reviewed frame, armor, Forge and server methods',()=>{
  const jar=path.resolve(__dirname,'../../bridge/build/libs/expedition-dimdoors-bridge-0.3.0-dev.jar');
  const names=['DisplayPlacement','IslandPlacementRegion'].map(c=>'dev.expedition.bridge.content.wda.'+c);
  const bridge=inspect(jar,names);
  const replace=bridge.code(names[0],'replace').join('\n');
  assert(replace.includes('ItemFrame.m_31789_:(Lnet/minecraft/world/item/ItemStack;Z)V'));
  assert(replace.includes('ArmorStand.m_8061_:(Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/item/ItemStack;)V'));
  assert(bridge.has(names[1],'MaterialCapture.defer:')>=2);
  order(bridge.code(names[0],'step').join('\n'),'Method replace:', 'ServerLevel.m_7967_:', 'Entity.isAddedToWorld:');
});
