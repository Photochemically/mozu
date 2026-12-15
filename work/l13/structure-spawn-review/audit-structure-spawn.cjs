// 建筑迁入口袋后的刷怪可行性审查：只读 pinned BiC 原件，逐笼追踪当前实体、候选与生成规则，
// 逐实体追踪放置注册、维度/群系/亮度/游戏规则条件与召唤/转化方向。不按名称猜测。
// 运行：MOZU_BIC_JAR=<锁定 BiC jar> [MOZU_DD_JAR=<锁定 DD jar>] node work/l13/structure-spawn-review/audit-structure-spawn.cjs [--write]
// 不带 --write 时与已提交 structure-spawn-review.json 逐字段比对。
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {archive,readNbt}=require('../audit-lib.cjs');

const REPORT=path.join(__dirname,'structure-spawn-review.json');
const POCKET={dimension:'dimdoors:dungeon_pockets',biome:'dimdoors:dangerous_black_void',fixedTime:6000,skylight:true};

function strings(buf){
  const out=new Set();let s='';
  for(let i=0;i<buf.length;i++){
    const c=buf[i];
    if(c>=32&&c<127)s+=String.fromCharCode(c);
    else{if(s.length>=4)out.add(s);s='';}
  }
  if(s.length>=4)out.add(s);
  return out;
}
const classStrings=(jar,name)=>jar.names.includes(name)?strings(jar.read(name)):null;
const has=(s,needle)=>!!s&&[...s].some(x=>x.includes(needle));

// ---------- 结构侧：模板实体与刷怪笼 ----------
function templateSpawnFacts(jar,nbtFile){
  const data=readNbt(jar.read(nbtFile));
  const entities={};const spawners=[];
  const bump=(m,k)=>{m[k]=(m[k]??0)+1;};
  for(const e of data.entities??[]){
    bump(entities,e.nbt.id);
    for(const r of e.nbt.Passengers??[])bump(entities,r.id);
  }
  for(const b of data.blocks??[]){
    if(data.palette[b.state].Name!=='minecraft:spawner')continue;
    const n=b.nbt;
    spawners.push({
      pos:b.pos,
      current:n.SpawnData?.entity?.id??null,
      potentials:(n.SpawnPotentials??[]).map(p=>({id:p.data?.entity?.id??null,weight:p.weight})).sort((a,b)=>a.id<b.id?-1:1),
      customSpawnRules:n.custom_spawn_rules?{blockLight:n.custom_spawn_rules.block_light_limit,skyLight:n.custom_spawn_rules.sky_light_limit}:null,
      spawnCount:n.SpawnCount,maxNearbyEntities:n.MaxNearbyEntities,
      requiredPlayerRange:n.RequiredPlayerRange,delay:[n.MinSpawnDelay,n.MaxSpawnDelay],
    });
  }
  return {size:data.size,entities:Object.fromEntries(Object.keys(entities).sort().map(k=>[k,entities[k]])),spawners};
}

