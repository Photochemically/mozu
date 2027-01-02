'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process');
const {archive}=require('../l13/audit-lib.cjs');
const root=path.join(__dirname,'exchange/src/main');
const read=p=>fs.readFileSync(path.join(root,p),'utf8');
const src=id=>read('java/dev/expedition/exchange/'+id+'.java');
const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');

test('the pinned server exposes loaded starts and already assembled block entities without a generator request',()=>{
  const v='1.20.1-47.4.10_mapped_official_1.20.1';
  const mapped=path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar');
  const code=cp.execFileSync('javap',['-p','-c','-classpath',mapped,
    'net.minecraft.world.level.chunk.LevelChunk','net.minecraft.world.level.chunk.ChunkAccess',
    'net.minecraft.world.level.levelgen.structure.StructureStart','net.minecraft.server.level.ServerChunkCache'],
    {encoding:'utf8',maxBuffer:4e6});
  const body=method=>{
    const start=code.indexOf(method);
    assert(start>=0,method);
    return code.slice(start).split(/\r?\n\r?\n/)[0];
  };
  assert.match(body(' getBlockEntities();'),/Field blockEntities:Ljava\/util\/Map;[\s\S]*areturn/);
  assert.match(body(' getStartForStructure('),/Field structureStarts[\s\S]*Map.get:/);
  const start=code.split('Compiled from "StructureStart.java"')[1];
  assert.match(start,/public boolean isValid\(\);[\s\S]*PiecesContainer.isEmpty:/);
  const now=body(' getChunkNow(int, int);');
  assert.match(now,/Thread.currentThread[\s\S]*Field mainThread[\s\S]*aconst_null/);
  assert.doesNotMatch(now,/Method getChunk:|\.join:|getChunkFuture/);
});

test('only live gates and proper End city starts can answer a stem',()=>{
  const c=src('ChorusSignal');
  assert.match(c,/getChunkNow\(x,z\)[\s\S]*if\(chunk==null\)return;[\s\S]*getStartForStructure\(endCity\)[\s\S]*start\.isValid\(\)[\s\S]*start\.getStructure\(\)==endCity/);
  assert.match(c,/getBlockEntities\(\)\.values\(\)[\s\S]*MAX_TILES[\s\S]*instanceof TheEndGatewayBlockEntity[\s\S]*!be\.isRemoved\(\)[\s\S]*be.getLevel\(\)==level[\s\S]*Blocks.END_GATEWAY/);
  assert(c.includes('BuiltinStructures.END_CITY'));
  assert.match(c,/if\(!advance\(offset->[\s\S]*prune\(pos->liveGate\(level,pos\),pos->liveCity\(level,type,pos\)\)/);
  assert.match(c,/chunk\.getBlockEntities\(\).get\(at\) instanceof TheEndGatewayBlockEntity/);
  assert.match(src('EchoJourney'),/aftermath\.beginPulse\(\);[\s\S]*for\(var p:e\.getServer/);
  assert.match(src('VacantWatch'),/batches==0[\s\S]*batches--;[\s\S]*sweep\.advance/);
  assert(c.includes('BlockGetter.traverseBlocks'));
  assert.match(c,/Blocks.CHORUS_PLANT[\s\S]*Blocks.END_STONE/);
  assert.doesNotMatch(c,/getAllReferences|locateStructure|findNearest|\.getChunk\(|\.getBlockEntity\(|\.getChunkAt\(|addRegionTicket|\.join\(|loadChunk|setChunkForced/);
});

test('original travel, archive and party behavior stay separate from the private response',()=>{
  const watcher=src('VacantWatch'),journey=src('EchoJourney'),hunt=src('AfterglowHunt');
  assert.match(journey,/aftermath.visit\(p,queued\.containsKey[\s\S]*v\.coda>0[\s\S]*v\.drill!=null/);
  assert.match(journey,/private void clear\(UUID id\)[\s\S]*aftermath\.remove\(id\)/);
  assert.match(journey,/aftermath.close\(\)/);
  assert.match(src('EchoTransfer'),/!LimboTrial.member\(p\) && !LimboField.occupied\(p\) && !AfterglowHunt.targets\(p\)/);
  assert.match(watcher,/getMainHandItem\(\).is\(EchoRelic.ITEM.get\(\)\)[\s\S]*getOffhandItem\(\).isEmpty\(\)/);
  assert.match(watcher,/counter\(read\(book\),EchoThread.chapter\(book\),LimboTrial.pastVictory\(p\)\)/);
  assert.match(watcher,/!EchoTransfer.steady\(p\)[\s\S]*EchoTransfer.held\(p\)[\s\S]*LimboField.glimpsing/);
  assert.match(hunt,/echo=again && VacantWatch.canAnswer\(target\)/);
  assert.match(hunt,/turn.tick\(true,VacantWatch\.holding\(target\),insideMark[\s\S]*target\.isShiftKeyDown\(\)[\s\S]*target\.onGround\(\)/);
  assert.match(hunt,/if\(answered\)result=Answer.BLOCK;[\s\S]*if\(result==Answer.HIT\)[\s\S]*target\.hurt\(pulse,7\)/);
  assert.doesNotMatch(watcher+src('Vacancy')+src('ChorusSignal'),/\.setBlock|addFreshEntity|\.hurt\(|\.deliver\(|\.victory\(|\.teleport|\.shrink\(|\.give\(|LimboArchive.record\(|LimboRecord.win\(|\.broadcast/);
});

test('the player can find unvisited seats even after finishing the ordinary archive',()=>{
  const guide=src('LimboExcursion');
  assert.match(guide,/VacantWatch.live\(p\)[\s\S]*if\(s\.site\(\)\.found\(n\)\)LightCourt.hint/);
  assert.match(guide,/!s\.site\(\)\.rare\(\)[\s\S]*Vacancy\.known[\s\S]*name\+=" · 空席"/);
  assert.match(guide,/Vacancy\.known\(bits,seat\)[\s\S]*seat.fragment[\s\S]*Vacancy\.answered\(bits\)[\s\S]*seat.reply/);
  assert.match(src('AdventureDesk'),/Vacancy.open\(state,LimboField\.archive\(\),false\)[\s\S]*VacantWatch\.clue[\s\S]*limbo map/);
});

test('each private silhouette uses existing registered client blocks and both sets of item text',()=>{
  const client=archive(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(client.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const blocks=[...src('VacantScene').matchAll(/"([a-z_]+)"/g)].map(m=>m[1]);
  assert(blocks.length>=6);
  for(const id of blocks)assert(client.names.includes('assets/minecraft/blockstates/'+id+'.json'),id);
  for(const lang of ['zh_cn','en_us']){
    const lines=JSON.parse(read('resources/assets/expedition_exchange/lang/'+lang+'.json'));
    for(const key of ['use','brake','trail','delay','seat'])assert(lines['item.expedition_exchange.weightless_echo.'+key]?.trim());
  }
  assert.match(src('VacantWatch'),/final LightScene scene=new LightScene\(\)/);
});
