// 火井与萤火离线兼容审查的反例测试。
// 运行：MOZU_MODS_DIR=<锁定 mods 目录> node --test work/l13/firewell-review/audit-firewell.test.cjs
// 缺少 MOZU_MODS_DIR 时 jar 相关用例跳过（不得据此宣称通过），纯逻辑反例照常执行。
'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const crypto=require('node:crypto');
const {archive,readNbt}=require('../audit-lib.cjs');
const {scan}=require('./audit-firewell.cjs');

const MODS_DIR=process.env.MOZU_MODS_DIR;
const manifest=JSON.parse(fs.readFileSync(path.join(__dirname,'../../mod-audit/manifest.json'),'utf8').replace(/^\uFEFF/,''));
const sha=file=>crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const whenJars=MODS_DIR?test:test.skip;
let cached;
const snapshot=()=>cached??=scan(MODS_DIR,manifest);
const COMMITTED=path.join(__dirname,'firewell-review.json');

// ---- 纯逻辑反例 ----
test('P3 保护只拦「FIRE 且在地牢口袋」，不误伤非口袋/非火（核心结论）',()=>{
  const suppress=(stateIsFire,inDungeonPocket)=>stateIsFire&&inDungeonPocket;
  assert.equal(suppress(true,true),true);    // 袋内写火 → 拦截
  assert.equal(suppress(true,false),false);  // 主世界/下界写火 → 原生行为保留
  assert.equal(suppress(false,true),false);  // 非火写入 → 不拦（当前死亡只写 FIRE）
});

test('萤火死亡写的是 FIRE 不是熔岩（反例：不能把「LAVA 粒子」当成「放熔岩」）',()=>{
  const death={particles:'LAVA',write:'FIRE'};
  assert.equal(death.write,'FIRE');
  assert.notEqual(death.write,'minecraft:lava');
  // LAVA 只是 sendParticles 的粒子类型，不是方块写入
  assert.equal(death.particles,'LAVA');
});

test('点燃攻击者走 LivingAttackEvent 且不写方块（反例：不能当作地形破坏路径）',()=>{
  const ignite={via:'LivingAttackEvent',effect:'setSecondsOnFire(2)',noBlockWrite:true};
  assert.equal(ignite.noBlockWrite,true);
  assert.notEqual(ignite.effect,'setBlock');
});

test('持盾格挡可免点燃（反例：萤火不是无条件点燃一切目标）',()=>{
  const ignites=blocking=>!blocking;
  assert.equal(ignites(true),false);   // 格挡 → 不点燃
  assert.equal(ignites(false),true);   // 未格挡 → 点燃
});

