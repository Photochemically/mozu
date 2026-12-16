'use strict';
// Read-only audit. Keep the BiC paths separate from the patched Minecraft paths and
// from our own mixin. None of these checks establishes the result of a live spawn.
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {archive,readNbt}=require('../audit-lib.cjs');
const {inspect,forgeDefault,checkPin}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const {ordered}=require('../pumpkin-review/verify-pumpkin-paths.cjs');
const REPORT=path.join(__dirname,'firewell-review.json');
const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
const pin=manifest.find(r=>r.file.startsWith('born_in_chaos_'));
const FORGE='957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f';
const sha=buf=>crypto.createHash('sha256').update(buf).digest('hex');
const NS='born_in_chaos_v1', WELL=NS+':firewell', BIC='net.mcreator.borninchaosv.';
const pro=BIC+'procedures.',death=pro+'FirelightDeathTimeIsReachedProcedure',attack=pro+'FirelightDProcedure';
const spawn=pro+'FirelightNaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure';
const water=pro+'SearedSpiritPriObnovlieniiTaktaSushchnostiProcedure';
const normal=BIC+'entity.FirelightEntity',resident=BIC+'entity.FirelightNotDespawnEntity';
const classes=[death,attack,spawn,water,normal,resident];
const level='net.minecraft.world.level.Level',living='net.minecraft.world.entity.LivingEntity';
const mc=[living,'net.minecraft.world.entity.Entity','net.minecraft.world.entity.Mob','net.minecraft.world.entity.monster.Monster',
  level,'net.minecraft.server.level.ServerLevel','net.minecraft.client.multiplayer.ClientLevel',
  'net.minecraft.world.level.material.LavaFluid','net.minecraft.world.level.block.FireBlock','net.minecraft.world.level.storage.loot.LootPool'];
const SRG={
  'm_6153_':'tickDeath','m_142687_':'Entity.remove(RemovalReason)','m_21226_':'LivingEntity.dropExperience',
  'm_8767_':'ServerLevel.sendParticles','m_8055_':'LevelAccessor.getBlockState','m_60815_':'BlockState.canOcclude',
  'm_7731_':'LevelAccessor.setBlock','m_20254_':'Entity.setSecondsOnFire','m_21254_':'LivingEntity.isBlocking',
  'm_6469_':'LivingEntity.hurt','m_6785_':'Mob.removeWhenFarAway','m_9236_':'Entity.level',
  'm_20185_':'Entity.getX','m_20186_':'Entity.getY','m_20189_':'Entity.getZ',
  'f_20919_':'LivingEntity.deathTime','f_50083_':'Blocks.FIRE','f_123756_':'ParticleTypes.LAVA',
  'f_268631_':'DamageTypes.IN_FIRE','f_268671_':'DamageTypes.FALL','f_268482_':'DamageTypes.DRAGON_BREATH',
};


function checkTemplate(nbt){
  assert.deepEqual(nbt.size,[10,8,10]);
  assert.equal(nbt.blocks.length,776);
  const lava=[],chests=[];
  for(const {pos,state,nbt:data} of nbt.blocks){
    const block=nbt.palette[state];
    assert.notEqual(block.Name,'minecraft:spawner');
    if(block.Name==='minecraft:lava'){
      assert.equal(block.Properties.level,'0','Expected a lava source');
      lava.push(pos);
    }
    if(block.Name==='minecraft:chest'){
      assert.equal(data.Items,undefined);
      chests.push({pos,table:data.LootTable});
    }
  }
  assert.deepEqual(lava.sort(),[[4,1,4],[4,1,5],[4,2,4],[4,2,5],[5,1,4],[5,1,5],[5,2,4],[5,2,5]]);
  assert.deepEqual(chests,[{pos:[6,1,5],table:'minecraft:chests/firewell_d'}]);
  assert.equal(nbt.entities.length,3);
  const residents=nbt.entities.map(({pos,nbt:e})=>{
    assert.deepEqual([e.id,e.PersistenceRequired,e.Health,e.DeathTime],[NS+':firelight_not_despawn',1,15,0]);
    return {pos,id:e.id,persistent:e.PersistenceRequired,health:e.Health,deathTime:e.DeathTime};
  });
  return {size:nbt.size,blocks:nbt.blocks.length,lavaSources:lava,chests,residents};
}

