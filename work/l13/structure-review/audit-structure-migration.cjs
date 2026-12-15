// 非 WDA 建筑迁移审查：只读 pinned 本地 JAR，追踪实际结构链、模板事实与代码挂点，不按名称猜测。
// 运行：MOZU_MODS_DIR=<锁定 mods 目录> node work/l13/structure-review/audit-structure-migration.cjs [--write]
// 不带 --write 时与已提交的 structure-migration-review.json 逐字段比对，用于复跑校验。
'use strict';
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {archive,readNbt}=require('../audit-lib.cjs');

const REPORT=path.join(__dirname,'structure-migration-review.json');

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
// 常量池文本包含 needle 的类（相对 jar 内路径）
function classesReferencing(jar,needle){
  return jar.names.filter(n=>n.endsWith('.class'))
    .filter(n=>[...strings(jar.read(n))].some(x=>x.includes(needle)))
    .sort();
}
function firstReferencing(jar,needle){
  return classesReferencing(jar,needle)[0]??null;
}

const J=(jar,f)=>JSON.parse(jar.read(f));
const digest=(jar,f)=>crypto.createHash('sha256').update(jar.read(f)).digest('hex');

// 模板事实提取（与 audit-bic-structures.cjs 的计数口径一致）
function templateFacts(jar,nbtFile){
  const data=readNbt(jar.read(nbtFile));
  const entities={},spawners=[],loot={},villagers=[];
  const special={}; // 特殊方块计数：lava/tnt/trapped_chest/redstone/rotten_soil/trigger_pumpkin/candle/composter/workstation/tombstone_block
  let filled=0;
  function bump(map,key){map[key]=(map[key]??0)+1;}
  for(const e of data.entities??[]){
    bump(entities,e.nbt.id);
    if(e.nbt.VillagerData)villagers.push({id:e.nbt.id,profession:e.nbt.VillagerData.profession,type:e.nbt.VillagerData.type,level:e.nbt.VillagerData.level});
    for(const r of e.nbt.Passengers??[])bump(entities,r.id);
  }
  for(const b of data.blocks??[]){
    const nm=data.palette[b.state].Name;
    if(nm==='minecraft:spawner'){
      spawners.push({
        current:b.nbt?.SpawnData?.entity?.id??null,
        potentials:(b.nbt?.SpawnPotentials??[]).map(p=>p.data?.entity?.id??null).sort(),
      });
    }
    if(b.nbt?.LootTable)bump(loot,b.nbt.LootTable);
    if(b.nbt?.Items?.length)filled++;
    if(nm==='minecraft:lava')bump(special,'lava');
    if(nm==='minecraft:tnt')bump(special,'tnt');
    if(nm==='minecraft:trapped_chest')bump(special,'trapped_chest');
    if(/redstone|repeater|comparator|piston|dispenser|observer/.test(nm))bump(special,'redstone_components');
    if(nm==='born_in_chaos_v1:rotten_soil')bump(special,'rotten_soil');
    if(nm==='born_in_chaos_v1:infernal_evil_pumpkin_s')bump(special,'trigger_pumpkin');
    if(nm==='minecraft:candle')bump(special,'candle');
    if(nm==='minecraft:composter')bump(special,'composter');
    if(/^born_in_chaos_v1:tombstone_/.test(nm))bump(special,'tombstone_block');
    if(['minecraft:bell','minecraft:lectern'].includes(nm))bump(special,'vanilla_workstation');
  }
  return {
    sha256:digest(jar,nbtFile),
    size:data.size,
    entities:sortedKeys(entities),
    spawners,loot,filled,special:sortedKeys(special),villagers,
  };
}
function sortedKeys(o){return Object.fromEntries(Object.keys(o).sort().map(k=>[k,o[k]]));}

function moduleGate(structureJson){
  const conds=structureJson['forge:conditions'];
  if(!conds)return null;
  const mod=conds.find(c=>c.type==='apotheosis:module');
  return mod?mod.module:null;
}