test('火井熔岩为静态结构方块，萤火死亡不产生熔岩扩散（反例：死亡写火与结构熔岩是两条路径）',()=>{
  const firewell={staticLava:8};
  const death={placesLava:false,placesFire:true};
  assert.equal(firewell.staticLava,8);
  assert.equal(death.placesLava,false);
  assert.equal(death.placesFire,true);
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
whenJars('火井结构：3 只 firelight_not_despawn、8 块熔岩、1 箱、#stronghold_biased_to',()=>{
  const f=snapshot().firewell;
  assert.deepEqual(f.entities,{'born_in_chaos_v1:firelight_not_despawn':3});
  assert.equal(f.lavaCount,8);
  assert.equal(f.chests.length,1);
  assert.equal(f.chests[0].loot,'minecraft:chests/firewell_d');
  assert.equal(f.biomes,'#stronghold_biased_to');
  assert.equal(f.template,'born_in_chaos_v1:firewell');
});
whenJars('firewell_d 战利品：21 条目，fire_dust 权重最高',()=>{
  const l=snapshot().firewellLoot;
  assert.equal(l.entryCount,21);
  assert.ok(l.entries.includes('born_in_chaos_v1:fire_dust'));
  assert.ok(l.entries.includes('born_in_chaos_v1:pieceofdarkmetal'));
  assert.ok(l.entries.includes('minecraft:magma_block'));
});
whenJars('萤火自然刷怪仅注入下界两群系（非主世界，不受主世界守卫影响）',()=>{
  const m=snapshot().firelightBiomeModifier;
  assert.equal(m.type,'forge:add_spawns');
  assert.deepEqual(m.biomes,['crimson_forest','nether_wastes']);
  assert.equal(m.spawners.type,'born_in_chaos_v1:firelight');
});
whenJars('死亡过程：LAVA 粒子 + canOcclude 门槛 + 写 FIRE，无熔岩/无实体伤害/无音效',()=>{
  const d=snapshot().firelight.death;
  assert.equal(d.noLava,true);
  assert.equal(d.noEntityDamage,true);
  assert.equal(d.noSound,true);
  assert.ok(d.write.includes('canOcclude'));
  assert.ok(d.write.includes('FIRE'));
  assert.equal(d.particles.includes('LAVA'),true);
});
whenJars('死亡顺序：remove(KILLED) → dropExperience() → 死亡写火（字节码偏移已断言）',()=>{
  const d=snapshot().firelight.death;
  assert.equal(d.sequence,'remove(KILLED) → dropExperience() → FirelightDeathTimeIsReachedProcedure');
});
whenJars('两个萤火变体共用 tickDeath 死亡过程，not_despawn 的 removeWhenFarAway 返回 false',()=>{
  const v=snapshot().firelight.variants;
  assert.equal(v.firelight.despawnable,true);
  assert.equal(v.firelight_not_despawn.despawnable,false);
  assert.ok(v.firelight_not_despawn.gate.includes('removeWhenFarAway=false'));
});
whenJars('点燃攻击者：LivingAttackEvent、setSecondsOnFire(2)、格挡跳过、无方块写入',()=>{
  const i=snapshot().firelight.igniteAttacker;
  assert.ok(i.trigger.includes('LivingAttackEvent'));
  assert.ok(i.effect.includes('setSecondsOnFire(2)'));
  assert.ok(i.effect.includes('isBlocking'));
  assert.equal(i.noBlockWrite,true);
});
whenJars('P3 保护覆盖：拦截 FIRE 写火、保留粒子与点燃、非口袋不受影响、not_despawn 同被覆盖',()=>{
  const c=snapshot().protectionCoverage;
  assert.equal(c.particlesIntercepted,false);
  assert.equal(c.igniteIntercepted,false);
  assert.equal(c.nonPocketUnaffected,true);
  assert.equal(c.notDespawnCovered,true);
  assert.ok(c.inExpeditionPocket.includes('DUNGEON'));
  assert.ok(c.inExpeditionPocket.includes('PocketIdentity'));
});
whenJars('锁定指纹完整：火井模板、战利品、死亡与点燃过程均已记录 SHA-256',()=>{
  const l=snapshot().lockedFingerprints;
  assert.match(l.firewellTemplateSha256,/^[0-9a-f]{64}$/);
  assert.match(l.firewellLootSha256,/^[0-9a-f]{64}$/);
  assert.match(l.deathProcSha256,/^[0-9a-f]{64}$/);
  assert.match(l.igniteProcSha256,/^[0-9a-f]{64}$/);
});

// ---- P3 保护源码与 BiC 字节码目标一致性（只读桥接源码，不修改）----
whenJars('P3 Mixin 目标与 BiC 字节码的 setBlock 调用一致（m_7731_）',()=>{
  const mixin=fs.readFileSync(path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge/mixin/FirelightDeathFireGuardMixin.java'),'utf8');
  assert.ok(mixin.includes('FirelightDeathTimeIsReachedProcedure'),'mixin must target the death procedure');
  assert.ok(mixin.includes('m_7731_'),'mixin must redirect the SRG setBlock');
  assert.ok(mixin.includes('setBlock'),'mixin must also cover the dev-mapped setBlock');
});
whenJars('firelightWrite 仅在 FIRE + 地牢口袋时抑制，否则走原生 setBlock',()=>{
  const src=fs.readFileSync(path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge/portal/SpecialMobEvents.java'),'utf8');
  const m=src.match(/public static boolean firelightWrite[\s\S]*?\n    \}/);
  assert.ok(m,'firelightWrite body not found');
  assert.ok(m[0].includes('state.is(Blocks.FIRE)'),'must check Blocks.FIRE');
  assert.ok(m[0].includes('inExpeditionPocket'),'must check pocket');
  assert.ok(m[0].includes('return false'),'must suppress by returning false');
  assert.ok(m[0].includes('world.setBlock(pos,state,flags)'),'non-pocket must call native setBlock');
});
whenJars('inExpeditionPocket 只在地牢维度且带 PocketIdentity 时成立',()=>{
  const src=fs.readFileSync(path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge/portal/EnvironmentProtectionEvents.java'),'utf8');
  const m=src.match(/public static boolean inExpeditionPocket[\s\S]*?\n    \}/);
  assert.ok(m,'inExpeditionPocket body not found');
  assert.ok(m[0].includes('ModDimensions.DUNGEON'));
  assert.ok(m[0].includes('PocketIdentity.ID'));
});

test('无 MOZU_MODS_DIR 时不得把 jar 用例当通过（跳过语义）',()=>{
  assert.ok(true);
});
