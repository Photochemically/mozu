// Offline mutation tests exercise the same checks that produce the committed evidence.
'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {archive}=require('../audit-lib.cjs');
const {inspect,forgeDefault}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const {scan,sourceFile,checkConversion,checkSoil,checkCallback,checkBlockTable,
  checkSpawn,checkExplosion,checkBridge}=require('./audit-farm-grave.cjs');

const file=sourceFile();
const actual=file?test:test.skip;
let cached;
const snapshot=()=>cached??=scan();
const read=rel=>fs.readFileSync(path.join(__dirname,'../bridge/src/main/java/dev/expedition/bridge',rel+'.java'),'utf8');
function change(lines,from,to){
  const result=lines.map(l=>l.replace(from,to));
  assert.notDeepEqual(result,lines,'mutation did not match source');
  return result;
}

test('原件路径支持精确 JAR 和旧目录变量，缺失时明确报错',()=>{
  assert.equal(sourceFile({MOZU_BIC_JAR:'pin',MOZU_MODS_DIR:'dir'}),'pin');
  assert.match(sourceFile({MOZU_MODS_DIR:'dir'}),/born_in_chaos_.*\.jar$/);
  assert.equal(sourceFile({}),undefined);
  assert.throws(()=>scan(''),/MOZU_BIC_JAR/);
});
test('直接核对 Java 守卫，拒绝把主世界过滤范围改成召唤',()=>{
  checkBridge(read);
  assert.throws(()=>checkBridge(p=>read(p).replace('==MobSpawnType.NATURAL','==MobSpawnType.MOB_SUMMONED')));
  assert.throws(()=>checkBridge(p=>read(p).replace('!overworld || !natural','!overworld')));
});
test('漏掉 maggot 共享上限或放过超限召唤都需要更新结论',()=>{
  for(const [from,to] of [['born_in_chaos_v1:maggot','other'],['event.setCanceled(true)','event.setCanceled(false)']])
    assert.throws(()=>checkBridge(p=>read(p).replaceAll(from,to)));
});
test('回调新增父结果拦截时必须撤回原结论',()=>{
  const lines=['10: invokespecial Block.onDestroyedByPlayer:', '13: istore 7',
    '17: invokestatic GraveDestroyerProcedure.execute:', '20: iload 7', '22: ireturn'];
  checkCallback(lines,'GraveDestroyerProcedure');
  lines.splice(2,0,'15: ifeq 20');
  assert.throws(()=>checkCallback(lines,'GraveDestroyerProcedure'),/guard/);
});
test('墓碑掉落表改变条件、产物或引入精准采集分支要报错',()=>{
  const table={type:'minecraft:block',random_sequence:'born_in_chaos_v1:blocks/tombstone_x',
    pools:[{rolls:1,conditions:[{condition:'minecraft:survives_explosion'}],
      entries:[{type:'minecraft:item',name:'born_in_chaos_v1:tombstone_x'}]}]};
  const verify=t=>checkBlockTable(t,'tombstone_x','born_in_chaos_v1:tombstone_x');
  verify(table);
  for(const edit of [p=>p.conditions=[],p=>p.entries[0].name='minecraft:dirt',
    p=>p.entries[0].conditions=[{condition:'minecraft:match_tool'}]]){
    const t=structuredClone(table);edit(t.pools[0]);assert.throws(()=>verify(t));
  }
});

