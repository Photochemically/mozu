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

const {checkTowers,checkHouses,checkBic}=require('./verify-hooks.cjs');

const J=(jar,f)=>JSON.parse(jar.read(f));
const digest=(jar,f)=>crypto.createHash('sha256').update(jar.read(f)).digest('hex');

// 模板事实提取（与 audit-bic-structures.cjs 的计数口径一致）
function templateFacts(jar,nbtFile){
  const data=readNbt(jar.read(nbtFile));
  const entities={},spawners=[],loot={},villagers=[],stockedBlocks={};
  const special={}; // 特殊方块计数：lava/tnt/trapped_chest/redstone/rotten_soil/trigger_pumpkin/candle/composter/workstation/tombstone_block
  let filled=0;
  function bump(map,key){map[key]=(map[key]??0)+1;}
  function resident(nbt){
    assert.ok(nbt?.id,'Missing entity id in '+nbtFile);
    bump(entities,nbt.id);
    if(nbt.VillagerData)villagers.push({id:nbt.id,profession:nbt.VillagerData.profession,type:nbt.VillagerData.type,level:nbt.VillagerData.level});
    for(const passenger of nbt.Passengers??[])resident(passenger);
  }
  for(const e of data.entities??[])resident(e.nbt);
  for(const b of data.blocks??[]){
    const nm=data.palette[b.state].Name;
    if(nm==='minecraft:spawner'){
      spawners.push({
        customRules:b.nbt?.SpawnData?.custom_spawn_rules??null,
        current:b.nbt?.SpawnData?.entity?.id??null,
        potentials:(b.nbt?.SpawnPotentials??[]).map(p=>p.data?.entity?.id??null).sort(),
      });
    }
    if(b.nbt?.LootTable)bump(loot,b.nbt.LootTable);
    if(b.nbt?.Items?.length){filled++;bump(stockedBlocks,nm);}
    if(nm==='minecraft:lava')bump(special,'lava');
    if(nm==='minecraft:tnt')bump(special,'tnt');
    if(nm==='minecraft:trapped_chest'){
      bump(special,'trapped_chest');
      const [x,y,z]=b.pos;
      const below=dy=>data.blocks.find(k=>k.pos[0]===x&&k.pos[1]===y-dy&&k.pos[2]===z);
      if(data.palette[below(1)?.state]?.Name==='minecraft:bookshelf'&&data.palette[below(2)?.state]?.Name==='minecraft:tnt')
        bump(special,'bookshelf_over_tnt');
    }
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
    spawners,loot,filled,stockedBlocks:sortedKeys(stockedBlocks),special:sortedKeys(special),villagers,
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
function checkTowerLinks(id,set,st,pool,processor){
  for(const json of [set,st,pool,processor])assert.equal(moduleGate(json),'adventure',id);
  assert.deepEqual(set.structures,[{structure:id,weight:1}],id);
  assert.equal(st.type,'minecraft:jigsaw');
  assert.equal(st.size,1);
  assert.deepEqual(st.spawn_overrides,{},id);
  assert.deepEqual(st.biomes,{type:'forge:and',values:['#'+id,{type:'forge:not',value:'#minecraft:is_ocean'}]},id);
  assert.equal(st.start_pool,id);
  assert.equal(pool.name,id);
  assert.equal(pool.fallback,'minecraft:empty');
  assert.equal(pool.elements.length,1);
  const {element,weight}=pool.elements[0];
  assert.equal(weight,1);
  assert.equal(element.location,id);
  assert.equal(element.element_type,'minecraft:single_pool_element');
  assert.equal(element.projection,'rigid');
  assert.equal(element.processors,'apotheosis:item_frame_gems');
  assert.deepEqual(processor.processors,[{processor_type:element.processors}]);
}

function scanApotheosis(jar,pin,file){
  assert.equal(jar.sha256,pin.sha256.toLowerCase(),'Expected the pinned Apotheosis jar');
  const sets=[],templates={};
  const names=['tower_main','tower_leaf','tower_sand','tower_spruce'];
  const processor=J(jar,'data/apotheosis/worldgen/processor_list/item_frame_gems.json');
  const all=jar.names.filter(n=>n.startsWith('data/apotheosis/worldgen/structure_set/')&&n.endsWith('.json'));
  assert.deepEqual(all.sort(),names.map(n=>'data/apotheosis/worldgen/structure_set/'+n+'.json').sort());
  for(const s of names){
    const set=J(jar,'data/apotheosis/worldgen/structure_set/'+s+'.json');
    const st=J(jar,'data/apotheosis/worldgen/structure/'+s+'.json');
    const pool=J(jar,'data/apotheosis/worldgen/template_pool/'+s+'.json');
    checkTowerLinks('apotheosis:'+s,set,st,pool,processor);
    const elem=pool.elements[0];
    const nbtFile='data/apotheosis/structures/'+s+'.nbt';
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
  const chest=J(jar,'data/apotheosis/loot_tables/chests/tome_tower.json');
  const entries=chest.pools.flatMap(p=>p.entries);
  const affix=entries.find(e=>e.type==='apotheosis:random_affix_item');
  const gem=entries.find(e=>e.type==='apotheosis:random_gem');
  assert.ok(affix&&gem);
  const hooks={itemFrameGemsProcessor:{
    processorType:'apotheosis:item_frame_gems',
    effect:'展示框处理器调用随机宝石生成并写入物品，实际口袋抽取待实机。',
    evidence:checkTowers(file),confidence:'verified'
  },tomeTowerLoot:{affix,gem}};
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
function scanImmersiveEngineering(jar,pin,file){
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
      if(b.nbt?.LootTable){
        assert.equal(nm,'immersiveengineering:crate',nbtFile);
        loot[b.nbt.LootTable]=(loot[b.nbt.LootTable]??0)+1;
      }
      if(b.nbt?.Items?.length)filled++;
      if(Object.values(IE_PROF_BLOCKS).includes(nm))workstations[nm]=(workstations[nm]??0)+1;
    }
    assert.equal(jigsaws.length,1,nbtFile);
    assert.equal(jigsaws[0].name,'minecraft:building_entrance',nbtFile);
    assert.ok(workstations[expected]>0,nbtFile);
    assert.deepEqual(loot,{'immersiveengineering:chests/engineers_house':2},nbtFile);
    const expectedPool='minecraft:village/'+biome+'/streets';
    assert.ok(jigsaws[0].pool===expectedPool||jigsaws[0].pool==='minecraft:empty',
      'Unexpected jigsaw pool '+jigsaws[0].pool+' in '+nbtFile);
    assert.ok(!(jigsaws[0].pool==='minecraft:empty'&&['plains','desert'].includes(biome)),
      'plains/desert houses must keep a streets pool: '+nbtFile);
    houses.push({
      template:'immersiveengineering:village/houses/'+base,
      biome,profession:prof,workstation:expected,sha256:digest(jar,nbtFile),
      hasWorkstation:Object.keys(workstations).includes(expected),
      workstationCount:workstations[expected]??0,
      size:data.size,entities:sortedKeys(entities),spawners,loot,filled,
      jigsaw:{name:jigsaws[0].name,pool:jigsaws[0].pool,target:jigsaws[0].target},
    });
  }
  assert.equal(new Set(houses.map(h=>h.biome+'/'+h.profession)).size,25);
  const hooks={
    villagePoolInjection:{
      effect:'服务端数据加载触发标签更新时向村庄房屋池追加 5 群系 × 5 职业模板，RIGID 投影',
      evidence:checkHouses(file,jar,Object.keys(IE_PROF_BLOCKS)),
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
function scanBic(jar,pin,jarFile){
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
    assert.equal(id,sid);
    assert.equal(set.structures[0].weight,1);
    const structFile='data/born_in_chaos_v1/worldgen/structure/'+id.split(':')[1]+'.json';
    const st=J(jar,structFile);
    assert.equal(st.type,'minecraft:jigsaw',id);
    assert.equal(st.size,1,id);
    assert.deepEqual(st.spawn_overrides,{},id);
    assert.equal(st.start_pool,id);
    const pool=J(jar,'data/born_in_chaos_v1/worldgen/template_pool/'+st.start_pool.split(':')[1]+'.json');
    assert.equal(pool.fallback,'minecraft:empty',id);
    assert.equal(pool.elements.length,1,id);
    assert.equal(pool.name,id);
    assert.equal(pool.elements[0].weight,1);
    const elem=pool.elements[0].element;
    assert.match(elem.location,/^born_in_chaos_v1:[a-z0-9_]+$/);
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
  const hooks=checkBic(jarFile,jar);
  assert.equal(entries.length,23);
  assert.equal(new Set(entries.map(e=>e.template)).size,entries.length);
  return {namespace:'born_in_chaos_v1',entries,graveSetCount:graves.length,hooks};
}

// ---------- 结论表（审查决策，供测试与报告引用） ----------
const REVIEW={
  'apotheosis:tower_main':{verdict:'recommend_pocket',priority:'medium',summary:'主塔有陷阱箱，书架可能向下传递信号，须对照原生成。'},
  'apotheosis:tower_leaf':{verdict:'recommend_pocket',priority:'medium',summary:'普通箱，无 TNT。先验证同处理器的针叶塔。'},
  'apotheosis:tower_sand':{verdict:'recommend_pocket',priority:'medium',summary:'沙色塔同主塔，待验陷阱与结构损伤。'},
  'apotheosis:tower_spruce':{verdict:'recommend_pocket',priority:'high',summary:'优先做无 TNT 的单塔隔离试点，保留主世界原生成。'},
  'immersiveengineering:village/houses':{verdict:'keep_overworld',priority:'keep',summary:'职业房由村庄池注入，保留工作站和交易入口。'},
  'born_in_chaos_v1:mound_of_hounds':{verdict:'defer',priority:'medium',summary:'3 只常驻猎犬与 1 笼。普通猎犬放置谓词要求主世界，口袋笼出怪有阻断风险。未发现猎犬召领袖的直接证据。'},
  'born_in_chaos_v1:firewell':{verdict:'defer',priority:'medium',summary:'3 只萤火、熔岩与随机战利品箱，等待 P3 实机对照。'},
  'born_in_chaos_v1:farm':{verdict:'keep_overworld',priority:'low',summary:'保留农夫与堆肥桶。南瓜精灵主动目标包含 Monster，着火时有转化风险。'},
  'born_in_chaos_v1:infernal_pumpkin':{verdict:'defer',priority:'low',summary:'破坏触发首领召唤与灵魂火粒子，需专门处理结算。'},
  'born_in_chaos_v1:graves':{verdict:'keep_overworld',priority:'low',summary:'19 组墓碑，保留固定物品、毁墓进度及腐土交互。'},
};

function reviewFor(id){
  if(Object.hasOwn(REVIEW,id))return {...REVIEW[id]};
  if(id.startsWith('born_in_chaos_v1:grave'))return {...REVIEW['born_in_chaos_v1:graves']};
  throw Error('No review for '+id);
}

// ---------- 纯逻辑风险旗标（反例测试用）：只看事实与代码挂点，不用名称或刷怪笼有无下安全结论 ----------
// 已在本轮 23 个 BiC 模板中核实过的 born_in_chaos_v1 实体 ID；其余 BiC 实体一律标“未审查”。
const KNOWN_BIC_ENTITIES=new Set([
  'born_in_chaos_v1:dread_hound_not_despawn',
  'born_in_chaos_v1:dread_hound',
  'born_in_chaos_v1:firelight_not_despawn',
  'born_in_chaos_v1:pumpkin_spirit',
]);
function riskFlags(facts){
  const f=[];
  const has=(m,k)=>(m?.[k]??0)>0;
  if(facts.spawners&&facts.spawners.length>0)f.push('spawner');
  const ids=new Set(Object.keys(facts.entities??{}));
  for(const cage of facts.spawners??[]){
    if(!cage.current)f.push('missing_spawner_type');
    for(const id of [cage.current,...(cage.potentials??[])]){
      if(!id){f.push('missing_spawner_type');continue;}
      ids.add(id);
      if(id==='born_in_chaos_v1:dread_hound' && cage.customRules==null)f.push('overworld_placement_risk');
    }
  }
  for(const id of ids){
    if(id==='minecraft:villager')f.push('villager_present');
    if(id==='born_in_chaos_v1:dire_hound_leader')f.push('leader_summons_hounds');
    if(id==='born_in_chaos_v1:dread_hound_not_despawn')f.push('persistent_hounds');
    if(['born_in_chaos_v1:firelight','born_in_chaos_v1:firelight_not_despawn'].includes(id))f.push('fire_on_death_risk');
    if(id==='born_in_chaos_v1:pumpkin_spirit')f.push('burning_transformation');
    if(id.startsWith('born_in_chaos_v1:')&&!KNOWN_BIC_ENTITIES.has(id))f.push('unreviewed_entity:'+id);
  }
  if(has(facts.special,'trigger_pumpkin'))f.push('boss_summon_trigger');
  if(has(facts.special,'rotten_soil'))f.push('maggot_trigger');
  if(has(facts.special,'lava'))f.push('lava');
  if(has(facts.special,'bookshelf_over_tnt'))f.push('trapped_chest_signal_risk');
  if(has(facts.special,'tombstone_block'))f.push('grave_advancement');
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
  const pin=prefix=>{
    const rows=manifest.filter(row=>row.file.startsWith(prefix));
    assert.equal(rows.length,1,'Missing or ambiguous manifest entry '+prefix);
    return rows[0];
  };
  const sources=[];
  const jars={},files={};
  for(const prefix of ['Apotheosis-1.20.1-7.4.8','ImmersiveEngineering-1.20.1-10.2.0-183','born_in_chaos_']){
    const p=pin(prefix);
    const file=path.join(modsDir,p.file);
    const jar=archive(file);
    assert.equal(jar.sha256,p.sha256.toLowerCase(),'Expected the pinned jar '+p.file);
    sources.push({file:p.file,sha256:jar.sha256});
    jars[prefix]=jar;files[prefix]=file;
  }
  const apo=scanApotheosis(jars['Apotheosis-1.20.1-7.4.8'],pin('Apotheosis-1.20.1-7.4.8'),files['Apotheosis-1.20.1-7.4.8']);
  const ie=scanImmersiveEngineering(jars['ImmersiveEngineering-1.20.1-10.2.0-183'],pin('ImmersiveEngineering-1.20.1-10.2.0-183'),files['ImmersiveEngineering-1.20.1-10.2.0-183']);
  const bic=scanBic(jars['born_in_chaos_'],pin('born_in_chaos_'),files['born_in_chaos_']);
  const entries=[];
  for(const s of apo.sets){
    const t=apo.templates[s.set.split(':')[1]];
    entries.push({...reviewFor(s.set),id:s.set,group:'apotheosis_towers',risks:riskFlags(t),facts:{
      set:s,template:t,
    }});
  }
  entries.push({...reviewFor('immersiveengineering:village/houses'),id:'immersiveengineering:village/houses',group:'ie_villager_houses',risks:['village_pool','workstation_poi','loot_table'],facts:{houses:ie.houses}});
  for(const e of bic.entries){
    const key=e.set.split(':')[1];
    entries.push({...reviewFor(e.set),id:e.set,risks:riskFlags(e.facts),group:/^grave/.test(key)?'bic_graves':'bic_priority',facts:{set:e}});
  }
  entries.sort((a,b)=>a.id<b.id?-1:1);
  return {
    schema:2,
    scope:{
      reviewed:['apotheosis 塔（4 结构集/4 模板）','immersiveengineering 村庄职业房（25 模板）','born_in_chaos_v1 猎犬丘/火井','born_in_chaos_v1 农场/地狱南瓜/墓碑（19 结构集）'],
      excluded:['born_in_chaos_v1 马戏商队（bic-caravan 试点）','born_in_chaos_v1 瞭望塔（bic-lookout 试点）','born_in_chaos_v1 黑暗塔与高阶唤骨者（Codex 工作树）','apotheosis boss_1（四个结构集均未引用，其他用途待核）'],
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

module.exports={scan,checkTowerLinks,reviewFor,templateFacts,riskFlags,KNOWN_BIC_ENTITIES,IE_PROF_BLOCKS,REVIEW};
