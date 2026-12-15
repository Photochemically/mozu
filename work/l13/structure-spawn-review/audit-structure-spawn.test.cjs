'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {scan,inputs,pinned,templateSpawnFacts,spawnerFacts,classifySpawnerEntity,phases,review,
  addSpawns,pocketFacts,POCKET}=require('./audit-structure-spawn.cjs');
const {predicateFor,verifyBic}=require('./verify-spawner-paths.cjs');
const args=inputs(), {mods}=args;
const suite=available=>available?test:test.skip;
const bic=suite(mods.BIC.file),dd=suite(mods.DD.file);
const full=suite(mods.BIC.file&&mods.DD.file&&mods.APO.file&&fs.existsSync(args.forge));
let source,report,linked;
const jar=()=>source??=pinned(mods.BIC);
const result=()=>report??=scan(args);
const entities=()=>linked??=(report?.entities??(jar(),verifyBic(mods.BIC.file)));
const facts=(id,condition)=>({classFound:true,id,placementRegistered:true,condition});
const name=id=>'born_in_chaos_v1:'+id;
const spawner=(data,pool=[],delay=0,flags={})=>spawnerFacts({Delay:delay,SpawnData:data,
  SpawnPotentials:pool.map(x=>({weight:1,data:x})),...flags},[0,1,2]);
const data=id=>({entity:{id}});
const current=data(name('restless_spirit')),next=data('minecraft:vex');
const ids=items=>items.map(e=>e.id);