// ---------- Apotheosis ----------
function scanApotheosis(jar,pin){
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),'Expected the pinned Apotheosis jar');
  const sets=[],templates={};
  const names=['tower_main','tower_leaf','tower_sand','tower_spruce'];
  for(const s of names){
    const setFile='data/apotheosis/worldgen/structure_set/'+s+'.json';
    const structFile='data/apotheosis/worldgen/structure/'+s+'.json';
    const poolFile='data/apotheosis/worldgen/template_pool/'+s+'.json';
    const nbtFile='data/apotheosis/structures/'+s+'.nbt';
    const set=J(jar,setFile),st=J(jar,structFile),pool=J(jar,poolFile);
    assert.equal(st.type,'minecraft:jigsaw');
    assert.equal(st.size,1);
    assert.deepEqual(st.spawn_overrides,{},s);
    const elem=pool.elements[0];
    assert.equal(elem.element.element_type,'minecraft:single_pool_element');
    assert.equal(elem.element.projection,'rigid');
    const f=templateFacts(jar,nbtFile);
    sets.push({
      set:'apotheosis:'+s,template:'apotheosis:'+s,sharedTemplate:false,
      biomes:st.biomes,heightmap:st.project_start_to_heightmap,
      terrainAdaptation:st.terrain_adaptation,placement:set.placement,
      moduleGate:moduleGate(st),processors:elem.element.processors,
    });
    templates[s]={...f,processors:elem.element.processors};
  }
  const tags={};
  for(const s of names)tags[s]=J(jar,'data/apotheosis/tags/worldgen/biome/'+s+'.json').values;
  const hooks={
    itemFrameGemsProcessor:{
      processorType:'apotheosis:item_frame_gems',
      effect:'structure placement 时向模板内 minecraft:item_frame 注入随机宝石（processEntity）',
      evidence:{
        processorClass:'dev/shadowsoffire/apotheosis/adventure/gen/ItemFrameGemsProcessor.class',
        registeredBy:firstReferencing(jar,'item_frame_gems'),
      },
      confidence:'inferred', // 宝石具体抽取规则未读字节码流，行为粒度待实机
    },
  };
  const unreferencedTemplates=jar.names
    .filter(n=>n.endsWith('.nbt')&&n.startsWith('data/apotheosis/structures/'))
    .filter(n=>!names.some(s=>n==='data/apotheosis/structures/'+s+'.nbt'))
    .map(n=>n.slice('data/apotheosis/structures/'.length,-4))
    .sort();
  return {namespace:'apotheosis',sets,templates,tags,hooks,unreferencedTemplates};
}

