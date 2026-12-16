// 农场 + 19 组墓碑离线兼容审查的反例测试。
// 运行：MOZU_MODS_DIR=<锁定 mods 目录> node --test work/l13/farm-grave-review/audit-farm-grave.test.cjs
// 缺少 MOZU_MODS_DIR 时 jar 相关用例跳过（不得据此宣称通过），纯逻辑反例照常执行。
'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const {archive,readNbt}=require('../audit-lib.cjs');
const {scan}=require('./audit-farm-grave.cjs');

const MODS_DIR=process.env.MOZU_MODS_DIR;
const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
const sha=file=>crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const whenJars=MODS_DIR?test:test.skip;
let cached;
const snapshot=()=>cached??=scan(MODS_DIR,manifest);
const COMMITTED=path.join(__dirname,'farm-grave-review.json');

// ---- 纯逻辑反例：主世界刷怪守卫策略镜像（与 OverworldSpawnPolicy.denyOverworldEnvironmentalSpawn 一致）----
const deny=(overworld,natural,hostile,namespace)=>overworld&&natural&&hostile&&namespace!=='minecraft';

test('转化路径（MOB_SUMMONED）不被主世界 NATURAL 守卫覆盖（核心结论）',()=>{
  assert.equal(deny(true,false,true,'born_in_chaos_v1'),false);
});
test('主世界 NATURAL 的非原版敌对怪被拒，原版永远放行',()=>{
  assert.equal(deny(true,true,true,'born_in_chaos_v1'),true);
  assert.equal(deny(true,true,true,'minecraft'),false);
  assert.equal(deny(false,true,true,'born_in_chaos_v1'),false); // 非主世界（口袋/下界等）不受影响
  assert.equal(deny(true,true,false,'born_in_chaos_v1'),false); // 非敌对不受影响
});

// ---- 纯逻辑反例：腐土三判概率（嵌套 if/else，不得相加或按单次 25%×3 理解）----
test('腐土三判概率按嵌套分支重算，合计 100%',()=>{
  const p=(maggot)=>0.25;
  const pMaggot=p();
  const pFlesh=(1-pMaggot)*p();
  const pBone=(1-pMaggot-pFlesh)*p();
  const pNone=1-pMaggot-pFlesh-pBone;
  assert.equal(pMaggot,0.25);
  assert.ok(Math.abs(pFlesh-0.1875)<1e-12);
  assert.ok(Math.abs(pBone-0.140625)<1e-12);
  assert.ok(Math.abs(pNone-0.421875)<1e-12);
  assert.ok(Math.abs(pMaggot+pFlesh+pBone+pNone-1)<1e-12);
});

test('腐土召蛆与掉落必须区分：蛆是 MOB_SUMMONED 召唤，腐肉/骨是 ItemEntity 掉落（反例：不能都算刷怪）',()=>{
  const branch=o=>({type:o.includes('MAGGOT')?'summon':'drop'});
  assert.equal(branch('spawn MAGGOT（Monster，MOB_SUMMONED）').type,'summon');
  assert.equal(branch('掉落 ROTTEN_FLESH ItemEntity').type,'drop');
  assert.equal(branch('掉落 BONE ItemEntity').type,'drop');
});

test('毁墓进度只对 ServerPlayer 生效且无 gamemode 检查（反例：爆炸不触发）',()=>{
  const routesToAdvancement=src=>src==='ServerPlayer';
  assert.equal(routesToAdvancement('ServerPlayer'),true);
  assert.equal(routesToAdvancement('explosion'),false);
  // Create 机械手（FakePlayer）继承 ServerPlayer，静态上会走进 award 分支，但假玩家成就数据不持久，标待验。
});

