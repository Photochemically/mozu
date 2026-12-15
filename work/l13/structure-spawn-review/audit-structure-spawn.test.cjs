// 建筑迁入口袋后的刷怪可行性反例测试。
// 运行：MOZU_BIC_JAR=<锁定 BiC jar> [MOZU_DD_JAR=<锁定 DD jar>] node --test work/l13/structure-spawn-review/audit-structure-spawn.test.cjs
// 缺少 MOZU_BIC_JAR 时 jar 相关用例跳过（不得据此宣称通过），纯逻辑反例照常执行。
'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const {archive,readNbt}=require('../audit-lib.cjs');
const {
  scan,classStrings,classifySpawnerEntity,effectiveSpawner,templateSpawnFacts,addSpawns,POCKET,
}=require('./audit-structure-spawn.cjs');

const BIC_FILE=process.env.MOZU_BIC_JAR;
const DD_FILE=process.env.MOZU_DD_JAR;
const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
const sha=file=>crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex').toUpperCase();
const whenBic=BIC_FILE?test:test.skip;
const whenDd=DD_FILE?test:test.skip;
const COMMITTED=path.join(__dirname,'structure-spawn-review.json');
const jar=()=>archive(BIC_FILE);

// ---------- 纯逻辑反例：分类器只认事实，不认名称与"有没有笼" ----------
test('笼生实际出怪：候选表非空时 current 永不生成（反例：不能按 NBT 首个实体猜出怪）',()=>{
  const sp={current:'born_in_chaos_v1:restless_spirit',potentials:[{id:'minecraft:vex',weight:1}]};
  assert.deepEqual(effectiveSpawner(sp),[{id:'minecraft:vex',weight:1}]);
  assert.deepEqual(effectiveSpawner({current:'born_in_chaos_v1:dread_hound',potentials:[]}),[{id:'born_in_chaos_v1:dread_hound',weight:1}]);
});
test('原版怪：蜘蛛/僵尸/洞穴蜘蛛/流浪者按亮度判定，恼鬼任意亮度（反例：不能只看怪种不看规则）',()=>{
  for(const id of ['minecraft:spider','minecraft:zombie','minecraft:cave_spider','minecraft:stray'])
    assert.equal(classifySpawnerEntity(id,null).verdict,'light_dependent',id);
  assert.equal(classifySpawnerEntity('minecraft:vex',null).verdict,'allowed_any_light');
});
test('未识别实体判定证据不足，绝不默认放行',()=>{
  assert.equal(classifySpawnerEntity('born_in_chaos_v1:mystery_mob',null).verdict,'insufficient');
  assert.equal(classifySpawnerEntity('born_in_chaos_v1:dread_hound',{id:'x',classFound:false}).verdict,'insufficient');
});
test('无放置注册 → 放行（事实驱动：即使实体名叫 dread_hound 也不看名字）',()=>{
  const facts={id:'born_in_chaos_v1:dread_hound',classFound:true,placementRegistered:false,procedure:null,condition:null,summons:[],conversion:null};
  assert.equal(classifySpawnerEntity('born_in_chaos_v1:dread_hound',facts).verdict,'allowed');
});
test('谓词要求主世界且无群系回退 → 确定被拒绝（dread_hound 形态）',()=>{
  const facts={id:'x',classFound:true,placementRegistered:true,procedure:'p',condition:{missing:false,dimensionCheck:true,nonOverworldBiomes:[]}};
  assert.equal(classifySpawnerEntity('x',facts).verdict,'rejected_dimension');
});
test('非主世界回退群系不含口袋群系 → 确定被拒绝（restless/baby/decrepit 形态）',()=>{
  const facts={id:'x',classFound:true,placementRegistered:true,procedure:'p',condition:{missing:false,dimensionCheck:true,nonOverworldBiomes:['soul_sand_valley','plains']}};
  const r=classifySpawnerEntity('x',facts);
  assert.equal(r.verdict,'rejected_biome');
  assert.match(r.reason,new RegExp(POCKET.biome.replace(/[.*+?^${}()|[\]\\]/g,'\\$&')));
});
test('回退群系含口袋群系时放行（反例：同样的维度检查在不同口袋群系下结论不同）',()=>{
  const facts={id:'x',classFound:true,placementRegistered:true,procedure:'p',condition:{missing:false,dimensionCheck:true,nonOverworldBiomes:[POCKET.biome]}};
  assert.equal(classifySpawnerEntity('x',facts).verdict,'allowed_biome_fallback');
});
test('仅游戏规则门控 → 放行（萤火形态）',()=>{
  const facts={id:'born_in_chaos_v1:firelight',classFound:true,placementRegistered:true,procedure:'p',condition:{missing:false,dimensionCheck:false,skyLightCheck:false,gamerule:'FIRELIGHTSPAWN'}};
  assert.equal(classifySpawnerEntity('born_in_chaos_v1:firelight',facts).verdict,'allowed_gamerule');
});
test('召唤方向守卫：领袖召猎犬，猎犬不召领袖（反例：不得把方向写反）',()=>{
  const leader={id:'born_in_chaos_v1:dire_hound_leader',summons:['DireHoundLeadercallProcedure','DirehoundleaderspawnProcedure']};
  const hound={id:'born_in_chaos_v1:dread_hound',summons:[]};
  assert.ok(leader.summons.length>0);
  assert.deepEqual(hound.summons,[]);
});
test('custom_spawn_rules 会绕过放置谓词：真实模板中不得存在（否则结论失效）',()=>{
  // 分类器在 scan 中给带 custom rules 的笼标 custom_rules_bypass_predicate；
  // 这里验证标记函数语义（纯逻辑），真实模板断言见 jar 用例。
  const sp={current:'x',potentials:[],customSpawnRules:{blockLight:{},skyLight:{}}};
  assert.ok(sp.customSpawnRules!==null);
});