// ---------- Immersive Engineering ----------
const IE_PROF_BLOCKS={
  electrician:'immersiveengineering:circuit_table',
  engineer:'immersiveengineering:turntable',
  gunsmith:'immersiveengineering:workbench',
  machinist:'immersiveengineering:craftingtable',
  outfitter:'immersiveengineering:shader_banner',
};
function scanImmersiveEngineering(jar,pin){
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),'Expected the pinned ImmersiveEngineering jar');
  const houses=[];
  const files=jar.names.filter(n=>n.endsWith('.nbt')&&n.includes('/village/houses/')).sort();
  for(const nbtFile of files){
    const base=nbtFile.split('/').pop().slice(0,-4);
    const m=base.match(/^(desert|plains|savanna|snowy|taiga)_(electrician|engineer|gunsmith|machinist|outfitter)$/);
    assert.ok(m,'Unexpected house template '+nbtFile);
    const [,biome,prof]=m;
    const data=readNbt(jar.read(nbtFile));
    const expected=IE_PROF_BLOCKS[prof];
    const jigsaws=[],spawners=[],entities={},loot={},workstations={};
    let filled=0;
    for(const e of data.entities??[])entities[e.nbt.id]=(entities[e.nbt.id]??0)+1;
    for(const b of data.blocks??[]){
      const nm=data.palette[b.state].Name;
      if(nm==='minecraft:jigsaw')jigsaws.push(b.nbt);
      if(nm==='minecraft:spawner')spawners.push(b.nbt?.SpawnData?.entity?.id??null);
      if(b.nbt?.LootTable)loot[b.nbt.LootTable]=(loot[b.nbt.LootTable]??0)+1;
      if(b.nbt?.Items?.length)filled++;
      if(Object.values(IE_PROF_BLOCKS).includes(nm))workstations[nm]=(workstations[nm]??0)+1;
    }
    assert.equal(jigsaws.length,1,nbtFile);
    assert.equal(jigsaws[0].name,'minecraft:building_entrance',nbtFile);
    const expectedPool='minecraft:village/'+biome+'/streets';
    assert.ok(jigsaws[0].pool===expectedPool||jigsaws[0].pool==='minecraft:empty',
      'Unexpected jigsaw pool '+jigsaws[0].pool+' in '+nbtFile);
    assert.ok(!(jigsaws[0].pool==='minecraft:empty'&&['plains','desert'].includes(biome)),
      'plains/desert houses must keep a streets pool: '+nbtFile);
    houses.push({
      template:'immersiveengineering:village/houses/'+base,
      biome,profession:prof,workstation:expected,
      hasWorkstation:Object.keys(workstations).includes(expected),
      workstationCount:workstations[expected]??0,
      size:data.size,entities:sortedKeys(entities),spawners,loot,filled,
      jigsaw:{name:jigsaws[0].name,pool:jigsaws[0].pool,target:jigsaws[0].target},
    });
  }
  const hooks={
    villagePoolInjection:{
      effect:'启动注册期向原版村庄房屋池（plains/desert/savanna/snowy/taiga × 5 职业 = 25 件）追加单件模板，RIGID 投影',
      evidence:{
        registers:'blusunrize/immersiveengineering/common/world/Villages$Registers.class',
        poolAccessMixin:'blusunrize/immersiveengineering/mixin/accessors/TemplatePoolAccess.class',
        mixinJson:'immersiveengineering.mixins.json',
        heroGifts:['gameplay/hero_of_the_village/engineer','gameplay/hero_of_the_village/machinist','gameplay/hero_of_the_village/electrician','gameplay/hero_of_the_village/outfitter','gameplay/hero_of_the_village/gunsmith'],
      },
      noDataPackWorldgen:!jar.names.some(n=>n.endsWith('.json')&&n.startsWith('data/minecraft/worldgen/'))&&
        !jar.names.some(n=>n.endsWith('.json')&&n.startsWith('data/immersiveengineering/worldgen/')&&!/configured_feature|placed_feature/.test(n)),
      noConfigToggle:null, // jar 内无服务端配置样例文件；运行时生成的 config 无法从 jar 判定
      confidence:'verified', // 注入机制字节码核实；配置开关存在与否为推断
    },
  };
  return {namespace:'immersiveengineering',houses,professionWorkstations:IE_PROF_BLOCKS,hooks};
}