function checkResources(jar){
  const data='data/'+NS+'/',gen=data+'worldgen/';
  const json=p=>JSON.parse(jar.read(p+'.json'));
  const set=json(gen+'structure_set/firewell'),st=json(gen+'structure/firewell'),pool=json(gen+'template_pool/firewell');
  assert.deepEqual(set.structures,[{structure:WELL,weight:1}]);
  assert.deepEqual([st.type,st.start_pool,pool.name,pool.fallback,pool.elements.length],
    ['minecraft:jigsaw',WELL,WELL,'minecraft:empty',1]);
  const [{element,weight}]=pool.elements;
  assert.deepEqual([weight,element.element_type,element.location],[1,'minecraft:single_pool_element',WELL]);
  const template=jar.read(data+'structures/firewell.nbt'),structure=checkTemplate(readNbt(template));
  const loot=jar.read('data/minecraft/loot_tables/chests/firewell_d.json'),table=JSON.parse(loot);
  assert.equal(table.pools.length,1);
  const [{entries,rolls,bonus_rolls}]=table.pools;
  assert.deepEqual([rolls,bonus_rolls],[{min:5,max:10},{min:0,max:3}]);
  const weights=Object.fromEntries(entries.map(e=>[e.name,e.weight??1]));
  assert.deepEqual([entries.length,Object.keys(weights).length,Object.values(weights).reduce((a,b)=>a+b,0)],[21,21,651]);
  assert.equal(weights[NS+':fire_dust'],100);
  assert.equal(Math.max(...Object.values(weights)),100);
  const modifier=json(data+'forge/biome_modifier/firelight_biome_modifier');
  assert.deepEqual(modifier,{type:'forge:add_spawns',biomes:['crimson_forest','nether_wastes'],
    spawners:{type:NS+':firelight',weight:15,minCount:1,maxCount:3}});
  return {firewell:{set,structure:st,pool,...structure},firewellLoot:{rolls,bonus_rolls,weights},
    firelightBiomeModifier:modifier,lockedFingerprints:{template:sha(template),loot:sha(loot),
      classes:Object.fromEntries(classes.map(n=>[n,sha(jar.read(n.replaceAll('.','/')+'.class'))]))}};
}

// Pin the branch targets and local slots in the locked BiC version. Arg 1 is the victim.
function checkAttack(event,body){
  ordered(event,/13:.*LivingAttackEvent.getEntity:/,'LivingAttackEvent.getSource:','DamageSource.m_7639_:','execute:');
  ordered(body,/9: aload_2$/, '/FirelightEntity',/ifne\s+23$/, 'aload_2','/FirelightNotDespawnEntity',/ifeq\s+68$/,
    /23: aload_1$/,'/Player',/ifne\s+44$/,'aload_1','/Monster',/ifne\s+44$/,'aload_1','/Mob',/ifeq\s+68$/,
    /44: aload_1$/,'/LivingEntity',/ifeq\s+63$/,'aload_1','checkcast','astore_3','aload_3','LivingEntity.m_21254_:',
    /ifne\s+68$/,/63: aload_1$/,'iconst_2','Entity.m_20254_:(I)V',/68: return$/);
  assert.equal(body.filter(l=>l.includes('m_20254_:')).length,1);
}
function checkDeath(body){
  ordered(body,/instanceof.*\/ServerLevel$/, /ifeq\s+37$/,'ParticleTypes.f_123756_:','iconst_3','ServerLevel.m_8767_:','pop',
    /37: aload_0$/,'dload_1','dload_3','dconst_1','dsub',/dload\s+5$/,'BlockPos.m_274561_:','LevelAccessor.m_8055_:',
    'BlockState.m_60815_:',/ifeq\s+79$/,'aload_0','dload_1','dload_3',/dload\s+5$/,'BlockPos.m_274561_:',
    'Blocks.f_50083_:','Block.m_49966_:','iconst_3','LevelAccessor.m_7731_:','pop',/79: return$/);
  // Refuse a second write, damage, sound or other unclassified invocation.
  assert.deepEqual(body.filter(l=>l.includes('invoke')).map(l=>l.match(/\.([\w$]+):/)[1]),
    ['m_8767_','m_274561_','m_8055_','m_60815_','m_274561_','m_49966_','m_7731_']);
}
function checkTick(body){
  ordered(body,'getfield','iconst_1','iadd',/putfield.*f_20919_:/,/getfield.*f_20919_:/,/bipush\s+20$/,
    /if_icmpne\s+49$/,'RemovalReason.KILLED:','m_142687_:','m_21226_:','m_9236_:','m_20185_:','m_20186_:','m_20189_:',
    'FirelightDeathTimeIsReachedProcedure.execute:',/49: return$/);
  assert.equal(body.filter(l=>l.includes('FirelightDeathTimeIsReachedProcedure.execute:')).length,1);
}
function checkBic(api){
  checkDeath(api.code(death,'execute'));
  checkAttack(api.code(attack,'onEntityAttacked'),api.code(attack,'execute'));
  for(const name of [normal,resident]){
    checkTick(api.code(name,'m_6153_'));
    ordered(api.code(name,'m_6469_'),...['f_268631_','f_268671_','f_268482_'].flatMap((field,i)=>
      ['DamageTypes.'+field+':','DamageSource.m_276093_:',new RegExp('ifeq\\s+'+(i+1)*12+'$'),'iconst_0','ireturn']),
      'Monster.m_6469_:');
    ordered(api.code(name,'m_6075_'),'Monster.m_6075_:',water.split('.').pop()+'.execute:');
    for(const m of ['m_7380_','m_7378_'])api.in(name,m,'Monster.'+m+':',1);
  }
  ordered(api.code(water,'execute'),'Entity.m_20071_:',/ifeq\s+47$/,'DamageTypes.f_268433_:','fconst_1','Entity.m_6469_:');
  api.definesNone(normal,/^m_6785_$/);
  ordered(api.code(resident,'m_6785_'),'iconst_0','ireturn');
  api.in(resident,'FirelightNotDespawnEntity','m_21530_:',1);
  ordered(api.code(normal,'init'),'SpawnPlacements$Type.ON_GROUND:','Heightmap$Types.MOTION_BLOCKING_NO_LEAVES:','SpawnPlacements.m_21754_:');
  api.in(normal,'lambda$init$0',spawn.split('.').pop()+'.execute:',1);
  ordered(api.code(spawn,'execute'),'FIRELIGHTSPAWN:','GameRules.m_46207_:','iconst_1',/if_icmpne\s+23$/,'iconst_1','ireturn','iconst_0','ireturn');
}