// ---------- 实体侧：放置注册与条件过程 ----------
// 条件过程签名统一为 execute(LevelAccessor,double,double,double)->Z（BiC 1.7.5 生成模板）
function conditionFacts(jar,procedureClass){
  const cls=procedureClass.endsWith('.class')?procedureClass:procedureClass+'.class';
  const s=classStrings(jar,cls);
  if(!s)return {procedureClass,missing:true};
  const tags=[];
  for(const t of ['minecraft:is_overworld','terralith:all_terralith_biomes','soul_sand_valley','plains'])
    if(has(s,t))tags.push(t);
  const gamerule=(()=>{
    for(const g of ['DREADHOUNDSPAWN','RESTLESSSPIRITSPAWN','BABYSKELETONSPAWN','DECREPITSKELETONSPAWN','FIRELIGHTSPAWN','DIREHOUNDSPAWN'])
      if(has(s,g))return g;
    return null;
  })();
  return {
    procedureClass,
    missing:false,
    gamerule,
    dimensionCheck:has(s,'m_46472_')&&has(s,'f_46428_'),      // Level.dimension() == Level.OVERWORLD
    skyLightCheck:has(s,'m_46861_')&&has(s,'m_46803_'),       // canSeeSky + maxLocalRawBrightness
    excludes:['deep_dark','mushroom_fields'].filter(t=>has(s,t)),
    tags,
    // 非主世界分支允许的群系：字节码顺序即 soul_sand_valley 之后是否还有 plains
    nonOverworldBiomes:tags.filter(t=>t==='soul_sand_valley'||t==='plains'),
  };
}
// 实体类内引用的条件过程（放置谓词 lambda 或直接调用）
function linkedCondition(jar,entityClass,fallbackProcedures){
  const s=classStrings(jar,entityClass);
  if(!s)return null;
  const all=[...s].filter(x=>x.includes('NaturalnoieUsloviiePoiavlieniiaSushchnostiProcedure'));
  if(all.length===1)return all[0].split('/').pop();
  for(const p of fallbackProcedures)
    if(has(s,p))return p;
  return null;
}
const ENTITY_CLASS={
  'born_in_chaos_v1:dread_hound':'DreadHoundEntity',
  'born_in_chaos_v1:dread_hound_not_despawn':'DreadHoundNotDespawnEntity',
  'born_in_chaos_v1:dire_hound_leader':'DireHoundLeaderEntity',
  'born_in_chaos_v1:restless_spirit':'RestlessSpiritEntity',
  'born_in_chaos_v1:baby_skeleton':'BabySkeletonEntity',
  'born_in_chaos_v1:decrepit_skeleton':'DecrepitSkeletonEntity',
  'born_in_chaos_v1:firelight':'FirelightEntity',
  'born_in_chaos_v1:firelight_not_despawn':'FirelightNotDespawnEntity',
  'born_in_chaos_v1:pumpkin_spirit':'PumpkinSpiritEntity',
};
function entityFacts(jar,entityId,options={}){
  const cls=options.entityClass??('net/mcreator/borninchaosv/entity/'+(ENTITY_CLASS[entityId]??'')+'.class');
  const s=classStrings(jar,cls);
  if(!s)return {id:entityId,classFound:false,evidence:'insufficient'};
  const placementRegistered=has(s,'SpawnPlacements');
  const procedure=linkedCondition(jar,cls,options.fallbackProcedures??[]);
  const condition=procedure?conditionFacts(jar,'net/mcreator/borninchaosv/procedures/'+procedure):null;
  const summons=[];
  for(const p of ['DireHoundLeadercallProcedure','DirehoundleaderspawnProcedure','BonecallerSupRanProcedure','BonecallProcedure','BonescallerKoghdaSushchnostRanienaProcedure'])
    if(has(s,p))summons.push(p);
  const conversion=(()=>{
    // 实体类里的 tick 过程（PriObnovlieniiTakta）再查其转换目标（如：着火→灼烧之魂）。
    // 常量池字符串可能带长度前缀，先截取 net/mcreator 起的真实类名。
    const clean=x=>x.includes('net/mcreator')?x.slice(x.indexOf('net/mcreator')):x;
    const tickProcs=[...s].map(clean).filter(x=>x.includes('PriObnovlieniiTakta')&&x.endsWith('Procedure'));
    for(const p of tickProcs){
      const cls=p.includes('/')?p+'.class':'net/mcreator/borninchaosv/procedures/'+p+'.class';
      const ps=classStrings(jar,cls);
      if(!ps)continue;
      for(const t of ['SEARED_SPIRIT_NOT_DESPAWN','SEARED_SPIRIT','INFERNAL_SPIRIT'])
        if(has(ps,t))return {from:'born_in_chaos_v1:pumpkin_spirit',to:t.toLowerCase(),hook:p,evidence:{fireCheck:has(ps,'m_6060_'),discard:has(ps,'m_146870_')}};
    }
    for(const t of ['SEARED_SPIRIT_NOT_DESPAWN','SEARED_SPIRIT','INFERNAL_SPIRIT'])
      if(has(s,t))return {from:'born_in_chaos_v1:pumpkin_spirit',to:t.toLowerCase(),hook:'entity-class'};
    return null;
  })();
  return {id:entityId,classFound:true,placementRegistered,procedure,condition,summons,conversion};
}