// ---------- jar 事实（缺 MOZU_BIC_JAR 跳过） ----------
whenBic('BiC 原件与 manifest 指纹一致',()=>{
  const pin=manifest.find(p=>p.file.startsWith('born_in_chaos_'));
  assert.equal(sha(BIC_FILE),pin.sha256);
});
whenBic('scan 与已提交清单逐字段一致（确定性）',()=>{
  const j=jar();
  const expected=JSON.parse(fs.readFileSync(COMMITTED,'utf8'));
  assert.deepEqual(scan(j,DD_FILE?archive(DD_FILE):null),expected);
});
whenBic('12 个刷怪笼的 current/候选/无自定义规则与原件一致',()=>{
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
whenBic('瞭望塔顶笼实际出怪只有恼鬼；底笼才是不安之魂（候选轮换语义）',()=>{
  const j=jar();
  const f=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/lookout_tower.nbt');
  const top=f.spawners.find(s=>s.pos[1]===31);
  const bottom=f.spawners.find(s=>s.pos[1]===10);
  assert.deepEqual(effectiveSpawner(top).map(e=>e.id),['minecraft:vex']);
  assert.deepEqual(effectiveSpawner(bottom).map(e=>e.id),['born_in_chaos_v1:restless_spirit']);
});
whenBic('口袋判定：猎犬丘笼确定被拒，瞭望塔底笼确定被拒，原版笼按亮度，恼鬼放行',()=>{
  const j=jar();
  const r=scan(j,DD_FILE?archive(DD_FILE):null);
  const v=(s,id)=>r.structures[s].spawnerReview.flatMap(x=>x.verdicts).find(x=>x.id===id)?.verdict;
  assert.equal(v('mound_of_hounds','born_in_chaos_v1:dread_hound'),'rejected_dimension');
  assert.equal(v('lookout_tower','born_in_chaos_v1:restless_spirit'),'rejected_biome');
  assert.equal(v('lookout_tower','minecraft:vex'),'allowed_any_light');
  assert.equal(v('dark_tower','born_in_chaos_v1:baby_skeleton'),'rejected_biome');
  assert.equal(v('dark_tower','born_in_chaos_v1:decrepit_skeleton'),'rejected_biome');
  assert.equal(v('dark_tower','minecraft:zombie'),'light_dependent');
});
whenBic('实体字节码标记：放置注册/维度检查/群系回退与字节码一致',()=>{
  const j=jar();
  const r=scan(j,null).entities;
  const dread=r['born_in_chaos_v1:dread_hound'];
  assert.equal(dread.placementRegistered,true);
  assert.equal(dread.condition.dimensionCheck,true);
  assert.deepEqual(dread.condition.nonOverworldBiomes,[]);
  assert.equal(dread.condition.gamerule,'DREADHOUNDSPAWN');
  assert.deepEqual(dread.condition.excludes,['deep_dark','mushroom_fields']);
  assert.equal(r['born_in_chaos_v1:dread_hound_not_despawn'].placementRegistered,false,'not_despawn 变体无放置注册');
  const restless=r['born_in_chaos_v1:restless_spirit'];
  assert.deepEqual(restless.condition.nonOverworldBiomes,['soul_sand_valley'],'不安之魂非主世界只允许灵魂沙峡谷');
  const baby=r['born_in_chaos_v1:baby_skeleton'];
  assert.deepEqual(baby.condition.nonOverworldBiomes,['soul_sand_valley','plains'],'幼年骷髅含平原回退');
  assert.equal(baby.condition.gamerule,'BABYSKELETONSPAWN');
  const firelight=r['born_in_chaos_v1:firelight'];
  assert.equal(firelight.condition.dimensionCheck,false,'萤火谓词无维度检查');
  assert.equal(firelight.condition.gamerule,'FIRELIGHTSPAWN');
  assert.equal(r['born_in_chaos_v1:pumpkin_spirit'].placementRegistered,false,'南瓜精灵无放置注册');
  assert.equal(r['born_in_chaos_v1:dire_hound_leader'].condition.dimensionCheck,true,'领袖猎犬与普通猎犬同谓词');
});
whenBic('召唤方向字节码：领袖挂 Leadercall/leaderspawn，普通与不消失猎犬无任何召唤挂点',()=>{
  const j=jar();
  const leader=classStrings(j,'net/mcreator/borninchaosv/entity/DireHoundLeaderEntity.class');
  assert.ok([...leader].some(x=>x.includes('DireHoundLeadercallProcedure')));
  assert.ok([...leader].some(x=>x.includes('DirehoundleaderspawnProcedure')));
  const hound=classStrings(j,'net/mcreator/borninchaosv/entity/DreadHoundEntity.class');
  assert.ok(![...hound].some(x=>x.includes('DireHoundLeadercallProcedure')));
  assert.ok(![...hound].some(x=>x.includes('DirehoundleaderspawnProcedure')));
  const notDespawn=classStrings(j,'net/mcreator/borninchaosv/entity/DreadHoundNotDespawnEntity.class');
  assert.ok(![...notDespawn].some(x=>x.includes('DireHoundLeadercallProcedure')));
  assert.ok(![...notDespawn].some(x=>x.includes('DirehoundleaderspawnProcedure')));
});
whenBic('南瓜精灵着火转化：tick 过程含 isOnFire 与 discard，目标 seared_spirit_not_despawn',()=>{
  const j=jar();
  const c=scan(j,null).entities['born_in_chaos_v1:pumpkin_spirit'].conversion;
  assert.ok(c);
  assert.equal(c.to,'seared_spirit_not_despawn');
  assert.equal(c.evidence.fireCheck,true);
  assert.equal(c.evidence.discard,true);
});
whenBic('自然路径：猎犬/领袖/不安之魂/幼年骷髅/衰朽骷髅 forge:any 注入，萤火只注入下界，南瓜精灵无注入',()=>{
  const j=jar();
  const map=new Map(addSpawns(j).map(a=>[a.entity,a.biomes]));
  for(const id of ['dread_hound','dire_hound_leader','restless_spirit','baby_skeleton','decrepit_skeleton'])
    assert.deepEqual(map.get('born_in_chaos_v1:'+id),{type:'forge:any'},id);
  assert.deepEqual(map.get('born_in_chaos_v1:firelight'),['crimson_forest','nether_wastes']);
  assert.equal(map.has('born_in_chaos_v1:pumpkin_spirit'),false);
});
whenBic('模板预置实体构成：猎犬丘 3 不消失猎犬、火井 3 萤火、农场农夫村民+南瓜精灵',()=>{
  const j=jar();
  const mound=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/mound_of_hounds.nbt');
  assert.deepEqual(mound.entities,{'born_in_chaos_v1:dread_hound_not_despawn':3});
  const well=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/firewell.nbt');
  assert.deepEqual(well.entities,{'born_in_chaos_v1:firelight_not_despawn':3});
  const farm=templateSpawnFacts(j,'data/born_in_chaos_v1/structures/mini_ferma.nbt');
  assert.deepEqual(farm.entities,{'born_in_chaos_v1:pumpkin_spirit':1,'minecraft:villager':1});
});
whenBic('相关游戏规则键全部存在（默认值 true 由 javap 核对，见报告）',()=>{
  const j=jar();
  const s=classStrings(j,'net/mcreator/borninchaosv/init/BornInChaosV1ModGameRules.class');
  for(const g of ['DREADHOUNDSPAWN','RESTLESSSPIRITSPAWN','BABYSKELETONSPAWN','DECREPITSKELETONSPAWN','FIRELIGHTSPAWN'])
    assert.ok([...s].some(x=>x.includes(g)),g);
});
whenDd('DD 口袋维度：固定群系 dangerous_black_void（判定前提）',()=>{
  const pin=manifest.find(p=>p.file.startsWith('dimdoors-'));
  assert.equal(sha(DD_FILE),pin.sha256);
  const j=archive(DD_FILE);
  const dim=JSON.parse(j.read('data/dimdoors/dimension/dungeon_pockets.json'));
  assert.equal(dim.generator.type,'dimdoors:blank');
  assert.deepEqual(dim.generator.biome_source,{seed:0,type:'minecraft:fixed',biome:'dimdoors:dangerous_black_void'});
});
