'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {execFileSync}=require('node:child_process');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
function ordered(text,...parts){
  let cursor=0;
  for(const part of parts){
    const at=text.indexOf(part,cursor);
    assert(at>=0,'missing or out of order: '+part);
    cursor=at+part.length;
  }
}

test('0.55 leaves all 0.54 processing, rewards and registrations intact and can be removed',()=>{
  const prior=release(54), current=release(55);
  assert.deepEqual(release(55,{field_journey:false}).files,prior.files);
  const {modules,version}=require('../../outputs/联动试用版-v0.54.0/模块清单.json');
  const rebuilt=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.54.0/文件清单.json').files;
  assert.equal(rebuilt.files.size,files.length);
  for(const row of files)assert.equal(createHash('sha256').update(rebuilt.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.equal(current.files.size,prior.files.size+1);
  assert.deepEqual(current.recipes,prior.recipes);
  assert.deepEqual(current.items,prior.items);
  for(const [id,entry] of prior.files)if(!id.endsWith('.js'))assert.deepEqual(current.files.get(id),entry,id);
  assert.equal(current.book.pages.length,99);
  assert(current.files.get('kubejs/server_scripts/expedition_guide.js').content.includes('expeditionGuideV0290'));
});
test('disable packing lists, teams, materials or JEI without dangling journey prompts',()=>{
  const switches=['field_departure','field_logistics','field_rations','field_finds','jei_information'];
  for(let mask=0;mask<32;mask++){
    const flags=Object.fromEntries(switches.map((name,i)=>[name,!!(mask&(1<<i))]));
    const built=release(55,flags);
    assert.equal(built.book.pages.some(p=>p.includes('记行程和补货')),flags.field_departure);
    assert.equal(built.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('远征补给'),flags.field_departure);
    for(const id of ['minecraft:barrel','minecraft:ender_chest'])
      assert.equal(built.jeiInfo.has(id),flags.field_departure && flags.jei_information);
  }
});
test('Forge finish receives the pre-use copy and a result, open follows menu assignment, death preserves the player ledger',()=>{
  const version='1.20.1-47.4.10_mapped_official_1.20.1';
  const base=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const file=path.join(base,'caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge',version,'forge-'+version+'.jar');
  const command=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap';
  const bytes=execFileSync(command,['-classpath',file,'-p','-c','net.minecraft.server.level.ServerPlayer',
    'net.minecraft.util.thread.BlockableEventLoop','net.minecraft.world.entity.LivingEntity','net.minecraft.world.item.ItemStack','net.minecraft.world.inventory.ChestMenu',
    'net.minecraft.world.level.block.EnderChestBlock'],{encoding:'utf8',maxBuffer:8*1024*1024});
  const body=signature=>{
    const i=bytes.lastIndexOf(signature);
    assert(i>=0,signature);
    return bytes.slice(i).split(/\r?\n\r?\n/)[0];
  };
  ordered(body('protected void completeUsingItem();'),'ItemStack.copy:','ItemStack.finishUsingItem:','ForgeEventFactory.onItemUseFinish:','setItemInHand:','stopUsingItem:');
  ordered(body('public void tell(R);'),'pendingRunnables:','java/util/Queue.add:','LockSupport.unpark:');
  assert.match(body('public java.util.OptionalInt openMenu('),/putfield[^\n]*Field containerMenu:[\s\S]*PlayerContainerEvent\$Open\."<init>"[\s\S]*IEventBus.post:/);
  ordered(body('public void restoreFrom('),'getPersistentData:','String PlayerPersisted','String PlayerPersisted','CompoundTag.put:');
  ordered(bytes,'PlayerEnderChestContainer.setActiveChest:','Player.openMenu:');
  assert.equal((bytes.match(/new\s+#[0-9]+\s+\/\/ class net\/minecraft\/world\/inventory\/Slot\r?\n/g)||[]).length,3);
  ordered(bytes,'serializeCaps:','CompoundTag.isEmpty:','String ForgeCaps');
});
test('successful uses only, no tracking task, and a return cannot grant supplies or expose a teammate',()=>{
  const log=src('JourneyLog'),desk=src('JourneyDesk');
  ordered(src('FieldSurvey'),'if(spend){','stack.shrink(1)','JourneyLog.powder(p,powder)','getCooldowns().addCooldown');
  ordered(log,'LivingEntityUseItemEvent.Finish','!ledger.contains(LIVE)','e.getResultStack()','before.getCount()==left+1','Use.MEAL','DepartureBag.drink','Use.POTION');
  ordered(log,'live.mode()!=mode','live.use(use)','ledger.put(LIVE,next.write())');
  ordered(desk,'j.available(s.id(),bag.raw(s.id())','FindShelf.supply','Departure.grind(sources,0)');
  for(const s of [desk,log,src('JourneyBook')])
    assert.doesNotMatch(s,/PlayerTickEvent|ServerTickEvent|giveItem|addItem\(|getAllPlayers|\.shrink\(|\.grow\(|setItem\(/);
  assert.doesNotMatch(src('JourneyBook'),/ItemStack|BlockPos|ServerLevel|ServerPlayer|SupplyTeams/);
});
test('only physical approved menus can consume a request, update after success, and reset on lifecycle events',()=>{
  const s=src('SupplyRefill');
  for(const name of ['JourneyLog','SupplyRefill','TripCrew']){
    assert(src(name).includes('public final class '+name+' {'));
    assert(src('Exchange').includes('EVENT_BUS.register('+name+'.class)'));
  }
  ordered(s,'RightClickBlock','MAIN_HAND','Event.Result.DENY','hasChunkAt(pos)','getBlockEntity(pos)','!named(barrel)','"LootTable"','new RefillRequests.Click');
  ordered(s,'p.containerMenu!=menu','menu.stillValid(p)','inv!=barrel','inv!=p.getEnderChestInventory()','isActiveChest','slot.getClass()!=Slot.class','slot.getContainerSlot()!=expected');
  ordered(s,'PlayerContainerEvent.Open','requests.opened','requests.claim','!valid(p,menu,pos)','new DepartureBag','RefillPlan.build','!valid(p,menu,pos)','live.refill(plan.withdrawals())','plan.apply','Outcome.APPLIED && receipt!=null','data.put(JourneyBook.LIVE','menu.broadcastChanges()');
  for(const key of ['PlayerLoggedOutEvent','PlayerRespawnEvent','PlayerChangedDimensionEvent','LivingDeathEvent','ForgeCaps','slot.mayPickup','slot.mayPlace','slot.set(result)'])
    assert(s.includes(key),key);
  assert.equal(src('Exchange').split('SupplyRefill.reset();').length,3);
  assert.doesNotMatch(s,/getCapability|loadChunk|setChunkForced|drop\(|ServerTickEvent|PlayerTickEvent|SupplyTeams/);
});