// ---------- 判定：口袋内的笼生路径 ----------
// 原版 1.20.1 BaseSpawner（锁定的 SRG 字节码）：
//   m_253144_ getOrCreateNextSpawnData：候选表非空时只按候选加权抽取，current 仅作无候选回退；
//   m_151350_ delay：每次成功后重新按候选加权抽取；
//   m_151311_ serverTick：无 custom_spawn_rules 时调用 SpawnPlacements.m_217074_(type, level, SPAWNER, pos, random)
//     ——即实体注册的放置谓词；无放置注册的实体直接放行；custom_spawn_rules 存在时只查块光/天光区间与和平。
const VANILLA_LIGHT={
  'minecraft:spider':'light_dependent','minecraft:zombie':'light_dependent',
  'minecraft:cave_spider':'light_dependent','minecraft:stray':'light_dependent',
  'minecraft:vex':'allowed_any_light',
};
function classifySpawnerEntity(id,facts){
  if(VANILLA_LIGHT[id])return {id,verdict:VANILLA_LIGHT[id],reason:'原版放置谓词（Monster 亮度/任意亮度规则）'};
  if(facts===null)return {id,verdict:'insufficient',reason:'未识别的实体，需人工审查'};
  if(!facts.classFound)return {id,verdict:'insufficient',reason:'实体类缺失或版本不符'};
  if(!facts.placementRegistered)return {id,verdict:'allowed',reason:'无放置注册：笼生路径 checkSpawnRules 直接放行'};
  const c=facts.condition;
  if(!c||c.missing)return {id,verdict:'insufficient',reason:'条件过程缺失或未定位'};
  if(c.dimensionCheck&&c.nonOverworldBiomes.length===0)
    return {id,verdict:'rejected_dimension',reason:'谓词要求维度=主世界，口袋维度确定不满足'};
  if(c.dimensionCheck)
    return {id,verdict:c.nonOverworldBiomes.includes(POCKET.biome)?'allowed_biome_fallback':'rejected_biome',
      reason:'非主世界分支要求群系∈['+c.nonOverworldBiomes.join(',')+']，口袋群系='+POCKET.biome};
  if(!c.dimensionCheck&&c.skyLightCheck)
    return {id,verdict:'light_dependent',reason:'谓词按天光/亮度判定，口袋固定白昼且候选格部分露天'};
  if(!c.dimensionCheck&&!c.skyLightCheck)
    return {id,verdict:'allowed_gamerule',reason:'仅游戏规则门控（默认开启）'};
  return {id,verdict:'insufficient',reason:'未覆盖的谓词形态'};
}
// 笼生实际出怪实体：候选表非空时 = 候选；否则 = current
function effectiveSpawner(spawner){
  if(spawner.potentials.length>0)return spawner.potentials;
  return [{id:spawner.current,weight:1}];
}

// ---------- 自然生成路径 ----------
function addSpawns(jar){
  const J=f=>JSON.parse(jar.read(f));
  const out=[];
  for(const n of jar.names.filter(n=>n.endsWith('.json')&&n.includes('biome_modifier')).sort()){
    const j=J(n);
    if(j.type==='forge:add_spawns'&&j.spawners?.type)out.push({entity:j.spawners.type,biomes:j.biomes,weight:j.spawners.weight??1});
  }
  return out.sort((a,b)=>a.entity<b.entity?-1:1);
}