test('保存的当前实体优先，非空池只在重置或缺当前数据时抽取',()=>{
  for(const delay of [0,75]){
    const s=phases(spawner(current,[next],delay));
    assert.deepEqual(ids(s.first),[current.entity.id]);
    assert.deepEqual(ids(s.afterReset),[next.entity.id]);
  }
  assert.deepEqual(ids(phases(spawner(current,[next],-1)).first),[next.entity.id]);
  assert.deepEqual(ids(phases(spawner(undefined,[next])).first),[next.entity.id]);
});
test('空池保留当前项，零权重不被抽取，负权重拒绝',()=>{
  const s=spawner(current);
  assert.deepEqual(phases(s).afterReset,phases(s).first);
  const potentials=[{weight:0,data:next},{weight:3,data:current}];
  const afterReset=phases(spawnerFacts({SpawnPotentials:potentials},[1,2,3])).afterReset;
  assert.deepEqual(ids(afterReset),[current.entity.id]);
  assert.equal(afterReset[0].weight,3);
  assert.throws(()=>spawnerFacts({SpawnPotentials:[{weight:-1,data:current}]},[0,0,0]));
});
test('当前与后续候选各读自己的 custom_spawn_rules，根层同名键无效',()=>{
  const rules={block_light_limit:{min_inclusive:2,max_inclusive:7}};
  const custom={...current,custom_spawn_rules:rules};
  const a=review(spawner(custom,[next]),{});
  assert.deepEqual(a.customSpawnRules,rules);
  assert.equal(a.first[0].verdict,'custom_light_limits');
  assert.equal(a.afterReset[0].verdict,'light_dependent');
  const b=review(spawner(next,[custom],0,{custom_spawn_rules:rules}),{});
  assert.equal(b.first[0].verdict,'light_dependent');
  assert.equal(b.afterReset[0].verdict,'custom_light_limits');
  assert.equal(review(spawner({...current,custom_spawn_rules:{}}),{}).first[0].verdict,'custom_light_limits');
});
test('神化忽略条件和忽略亮度不能复用未改造笼结论',()=>{
  const vote=(flags,entry=current)=>review(spawner(entry,[],0,flags),{}).first[0].verdict;
  assert.equal(vote({ignore_conditions:1}),'ignores_conditions');
  assert.equal(vote({ignore_light:1}),'modified_light_requires_review');
  assert.equal(vote({ignore_light:1},{...current,custom_spawn_rules:{}}),'custom_ignore_light');
});
test('原版五种笼怪都需要黑暗，恼鬼的 NO_RESTRICTIONS 不能替代谓词',()=>{
  for(const id of ['spider','zombie','cave_spider','stray','vex'])
    assert.equal(classifySpawnerEntity('minecraft:'+id,null).verdict,'light_dependent');
});
test('不接受伪造的 VEX 常量池命中或无法验证的 bootstrap',()=>{
  assert.throws(()=>predicateFor('EntityType.VEX NO_RESTRICTIONS Monster.checkMonsterSpawnRules','VEX'));
  assert.throws(()=>predicateFor('Field net/minecraft/world/entity/EntityType.VEX:\nInvokeDynamic #7:test:\nregister:','VEX'));
});
test('未知实体、身份错配、未解析条件均保留证据不足',()=>{
  for(const evidence of [null,{},facts('x',null),facts('x',{}),facts('other',{dimensionCheck:true,nonOverworldBiomes:[]})])
    assert.equal(classifySpawnerEntity('x',evidence).verdict,'insufficient');
});
test('没有 BiC 注册不代表 Forge 一定生成',()=>{
  assert.equal(classifySpawnerEntity('x',{id:'x',classFound:true,placementRegistered:false}).verdict,'no_bic_predicate');
});
test('维度拒绝、群系拒绝、群系符合但有其他检查分开记录',()=>{
  const vote=nonOverworldBiomes=>classifySpawnerEntity('x',facts('x',{dimensionCheck:true,nonOverworldBiomes})).verdict;
  assert.equal(vote([]),'rejected_dimension');
  assert.equal(vote(['minecraft:soul_sand_valley','minecraft:plains']),'rejected_biome');
  assert.equal(vote([POCKET.biome]),'conditional_biome_match');
});
test('仅游戏规则门控不等于放行',()=>{
  assert.equal(classifySpawnerEntity('x',facts('x',{dimensionCheck:false,skyLightCheck:false,gamerule:'RULE'})).verdict,'gamerule_dependent');
});
test('维度类型变更不能继续沿用固定正午结论',()=>{
  const fixture={read:key=>JSON.stringify(key.includes('dimension_type')?{has_skylight:true,fixed_time:18000,monster_spawn_block_light_limit:0}:
    {type:POCKET.type,generator:{type:POCKET.generator,biome_source:{biome:POCKET.biome,type:'minecraft:fixed'}}})};
  assert.throws(()=>pocketFacts(fixture));
});
test('单个与数组形式的生物群系注入均读入',()=>{
  const ads=addSpawns({names:['biome_modifier/m.json','biome_modifier/n.json'],read:key=>JSON.stringify({
    type:'forge:add_spawns',biomes:'x',spawners:key.endsWith('/m.json')?[{type:'z'},{type:'a'}]:{type:'b'}})});
  assert.deepEqual(ads.map(e=>e.entity),['a','b','z']);
});
full('完整清单与三份锁定原件和 Forge 实际方法一致',()=>{
  const r=result();
  assert.deepEqual(r,JSON.parse(fs.readFileSync(path.join(__dirname,'structure-spawn-review.json'),'utf8')));
  assert.equal(r.paths.predicates['minecraft:vex'],'Monster.checkMonsterSpawnRules');
  assert.equal(r.paths.apotheosis.failedPlacementAdvancesPool,false);
});
bic('12 个刷怪笼的 current/候选/无自定义规则与原件一致',()=>{
  const j=jar();
  const want={
    mound_of_hounds:[['born_in_chaos_v1:dread_hound',[]]],
    lookout_tower:[['born_in_chaos_v1:restless_spirit',[]],['minecraft:spider',['minecraft:spider']],['born_in_chaos_v1:restless_spirit',['minecraft:vex']]],
    dark_tower:[['born_in_chaos_v1:baby_skeleton',[]],['minecraft:zombie',['minecraft:zombie']],['born_in_chaos_v1:decrepit_skeleton',[]],['minecraft:spider',['minecraft:spider']],['minecraft:cave_spider',['minecraft:cave_spider']],['minecraft:stray',['minecraft:stray']],['minecraft:vex',['minecraft:vex']],['minecraft:spider',['minecraft:spider']]],
    firewell:[],
    mini_ferma:[],
  };
  for(const [name,list] of Object.entries(want)){
    const f=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/'+({mound_of_hounds:'mound_of_hounds',lookout_tower:'lookout_tower',dark_tower:'dark_tower',firewell:'firewell',mini_ferma:'mini_ferma'})[name]+'.nbt');
    assert.equal(f.spawners.length,list.length,name);
    f.spawners.forEach((sp,i)=>{
      assert.equal(sp.current,list[i][0],name+'#'+i);
      assert.deepEqual(sp.potentials.map(p=>p.id),list[i][1],name+'#'+i);
      assert.equal(sp.customSpawnRules,null,name+'#'+i+' 不得携带 custom_spawn_rules');
      assert.equal(sp.spawnCount,4,name+'#'+i);
      assert.equal(sp.maxNearbyEntities,6,name+'#'+i);
      assert.equal(sp.requiredPlayerRange,16,name+'#'+i);
    });
  }
});

