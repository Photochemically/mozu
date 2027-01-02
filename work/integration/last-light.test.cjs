'use strict';
const assert=require('node:assert/strict'),test=require('node:test');
const path=require('node:path'),fs=require('node:fs'),cp=require('node:child_process');
const {archive}=require('../l13/audit-lib.cjs');
const root=path.join(__dirname,'exchange/src/main');
const read=name=>fs.readFileSync(path.join(root,name),'utf8');
const java=name=>read('java/dev/expedition/exchange/'+name+'.java');
const court=java('LightCourt'),actor=java('LastLight'),site=java('LightSite');

test('the exact Lost Cities archive exposes the public accessors used for street selection',()=>{
  const pin=require('../mod-audit/manifest.json').find(row=>row.file.startsWith('lostcities-'));
  const file=path.join(process.env.MOZU_MODS_DIR,pin.file);
  assert.equal(archive(file).sha256,pin.sha256.toLowerCase());
  const contracts={
    'api.ILostCities':['getLostInfo(net.minecraft.world.level.Level)'],
    'LostCitiesImp$LostCityInformation':['dimensionInfo()','getChunkInfo(int, int)'],
    'worldgen.DefaultDimensionInfo':['getType()','getSeed()','getWorld()'],
    'worldgen.lost.BuildingInfo':['isCity()','getBuildingId()','getCityGroundLevel()','getCityLevel()',
      'getHighwayXLevel()','getHighwayZLevel()','getRailType()','getRailLevel()']
  };
  const out=cp.execFileSync('javap',['-public','-classpath',file,...Object.keys(contracts).map(s=>'mcjty.lostcities.'+s)],
    {encoding:'utf8'}).replaceAll('\r','');
  for(const [cls,methods] of Object.entries(contracts)){
    const signature=out.split('\n}').find(section=>
      ['class','interface'].some(type=>section.includes(type+' mcjty.lostcities.'+cls+' ')));
    assert(signature,cls);
    for(const method of methods){
      assert(signature.includes(' '+method+';'),cls+' '+method);
      assert(site.includes('"'+method.split('(')[0]+'"'),method);
    }
  }
  assert.match(site,/getSeed.*getSeed\(\)[\s\S]*getLevel\(\)!=level/);
  assert.match(site,/getAllReferences[\s\S]*village_[\s\S]*getAllStarts/);
});

test('wick geometry uses resolvable faces, ship both locales and do not double-roll its loot',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const client=archive(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(client.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const data=key=>JSON.parse(read('resources/assets/expedition_exchange/'+key+'.json'));
  const model=data('models/item/watch_wick');
  assert.equal(model.elements.length,11);
  for(const e of model.elements){
    assert(e.from.every((v,i)=>v<e.to[i]));
    assert.equal(Object.keys(e.faces).length,6);
    for(const f of Object.values(e.faces))assert(model.textures[f.texture.slice(1)]);
  }
  for(const value of [...Object.values(model.textures),'minecraft:block/white_concrete']){
    assert(client.names.includes('assets/minecraft/textures/'+value.slice(10)+'.png'),value);
  }
  assert.deepEqual(Object.keys(data('lang/en_us')).sort(),Object.keys(data('lang/zh_cn')).sort());
  assert.match(data('lang/zh_cn')['entity.expedition_exchange.last_light'],/^城里最后一盏灯$/);
  assert.deepEqual(JSON.parse(read('resources/data/expedition_exchange/loot_tables/entities/last_light.json')).pools,[]);
  assert.doesNotMatch(read('resources/META-INF/mods.toml'),/IGNORE_SERVER_VERSION/);
});

test('the boss, its visibility and its interaction are registered without enabling autonomous spawns',()=>{
  const exchange=java('Exchange');
  assert.match(exchange,/LastLight\.register\(modBus\)[\s\S]*LightSite::connect[\s\S]*register\(new LightCourt\(\)\)/);
  assert.match(actor,/MobCategory.MISC[\s\S]*noSave\(\).noSummon\(\)/);
  assert.match(actor,/setNoAi\(true\)/);
  assert.match(court,/MAIN_HAND[\s\S]*survival\(p\)[\s\S]*Items.TORCH.*isShiftKeyDown.*OVERWORLD/);
  assert.match(court,/Level.OVERWORLD && level.isNight\(\) && level.getDifficulty\(\)!=Difficulty.PEACEFUL/);
  assert.match(court,/getGameModeForPlayer\(\)==GameType.SURVIVAL/);
  assert.match(java('client/LightRenderer'),/Bus.MOD,value=Dist.CLIENT[\s\S]*registerEntityRenderer\(LastLight.TYPE/);
  assert.doesNotMatch([court,site,java('LightPath'),java('LightScene')].join('\n'),
    /setBlock\(|destroyBlock\(|getChunk\(|getChunkAt\(|setChunkForced\(|getBlockEntity\(|\.shrink\(|\.teleportTo\(/);
});

test('only a verified party blow can settle, no reward from administrative cleanup or de-spawn',()=>{
  assert.match(actor,/!battle.mayHurt\(p\)[\s\S]*shot.getOwner\(\)!=p[\s\S]*super.hurt[\s\S]*finally\{striking=null/);
  assert.match(actor,/super\.die\(source\)[\s\S]*if\(!dead\).*return;[\s\S]*!fallen.*isDeadOrDying[\s\S]*battle\.victory\(\)/);
  assert.match(actor,/if\(dropped \|\| !dead \|\| striking==null[\s\S]*!battle.fight.member\(striking\)[\s\S]*dropped=true/);
  assert.match(court,/LivingDropsEvent event[\s\S]*RULE_DOMOBLOOT.*mob\.offer\(\)[\s\S]*event.getDrops\(\).add\(drop\)/);
  assert.equal(court.match(/book\.remember\(/g).length,1);
  assert.equal(court.match(/new ItemStack\(LastLight\.WICK/g).length,1);
  assert.doesNotMatch(court.slice(court.indexOf('public void end(')),/\.victory\(|\.remember\(/);
  for(const event of ['PlayerLoggedOutEvent','PlayerChangedDimensionEvent','PlayerRespawnEvent','LevelEvent.Unload','ServerStoppedEvent'])
    assert(court.includes(event),event);
});
