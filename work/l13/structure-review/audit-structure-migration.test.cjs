// 非 WDA 建筑迁移审查的反例测试。
// 运行：MOZU_MODS_DIR=<锁定 mods 目录> node --test work/l13/structure-review/audit-structure-migration.test.cjs
// 缺少 MOZU_MODS_DIR 时 jar 相关用例跳过（不得据此宣称通过），纯逻辑反例照常执行。
'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const {archive,readNbt}=require('../audit-lib.cjs');
const {scan,checkTowerLinks,reviewFor,riskFlags,KNOWN_BIC_ENTITIES}=require('./audit-structure-migration.cjs');

const MODS_DIR=process.env.MOZU_MODS_DIR;
const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
const jar=(prefix)=>{
  const p=manifest.find(x=>x.file.startsWith(prefix));
  return archive(path.join(MODS_DIR,p.file));
};
const sha=file=>crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const whenJars=MODS_DIR?test:test.skip;
// Reuse one result for the assertions. One independent second scan checks determinism.
let cached;
const snapshot=()=>cached??=scan(MODS_DIR,manifest);
const COMMITTED=path.join(__dirname,'structure-migration-review.json');

// ---------- 纯逻辑反例：分类器不得从“无刷怪笼”或名称推断安全 ----------
test('无刷怪笼的模板绝不输出 safe 旗标（反例：缺席不等于安全）',()=>{
  for(const facts of [
    {spawners:[],entities:{},special:{},loot:{},filled:0},
    {spawners:[],entities:{'minecraft:axolotl':1},special:{},loot:{},filled:0},
    {},
  ]){
    assert.ok(!riskFlags(facts).includes('safe'));
  }
});
test('刷怪笼存在时标记 spawner',()=>{
  assert.ok(riskFlags({spawners:[{current:'born_in_chaos_v1:dread_hound',potentials:[]}],entities:{},special:{}}).includes('spawner'));
});
test('三只常驻猎犬不能作为领袖召唤链的证据',()=>{
  const flags=riskFlags({spawners:[],entities:{'born_in_chaos_v1:dread_hound_not_despawn':3},special:{}});
  assert.deepEqual(flags,['persistent_hounds']);
  assert.ok(riskFlags({entities:{'born_in_chaos_v1:dire_hound_leader':1}}).includes('leader_summons_hounds'));
  assert.ok(!flags.includes('spawner'));
});
test('萤火实体标记死亡写火风险',()=>{
  assert.ok(riskFlags({spawners:[],entities:{'born_in_chaos_v1:firelight_not_despawn':3},special:{}}).includes('fire_on_death_risk'));
});
test('未审查的 BiC 实体必须标记 unreviewed_entity（反例：白名单外一律拒绝）',()=>{
  const flags=riskFlags({spawners:[],entities:{'born_in_chaos_v1:mystery_mob':1},special:{}});
  assert.ok(flags.some(f=>f.startsWith('unreviewed_entity:')));
  for(const known of KNOWN_BIC_ENTITIES){
    assert.ok(!riskFlags({spawners:[],entities:{[known]:1},special:{}}).some(f=>f.startsWith('unreviewed_entity:')));
  }
});
test('地狱南瓜触发块标记首领召唤（反例：只看实体数量会漏掉方块触发）',()=>{
  const flags=riskFlags({spawners:[],entities:{},special:{trigger_pumpkin:1,candle:8}});
  assert.ok(flags.includes('boss_summon_trigger'));
});
test('腐土标记 maggot 触发',()=>{
  assert.ok(riskFlags({spawners:[],entities:{},special:{rotten_soil:4}}).includes('maggot_trigger'));
});
test('工作站+村民标记功能建筑旗标（保留原地判定的输入）',()=>{
  const flags=riskFlags({spawners:[],entities:{'minecraft:villager':1},special:{composter:1},villagers:[{profession:'minecraft:farmer'}],loot:{},filled:0});
  assert.ok(flags.includes('workstation_poi')&&flags.includes('villager_poi'));
});
test('固定物品容器标记 fixed_loot，战利品表标记 loot_table',()=>{
  assert.ok(riskFlags({spawners:[],entities:{},special:{},filled:2}).includes('fixed_loot'));
  assert.ok(riskFlags({spawners:[],entities:{},special:{},loot:{'minecraft:chests/x':1},filled:0}).includes('loot_table'));
});
test('无风险内容输出空旗标而不是“安全”',()=>{
  assert.deepEqual(riskFlags({spawners:[],entities:{'minecraft:axolotl':1},special:{},loot:{},filled:0}),[]);
});

