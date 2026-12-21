'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const pins=require('../../../mod-audit/manifest.json');
const {archive}=require('../../audit-lib.cjs');
const {modsDir}=require('../../loot-valuation/sources.cjs');
const {forgeDefault}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const file=path.join(__dirname,'routes.json');
function chain(source,...tokens){
  let p=0;
  for(const token of tokens){
    const n=source.indexOf(token,p);assert(n>=0,token);p=n+token.length;
  }
}
function audit(){
  const handlers=[],screens=[],paths=[];
  for(const pin of pins){
    const input=path.join(modsDir(),pin.file),jar=archive(input);
    assert.equal(jar.sha256,pin.sha256.toLowerCase(),pin.file);
    if(/^(architectury-|kubejs-|ImmersiveEngineering-|EnigmaticLegacy-)/i.test(pin.file))paths.push(input);
    for(const name of jar.names.filter(s=>s.endsWith('.class'))){
      const raw=jar.read(name).toString('latin1'),id=name.slice(0,-6).replaceAll('/','.');
      if(raw.includes('net/minecraftforge/event/entity/player/PlayerContainerEvent$Open'))handlers.push(id);
      if(raw.includes('net/minecraftforge/network/NetworkHooks')&&raw.includes('openScreen'))screens.push(id);
    }
  }
  const forge=process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg');
  assert.equal(archive(forge).sha256,'957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f');
  const types=['net.minecraftforge.network.NetworkHooks','net.minecraftforge.items.SlotItemHandler',
    'net.minecraftforge.items.wrapper.InvWrapper','dev.architectury.event.forge.EventHandlerImplCommon',
    'dev.latvian.mods.kubejs.player.KubeJSPlayerEventHandler','dev.latvian.mods.kubejs.player.InventoryEventJS',
    'dev.latvian.mods.kubejs.core.PlayerKJS','dev.latvian.mods.kubejs.item.ItemHandlerUtils',
    'dev.latvian.mods.kubejs.core.MinecraftEnvironmentKJS','dev.latvian.mods.kubejs.util.ScheduledEvents$ScheduledEvent',
    'blusunrize.immersiveengineering.common.blocks.IEEntityBlock',
    'com.aizistral.enigmaticlegacy.packets.server.PacketEnderRingKey'];
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-p','-c','-classpath',[forge,...paths].join(path.delimiter),...types],{encoding:'utf8',maxBuffer:6e6});
  const classes=dump.split(/Compiled from "[^"]+\.java"/).slice(1);
  assert.equal(classes.length,types.length);
  const [hooks,slot,inv,arch,player,event,api,give,scheduler,task,ie,ring]=classes;
  assert.equal(hooks.match(/public static void openScreen\(/g).length,3);
  chain(hooks,'java.util.function.Consumer<net.minecraft.network.FriendlyByteBuf>','MenuProvider.m_7208_',
    'ServerPlayer.f_36096_','PlayerContainerEvent$Open','IEventBus.post');
  chain(slot,'getItemHandler()','Field itemHandler:');
  chain(inv,'getInv()','Field inv:');
  chain(arch,'PlayerContainerEvent$Open);','PlayerEvent.OPEN_MENU','PlayerContainerEvent$Open.getEntity',
    'PlayerContainerEvent$Open.getContainer','PlayerEvent$OpenMenu.open');
  chain(player,'void inventoryOpened(','PlayerEvents.INVENTORY_OPENED','InventoryEventJS','EventHandler.post','ChestMenu','PlayerEvents.CHEST_OPENED');
  chain(event,'getEntity()','getInventoryContainer()');
  chain(api,' kjs$give(','ItemHandlerUtils.giveItemToPlayer',' kjs$giveInHand(','ItemHandlerUtils.giveItemToPlayer');
  chain(give,'giveItemToPlayer(','PlayerMainInvWrapper','kjs$insertItem','insertItemStacked');
  chain(scheduler,'kjs$scheduleInTicks(','TickDuration','ScheduledEvents.schedule');
  chain(task,'boolean tick()','Field callback:','ScheduledEvents$Callback.onCallback','Field repeating:');
  chain(ie,'net/minecraft/world/MenuProvider','NetworkHooks.openScreen');
  chain(ring,'container.enderchest','ServerPlayer.f_36096_','PlayerContainerEvent$Open','IEventBus.post');
  assert(!ring.includes('NetworkHooks.openScreen'));
  const modDir=path.resolve(__dirname,'../../../integration/modules');
  const modules=fs.readdirSync(modDir,{recursive:true}).filter(n=>/\.(?:json|[cm]?js)$/.test(n)).sort();
  assert(modules.length>0);
  const matching=modules.filter(n=>/PlayerEvents\.(inventoryOpened|chestOpened)|OpeningRewards|scheduleInTicks\s*\(/.test(
    fs.readFileSync(path.join(modDir,n),'utf8'))).map(n=>n.replaceAll('\\','/'));
  return {schema:1,archives:pins.length,classes:types,openEventReferences:handlers.sort(),forgeScreenCandidates:screens.sort(),
    checkedModuleFiles:modules.length,moduleMatches:matching,
    note:'Class constants and selected bytecode paths only. No inference of live grants, script access or item ownership.'};
}
if(require.main===module){
  const result=audit();
  if(process.argv.includes('--write'))fs.writeFileSync(file,JSON.stringify(result,null,2)+'\n');
  else assert.deepEqual(result,require(file));
  console.log(result.archives,result.openEventReferences.length,result.forgeScreenCandidates.length,result.checkedModuleFiles,result.moduleMatches);
}
module.exports={audit,file};
