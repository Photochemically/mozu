// 刷怪笼兼容方案的反例测试。
// 运行：MOZU_MODS_DIR=<锁定 mods 目录> node --test work/l13/structure-spawn-compat/audit-structure-spawn-compat.test.cjs
// 缺少 JAR 或 Forge 具名包时对应用例跳过（不得据此宣称通过），纯逻辑反例照常执行。
'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {scan,validatePatch,POLICY_RANGES,ROTATION_MODEL,cageLight,TARGETS}=require('./audit-structure-spawn-compat.cjs');
const {readNbt}=require('../audit-lib.cjs');
const prev=require('../structure-spawn-review/audit-structure-spawn.cjs');

const COMMITTED=path.join(__dirname,'structure-spawn-compat.json');
const have=prev.inputs();
const haveMods=have.mods.BIC.file&&fs.existsSync(have.mods.BIC.file);
const whenMods=haveMods?test:test.skip;

// ---------- 纯逻辑：补丁规格校验 ----------
test('合规补丁：block 0..0、sky 0..4、单笼范围、无全局字段',()=>{
  const spec={kind:'custom_spawn_rules_on_spawn_data',entity:'born_in_chaos_v1:dread_hound',contentMatch:{expectCurrent:'born_in_chaos_v1:dread_hound'},
    customSpawnRules:POLICY_RANGES,patchPotentials:false,global:null,dimension:null,biome:null,allowAll:null};
  assert.deepEqual(validatePatch(spec),[]);
});
test('反例：sky 上限超过 4 被拒（口袋固定白昼下的放宽）',()=>{
  const spec={kind:'custom_spawn_rules_on_spawn_data',contentMatch:{},customSpawnRules:{block_light_limit:{min_inclusive:0,max_inclusive:0},sky_light_limit:{min_inclusive:0,max_inclusive:8}}};
  assert.ok(validatePatch(spec).some(e=>e.includes('sky')));
});
test('反例：block 上限超过 0 被拒（保持原始封闭黑暗语义）',()=>{
  const spec={kind:'custom_spawn_rules_on_spawn_data',contentMatch:{},customSpawnRules:{block_light_limit:{min_inclusive:0,max_inclusive:4},sky_light_limit:{min_inclusive:0,max_inclusive:4}}};
  assert.ok(validatePatch(spec).some(e=>e.includes('block')));
});
test('反例：区间越界与 min>max 被拒',()=>{
  const bad=[
    {block_light_limit:{min_inclusive:0,max_inclusive:16},sky_light_limit:{min_inclusive:0,max_inclusive:4}},
    {block_light_limit:{min_inclusive:5,max_inclusive:0},sky_light_limit:{min_inclusive:0,max_inclusive:4}},
    {block_light_limit:{min_inclusive:-1,max_inclusive:0},sky_light_limit:{min_inclusive:0,max_inclusive:4}},
  ];
  for(const r of bad)assert.ok(validatePatch({kind:'custom_spawn_rules_on_spawn_data',contentMatch:{},customSpawnRules:r}).length>0);
});
test('反例：常驻/仆从/受控变体被拒（不得把常驻变体当无限补刷）',()=>{
  for(const entity of ['born_in_chaos_v1:dread_hound_not_despawn','born_in_chaos_v1:baby_skeleton_minion','born_in_chaos_v1:controlled_baby_skeleton']){
    const spec={kind:'custom_spawn_rules_on_spawn_data',entity,contentMatch:{},customSpawnRules:POLICY_RANGES};
    assert.ok(validatePatch(spec).some(e=>e.includes('常驻')));
  }
});
test('反例：全局放行/维度/群系字段被拒（禁止全局 ALLOW 或按位置猜测来源）',()=>{
  for(const extra of [{global:true},{dimension:'*'},{biome:'*'},{allowAll:true}]){
    const spec={kind:'custom_spawn_rules_on_spawn_data',contentMatch:{},customSpawnRules:POLICY_RANGES,...extra};
    assert.ok(validatePatch(spec).some(e=>e.includes('全局')));
  }
});
test('反例：改写候选表被拒（顶笼只写当前项）',()=>{
  const spec={kind:'custom_spawn_rules_on_spawn_data',contentMatch:{},customSpawnRules:POLICY_RANGES,patchPotentials:true};
  assert.ok(validatePatch(spec).some(e=>e.includes('候选')));
});
test('反例：缺补丁前内容核对守卫被拒（不能盲目覆写）',()=>{
  const spec={kind:'custom_spawn_rules_on_spawn_data',customSpawnRules:POLICY_RANGES,skipContentMatch:true};
  assert.ok(validatePatch(spec).some(e=>e.includes('内容核对')));
});