function checkLiving(code){
  ordered(code.die,'ForgeHooks.onLivingDeath:',/ifeq\s+9$/,/8: return$/);
  ordered(code.dead,'m_21223_:','fconst_0','fcmpg',/ifgt\s+13$/,'iconst_1',/goto\s+14$/,'iconst_0','ireturn');
  ordered(code.base,'m_21224_:',/ifeq\s+378$/,'Level.m_183599_:',/ifeq\s+378$/,'m_6153_:');
  for(const body of [code.die,code.base])assert.ok(!body.some(l=>l.includes('f_20919_:')));
  ordered(code.save,'String DeathTime',/getfield.*f_20919_:/);
  ordered(code.load,'String DeathTime',/putfield.*f_20919_:/);
}
function checkMinecraft(api){
  const [living,entity,mob,monster,level,server,client,lava,fire,loot]=mc;
  checkLiving({die:api.code(living,'m_6667_'),dead:api.code(living,'m_21224_'),base:api.code(living,'m_6075_'),
    save:api.code(living,'m_7380_'),load:api.code(living,'m_7378_')});
  api.definesNone(monster,/^m_(6785|7380|7378)_$/);
  for(const m of ['m_7380_','m_7378_'])api.in(mob,m,'LivingEntity.'+m+':',1);
  ordered(api.code(mob,'m_6785_'),'iconst_1','ireturn');
  ordered(api.code(entity,'m_20254_'),/bipush\s+20$/,'imul','ProtectionEnchantment.m_45138_:',/if_icmpge\s+34$/,'m_7311_:');
  ordered(api.code(level,'m_183599_'),'iconst_1','ireturn');
  api.definesNone(server,/^m_183599_$/);
  ordered(api.code(client,'m_183599_'),'ChunkPos.m_45594_:',/if_icmpgt\s+28$/,'iconst_1','iconst_0','ireturn');
  ordered(api.code(lava,'m_213812_'),'GameRules.f_46131_:','fireFluidPlaceBlockEvent:','Level.m_46597_:',
    'fireFluidPlaceBlockEvent:','Level.m_46597_:');
  ordered(api.code(fire,'m_213897_'),'GameRules.f_46131_:','tryCatchFire:','ServerLevel.m_7731_:');
  ordered(api.code(loot,'m_79053_'),'NumberProvider.m_142683_:','NumberProvider.m_142688_:',
    'LootContext.m_78945_:','fmul','Mth.m_14143_:','iadd');
}