bic('瞭望塔顶笼的 Delay=0，首次尝试不安之魂，重置候选才是恼鬼',()=>{
  const top=templateSpawnFacts(jar(),'data/born_in_chaos_v1/structures/lookout_tower.nbt').spawners.find(s=>s.pos[1]===31);
  assert.equal(top.initialDelay,0);
  assert.deepEqual(ids(phases(top).first),[name('restless_spirit')]);
  assert.deepEqual(ids(phases(top).afterReset),['minecraft:vex']);
});
full('12 笼各自的实际谓词，五笼初始受阻，两塔均含真实灯笼',()=>{
  const {structures:s}=result();
  const votes=key=>s[key].spawnerReview.map(r=>r.first[0].verdict);
  assert.deepEqual(votes('mound_of_hounds'),['rejected_dimension']);
  assert.deepEqual(votes('lookout_tower'),['rejected_biome','light_dependent','rejected_biome']);
  assert.deepEqual(votes('dark_tower'),['rejected_biome','light_dependent','rejected_biome',...Array(5).fill('light_dependent')]);
  assert.equal(s.lookout_tower.lanterns.length,6);
  assert.equal(s.dark_tower.lanterns.length,7);
  for(const r of Object.values(s).flatMap(x=>x.spawnerReview)){
    assert.equal(r.ignoreLight||r.ignoreConditions,false);
    assert.ok(r.potentials.every(x=>x.customSpawnRules===null));
    assert.equal(r.spawnRange,4);
    assert.deepEqual(r.delay,[200,800]);
  }
});
bic('九个 BiC 注册链和四种多条件谓词只按实际指令判定',()=>{
  const e=entities();
  assert.equal(Object.keys(e).length,9);
  for(const id of ['dread_hound','dire_hound_leader','restless_spirit','baby_skeleton','decrepit_skeleton']){
    const c=e[name(id)].condition;
    assert.equal(c.dimensionCheck,true);
    assert.equal(c.skyLightCheck,true);
    assert.deepEqual(c.nonOverworldBiomes,id.includes('hound')?[]:
      id==='restless_spirit'?['minecraft:soul_sand_valley']:['minecraft:soul_sand_valley','minecraft:plains']);
  }
  for(const id of ['dread_hound_not_despawn','firelight_not_despawn','pumpkin_spirit'])
    assert.equal(e[name(id)].placementRegistered,false);
  assert.equal(e[name('firelight')].condition.dimensionCheck,false);
});
bic('领袖两个过程实际召普通猎犬，非反向',()=>{
  const e=entities();
  assert.deepEqual(e[name('dire_hound_leader')].summons.map(v=>v.to),[name('dread_hound'),name('dread_hound')]);
  for(const id of ['dread_hound','dread_hound_not_despawn'])assert.deepEqual(e[name(id)].summons,[]);
});
bic('南瓜精灵着火转化确有召唤与移除调用',()=>{
  const c=entities()[name('pumpkin_spirit')].conversion;
  assert.equal(c.to,name('seared_spirit_not_despawn'));
  assert.equal(c.reason,'MOB_SUMMONED');
  assert.equal(c.when,'on_fire');
});
bic('默认游戏规则仅认匹配的注册调用',()=>{
  const rules=Object.values(entities()).filter(e=>e.condition?.defaultEnabled).map(e=>e.condition.gamerule);
  assert.deepEqual([...new Set(rules)].sort(),['BABYSKELETONSPAWN','DECREPITSKELETONSPAWN','DREADHOUNDSPAWN','FIRELIGHTSPAWN','RESTLESSSPIRITSPAWN']);
});
dd('口袋固定群系、天光、时间和方块光上限与 DD 原件一致',()=>{
  assert.deepEqual(pocketFacts(pinned(mods.DD)),POCKET);
});
bic('自然路径：猎犬/领袖/不安之魂/幼年骷髅/衰朽骷髅 forge:any 注入，萤火只注入下界，南瓜精灵无注入',()=>{
  const j=jar();
  const map=new Map(addSpawns(j).map(a=>[a.entity,a.biomes]));
  for(const id of ['dread_hound','dire_hound_leader','restless_spirit','baby_skeleton','decrepit_skeleton'])
    assert.deepEqual(map.get('born_in_chaos_v1:'+id),{type:'forge:any'},id);
  assert.deepEqual(map.get('born_in_chaos_v1:firelight'),['crimson_forest','nether_wastes']);
  assert.equal(map.has('born_in_chaos_v1:pumpkin_spirit'),false);
});
bic('模板预置实体构成：猎犬丘 3 不消失猎犬、火井 3 萤火、农场农夫村民+南瓜精灵',()=>{
  const j=jar();
  const mound=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/mound_of_hounds.nbt');
  assert.deepEqual(mound.entities,{'born_in_chaos_v1:dread_hound_not_despawn':3});
  const well=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/firewell.nbt');
  assert.deepEqual(well.entities,{'born_in_chaos_v1:firelight_not_despawn':3});
  const farm=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/mini_ferma.nbt');
  assert.deepEqual(farm.entities,{'born_in_chaos_v1:pumpkin_spirit':1,'minecraft:villager':1});
});