// ---------- Born in Chaos ----------
const BIC_PRIORITY=['mound_of_hounds','firewell','farm','infernal_pumpkin'];
function scanBic(jar,pin){
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),'Expected the pinned BiC jar');
  const setPrefix='data/born_in_chaos_v1/worldgen/structure_set/';
  const setId=f=>'born_in_chaos_v1:'+f.slice(setPrefix.length,-5);
  const graves=[];
  const entries=[];
  for(const file of jar.names.filter(f=>f.startsWith(setPrefix)&&f.endsWith('.json')).sort()){
    const sid=setId(file);
    if(!BIC_PRIORITY.includes(sid.split(':')[1])&&!/^grave/.test(sid.split(':')[1]))continue;
    const set=J(jar,file);
    assert.equal(set.structures.length,1,file);
    const id=set.structures[0].structure;
    const structFile='data/born_in_chaos_v1/worldgen/structure/'+id.split(':')[1]+'.json';
    const st=J(jar,structFile);
    assert.equal(st.type,'minecraft:jigsaw',id);
    assert.equal(st.size,1,id);
    assert.deepEqual(st.spawn_overrides,{},id);
    const pool=J(jar,'data/born_in_chaos_v1/worldgen/template_pool/'+st.start_pool.split(':')[1]+'.json');
    assert.equal(pool.fallback,'minecraft:empty',id);
    assert.equal(pool.elements.length,1,id);
    const elem=pool.elements[0].element;
    assert.equal(elem.element_type,'minecraft:single_pool_element',id);
    assert.equal(elem.projection,'rigid',id);
    const nbtFile='data/born_in_chaos_v1/structures/'+elem.location.split(':')[1]+'.nbt';
    const f=templateFacts(jar,nbtFile);
    const rec={
      set:sid,template:elem.location,sharedTemplate:false,
      biomes:st.biomes,heightmap:st.project_start_to_heightmap,
      terrainAdaptation:st.terrain_adaptation,placement:set.placement,
      facts:f,
    };
    entries.push(rec);
    if(/^grave/.test(sid.split(':')[1]))graves.push(rec);
  }
  const hooks={
    dreadHoundChainSummon:{
      effect:'猎犬 tick 走 DreadHoundSpProcedure，领袖实体挂 DireHoundLeadercallProcedure/DirehoundleaderspawnProcedure：领袖 MOB_SUMMONED 再召 dread_hound，构成召唤链',
      evidence:{
        houndTickCallers:classesReferencing(jar,'DreadHoundSpProcedure'),
        leaderCallCallers:classesReferencing(jar,'DireHoundLeadercallProcedure'),
        leaderSpawnCallers:classesReferencing(jar,'DirehoundleaderspawnProcedure'),
        leaderDeathProcedure:'net/mcreator/borninchaosv/procedures/DireHoundLeaderPriGibieliSushchnostiProcedure.class',
      },
      confidence:'verified', // 调用链存在；触发条件与频率未逐条还原
    },
    firelightDeathFire:{
      effect:'萤火死亡时在其位置写火焰方块（FirelightDeathTimeIsReachedProcedure）；口袋内由 P3 离线补丁拦截，待实机',
      evidence:{
        referencedBy:classesReferencing(jar,'FirelightDeathTimeIsReachedProcedure').filter(c=>c.endsWith('Entity.class')),
        priorReview:'work/l13/audit/special-mob-compat-p3-review.json',
      },
      confidence:'verified',
    },
    graveDestroyAdvancement:{
      effect:'玩家破坏墓碑方块时授予成就 born_in_chaos_v1:grave_ravager（GraveDestroyerProcedure）',
      evidence:{callers:classesReferencing(jar,'GraveDestroyerProcedure').slice(0,8)},
      confidence:'verified',
    },
    rottenSoilMaggot:{
      effect:'玩家破坏 rotten_soil 时按概率 MOB_SUMMONED 生成 maggot，并掉落物品（RottenSoilPriRazrushieniiBlokaIghrokomProcedure）',
      evidence:{blockClass:'net/mcreator/borninchaosv/block/RottenSoilBlock.class',procedure:'net/mcreator/borninchaosv/procedures/RottenSoilPriRazrushieniiBlokaIghrokomProcedure.class'},
      confidence:'verified',
    },
    infernalPumpkinBoss:{
      effect:'玩家破坏 infernal_evil_pumpkin_s 时：播放 wither.spawn 音效、放置灵魂火、MOB_SUMMONED 召唤 Sir Pumpkinhead',
      evidence:{blockClass:'net/mcreator/borninchaosv/block/InfernalEvilPumpkinSBlock.class',procedure:'net/mcreator/borninchaosv/procedures/InfernalEvilPumpkinSKoghdaBlokRazrushienIghrokomProcedure.class'},
      confidence:'verified',
    },
    pumpkinSpiritHostile:{
      effect:'pumpkin_spirit（60 血）带攻击目标：HurtByTarget + NearestAttackableTarget + 近战攻击，WaterAvoidingRandomStroll 机动',
      evidence:{entityClass:'net/mcreator/borninchaosv/entity/PumpkinSpiritEntity.class'},
      confidence:'verified',
    },
  };
  return {namespace:'born_in_chaos_v1',entries,graveSetCount:graves.length,hooks};
}