// ---------- 纯逻辑：轮换模型守卫 ----------
test('轮换模型：Delay=0 首次即当前项；谓词失败不重置；重置才抽候选',()=>{
  assert.match(ROTATION_MODEL.firstBatch,/Delay=0/);
  assert.match(ROTATION_MODEL.noResetOn,/反复失败/);
  assert.ok(ROTATION_MODEL.resetTriggers.some(x=>x.includes('成功一批')));
  assert.ok(ROTATION_MODEL.resetTriggers.some(x=>x.includes('MaxNearbyEntities')));
});
test('轮换模型反例：模拟顶笼无补丁=永远停在被拒的当前项（恼鬼不参与）',()=>{
  // 编码 BaseSpawner 语义：Delay=0 → next=current；谓词失败→flag=false→无 delay→不重抽
  const sim=(patchCurrent)=>{
    let next={id:'born_in_chaos_v1:restless_spirit'}; // load: nextSpawnData=SpawnData
    const spawned=[];
    for(let tick=0;tick<600;tick++){
      if(next===null)next={id:'born_in_chaos_v1:restless_spirit'};
      const pass=patchCurrent||next.id!=='born_in_chaos_v1:restless_spirit';
      if(pass){spawned.push(next.id);next={id:'minecraft:vex'};} // 成功→delay()→重抽候选
    }
    return spawned;
  };
  assert.deepEqual(sim(false),[],'无补丁：不安之魂每次被拒→永不重置→无产出');
  const withPatch=sim(true);
  assert.equal(withPatch[0],'born_in_chaos_v1:restless_spirit','有补丁：首批为当前项');
  assert.ok(withPatch.slice(1).every(id=>id==='minecraft:vex'),'重置后才参与抽取恼鬼');
});
test('反例：不能假定候选一定轮换——空候选池重置后保留当前项',()=>{
  // mound/底笼/暗塔两笼候选为空：delay() 重抽 Optional.empty→setNextSpawnData 不覆盖→仍为当前项
  const pool=[];const next={id:'born_in_chaos_v1:dread_hound'};
  const draw=pool.length?{id:pool[0]}:null;
  const after=draw??next;
  assert.equal(after.id,'born_in_chaos_v1:dread_hound');
});

// ---------- jar 事实（缺 JAR 跳过） ----------
whenMods('五个目标笼的模板事实与补丁目标一致',()=>{
  const r=scan();
  const want={
    'mound_of_hounds@2,0,3':['born_in_chaos_v1:dread_hound',[]],
    'lookout_tower@4,10,4':['born_in_chaos_v1:restless_spirit',[]],
    'lookout_tower@3,31,6':['born_in_chaos_v1:restless_spirit',['minecraft:vex']],
    'dark_tower@14,2,12':['born_in_chaos_v1:baby_skeleton',[]],
    'dark_tower@6,9,8':['born_in_chaos_v1:decrepit_skeleton',[]],
  };
  for(const c of r.cages){
    const [cur,pot]=want[c.id];
    assert.equal(c.templateFacts.current,cur,c.id);
    assert.deepEqual(c.templateFacts.potentials.map(p=>p.id),pot,c.id);
    assert.equal(c.templateFacts.customSpawnRules,null,c.id+' 原件不得已有自定义规则');
    assert.equal(c.templateFacts.initialDelay,0,c.id+' 模板 Delay 必须为 0（首次即当前项）');
    assert.equal(c.patch.entity,cur,c.id);
    assert.deepEqual(validatePatch(c.patch),[],c.id);
  }
});
whenMods('光照事实：暗塔两笼全黑暗、瞭望塔灯笼折减、猎犬丘无灯',()=>{
  const r=scan();
  const byId=Object.fromEntries(r.cages.map(c=>[c.id,c.light]));
  assert.equal(byId['dark_tower@14,2,12'].blockOver0,0);
  assert.equal(byId['dark_tower@6,9,8'].blockOver0,0);
  assert.ok(byId['lookout_tower@4,10,4'].blockOver4>0,'瞭望塔底笼有灯笼照明折减');
  assert.ok(byId['lookout_tower@3,31,6'].blockOver4>0,'瞭望塔顶笼有灯笼照明折减');
  assert.equal(byId['mound_of_hounds@2,0,3'].blockOver0,0);
});
whenMods('补丁前判定：五笼当前项在口袋均被原始谓词拒绝',()=>{
  const r=scan();
  for(const c of r.cages)
    for(const v of c.verdictWithoutPatch)
      assert.ok(v.verdict.startsWith('rejected_'),c.id+' '+v.verdict);
});
whenMods('策略表无任何常驻变体与全局放行（累积与越界守卫）',()=>{
  const r=scan();
  for(const c of r.cages){
    assert.ok(!/_not_despawn|_minion|controlled_/i.test(c.patch.entity),c.id);
    assert.equal(c.patch.global,null);
    assert.equal(c.patch.dimension,null);
    assert.equal(c.patch.biome,null);
    assert.equal(c.patch.patchPotentials,false);
  }
});
whenMods('scan 与已提交清单逐字段一致（确定性）',()=>{
  assert.deepEqual(scan(),JSON.parse(fs.readFileSync(COMMITTED,'utf8')));
});