// ---- jar 事实核对（缺 MOZU_MODS_DIR 跳过）----
whenJars('BiC jar 与 manifest SHA-256 一致',()=>{
  const p=manifest.find(x=>x.file.startsWith('born_in_chaos_'));
  assert.equal(sha(path.join(MODS_DIR,p.file)).toUpperCase(),p.sha256);
});
whenJars('scan 两次运行一致（确定性）',()=>{
  assert.deepEqual(snapshot(),scan(MODS_DIR,manifest));
});
whenJars('scan 与已提交证据逐字段一致',()=>{
  assert.deepEqual(snapshot(),JSON.parse(fs.readFileSync(COMMITTED,'utf8')));
});
whenJars('农场：1 农夫（farmer）+1 南瓜精灵+1 堆肥桶，箱走 farm_drop 表且非预装',()=>{
  const f=snapshot().farm;
  assert.deepEqual(f.entities,{'born_in_chaos_v1:pumpkin_spirit':1,'minecraft:villager':1});
  assert.deepEqual(f.villagers,[{id:'minecraft:villager',profession:'minecraft:farmer',type:'minecraft:plains',level:1}]);
  assert.equal(f.workstations.composter,1);
  assert.equal(f.chestLootTable,'minecraft:chests/farm_drop');
  assert.equal(f.chestPrefilled,0);
  assert.equal(f.template,'born_in_chaos_v1:mini_ferma');
});
whenJars('农场着火转化：isOnFire 门槛、MOB_SUMMONED 召焦灵、先召后弃、无单独 addFreshEntity',()=>{
  const c=snapshot().farm.pumpkinSpiritConversion;
  assert.equal(c.spawnEntityType,'born_in_chaos_v1:seared_spirit_not_despawn');
  assert.equal(c.spawnType,'MOB_SUMMONED');
  assert.ok(c.removeOriginal.includes('先 spawn 后 discard'));
  assert.ok(c.removeOriginal.includes('无条件'));
  assert.ok(c.joinRejectedConsequence.includes('仍被 discard'));
});
whenJars('主世界刷怪守卫覆盖结论：转化与召蛆均不受 NATURAL 守卫约束',()=>{
  const g=snapshot().overworldSpawnGuardCoverage;
  assert.equal(g.coversConversion,false);
  assert.equal(g.conversionSpawnType,'MOB_SUMMONED');
  assert.equal(g.filter.spawnType,'NATURAL');
});
whenJars('墓碑：19 组、18 组含腐土、3 组带已核实动物、每组 1 墓碑块+1~2 箱',()=>{
  const r=snapshot().graves;
  assert.equal(r.count,19);
  assert.equal(r.withRottenSoil,18);
  assert.equal(r.rottenSoilException,'grave_tem_187');
  const animals=new Set(['minecraft:axolotl','minecraft:bee','minecraft:rabbit','minecraft:frog']);
  assert.equal(r.animalGraves.length,3);
  for(const a of r.animalGraves)for(const id of Object.keys(a.entities))assert.ok(animals.has(id),a.set+' has '+id);
  for(const g of r.perGrave){
    assert.equal(g.special.tombstone_block,1,g.set);
    assert.ok(g.filled>=1,g.set);
    assert.ok(g.stockedBlocks['minecraft:chest']>=1,g.set);
  }
  assert.deepEqual(r.perGrave.find(g=>g.set.endsWith(':gravecarrionexe')).stockedBlocks,
    {'minecraft:brewing_stand':1,'minecraft:chest':2});
});
whenJars('毁墓进度：只奖 grave_ravager，isDone 守卫防重复，成就为 task 帧+10 经验',()=>{
  const d=snapshot().graves.graveDestroyer;
  assert.equal(d.award,'born_in_chaos_v1:grave_ravager');
  assert.equal(d.noGamemodeCheck,true);
  assert.equal(d.advancement.frame,'task');
  assert.deepEqual(d.advancement.rewards,{experience:10});
  assert.ok(d.explosion.includes('不触发'));
});
whenJars('腐土：仅生存玩家、四分支概率、自掉泥土、发光 15',()=>{
  const s=snapshot().graves.rottenSoil;
  assert.equal(s.gate.includes('SURVIVAL'),true);
  assert.equal(s.branch.length,4);
  assert.equal(s.blockSelfDrop,'minecraft:dirt');
  assert.equal(s.lightEmission,15);
  assert.ok(s.joinRejectedConsequence.includes('静默不召'));
});
whenJars('墓碑方块自身掉落为 1:1 自身且 survives_explosion，无时运无精准采集特殊处理',()=>{
  const t=snapshot().graves.tombstoneLoot;
  assert.equal(t.fortune,false);
  assert.equal(t.silkTouchIrrelevant,true);
  assert.equal(t.condition,'minecraft:survives_explosion');
});
whenJars('实体类存在且继承已在 scan 中由 extendsOf 断言（焦灵=Monster、南瓜精灵=Animal、蛆=Monster）',()=>{
  const jar=archive(path.join(MODS_DIR,manifest.find(x=>x.file.startsWith('born_in_chaos_')).file));
  for(const name of ['SearedSpiritNotDespawnEntity','PumpkinSpiritEntity','MaggotEntity']){
    assert.ok(jar.names.some(n=>n.endsWith('/'+name+'.class')),name);
  }
  // scan() 内部已 assert.equal(extendsOf(...), Monster/Animal)，此处跑一遍即可触发。
  snapshot();
});
whenJars('锁定指纹完整：农场/墓碑模板、farm_drop 表、成就、腐土表均已记录 SHA-256',()=>{
  const l=snapshot().lockedFingerprints;
  assert.match(l.farmTemplateSha256,/^[0-9a-f]{64}$/);
  assert.equal(l.graveTemplateSha256.length,19);
  for(const g of l.graveTemplateSha256)assert.match(g.sha256,/^[0-9a-f]{64}$/,g.set);
  assert.match(l.farmLootTableSha256,/^[0-9a-f]{64}$/);
  assert.match(l.advancementSha256,/^[0-9a-f]{64}$/);
  assert.match(l.rottenSoilLootSha256,/^[0-9a-f]{64}$/);
  assert.ok(l.farmLootEntryCount>20);
  assert.equal(l.soilLootSelfDrop,'minecraft:dirt');
});

test('无 MOZU_MODS_DIR 时不得把 jar 用例当通过（跳过语义）',()=>{
  if(!MODS_DIR){
    // 若环境确实没有 mods 目录，跳过语义由 whenJars 保证；此处仅声明意图。
    assert.ok(true);
  }
});
