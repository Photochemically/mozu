'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {scan,inspect,forgeDefault,extraFiles,checkPin}=require('./audit-pumpkin-review.cjs');
const {checkTrigger,checkLoot,checkTransition,checkSeason,checkResident}=require('./verify-pumpkin-paths.cjs');
const ev=require('./pumpkin-review.json');
const manifest=require('../../mod-audit/manifest.json');
const bic=process.env.MOZU_BIC_JAR;
const bin=process.env.MOZU_FORGE_BINPATCHED_JAR || forgeDefault('binpatched');
const uni=process.env.MOZU_FORGE_UNIVERSAL_JAR || forgeDefault('universal');
const extras=bic && extraFiles(bic,manifest);
const ready=bic && [bic,bin,uni,...Object.values(extras)].every(f=>fs.existsSync(f));
const live={skip:ready?false:'缺少锁定原件，不能报告完整通过'};
const chain=ev.bossChain;
const byPath=id=>ev.trigger.breakPaths.find(row=>row.path===id).outcome;
const ns='net.mcreator.borninchaosv.';
const sir=ns+'entity.SirPumpkinheadEntity';
const head=ns+'entity.PumpkinheadEntity';
const blk=ns+'block.InfernalEvilPumpkinSBlock';
const season=ns+'procedures.SerPumpkinheadSpavnProcedure';
const tick=ns+'procedures.SerPumpkinheadGProcedure';
let cached;
function sample(){return cached??=inspect(bic,[sir,head,blk,season,tick]);}