// ---------- 结论表（审查决策，供测试与报告引用） ----------
const REVIEW={
  'apotheosis:tower_main':{verdict:'recommend_pocket',priority:'high',summary:'神化塔：纯战利品塔，无刷怪笼/预置敌怪/事件触发；宝石展示框+词缀宝箱；陷阱箱下 4 块 TNT 被书架隔断（推断不导通，待实机）。建议作为下一个非 WDA 试点。'},
  'apotheosis:tower_leaf':{verdict:'recommend_pocket',priority:'high',summary:'丛林/沼泽/繁茂群系塔，无 TNT，普通箱。与主塔同管线。'},
  'apotheosis:tower_sand':{verdict:'recommend_pocket',priority:'high',summary:'沙色塔，与主塔同布局含 TNT+陷阱箱。'},
  'apotheosis:tower_spruce':{verdict:'recommend_pocket',priority:'high',summary:'针叶塔 11×25×11，无 TNT，普通箱+灵魂灯笼。建议最先试点的安全款。'},
  'immersiveengineering:village/houses':{verdict:'keep_overworld',priority:'keep',summary:'IE 五职业村庄房：功能性建筑（工作站 POI），无刷怪/事件；代码注入原版村庄池且无数据包覆盖；屏蔽会破坏五职业自然生成。'},
  'born_in_chaos_v1:mound_of_hounds':{verdict:'recommend_pocket',priority:'medium',summary:'猎犬丘：沙漠小型遭遇，3 只不消失猎犬+1 笼；猎犬代码链式召唤（领袖）。无地形破坏证据。迁入前需先审 dread_hound/dire_hound_leader 实体与账本交互。'},
  'born_in_chaos_v1:firewell':{verdict:'defer',priority:'medium',summary:'火井：3 只萤火（死亡写火，P3 离线拦截待实机）+熔岩+暗金属箱。等 P3 萤火工程门实机通过后迁入；此前保持原地。'},
  'born_in_chaos_v1:farm':{verdict:'keep_overworld',priority:'low',summary:'农场：农夫村民+堆肥桶功能建筑；南瓜精灵 60 血敌怪；低值战利品。保留原地，迁移需先审 pumpkin_spirit。'},
  'born_in_chaos_v1:infernal_pumpkin':{verdict:'defer',priority:'low',summary:'地狱南瓜：破坏触发 Sir Pumpkinhead 首领召唤+灵魂火。首领未审查未入预算名单，暂缓。'},
  'born_in_chaos_v1:graves':{verdict:'keep_overworld',priority:'low',summary:'19 组墓碑：固定物品宝箱（暗金属等材料）、毁墓成就 grave_ravager、腐土概率刷 maggot。屏蔽会切断成就与固定材料来源，迁移价值低。'},
};
const DEFAULTS={verdict:'keep_overworld',priority:'low',summary:''};

function reviewFor(id){
  const direct=REVIEW[id];
  if(direct)return {...DEFAULTS,...direct};
  if(id.startsWith('born_in_chaos_v1:grave'))return {...DEFAULTS,...REVIEW['born_in_chaos_v1:graves']};
  if(id.startsWith('apotheosis:tower_'))return {...DEFAULTS,...REVIEW[id]};
  throw Error('No review for '+id);
}

// ---------- 纯逻辑风险旗标（反例测试用）：只看事实与代码挂点，不用名称或刷怪笼有无下安全结论 ----------
// 已在本轮 23 个 BiC 模板中核实过的 born_in_chaos_v1 实体 ID；其余 BiC 实体一律标“未审查”。
const KNOWN_BIC_ENTITIES=new Set([
  'born_in_chaos_v1:dread_hound_not_despawn',
  'born_in_chaos_v1:firelight_not_despawn',
  'born_in_chaos_v1:pumpkin_spirit',
]);
function riskFlags(facts){
  const f=[];
  const has=(m,k)=>(m?.[k]??0)>0;
  if(facts.spawners&&facts.spawners.length>0)f.push('spawner');
  for(const id of Object.keys(facts.entities??{})){
    if(id==='minecraft:villager')f.push('villager_present');
    if(id.includes('dread_hound'))f.push('chain_summon_risk');
    if(id.includes('firelight'))f.push('fire_on_death_risk');
    if(id==='born_in_chaos_v1:pumpkin_spirit')f.push('hostile_spirit');
    if(id.startsWith('born_in_chaos_v1:')&&!KNOWN_BIC_ENTITIES.has(id))f.push('unreviewed_entity:'+id);
  }
  if(has(facts.special,'trigger_pumpkin'))f.push('boss_summon_trigger');
  if(has(facts.special,'rotten_soil'))f.push('maggot_trigger');
  if(has(facts.special,'lava'))f.push('lava');
  if(has(facts.special,'tnt'))f.push('tnt');
  if(has(facts.special,'composter'))f.push('workstation_poi');
  if(facts.villagers&&facts.villagers.length>0)f.push('villager_poi');
  if(facts.loot&&Object.keys(facts.loot).length>0)f.push('loot_table');
  if(facts.filled&&facts.filled>0)f.push('fixed_loot');
  return [...new Set(f)].sort();
}

