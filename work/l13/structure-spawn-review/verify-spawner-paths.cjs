'use strict';
// Verify the executed methods rather than infer behavior from constant pool strings.
// The named Forge jar comes from the project build. Do not persist disassembly or local paths.
const assert=require('node:assert/strict');
const path=require('node:path');
const {execFileSync}=require('node:child_process');

function inspect(file,classes,verbose=false) {
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const lines=execFileSync(exe,['-J-Duser.language=en','-p','-c',...(verbose?['-v']:[]),'-classpath',file,...classes],
    {encoding:'utf8',maxBuffer:12*1024*1024}).replace(/\r/g,'');
  if(verbose)return lines;
  const methods=new Map();
  let type,key;
  for(const line of lines.split('\n')) {
    const cls=line.match(/^(?:\w+ )*class ([\w.$]+)/);
    if(cls){type=cls[1];key=null;continue;}
    const m=line.match(/^  (?! )[^()]*?([\w$]+)\(/);
    if(m)key=type+'#'+m[1];
    if(line==='  static {};')key=type+'#<clinit>';
    if(key && /^\s+\d+:/.test(line)) {
      if(!methods.has(key))methods.set(key,[]);
      methods.get(key).push(line.trim());
    }
  }
  return (cls,method)=>{
    const prefix=cls+'#';
    if(!method)return [...methods].filter(([k])=>k.startsWith(prefix)).flatMap(([,ls])=>ls).join('\n');
    assert.ok(methods.has(prefix+method),'Missing method '+prefix+method);
    return methods.get(prefix+method).join('\n');
  };
}

function sequence(code,...parts) {
  let start=0;
  for(const part of parts) {
    const i=code.indexOf(part,start);
    assert.ok(i>=0,'Unverified instruction or order: '+part);
    start=i+part.length;
  }
}

// The placement type (e.g. NO_RESTRICTIONS) does not identify the predicate.
function predicateFor(text,type) {
  const start=text.indexOf('Field net/minecraft/world/entity/EntityType.'+type+':');
  assert.ok(start>=0,'Missing registration '+type);
  const registration=text.slice(start).split('\n').slice(0,5).join('\n');
  const index=registration.match(/InvokeDynamic #(\d+):test:/)?.[1];
  assert.ok(index && registration.includes('register:'),'Unrecognized placement for '+type);
  const bootstrap=text.split('BootstrapMethods:').at(-1).split('\n  '+index+': ')[1];
  const method=bootstrap?.split('\n  '+(+index+1)+': ')[0]
    .match(/REF_invokeStatic net\/minecraft\/world\/entity\/monster\/(\w+\.\w+):/)?.[1];
  assert.ok(method,'Missing predicate bootstrap for '+type);
  return method;
}

function verifyForge(file) {
  const base='net.minecraft.world.level.BaseSpawner', placements='net.minecraft.world.entity.SpawnPlacements';
  const mon='net.minecraft.world.entity.monster.Monster',stray='net.minecraft.world.entity.monster.Stray';
  const factory='net.minecraftforge.event.ForgeEventFactory';
  const code=inspect(file,[base,placements,mon,stray,factory]);
  sequence(code(base,'load'),'String Delay','String SpawnData','setNextSpawnData:','String SpawnPotentials');
  sequence(code(base,'getOrCreateNextSpawnData'),'nextSpawnData:','ifnull','nextSpawnData:','areturn',
    'spawnPotentials:','SimpleWeightedRandomList.getRandom:');
  sequence(code(base,'serverTick'),'iconst_m1','delay:','getOrCreateNextSpawnData:','SpawnData.getCustomSpawnRules:',
    'MobSpawnType.SPAWNER:','SpawnPlacements.checkSpawnRules:','ForgeEventFactory.checkSpawnPositionSpawner:','delay:');
  sequence(code(base,'delay'),'spawnPotentials:','SimpleWeightedRandomList.getRandom:','Optional.ifPresent:');
  sequence(code(placements,'checkSpawnRules'),'SpawnPredicate.test:','ForgeEventFactory.checkSpawnPlacements:');
  sequence(code(factory,'checkSpawnPositionSpawner'),'PositionCheck.getResult:','Mob.checkSpawnRules:','Mob.checkSpawnObstruction:');
  sequence(code(mon,'checkMonsterSpawnRules'),'Difficulty.PEACEFUL:','isDarkEnoughToSpawn:','checkMobSpawnRules:');
  sequence(code(stray,'checkStraySpawnRules'),'checkMonsterSpawnRules:','MobSpawnType.SPAWNER:','canSeeSky:');
  const raw=inspect(file,[placements],true);
  const predicates={};
  for(const type of ['CAVE_SPIDER','SPIDER','STRAY','VEX','ZOMBIE']){
    const method=predicateFor(raw,type);
    assert.equal(method,type==='STRAY'?'Stray.checkStraySpawnRules':'Monster.checkMonsterSpawnRules');
    predicates['minecraft:'+type.toLowerCase()]=method;
  }
  return {forge:'1.20.1-47.4.10',predicates,placementEvent:true,positionEvent:true};
}

function verifyApotheosis(file) {
  const root='dev.shadowsoffire.apotheosis.spawn.',mod=root+'SpawnerModule',block=root+'spawner.ApothSpawnerBlock',
    tile=root+'spawner.ApothSpawnerTile',ext=tile+'$SpawnerLogicExt';
  const read=inspect(file,[mod,block,tile,ext]);
  sequence(read(mod,'blocks'),'ApothSpawnerBlock','String minecraft','String spawner','RegistryWrapper.register:');
  sequence(read(block),'ApothSpawnerTile."<init>"');
  sequence(read(tile),'ApothSpawnerTile$SpawnerLogicExt."<init>"');
  sequence(read(tile,'m_142466_'),'String ignore_conditions','String ignore_light','SpawnerBlockEntity.m_142466_:');
  const tick=read(ext,'m_151311_');
  sequence(tick,'iconst_m1','m_151350_:','m_253144_:','ignoresConditions:','ignoresLight:',
    'checkSpawnRules:','checkSpawnPositionSpawner:','onFinalizeSpawnSpawner:','m_8860_:','m_151350_:');
  // Failed predicates continue the attempt loop without setting the successful-batch flag.
  const retry=tick.match(/checkSpawnRules:[^\n]+\n\d+: ifne\s+\d+\n\d+: goto\s+(\d+)/);
  assert.ok(retry);
  assert.match(tick,/iconst_1\n\d+: istore_3\n\d+: iinc/);
  sequence(tick,'checkSpawnRules:','m_8860_:','istore_3',retry[1]+': iinc','iload_3','ifeq','m_151350_:');
  sequence(read(ext,'m_151350_'),'f_45443_:','SimpleWeightedRandomList.m_216829_:','Optional.ifPresent:');
  sequence(read(ext,'checkSpawnRules'),'SpawnData.m_186574_:','Difficulty.PEACEFUL:','LightLayer.BLOCK:',
    'LightLayer.SKY:','MobSpawnType.SPAWNER:','SpawnPlacements.m_217074_:');
  sequence(read(ext,'checkSpawnPositionSpawner'),'PositionCheck.getResult:','ignoresConditions:','Event$Result.ALLOW:');
  return {block:'minecraft:spawner',implementation:ext,failedPlacementAdvancesPool:false,
    initialDelayMinusOneResets:true,flags:['ignore_conditions','ignore_light']};
}

const suffix='NaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure';
const rules={
  dread_hound:['DreadHound','DREADHOUNDSPAWN','DreadHoundSpProcedure',[]],
  dread_hound_not_despawn:['DreadHoundNotDespawn'],
  dire_hound_leader:['DireHoundLeader','DREADHOUNDSPAWN','DreadHoundSpProcedure',[]],
  restless_spirit:['RestlessSpirit','RESTLESSSPIRITSPAWN','RestlessSpirit'+suffix,['soul_sand_valley']],
  baby_skeleton:['BabySkeleton','BABYSKELETONSPAWN','BabySkeleton'+suffix,['soul_sand_valley','plains']],
  decrepit_skeleton:['DecrepitSkeleton','DECREPITSKELETONSPAWN','DecrepitSkeleton'+suffix,['soul_sand_valley','plains']],
  firelight:['Firelight','FIRELIGHTSPAWN','Firelight'+suffix,null],
  firelight_not_despawn:['FirelightNotDespawn'],
  pumpkin_spirit:['PumpkinSpirit']
};
function verifyBic(file) {
  const root='net.mcreator.borninchaosv.',entity=root+'entity.',proc=root+'procedures.';
  const registry=root+'init.BornInChaosV1ModEntities',game=root+'init.BornInChaosV1ModGameRules';
  const leader=['DireHoundLeadercallProcedure','DirehoundleaderspawnProcedure'];
  const turn='PumpkinSpiritPriObnovlieniiTaktaSushchnostiProcedure';
  const classes=new Set([registry,game,...[...leader,turn].map(n=>proc+n)]);
  for(const [type,,fn] of Object.values(rules)){
    classes.add(entity+type+'Entity');
    if(fn)classes.add(proc+fn);
  }
  const read=inspect(file,[...classes]);
  const result={};
  for(const [name,[type,rule,fn,fallback]] of Object.entries(rules)){
    const cls=entity+type+'Entity',id='born_in_chaos_v1:'+name;
    sequence(read(registry),'/'+type+'Entity.init:');
    const registered=read(cls,'init').includes('SpawnPlacements.m_21754_:');
    assert.equal(registered,!!fn,cls);
    const facts=result[id]={id,entityClass:type+'Entity',classFound:true,placementRegistered:registered,
      procedure:fn??null,condition:null,summons:[],conversion:null};
    if(!fn)continue;
    sequence(read(cls,'lambda$init$0'),'/'+fn+'.execute:','ireturn');
    const method=read(proc+fn,'execute');
    sequence(method,'BornInChaosV1ModGameRules.'+rule+':','GameRules.m_46207_:');
    const init=read(game,'<clinit>').split('Field '+rule+':');
    assert.equal(init.length,2);
    sequence(init[0].split('\n').slice(-4).join('\n'),'iconst_1','GameRules$BooleanValue.m_46250_:');
    if(fallback!==null){
      sequence(method,'m_46861_:','m_46803_:','String deep_dark','String mushroom_fields',
        'Level.m_46472_:','Level.f_46428_:','if_acmpne','String minecraft:is_overworld','String terralith:all_terralith_biomes');
      const alternative=[...method.matchAll(/String (soul_sand_valley|plains)\n/g)].map(m=>m[1]);
      assert.deepEqual(alternative,fallback);
      const target=method.match(/if_acmpne\s+(\d+)/)[1];
      const branch=method.split('\n'+target+': ')[1];
      assert.ok(branch);
      if(fallback.length)sequence(branch,...fallback.map(b=>'String '+b),'ireturn');
      else assert.match(branch,/^iconst_0/);
    }else assert.ok(!method.includes('Level.m_46472_:') && !method.includes('m_46803_:'));
    facts.condition={gamerule:rule,defaultEnabled:true,dimensionCheck:fallback!==null,skyLightCheck:fallback!==null,
      nonOverworldBiomes:(fallback??[]).map(b=>'minecraft:'+b)};
  }
  for(const hook of leader){
    sequence(read(entity+'DireHoundLeaderEntity'),'/'+hook+'.execute:');
    for(const h of ['DreadHoundEntity','DreadHoundNotDespawnEntity'])
      assert.ok(!read(entity+h).includes('/'+hook+'.execute:'));
    sequence(read(proc+hook,'execute'),'BornInChaosV1ModEntities.DREAD_HOUND:','MobSpawnType.MOB_SUMMONED:','EntityType.m_262496_:');
    result['born_in_chaos_v1:dire_hound_leader'].summons.push({hook,to:'born_in_chaos_v1:dread_hound'});
  }
  sequence(read(entity+'PumpkinSpiritEntity'),'/'+turn+'.execute:');
  sequence(read(proc+turn,'execute'),'Entity.m_6060_:','SEARED_SPIRIT_NOT_DESPAWN:',
    'MobSpawnType.MOB_SUMMONED:','EntityType.m_262496_:','Entity.m_146870_:');
  result['born_in_chaos_v1:pumpkin_spirit'].conversion={hook:turn,when:'on_fire',to:'born_in_chaos_v1:seared_spirit_not_despawn',reason:'MOB_SUMMONED'};
  return result;
}


// Validate the branch structure used by the scoped tower adapter. No disassembly is persisted.
function verifyScopedCages({forge,mods}) {
  const base='net.minecraft.world.level.BaseSpawner', factory='net.minecraftforge.event.ForgeEventFactory';
  const level='net.minecraft.world.level.Level', server='net.minecraft.server.level.ServerLevel';
  const mc=inspect(forge,[base,factory,level,server]);
  const ext='dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile$SpawnerLogicExt';
  const block='dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerBlock';
  const apo=inspect(mods.APO.file,[ext,block]);
  for(const [tick,load,add,delay] of [
    [mc(base,'serverTick'),'loadEntityRecursive','tryAddFreshEntityWithPassengers','delay'],
    [apo(ext,'m_151311_'),'m_20645_','m_8860_','m_151350_']
  ]){
    sequence(tick,load+':','ifnonnull',delay+':','return',delay+':',
      add+':','ifne',delay+':','return','iconst_1','istore_3',delay+':');
    assert.equal(tick.split('Method '+delay+':').length-1,6,'Unexpected timer reset path');
  }
  sequence(mc(server,'tryAddFreshEntityWithPassengers'),'Stream.anyMatch:','iconst_0','ireturn',
    'addFreshEntityWithPassengers:','iconst_1','ireturn');
  sequence(mc(base,'serverTick'),'RandomSource.nextDouble:','RandomSource.nextDouble:','dsub','spawnRange:',
    'double 0.5','iconst_3','RandomSource.nextInt:','iconst_1','isub','spawnRange:','double 0.5');
  sequence(mc(level,'isDay'),'DimensionType.hasFixedTime:','ifne','skyDarken','iconst_1','iconst_0','ireturn');
  sequence(apo(block,'m_49635_'),'spawnerSilkLevel:','getEnchantmentLevel:','String BlockEntityTag','m_187482_:');
  sequence(apo(block,'m_6402_'),'String BlockEntityTag','m_142466_:');
  // A custom rule jumps over Mob.checkSpawnRules. Presence of a method reference is not execution.
  for (const [method,check,obstruction] of [
    [mc(factory,'checkSpawnPositionSpawner'),'checkSpawnRules','checkSpawnObstruction'],
    [apo(ext,'checkSpawnPositionSpawner'),'m_5545_','m_6914_']
  ]) {
    const target=method.match(/Optional\.isPresent:[^\n]+\n\d+: ifne\s+(\d+)/)?.[1];
    assert.ok(target);
    sequence(method,'PositionCheck.getResult:','Optional.isPresent:','Mob.'+check+':');
    // Forge retains obstruction. Apotheosis jumps directly to the success constant.
    if(check==='checkSpawnRules')sequence(method,'Mob.'+check+':','\n'+target+': aload','Mob.'+obstruction+':');
    else sequence(method,'Mob.'+obstruction+':','\n'+target+': iconst_1');
  }
  const baby='net.mcreator.borninchaosv.entity.BabySkeletonEntity';
  const spirit='net.mcreator.borninchaosv.procedures.SpiritGonProcedure';
  const burn='net.mcreator.borninchaosv.procedures.RestlessSpiritPriObnovlieniiTaktaSushchnostiProcedure';
  const bic=inspect(mods.BIC.file,[baby,spirit,burn]);
  assert.match(bic(baby),/iconst_3\n\d+: putfield[^\n]+f_21364_:I/);
  sequence(bic(spirit,'execute'),'Level.m_46461_:','ifeq','Entity.m_146870_:');
  sequence(bic(burn,'execute'),'Level.m_46461_:','ifeq','Entity.m_20254_:');
  return {resetCallsPerImplementation:6,customRulesSkipMobCheck:true,apothCustomRulesSkipObstruction:true,apotheosisCanCarryTile:true,
    fixedTimeIsDay:false,babySkeletonBaseXp:3};
}

module.exports={verifyScopedCages,verifyForge,verifyApotheosis,verifyBic,predicateFor};