test('证据完整，来源、风险与运行状态可核对',()=>{
  assert.equal(ev.schema,2);
  assert.equal(new Set(ev.sources.map(p=>p.file)).size,5);
  for(const pin of ev.sources) {
    assert.equal(path.basename(pin.file),pin.file);
    assert.match(pin.sha256,/^[a-f0-9]{64}$/);
    if(pin.file.startsWith('forge-'))continue;
    checkPin(pin.file,pin.sha256,manifest.find(f=>f.file===pin.file).sha256);
  }
  assert.doesNotMatch(JSON.stringify(ev),/[A-Za-z]:[\\/]/);
  assert.equal(ev.trigger.runtimeVerified,false);
  assert.equal(ev.risks.length,8);
  assert.match(ev.verdict,/暂缓/);
});
test('指纹错误或缺失不能当作同一原件',()=>{
  assert.throws(()=>checkPin('Forge','b'.repeat(64),'c'.repeat(64)),/Unverified/);
  assert.throws(()=>checkPin('Create','a','a'));
  assert.throws(()=>extraFiles('x',[]),/Create/);
});
test('五份锁定原件重算结构、流程和证据全文',live,()=>{
  assert.deepEqual(scan(bic,bin,uni,manifest),ev);
});
test('模板只有一颗触发南瓜和八处共十六根点燃的蜡烛',()=>{
  const t=ev.structure.template;
  assert.equal(t.palette[t.triggerBlock],1);
  assert.deepEqual(t.triggerPos,[2,1,2]);
  assert.deepEqual(t.entities,[]);
  assert.deepEqual(t.spawners,[]);
  assert.equal(t.candles.length,8);
  assert.equal(t.candleCounts.reduce((n,c)=>n+c,0),16);
  assert.equal(t.totalCandles,16);
  assert.equal(ev.structure.triggerLootTable.pools,undefined);
});
test('机械手采掘、搬运、常规破坏与转化药剂不可混为一条路径',()=>{
  assert.equal(new Set(ev.trigger.breakPaths.map(p=>p.path)).size,13);
  for(const key of ['create_deployer','survival','creative','silk_touch'])assert.equal(byPath(key),'sir_if_callback');
  for(const key of ['create_contraption','create_breaking','piston','explosion','direct_remove'])
    assert.equal(byPath(key),'no_player_callback');
  assert.equal(byPath('adventure'),'conditional');
  assert.equal(byPath('concurrent'),'unverified');
  assert.equal(byPath('transmuting_elixir'),'lord_attempt');
});
test('如果移除结果开始参与条件判断则旧证据无效',live,()=>{
  const code=sample().code(blk,'onDestroyedByPlayer');
  checkTrigger(code);
  const guarded=code.slice();
  guarded.splice(guarded.findIndex(s=>s.includes('istore')),0,'   12: ifeq   34');
  assert.throws(()=>checkTrigger(guarded),/gates/);
  assert.throws(()=>sample().code(blk,'nonexistent'),/Missing/);
});
test('转阶段必须是严格小于，先弃旧再召两实体',live,()=>{
  const code=sample().code(tick,'execute');
  const check=ls=>checkTransition(ls,30,'FELSTEED','SIR_PUMPKINHEAD_WITHOUT_HORSE');
  check(code);
  for(const change of [s=>s.replace('ifge','ifgt'),s=>s.replace('m_146870_', 'changed'),
                         s=>s.replace('FELSTEED:', 'OTHER:')])
    assert.throws(()=>check(code.map(change)),/out-of-order/);
  assert.equal(chain.phase2.thresholdExclusive,20);
  assert.equal(chain.phase3.encounterCompletion,'undecided');
});
test('四个常驻阶段或伴生实体与初始爵士、仆从分开记录',()=>{
  assert.deepEqual(Object.entries(chain.persistence).filter(([,p])=>p.constructorPersistence)
    .map(([id])=>id).sort(),['Felsteed','Pumpkinhead','SirPumpkinheadWithoutHorse','SirTheHeadless']);
  assert.equal(Object.keys(chain.persistence).length,6);
  assert.ok(Object.values(chain.persistence).every(p=>p.delegatesSaveAndLoad));
});
test('拿错持久化目标或者只扫描方法名会失败',live,()=>{
  checkResident(sample(),sir,false);
  checkResident(sample(),head,true);
  assert.throws(()=>checkResident(sample(),head,false));
  assert.throws(()=>checkResident(sample(),sir,true));
});
test('掉落由实体注册名派生，换路径或移除池要报错',live,()=>{
  const type='net.minecraft.world.entity.EntityType';
  const lines=inspect(extras.srg,[type]).code(type,'m_20677_');
  const item='born_in_chaos_v1:pumpkinhead';
  const loot={type:'minecraft:entity',pools:chain.loot.pools};
  assert.equal(checkLoot(lines,item,loot).defaultTable,chain.loot.defaultTable);
  assert.equal(chain.loot.defaultTable,'born_in_chaos_v1:entities/pumpkinhead');
  assert.equal(chain.loot.finalDropsVerified,false);
  assert.throws(()=>checkLoot(lines.map(l=>l.replace('entities/','blocks/')),item,loot));
  assert.throws(()=>checkLoot(lines,item,{...loot,pools:[]}));
});
test('进度归属使用伤害来源，取消死亡不能仅凭进度确认完成',()=>{
  assert.equal(chain.advancement.directEntityRequired,false);
  assert.equal(chain.advancement.checksDeathAccepted,false);
  assert.equal(chain.advancement.xp,30);
  assert.equal(chain.advancement.id,'born_in_chaos_v1:pumpkin_sir');
});
test('季节窗口和手动节日回退分开判定，不能漏掉十一月六日与七日',live,()=>{
  const code=sample().code(season,'execute');
  assert.deepEqual(checkSeason(code),ev.naturalSpawn.sharedPredicate);
  assert.throws(()=>checkSeason(code.map(l=>l.replace(/bipush\s+7$/,'bipush 5'))));
  assert.throws(()=>checkSeason(code.filter(l=>!l.includes('HALLOWEEN_EVENT:'))));
  assert.equal(ev.naturalSpawn.directSummonUsesNaturalPredicate,false);
});
test('临时魔壤、常驻魔壤、闪电请求和天气调用分别保留验证范围',()=>{
  assert.deepEqual(chain.terrain.below,['water','lava','kelp_plant','seagrass','tall_seagrass']);
  assert.equal(chain.terrain.destructible.atZero,'destroyBlock(false)');
  assert.equal(chain.terrain.temporary.length,4);
  assert.equal(chain.lightning.visualOnlySet,false);
  assert.equal(chain.weather.ddRuntimeVerified,false);
  assert.equal(chain.minions.callbackBeforeSuperHurt,true);
  assert.equal(chain.mobility.passengerBoatRemovalRisk,true);
});