actual('四份原件已核指纹，重新扫描与提交证据逐字段一致',()=>{
  const report=snapshot();
  assert.deepEqual(report,JSON.parse(fs.readFileSync(path.join(__dirname,'farm-grave-review.json'),'utf8')));
  assert.equal(report.sources.length,4);
  for(const src of report.sources)assert.match(src.sha256,/^[a-f0-9]{64}$/);
});
actual('农场绑定实际模板并保留原职业、工作站和旧记忆坐标',()=>{
  const f=snapshot().farm;
  assert.deepEqual(f.size,[18,10,13]);
  assert.deepEqual(f.profession,{profession:'minecraft:farmer',type:'minecraft:plains',level:1});
  assert.deepEqual(f.composterLocal,[9,1,4]);
  assert.deepEqual(f.originalMemories.job.pos,[-5,4,305]);
  assert.deepEqual(f.originalMemories.home.pos,[-1,5,310]);
});
actual('原箱仅引用 farm_drop，22 项原权重合计 592',()=>{
  const c=snapshot().farm.chest;
  assert.equal(c.prefilled,0);
  assert.deepEqual(c.rolls,{min:3,max:9});
  assert.deepEqual(c.bonus_rolls,{min:0,max:3});
  assert.equal(Object.keys(c.weights).length,22);
  assert.equal(c.weights['minecraft:golden_apple'],12);
  assert.equal(c.totalWeight,592);
});
actual('南瓜之灵同时具有 Animal 基类与 MONSTER 注册分类',()=>{
  const f=snapshot().farm;
  assert.equal(f.spirit.category,'MONSTER');
  assert.equal(f.spirit.base,'Animal');
  assert.equal(f.persistenceRequired,1);
  assert.equal(f.spirit.persistentTarget,true);
});
actual('19 组各有一块墓碑，逐一核对原表和固定箱',()=>{
  const r=snapshot().graves;
  assert.equal(r.count,19);
  assert.equal(r.prefilledChests,37);
  for(const g of r.perGrave){
    assert.equal(g.tombstone,g.drop);
    assert.match(g.lootSha256,/^[a-f0-9]{64}$/);
    assert.ok([1,2].includes(g.stockedBlocks['minecraft:chest']));
    assert.ok(Object.values(g.fixedItems).every(n=>Number.isInteger(n)&&n>0));
  }
});
actual('3 组动物、额外酿造台与空木桶单列，不算作预装箱',()=>{
  const r=snapshot().graves;
  assert.equal(r.animalGraves.length,3);
  assert.deepEqual(r.perGrave.flatMap(g=>Object.keys(g.entities)).sort(),
    ['minecraft:axolotl','minecraft:bee','minecraft:frog','minecraft:rabbit']);
  const grave=r.perGrave.find(g=>g.set.endsWith(':gravecarrionexe'));
  assert.deepEqual(grave.emptyContainers,['minecraft:barrel']);
  assert.equal(grave.stockedBlocks['minecraft:brewing_stand'],1);
});
actual('毁墓进度是手动授予的 task，奖励 10 经验',()=>{
  const a=snapshot().graves.advancement;
  assert.equal(a.frame,'task');
  assert.deepEqual(a.rewards,{experience:10});
  assert.deepEqual(a.criteria,{grave_ravager_0:{trigger:'minecraft:impossible'}});
});
actual('133 块腐土，tem_187 例外，阻光与发光分开',()=>{
  const r=snapshot().graves;
  assert.equal(r.soilBlocks,133);
  assert.deepEqual(r.rottenSoilException,['born_in_chaos_v1:grave_tem_187']);
  assert.equal(r.rottenSoil.blockDrop,'minecraft:dirt');
  assert.equal(r.rottenSoil.lightBlock,15);
  assert.ok(!('lightEmission' in r.rottenSoil));
});
actual('腐土三个条件分支互斥，空结果独立列出',()=>{
  const branches=snapshot().graves.rottenSoil.branches;
  assert.deepEqual(branches.map(b=>b.probability),[0.25,0.1875,0.140625,0.421875]);
  assert.deepEqual(branches.map(b=>b.kind),['MOB_SUMMONED','ItemEntity','ItemEntity','none']);
});
const prefix='net.mcreator.borninchaosv.procedures.';
const spirit=prefix+'PumpkinSpiritPriObnovlieniiTaktaSushchnostiProcedure';
const soil=prefix+'RottenSoilPriRazrushieniiBlokaIghrokomProcedure';
let bic,mc;
const procedure=name=>(bic??=inspect(file,[spirit,soil])).code(name,'execute');
actual('转化门槛反向、空值跳过 discard 或误认自然刷怪均应失败',()=>{
  const lines=procedure(spirit);
  checkConversion(lines);
  for(const [from,to] of [[/ifeq\s+258/,'ifne 258'],[/ifnull\s+107/,'ifnull 258'],['MOB_SUMMONED','NATURAL']])
    assert.throws(()=>checkConversion(change(lines,from,to)));
});
actual('腐土阈值、分支方向、落空重试或检查掉落结果变化必须报错',()=>{
  const lines=procedure(soil);
  checkSoil(lines);
  for(const [from,to] of [['0.25d','0.5d'],[/ifge\s+105/,'iflt 105'],[/goto\s+234/,'goto 105'],['167: pop','167: ifeq 171']])
    assert.throws(()=>checkSoil(change(lines,from,to)));
});
const entity='net.minecraft.world.entity.EntityType';
const condition='net.minecraft.world.level.storage.loot.predicates.ExplosionCondition';
const vanilla=(c,m)=>(mc??=inspect(process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg'),[entity,condition])).code(c,m);
actual('spawn 若改为返回入场结果或 null，旧证据必须失效',()=>{
  const lines=vanilla(entity,'m_262455_');
  checkSpawn(lines);
  assert.throws(()=>checkSpawn(change(lines,/28: aload\s+8/,'28: aconst_null')));
  assert.throws(()=>checkSpawn(change(lines,'Entity;)V','Entity;)Z')));
});
actual('爆炸无半径分支或随机比较变化必须报错',()=>{
  const lines=vanilla(condition,'test');
  checkExplosion(lines);
  for(const [from,to] of [['46: iconst_1','46: iconst_0'],['ifgt','iflt'],['fdiv','fmul']])
    assert.throws(()=>checkExplosion(change(lines,from,to)));
});
actual('用原件直接复核代表物品，避免把原表和预装堆栈混同',()=>{
  const data=snapshot().graves.perGrave.find(g=>g.set.endsWith(':grave_tem_187'));
  const raw=archive(file).read(data.nbtFile);
  assert.equal(require('node:crypto').createHash('sha256').update(raw).digest('hex'),data.sha256);
  assert.equal(data.fixedItems['minecraft:netherite_scrap'],2);
});