// ---------- 汇总 ----------
function scan(bicJar,ddJar){
  const STRUCTURES={
    mound_of_hounds:'data/born_in_chaos_v1/structures/mound_of_hounds.nbt',
    lookout_tower:'data/born_in_chaos_v1/structures/lookout_tower.nbt',
    dark_tower:'data/born_in_chaos_v1/structures/dark_tower.nbt',
    firewell:'data/born_in_chaos_v1/structures/firewell.nbt',
    mini_ferma:'data/born_in_chaos_v1/structures/mini_ferma.nbt',
  };
  const entityOptions={
    'born_in_chaos_v1:dread_hound':{fallbackProcedures:['DreadHoundSpProcedure']},
    'born_in_chaos_v1:dread_hound_not_despawn':{},
    'born_in_chaos_v1:dire_hound_leader':{fallbackProcedures:['DreadHoundSpProcedure']},
    'born_in_chaos_v1:restless_spirit':{},
    'born_in_chaos_v1:baby_skeleton':{},
    'born_in_chaos_v1:decrepit_skeleton':{},
    'born_in_chaos_v1:firelight':{},
    'born_in_chaos_v1:firelight_not_despawn':{},
    'born_in_chaos_v1:pumpkin_spirit':{},
  };
  const entities={};
  for(const id of Object.keys(entityOptions)){
    entities[id]=entityFacts(bicJar,id,entityOptions[id]);
  }
  const spawns=addSpawns(bicJar);
  const structures={};
  for(const [name,file] of Object.entries(STRUCTURES)){
    const t=templateSpawnFacts(bicJar,file);
    const spawnerReview=t.spawners.map(sp=>{
      const effective=effectiveSpawner(sp);
      return {...sp,effective,verdicts:effective.map(e=>classifySpawnerEntity(e.id,entities[e.id]??null)),
        customRulesPath:sp.customSpawnRules?'custom_rules_bypass_predicate':null};
    });
    structures[name]={...t,spawnerReview};
  }
  const dd={};
  if(ddJar){
    const J=f=>JSON.parse(ddJar.read(f));
    const dim=J('data/dimdoors/dimension/dungeon_pockets.json');
    dd.pocketDimension={biomeSource:dim.generator.biome_source,generator:dim.generator.type};
    dd.matchesExpectation=dim.generator.biome_source.biome===POCKET.biome;
  }
  return {
    schema:1,
    pocket:POCKET,
    ddEvidence:dd,
    structures,
    entities,
    addSpawns:spawns,
    vanillaSpawnerPath:{
      source:'joined-1.20.1-20230612.114412-srg.jar (ForgeGradle 缓存, 锁定 1.20.1)',
      facts:[
        'BaseSpawner.m_151311_ 在无 custom_spawn_rules 时调用 SpawnPlacements.m_217074_(type,level,SPAWNER,pos,random)，即执行实体放置谓词',
        'SpawnPlacements.m_217074_ 对无放置注册的实体直接返回 true',
        'BaseSpawner.m_253144_/m_151350_ 候选表非空时只按候选加权抽取，current 仅作无候选回退',
        '笼生路径不检查全局怪物上限；MaxNearbyEntities=6 按同类实体 AABB 计数；RequiredPlayerRange=16',
        '和平难度下非友好类笼直接跳过（m_151311_ 内 peaceful 检查）',
      ],
    },
  };
}

if(require.main===module){
  const bicFile=process.env.MOZU_BIC_JAR;
  if(!bicFile)throw Error('Set MOZU_BIC_JAR to the pinned BiC jar');
  const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
  const pin=manifest.find(p=>p.file.startsWith('born_in_chaos_'));
  const bicJar=archive(bicFile);
  assert.equal(bicJar.sha256,pin.sha256.toLowerCase(),'Expected the pinned BiC jar');
  let ddJar=null;
  if(process.env.MOZU_DD_JAR){
    const ddPin=manifest.find(p=>p.file.startsWith('dimdoors-'));
    ddJar=archive(process.env.MOZU_DD_JAR);
    assert.equal(ddJar.sha256,ddPin.sha256.toLowerCase(),'Expected the pinned dimdoors jar');
  }
  const result=scan(bicJar,ddJar);
  if(process.argv.length===3&&process.argv[2]==='--write'){
    fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  }else if(process.argv.length===2){
    assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  }else throw Error('Expected no options (check) or --write');
  const all=[];
  for(const [n,s] of Object.entries(result.structures))for(const r of s.spawnerReview)
    for(const v of r.verdicts)all.push(n+':'+v.id+':'+v.verdict);
  console.log('spawner verdicts:',all.length);
  for(const l of all)console.log(' ',l);
}
module.exports={scan,strings,classStrings,conditionFacts,entityFacts,classifySpawnerEntity,effectiveSpawner,templateSpawnFacts,addSpawns,POCKET,VANILLA_LIGHT};
