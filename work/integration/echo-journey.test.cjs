'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process');
const {archive}=require('../l13/audit-lib.cjs');
const root=path.join(__dirname,'exchange/src/main');
const read=p=>fs.readFileSync(path.join(root,p),'utf8');
const src=id=>read('java/dev/expedition/exchange/'+id+'.java');
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
const version='1.20.1-47.4.10_mapped_official_1.20.1';
const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',version,'forge-'+version+'.jar');
const code=cp.execFileSync('javap',['-p','-c','-classpath',mapped,'net.minecraft.server.level.ServerPlayer',
  'net.minecraft.server.level.ServerChunkCache','net.minecraft.server.level.DistanceManager',
  'net.minecraft.world.entity.Entity','net.minecraft.world.level.chunk.ChunkAccess'],{encoding:'utf8',maxBuffer:5e6});
function method(type,name){
  const block=code.split('Compiled from "'+type+'.java"')[1];
  assert(block,type);
  const start=block.indexOf(name);
  assert(start>=0,name);
  return block.slice(start).split(/\r?\n\r?\n/)[0];
}
test('real Forge transfer can be vetoed before removal and raises the dimension event after placement',()=>{
  const move=method('ServerPlayer','void teleportTo(net.minecraft.server.level.ServerLevel');
  assert.match(move,/ForgeHooks.onTravelToDimension:[^\n]*\r?\n\s*\d+: ifeq\s+(\d+)[\s\S]*removePlayerImmediately:[\s\S]*addDuringCommandTeleport:[\s\S]*firePlayerChangedDimensionEvent:[^\n]*\r?\n\s*\1: return/);
  assert.match(method('Entity','saveWithoutId(net.minecraft.nbt.CompoundTag'),/String ForgeData/);
  assert.match(method('Entity','void load(net.minecraft.nbt.CompoundTag'),/String ForgeData/);
});
test('non-forcing Forge region ticket, ticking tracker and height contract are pinned',()=>{
  const add='void addRegionTicket(net.minecraft.server.level.TicketType<T>, net.minecraft.world.level.ChunkPos, int, T';
  assert.match(method('ServerChunkCache',add+')'),/iconst_0[\s\S]*addRegionTicket:/);
  assert.match(method('DistanceManager',add+', boolean)'),/FullChunkStatus.FULL[\s\S]*isub[\s\S]*TickingTracker.addTicket:/);
  assert.match(method('ChunkAccess','int getHeight(net.minecraft.world.level.levelgen.Heightmap$Types'),/getFirstAvailable:[\s\S]*iconst_1[\s\S]*isub/);
});
test('pinned Dimensional Doors uses the expected Limbo ratio, floor and fluid',()=>{
  const dir=process.env.MOZU_MODS_DIR||process.env.MOZU_MODS;
  assert(dir,'Set MOZU_MODS_DIR to the locked mods folder');
  const jar=archive(path.join(dir,'dimdoors-5.4.4-1.20.1-forge.jar'));
  assert.equal(jar.sha256,'ee8193a36d07827e52d540a81d07460e3b47a0bda6366adef1873d9b02a83b52');
  const json=f=>JSON.parse(jar.read('data/dimdoors/'+f+'/limbo.json'));
  assert.equal(json('dimension').generator.settings,'dimdoors:limbo');
  const type=json('dimension_type'),noise=json('worldgen/noise_settings');
  assert.deepEqual([type.coordinate_scale,type.min_y,type.height,noise.sea_level],[4,0,256,18]);
  assert.equal(noise.default_block.Name,'dimdoors:unravelled_fabric');
  assert.equal(noise.default_fluid.Name,'dimdoors:eternal_fluid');
  assert.equal(noise.surface_rule.sequence.at(-1).result_state.Name,noise.default_block.Name);
});
test('a single checked move and its cancellation preserve the correct personal anchor',()=>{
  const t=src('EchoTransfer'),j=src('EchoJourney');
  assert.equal((t.match(/\.teleportTo\(/g)||[]).length,1);
  assert.match(t,/trip\.store\(root\)[\s\S]*player\.teleportTo[\s\S]*finally[\s\S]*player\.serverLevel\(\)!=to\)trip\.release\(root\)/);
  assert.match(t,/player\.serverLevel\(\)==from\)return Result.BLOCKED[\s\S]*!trip.release\(root\)[\s\S]*!landed[\s\S]*EchoThread.finish\(book,LimboTrial.pastVictory\(player\)\)/);
  for(const key of ['LightCourt.survival','!LimboTrial.member','!LimboField.occupied','feet.equals','isShiftKeyDown()',
    'from.dimension()==Level.END','LimboField.shore()','WorldChapter.Mark.END','back.equals(EchoThread.read','empty(p)',
    'addRegionTicket','removeRegionTicket','areEntitiesLoaded','isPositionEntityTicking','TIMEOUT','EchoSite.free'])assert(t.includes(key),key);
  assert.match(j,/moving.add\(id\)[\s\S]*t.step\(\)[\s\S]*finally[\s\S]*moving.remove\(id\)[\s\S]*t.close\(\)/);
  for(const key of ['PlayerChangedDimensionEvent','PlayerLoggedInEvent','PlayerRespawnEvent','PlayerLoggedOutEvent',
    'ServerStoppingEvent','queued.size()>=CAP','queued.get(id)!=t','!moving.contains','!p.level().dimension().equals(LimboField.DIM)'])assert(j.includes(key),key);
  assert.doesNotMatch(t+j+src('EchoSite'),/\.getChunk\(|forceChunk|setChunkForced|\.join\(|getChunkAt\(|\.getBlockEntity\(|\.setBlock|\.destroyBlock|addFreshEntity|\.shrink\(|setItemInHand|createPortal/);
});
test('unshared rehearsal, no auto-enrollment and an actual conclusion for returning winners',()=>{
  const j=src('EchoJourney'),s=src('EchoStory');
  assert.match(src('Exchange'),/register\(new EchoJourney\(\)\)/);
  assert.match(src('WorldEvents'),/SLOW_FALLING,EchoStory.slowFall\(p\)/);
  assert.match(src('LimboTrial'),/if\(win\(Exchange\.ledger[\s\S]*WorldEvents.victory[\s\S]*EchoStory.won\(p\)/);
  assert.match(j,/held\(p\)[\s\S]*LimboField\.marks\(p\)>0[\s\S]*rehearse\(p,drill\)/);
  assert.match(s,/drill.step\(pos\)[\s\S]*learn\(book,LimboField.marks\(p\)\)/);
  assert.doesNotMatch(s+j,/join confirm|\.join\(|\.deliver\(|LimboRecord\.win|\.victory\(|\.shrink\(|broadcastSystemMessage/);
  assert.match(src('AdventureDesk'),/EchoStory.detail\(p\)/);
  for(const locale of ['zh_cn','en_us'])assert(JSON.parse(read('resources/assets/expedition_exchange/lang/'+locale+'.json'))['item.expedition_exchange.weightless_echo.trail']);
});
test('every sign uses a private client projection and a block present in the real client',()=>{
  const client=archive(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(client.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const blocks=[...src('EchoCurtain').matchAll(/"([a-z_]+)"/g)].map(m=>m[1]);
  assert(blocks.length>=5);
  for(const block of blocks)assert(client.names.includes('assets/minecraft/blockstates/'+block+'.json'),block);
  assert.match(src('EchoJourney'),/final LightScene scene=new LightScene\(\)/);
  assert.match(src('LightScene'),/ClientboundRemoveEntitiesPacket/);
});
