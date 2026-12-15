'use strict';
// Read instructions from the pinned jars only. A class mentioning its own name is not a caller.
const assert=require('node:assert/strict');
const path=require('node:path');
const {execFileSync}=require('node:child_process');

function inspect(file,classes){
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const lines=execFileSync(exe,['-J-Duser.language=en','-c','-p','-classpath',file,...classes],
    {encoding:'utf8',maxBuffer:8*1024*1024}).split(/\r?\n/);
  const result=new Map();
  let cls,method;
  for(const line of lines){
    const header=line.match(/^(?:\w+ )*class ([\w.$]+)/);
    if(header){cls=header[1];method=null;result.set(cls,[]);continue;}
    const m=line.match(/^  (?! )[^()]*?([\w$]+)\(/);
    if(m && cls)method=m[1];
    if(cls && /^\s+\d+:/.test(line))result.get(cls).push({method,line});
  }
  for(const name of classes)assert.ok(result.has(name),'Missing bytecode for '+name);
  return (name,method,needle,count)=>{
    const matches=result.get(name).filter(r=>(!method||r.method===method)&&r.line.includes(needle));
    const message=[name,method,needle].join(' ');
    if(count==null)assert.ok(matches.length>0,message);
    else assert.equal(matches.length,count,message);
    return matches.length;
  };
}

function checkTowers(file){
  const processor='dev.shadowsoffire.apotheosis.adventure.gen.ItemFrameGemsProcessor';
  const features='dev.shadowsoffire.apotheosis.adventure.Adventure$Features';
  const check=inspect(file,[processor,features]);
  check(features,null,'String item_frame_gems');
  check(processor,'processEntity','String minecraft:item_frame');
  check(processor,'processEntity','writeEntityNBT:');
  check(processor,'writeEntityNBT','GemRegistry.createRandomGemStack:');
  check(processor,'writeEntityNBT','String Item');
  return {processorClass:processor.replaceAll('.','/')+'.class',registeredBy:features.replaceAll('.','/')+'.class',
    call:'processEntity → writeEntityNBT → GemRegistry.createRandomGemStack'};
}

function checkHouses(file,jar,professions){
  const villages='blusunrize.immersiveengineering.common.world.Villages';
  const reg=villages+'$Registers';
  const check=inspect(file,[villages,reg]);
  check(villages,'onTagsUpdated','SERVER_DATA_LOAD');
  check(villages,'onTagsUpdated','addToPool:');
  check(villages,'addToPool','TemplatePoolAccess.getRawTemplates:');
  check(villages,'addToPool','StructureTemplatePool$Projection.RIGID');
  check(reg,null,'Method createPOI:',5);
  for(const key of ['plains','desert','savanna','snowy','taiga',...professions])
    check(villages,'onTagsUpdated','String '+key);
  const mixinJson='immersiveengineering.mixins.json';
  const mixins=JSON.parse(jar.read(mixinJson));
  assert.ok(mixins.mixins.includes('accessors.TemplatePoolAccess'));
  const poolAccessMixin=(mixins.package+'.accessors.TemplatePoolAccess').replaceAll('.','/')+'.class';
  assert.ok(jar.names.includes(poolAccessMixin));
  const heroGifts=professions.map(p=>'gameplay/hero_of_the_village/'+p);
  for(const key of heroGifts){
    check(villages,'init','String '+key);
    assert.ok(jar.names.includes('data/immersiveengineering/loot_tables/'+key+'.json'));
  }
  return {injection:'Villages.onTagsUpdated (SERVER_DATA_LOAD) → addToPool',poolAccessMixin,mixinJson,heroGifts,
    registers:reg.replaceAll('.','/')+'.class'};
}

function checkBic(file,jar){
  const root='net.mcreator.borninchaosv.';
  const proc='procedures.',block='block.',entity='entity.';
  const graves=jar.names.filter(n=>/^net\/mcreator\/borninchaosv\/block\/Tombstone\w+Block\.class$/.test(n))
    .map(n=>n.slice(0,-6).replaceAll('/','.').slice(root.length)).sort();
  assert.equal(graves.length,19);
  const soil='RottenSoilPriRazrushieniiBlokaIghrokomProcedure';
  const pumpkin='InfernalEvilPumpkinSKoghdaBlokRazrushienIghrokomProcedure';
  const spirit='PumpkinSpiritPriObnovlieniiTaktaSushchnostiProcedure';
  const fire='FirelightDeathTimeIsReachedProcedure';
  const leader='DireHoundLeaderEntity',hound='DreadHoundEntity',resident='DreadHoundNotDespawnEntity';
  const spawn='DirehoundleaderspawnProcedure',hurt='DireHoundLeadercallProcedure',rule='DreadHoundSpProcedure';
  const firelights=['FirelightEntity','FirelightNotDespawnEntity'];
  const classes=[...graves,block+'RottenSoilBlock',block+'InfernalEvilPumpkinSBlock',
    ...[leader,hound,resident,...firelights,'PumpkinSpiritEntity'].map(n=>entity+n),
    ...[soil,pumpkin,spirit,fire,'GraveDestroyerProcedure',spawn,hurt,rule].map(n=>proc+n)];
  const read=inspect(file,classes.map(c=>root+c));
  const check=(c,...args)=>read(root+c,...args);
  const calls=(c,method,target,count=1)=>check(c,method,'/'+target+'.execute:',count);
  const asFile=c=>(root+c).replaceAll('.','/')+'.class';
  const summons=(name,type,count)=>{
    check(proc+name,'execute','BornInChaosV1ModEntities.'+type+':',count);
    check(proc+name,'execute','MobSpawnType.MOB_SUMMONED:',count);
    check(proc+name,'execute','EntityType.m_262496_:',count);
  };
  for(const c of [hound,leader])calls(entity+c,'lambda$init$0',rule);
  calls(entity+resident,null,rule,0);
  for(const c of [hound,resident]){
    check(entity+c,null,'BornInChaosV1ModEntities.DIRE_HOUND_LEADER:',0);
    calls(entity+c,null,hurt,0);
    calls(entity+c,null,spawn,0);
  }
  for(const marker of ['DREADHOUNDSPAWN','Level.f_46428_', 'String minecraft:is_overworld','String terralith:all_terralith_biomes'])
    check(proc+rule,'execute',marker);
  check(proc+rule,'execute','EntityType.m_262496_',0);
  calls(entity+leader,'m_6469_',hurt);
  calls(entity+leader,'m_6518_',spawn);
  for(const name of [spawn,hurt])summons(name,'DREAD_HOUND',2);
  for(const name of firelights)calls(entity+name,null,fire);
  check(proc+fire,'execute','LevelAccessor.m_7731_:',1);
  for(const grave of graves)calls(grave,'onDestroyedByPlayer','GraveDestroyerProcedure');
  check(proc+'GraveDestroyerProcedure','execute','String born_in_chaos_v1:grave_ravager');
  calls(block+'RottenSoilBlock','onDestroyedByPlayer',soil);
  check(proc+soil,'execute','Math.random:');
  summons(soil,'MAGGOT',1);
  calls(block+'InfernalEvilPumpkinSBlock','onDestroyedByPlayer',pumpkin);
  check(proc+pumpkin,'execute','BornInChaosV1ModParticleTypes.SOUL_FIRE:');
  check(proc+pumpkin,'execute','LevelAccessor.m_7731_:',0);
  summons(pumpkin,'SIR_PUMPKINHEAD',1);
  check(entity+'PumpkinSpiritEntity',null,'class net/minecraft/world/entity/monster/Monster');
  calls(entity+'PumpkinSpiritEntity',null,spirit);
  check(proc+spirit,'execute','Entity.m_6060_:');
  check(proc+spirit,'execute','Entity.m_146870_:');
  summons(spirit,'SEARED_SPIRIT_NOT_DESPAWN',1);
  const trigger=(blockName,name)=>({blockClass:asFile(block+blockName),procedure:asFile(proc+name)});
  return {
    houndPlacement:{entities:[hound,leader],predicate:rule,method:'lambda$init$0',
      overworldRequired:true,templateResidentUsesPredicate:false,resident:resident},
    leaderSummons:{parent:leader,child:'born_in_chaos_v1:dread_hound',spawnSites:2,hurtSites:2,
      calls:[spawn,hurt],reverseChainVerified:false},
    firelightDeathFire:{referencedBy:firelights.map(n=>asFile(entity+n)),procedure:asFile(proc+fire)},
    graveDestroyAdvancement:{callers:graves.map(asFile)},
    rottenSoilMaggot:trigger('RottenSoilBlock',soil),
    infernalPumpkinBoss:{...trigger('InfernalEvilPumpkinSBlock',pumpkin),soulFireParticle:true,directBlockWrite:false},
    pumpkinSpirit:{targetClass:'net.minecraft.world.entity.monster.Monster',onFireSummon:'born_in_chaos_v1:seared_spirit_not_despawn',
      procedure:asFile(proc+spirit)}
  };
}

module.exports={checkBic,checkHouses,checkTowers};