function bridgeSources(){
  const root=path.join(__dirname,'../bridge/src/main');
  const java=name=>fs.readFileSync(path.join(root,'java/dev/expedition/bridge',name+'.java'),'utf8')
    .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'').replace(/\s+/g,'');
  return {mixin:java('mixin/FirelightDeathFireGuardMixin'),events:java('portal/SpecialMobEvents'),
    protection:java('portal/EnvironmentProtectionEvents'),
    registry:JSON.parse(fs.readFileSync(path.join(root,'resources/expedition_bridge.mixins.json'),'utf8')).mixins};
}
function checkBridge({mixin,events,protection,registry}){
  assert.equal(registry.filter(n=>n==='FirelightDeathFireGuardMixin').length,1);
  assert.ok(mixin.includes('@Mixin(targets="'+death+'",remap=false)'));
  for(const [target,hook] of [['m_7731_','deathFire'],['setBlock','deathFireDev']]){
    assert.ok(mixin.includes('@Group(name="expedition$fire",min=1,max=1)@Redirect(method="execute",at=@At(value="INVOKE",'+
      'target="Lnet/minecraft/world/level/LevelAccessor;'+target+'(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),'+
      'require=0,allow=1,remap=false)privatestaticbooleanexpedition$'+hook+'(LevelAccessorworld,BlockPospos,BlockStatestate,intflags){'+
      'returnSpecialMobEvents.firelightWrite(world,pos,state,flags);}'),target);
  }
  assert.ok(events.includes('booleanfirelightWrite(LevelAccessorworld,BlockPospos,BlockStatestate,intflags){'+
    'if(!(worldinstanceofServerLevellevel)||!state.is(Blocks.FIRE)||!EnvironmentProtectionEvents.inExpeditionPocket(level,pos))'+
    'returnworld.setBlock(pos,state,flags);varportal=InstanceSpawnGuard.ownerAt(level,pos);'+
    'if(portal!=null)portal.movement().record(PocketMovement.Signal.FIRE_KEPT);'+
    'SpawnGuardCounters.SPECIAL_FIRE_KEPT.incrementAndGet();returnfalse;}'),'write guard and counter scope');
  assert.ok(protection.includes('booleaninExpeditionPocket(ServerLevellevel,BlockPospos){'+
    'if(!level.dimension().equals(ModDimensions.DUNGEON))returnfalse;'+
    'varpocket=DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON).getPocketAt(pos);'+
    'returnpocket!=null&&pocket.hasAddon(PocketIdentity.ID);}'),'target pocket check');
}

function sources(){
  return {file:process.env.MOZU_BIC_JAR||(process.env.MOZU_MODS_DIR&&path.join(process.env.MOZU_MODS_DIR,pin.file)),
    forge:process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg')};
}
function loadInputs({file,forge}=sources()){
  assert.ok(file,'Set MOZU_BIC_JAR or MOZU_MODS_DIR');
  const bicHash=sha(fs.readFileSync(file)),forgeHash=sha(fs.readFileSync(forge));
  checkPin('BiC',bicHash,pin.sha256);
  checkPin('Forge SRG',forgeHash,FORGE);
  return {jar:archive(file),bic:inspect(file,classes),minecraft:inspect(forge,mc),
    pins:{bic:pin.file,sha256:bicHash,forge:'1.20.1-47.4.10-srg',forgeSha256:forgeHash}};
}
function scan({jar,bic,minecraft,pins}=loadInputs()){
  const resources=checkResources(jar);
  checkBic(bic);
  checkMinecraft(minecraft);
  checkBridge(bridgeSources());
  return {schema:2,scope:'offline, original resources + javap + bridge source, no live world',sources:pins,...resources,
    firelight:{variants:[normal,resident],attack:{event:'LivingAttackEvent',source:'slot 2',ignited:'slot 1 (victim)',
      secondsRequested:2,skipIfBlocking:true},death:{advance:'isDeadOrDying && shouldTickDeath',trigger:'++deathTime == 20',
      serverParticles:'3 LAVA',write:'canOcclude(x,y-1,z) -> FIRE(x,y,z), flags 3',serverCheckOnlyGuardsParticles:true}},
    protectionCoverage:{intercept:'ServerLevel + FIRE + target DUNGEON pocket with PocketIdentity',
      instanceCounter:'FIRE_KEPT only with ownerAt',globalCounter:'SPECIAL_FIRE_KEPT on suppression',
      separatePaths:['entity ignition','template lava','fire spread','client-local writes']},
    pending:['death cancellation with and without healing','reload during death','server/client convergence','live world placement and loot'],
    bytecodeReference:{srg:SRG}};
}
if(require.main===module){
  const result=scan();
  if(process.argv.length===3&&process.argv[2]==='--write')fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  else if(process.argv.length===2)assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  else throw Error('Expected no options (check) or --write');
  console.log('Firewell verified:',result.firewell.lavaSources.length,'lava sources,',result.firewell.residents.length,'residents,',
    Object.keys(result.firewellLoot.weights).length,'loot entries. Firelight ignites the victim.');
}
module.exports={scan,sources,loadInputs,bridgeSources,checkBridge,checkTemplate,checkAttack,checkDeath,checkTick,checkLiving,classes,living,REPORT};