// ---------- 汇总 ----------
function scan(modsDir,manifest){
  assert.ok(fs.statSync(modsDir).isDirectory(),'MOZU_MODS_DIR must be a directory');
  const pin=(prefix)=>manifest.find(p=>p.file.startsWith(prefix));
  const sources=[];
  const jars={};
  for(const prefix of ['Apotheosis-1.20.1-7.4.8','ImmersiveEngineering-1.20.1-10.2.0-183','born_in_chaos_']){
    const p=pin(prefix);
    const file=path.join(modsDir,p.file);
    const jar=archive(file);
    assert.equal(jar.sha256,p.sha256.toLowerCase(),'Expected the pinned jar '+p.file);
    sources.push({file:p.file,sha256:jar.sha256});
    jars[prefix]=jar;
  }
  const apo=scanApotheosis(jars['Apotheosis-1.20.1-7.4.8'],pin('Apotheosis-1.20.1-7.4.8'));
  const ie=scanImmersiveEngineering(jars['ImmersiveEngineering-1.20.1-10.2.0-183'],pin('ImmersiveEngineering-1.20.1-10.2.0-183'));
  const bic=scanBic(jars['born_in_chaos_'],pin('born_in_chaos_'));
  const entries=[];
  for(const s of apo.sets){
    const t=apo.templates[s.set.split(':')[1]];
    entries.push({...reviewFor(s.set),id:s.set,group:'apotheosis_towers',facts:{
      set:s,template:t,
    }});
  }
  entries.push({...reviewFor('immersiveengineering:village/houses'),id:'immersiveengineering:village/houses',group:'ie_villager_houses',facts:{houses:ie.houses}});
  for(const e of bic.entries){
    const key=e.set.split(':')[1];
    const revId=key==='farm'?'born_in_chaos_v1:farm':e.set;
    entries.push({...reviewFor(revId),id:e.set,group:/^grave/.test(key)?'bic_graves':'bic_priority',facts:{set:e}});
  }
  entries.sort((a,b)=>a.id<b.id?-1:1);
  return {
    schema:1,
    scope:{
      reviewed:['apotheosis 塔（4 结构集/4 模板）','immersiveengineering 村庄职业房（25 模板）','born_in_chaos_v1 猎犬丘/火井','born_in_chaos_v1 农场/地狱南瓜/墓碑（19 结构集）'],
      excluded:['born_in_chaos_v1 马戏商队（bic-caravan 试点）','born_in_chaos_v1 瞭望塔（bic-lookout 试点）','born_in_chaos_v1 黑暗塔与高阶唤骨者（Codex 工作树）','apotheosis boss_1（无结构集，代码用途）'],
    },
    sources,
    evidence:{
      apotheosis:apo,
      immersiveengineering:{hooks:ie.hooks,professionWorkstations:IE_PROF_BLOCKS},
      bornInChaos:{hooks:bic.hooks},
    },
    entries,
  };
}

if(require.main===module){
  const modsDir=process.env.MOZU_MODS_DIR;
  if(!modsDir)throw Error('Set MOZU_MODS_DIR to the pinned mods directory');
  const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
  const result=scan(modsDir,manifest);
  if(process.argv.length===3&&process.argv[2]==='--write'){
    fs.writeFileSync(REPORT,JSON.stringify(result,null,2)+'\n');
  }else if(process.argv.length===2){
    assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')));
  }else throw Error('Expected no options (check) or --write');
  console.log('review entries:',result.entries.length,
    '| towers:',result.evidence.apotheosis.sets.length,
    '| ie houses:',result.entries.find(e=>e.group==='ie_villager_houses').facts.houses.length,
    '| bic sets:',result.entries.filter(e=>e.group.startsWith('bic_')).length);
}

module.exports={scan,strings,classesReferencing,templateFacts,riskFlags,KNOWN_BIC_ENTITIES,IE_PROF_BLOCKS,REVIEW};
