'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process');
const {archive}=require('../l13/audit-lib.cjs');
const root=path.join(__dirname,'exchange/src/main');
const read=p=>fs.readFileSync(path.join(root,p),'utf8');
const src=id=>read('java/dev/expedition/exchange/'+id+'.java');
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
test('mapped Forge checks teleport and knockback cancellation before movement',()=>{
  const version='1.20.1-47.4.10_mapped_official_1.20.1';
  const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',version,'forge-'+version+'.jar');
  const code=cp.execFileSync('javap',['-p','-c','-classpath',mapped,'net.minecraft.world.entity.monster.EnderMan',
    'net.minecraft.world.entity.LivingEntity','net.minecraft.world.entity.player.Player'],{encoding:'utf8',maxBuffer:4e6});
  assert.match(code,/ForgeEventFactory.onEnderTeleport[\s\S]*EnderEntity.isCanceled[\s\S]*EnderEntity.getTargetX[\s\S]*randomTeleport/);
  assert.match(code,/ForgeHooks.onPlayerAttack:/);
  assert.match(code,/ForgeHooks.onLivingKnockBack[\s\S]*LivingKnockBackEvent.isCanceled/);
  assert.match(code,/ForgeHooks.onLivingDeath[\s\S]*putfield.*dead:Z[\s\S]*dropAllDeathLoot[\s\S]*ForgeHooks.onLivingDrops/);
});
test('marked target only, pulse exemption, interrupt and clear without persistent AI changes',()=>{
  const hunt=src('AfterglowHunt');
  assert.match(hunt,/mob.getTarget\(\)==target[\s\S]*LightCourt.survival\(target\)[\s\S]*WorldEvents.echo\(mob\)/);
  assert.match(hunt,/getTarget\(\) instanceof ServerPlayer p[\s\S]*active.values\(\).stream\(\).anyMatch\(c->c.target==p\)/);
  assert.match(hunt,/c.target==e.getEntity\(\) && c.pulse!=e.getSource\(\) && c.rhythm.pinned/);
  assert.match(hunt,/target\.hurt\(pulse,7\)[\s\S]*finally\{pulse=null;/);
  assert.match(hunt,/LivingKnockBackEvent[\s\S]*c.target==p && c.pulse!=null/);
  assert.match(hunt,/EntityTeleportEvent.EnderEntity[\s\S]*c.mob==mob && c.rhythm.pinned\(\)/);
  assert.match(hunt,/EntityLeaveLevelEvent[\s\S]*c.close\(\)[\s\S]*ServerStoppedEvent/);
  assert.doesNotMatch(hunt,/setNoAi|teleportTo|setTarget|setPersistenceRequired|setHealth|addFreshEntity/);
});
test('a dedicated three-dimensional relic without vanilla shard identity, old and new share one cooldown',()=>{
  const events=src('WorldEvents');
  assert.match(events,/WorldRules.take[\s\S]*new ItemStack\(EchoRelic.ITEM.get\(\)\)/);
  assert.doesNotMatch(events,/new ItemStack\(Items.ECHO_SHARD/);
  assert.match(events,/item.is\(EchoRelic.ITEM.get\(\)\)[\s\S]*item.is\(Items.ECHO_SHARD\) && WorldRules.relic[\s\S]*EchoRelic.convert/);
  assert.match(events,/Power.DRIFT\?EchoRelic.ITEM.get\(\):item.getItem[\s\S]*isOnCooldown\(key\)[\s\S]*addCooldown\(key,/);
  assert.match(src('EchoRelic'),/stacksTo\(1\)[\s\S]*held==p.getMainHandItem\(\)/);
  const model=JSON.parse(read('resources/assets/expedition_exchange/models/item/weightless_echo.json'));
  const client=archive(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(client.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  assert.equal(model.elements.length,16);
  for(const e of model.elements){
    assert(e.from.every((v,i)=>0<=v && v<e.to[i] && e.to[i]<=16));
    assert.equal(Object.keys(e.faces).length,6);
    for(const f of Object.values(e.faces))assert(model.textures[f.texture.slice(1)]);
  }
  for(const block of [...Object.values(model.textures),'minecraft:block/prismarine_bricks','minecraft:block/amethyst_block'])
    assert(client.names.includes('assets/minecraft/textures/'+block.slice(10)+'.png'),block);
  for(const locale of ['zh_cn','en_us']){
    const lang=JSON.parse(read('resources/assets/expedition_exchange/lang/'+locale+'.json'));
    for(const suffix of ['','.use','.brake','.delay'])assert(lang['item.expedition_exchange.weightless_echo'+suffix]);
  }
});
test('world gates, safe loaded corridors and private progression preserve terrain, routes and player ownership',()=>{
  const visits=src('RegionVisits'),site=src('RegionSite');
  assert.match(visits,/WorldEvents.get\(server\)/);
  assert.match(visits,/!LightCourt.survival\(owner\)[\s\S]*RegionSite.clear[\s\S]*walk.visit[\s\S]*book.settle/);
  assert.match(visits,/PlayerChangedDimensionEvent[\s\S]*PlayerRespawnEvent[\s\S]*PlayerLoggedOutEvent[\s\S]*ServerStoppedEvent/);
  assert.match(site,/LightSite.loaded[\s\S]*getNoiseBiome[\s\S]*isWithinBounds[\s\S]*isSource/);
  assert.doesNotMatch(visits+site+src('RegionScene'),/forceChunk|getChunkAt\(|getChunk\(|getBlockEntity|setBlock|destroyBlock|teleportTo|setDeltaMovement|addFreshEntity/);
  const gate=src('Exchange');
  for(const part of ['AfterglowHunt','RegionVisits'])assert(gate.includes('register(new '+part+'())'));
  assert(gate.includes('EchoRelic.register(modBus)'));
});