// ---------- jar 事实核对（缺 MOZU_MODS_DIR 跳过） ----------
whenJars('manifest 锁定的三个 jar 与本地原件 SHA-256 一致',()=>{
  for(const prefix of ['Apotheosis-1.20.1-7.4.8','ImmersiveEngineering-1.20.1-10.2.0-183','born_in_chaos_']){
    const p=manifest.find(x=>x.file.startsWith(prefix));
    assert.equal(sha(path.join(MODS_DIR,p.file)).toUpperCase(),p.sha256);
  }
});
whenJars('scan 两次运行结果一致（确定性）',()=>{
  assert.deepEqual(snapshot(),scan(MODS_DIR,manifest));
});
whenJars('scan 与已提交清单逐字段一致',()=>{
  assert.deepEqual(snapshot(),JSON.parse(fs.readFileSync(COMMITTED,'utf8')));
});
whenJars('结论分类与范围完整：28 条目、三种结论、无遗漏组',()=>{
  const r=snapshot();
  assert.equal(r.entries.length,28);
  for(const e of r.entries){
    assert.ok(['recommend_pocket','keep_overworld','defer'].includes(e.verdict),e.id);
    assert.ok(['high','medium','low','keep'].includes(e.priority),e.id);
  }
  const groups=new Set(r.entries.map(e=>e.group));
  assert.deepEqual([...groups].sort(),['apotheosis_towers','bic_graves','bic_priority','ie_villager_houses']);
});
whenJars('神化四塔：4 展示框、0 刷怪笼、tome_tower 箱；主/沙塔含 4 TNT+陷阱箱且无红石元件',()=>{
  const r=snapshot();
  const towers=r.entries.filter(e=>e.group==='apotheosis_towers');
  assert.equal(towers.length,4);
  for(const e of towers){
    const t=e.facts.template;
    assert.deepEqual(t.entities,{'minecraft:item_frame':4},e.id);
    assert.deepEqual(t.spawners,[],e.id);
    assert.deepEqual(t.loot,{'apotheosis:chests/tome_tower':1},e.id);
    assert.equal(e.facts.set.moduleGate,'adventure');
    assert.equal(e.facts.set.processors,'apotheosis:item_frame_gems',e.id);
    if(['apotheosis:tower_main','apotheosis:tower_sand'].includes(e.id)){
      assert.ok(e.risks.includes('trapped_chest_signal_risk'));
      assert.equal(t.special.bookshelf_over_tnt,1);
      assert.equal(t.special.tnt,4,e.id);
      assert.equal(t.special.trapped_chest,1,e.id);
      assert.ok(!(t.special.redstone_components>0),e.id);
    }else{
      assert.ok(!(t.special.tnt>0),e.id);
    }
  }
});
whenJars('猎犬丘的预置怪与受主世界判定的笼生猎犬分开记账',()=>{
  const e=snapshot().entries.find(x=>x.id==='born_in_chaos_v1:mound_of_hounds');
  const f=e.facts.set.facts;
  assert.deepEqual(f.entities,{'born_in_chaos_v1:dread_hound_not_despawn':3});
  assert.deepEqual(f.spawners,[{customRules:null,current:'born_in_chaos_v1:dread_hound',potentials:[]}]);
  const flags=riskFlags(f);
  assert.equal(e.verdict,'defer');
  assert.deepEqual(e.risks,flags);
  assert.deepEqual(flags,['overworld_placement_risk','persistent_hounds','spawner']);
  assert.ok(!flags.some(x=>x.startsWith('unreviewed_entity')));
});
whenJars('火井：3 只萤火、至少一格熔岩、无刷怪笼；旗标含 fire_on_death_risk+lava',()=>{
  const e=snapshot().entries.find(x=>x.id==='born_in_chaos_v1:firewell');
  const f=e.facts.set.facts;
  assert.deepEqual(f.entities,{'born_in_chaos_v1:firelight_not_despawn':3});
  assert.deepEqual(f.spawners,[]);
  assert.ok(f.special.lava>=1);
  const flags=riskFlags(f);
  assert.ok(flags.includes('fire_on_death_risk')&&flags.includes('lava'));
});
whenJars('农场：1 农夫村民（堆肥桶）+1 南瓜精灵；功能与着火转化旗标并存',()=>{
  const e=snapshot().entries.find(x=>x.id==='born_in_chaos_v1:farm');
  const f=e.facts.set.facts;
  assert.deepEqual(f.villagers,[{id:'minecraft:villager',profession:'minecraft:farmer',type:'minecraft:plains',level:1}]);
  assert.equal(f.special.composter,1);
  assert.equal(f.entities['born_in_chaos_v1:pumpkin_spirit'],1);
  const flags=riskFlags(f);
  assert.ok(flags.includes('workstation_poi')&&flags.includes('villager_poi')&&flags.includes('burning_transformation'));
});
whenJars('地狱南瓜：恰好 1 个触发块、8 蜡烛、无实体；旗标含 boss_summon_trigger',()=>{
  const e=snapshot().entries.find(x=>x.id==='born_in_chaos_v1:infernal_pumpkin');
  const f=e.facts.set.facts;
  assert.equal(f.special.trigger_pumpkin,1);
  assert.equal(f.special.candle,8);
  assert.deepEqual(f.entities,{});
  assert.ok(riskFlags(f).includes('boss_summon_trigger'));
});
whenJars('IE 职业房：25 模板、各自工作站齐备、无实体无笼、双箱、拼图名称正确',()=>{
  const e=snapshot().entries.find(x=>x.id==='immersiveengineering:village/houses');
  const houses=e.facts.houses;
  assert.equal(houses.length,25);
  const profs=new Set();
  for(const h of houses){
    assert.ok(h.hasWorkstation,h.template);
    assert.ok(h.workstationCount>=1,h.template);
    assert.deepEqual(h.entities,{},h.template);
    assert.deepEqual(h.spawners,[],h.template);
    assert.deepEqual(h.loot,{'immersiveengineering:chests/engineers_house':2},h.template);
    assert.equal(h.jigsaw.name,'minecraft:building_entrance',h.template);
    if(['plains','desert'].includes(h.biome))assert.equal(h.jigsaw.pool,'minecraft:village/'+h.biome+'/streets',h.template);
    else assert.equal(h.jigsaw.pool,'minecraft:empty',h.template);
    profs.add(h.profession);
  }
  assert.deepEqual([...profs].sort(),['electrician','engineer','gunsmith','machinist','outfitter']);
});
whenJars('墓碑：19 组、无刷怪笼、固定容器、至少一块墓碑方块；腐土触发占多数',()=>{
  const r=snapshot();
  const graves=r.entries.filter(e=>e.group==='bic_graves');
  assert.equal(graves.length,19);
  let rotten=0;
  for(const g of graves){
    const f=g.facts.set.facts;
    assert.deepEqual(f.spawners,[],g.id);
    assert.ok(f.filled>=1,g.id);
    assert.ok(f.special.tombstone_block>=1,g.id);
    assert.ok(!(f.special.trigger_pumpkin>0),g.id);
    if(f.special.rotten_soil>0)rotten++;
    const flags=riskFlags(f);
    assert.ok(flags.includes('fixed_loot'),g.id);
    assert.ok(!flags.includes('spawner'),g.id);
  }
  assert.equal(rotten,18);
  assert.deepEqual(graves.find(e=>e.id.endsWith(':gravecarrionexe')).facts.set.facts.stockedBlocks,
    {'minecraft:brewing_stand':1,'minecraft:chest':2});
});
whenJars('墓碑友好动物仅限已核实的四种',()=>{
  const r=snapshot();
  const allowed=new Set(['minecraft:axolotl','minecraft:bee','minecraft:rabbit','minecraft:frog']);
  const occupied=r.entries.filter(e=>e.group==='bic_graves' && Object.keys(e.facts.set.facts.entities).length);
  assert.equal(occupied.length,3);
  assert.deepEqual(new Set(occupied.flatMap(g=>Object.keys(g.facts.set.facts.entities))),allowed);
  for(const g of occupied){
    for(const id of Object.keys(g.facts.set.facts.entities))assert.ok(allowed.has(id),g.id+' has '+id);
  }
});
whenJars('字节码挂点证据可复现：召唤链、死亡写火、毁墓、腐土、南瓜首领',()=>{
  const r=snapshot();
  const bic=r.evidence.bornInChaos.hooks;
  assert.equal(bic.houndPlacement.overworldRequired,true);
  assert.equal(bic.houndPlacement.templateResidentUsesPredicate,false);
  assert.equal(bic.leaderSummons.reverseChainVerified,false);
  assert.deepEqual([bic.leaderSummons.spawnSites,bic.leaderSummons.hurtSites],[2,2]);
  assert.equal(bic.firelightDeathFire.referencedBy.length,2);
  assert.equal(bic.graveDestroyAdvancement.callers.length,19);
  assert.equal(bic.infernalPumpkinBoss.soulFireParticle,true);
  assert.equal(bic.infernalPumpkinBoss.directBlockWrite,false);
  assert.equal(bic.pumpkinSpirit.onFireSummon,'born_in_chaos_v1:seared_spirit_not_despawn');
  assert.ok(r.evidence.immersiveengineering.hooks.villagePoolInjection.evidence.injection.includes('SERVER_DATA_LOAD'));
  const apo=r.evidence.apotheosis.hooks;
  assert.equal(apo.tomeTowerLoot.affix.max_rarity,'rare');
  assert.ok(apo.itemFrameGemsProcessor.evidence.registeredBy.includes('Adventure$Features'));
});
whenJars('神化塔模板不含 jigsaw/命令方块（单件刚性模板）',()=>{
  const apo=jar('Apotheosis-1.20.1-7.4.8');
  for(const s of ['tower_main','tower_leaf','tower_sand','tower_spruce']){
    const d=readNbt(apo.read('data/apotheosis/structures/'+s+'.nbt'));
    for(const b of d.blocks){
      const nm=d.palette[b.state].Name;
      assert.ok(!['minecraft:jigsaw','minecraft:command_block','minecraft:chain_command_block','minecraft:repeating_command_block'].includes(nm),s+' has '+nm);
    }
  }
});

test('未知塔和缺失的审查不得退回默认保留',()=>{
  for(const key of ['apotheosis:tower_new','toString','born_in_chaos_v1:unknown'])
    assert.throws(()=>reviewFor(key),/No review/);
});

test('仅藏在刷怪笼候选中的未知怪也必须标记，不能依据名称片段推断能力',()=>{
  const flags=riskFlags({spawners:[{current:'minecraft:zombie',potentials:['born_in_chaos_v1:other_firelight',null]}]});
  assert.deepEqual(flags,['missing_spawner_type','spawner','unreviewed_entity:born_in_chaos_v1:other_firelight']);
  assert.deepEqual(riskFlags({entities:{'other:dread_hound':1}}),[]);
});

whenJars('同名模板不能掩盖改写后的结构、池、权重、条件与处理器',()=>{
  const apo=jar('Apotheosis-');
  const id='apotheosis:tower_spruce';
  const input=['structure_set/tower_spruce','structure/tower_spruce','template_pool/tower_spruce','processor_list/item_frame_gems']
    .map(key=>JSON.parse(apo.read('data/apotheosis/worldgen/'+key+'.json')));
  checkTowerLinks(id,...input);
  for(const mutate of [
    a=>a[0].structures[0].structure='test:other',
    a=>a[1].start_pool='test:other',
    a=>a[2].elements.push(a[2].elements[0]),
    a=>a[2].elements[0].weight=0,
    a=>a[2].elements[0].element.location='test:other',
    a=>a[3].processors=[],
    ...input.map((_,i)=>a=>delete a[i]['forge:conditions'])
  ]){
    const copy=structuredClone(input);
    mutate(copy);
    assert.throws(()=>checkTowerLinks(id,...copy));
  }
});

whenJars('独立 BiC 审查的 31 个结构集仅排除三个试点共用的 8 个变体',()=>{
  const prior=JSON.parse(fs.readFileSync(path.join(__dirname,'../audit/bic-structures.json'),'utf8'));
  const byId=new Map(prior.templates.map(t=>[t.id,t]));
  const entries=snapshot().entries.filter(e=>e.group.startsWith('bic_'));
  const expected=prior.structures.filter(s=>!['clown_caravan','lookout_tower','dark_tower'].includes(s.template.split(':')[1]));
  assert.equal(prior.structures.length,31);
  assert.deepEqual(entries.map(e=>e.id).sort(),expected.map(s=>s.set).sort());
  for(const {id,facts} of entries){
    const source=byId.get(expected.find(s=>s.set===id).template);
    assert.equal(facts.set.facts.sha256,source.sha256);
    assert.deepEqual(facts.set.facts.entities,source.entities);
    assert.equal(facts.set.facts.filled,source.filledContainers);
  }
});
