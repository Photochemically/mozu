'use strict';
// Inspect one specified instance. A memory snapshot can never certify item pickup.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {checkAccess}=require('../automation/access.cjs');
const {fieldFixed}=require('../../field-check.cjs');
const catalog=require('../../bridge/src/main/resources/b4/tiers-v1.json');
const base=require('../../bridge/src/main/resources/b4/settlement-v1.json');
const item='kubejs:expedition_steelwoven_fiber';
const cost=base.items[item].cost;
const n=(x,max=Number.MAX_SAFE_INTEGER)=>{assert(Number.isSafeInteger(x)&&x>=0&&x<=max,'无效金额或计数');return x};
const pos=t=>{const xyz=[t.x,t.y,t.z];assert(xyz.every(Number.isSafeInteger));return xyz.join(',')};
function scope(target,tier,count) {
  const old={'dungeons_arise:shiraz_palace':'X','dungeons_arise:bandit_towers':'M'}[target];
  const def=catalog.targets[target];assert(old||def,'未登记目标');
  const size=old||def.size||(count<=6?'S':count<=16?'M':count<=40?'L':'X');
  const roots=old?Object.keys(base.tables).filter(k=>k.startsWith('dungeons_arise:chests/'+target.split(':')[1]+'/')):def.roots;
  return {cap:catalog.capacities[size][tier-1],mode:old?'settlement':'tiers',roots};
}
function portal(doc) {
  assert.equal(doc.reportSchema,2);assert.equal(doc.source,'current_server_memory');
  assert.equal(doc.runtimeAcceptancePassed,false);assert.equal(doc.portalCount,1);
  assert.equal(doc.portals.length,1);
  const p=doc.portals[0];
  assert.equal(p.phase,'READY');assert(['EXPLORATION','UNSTABLE'].includes(p.kind));
  assert.match(p.id,/^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/);
  return p;
}
function inspect(doc) {
  const p=portal(doc),l=doc.buildingLoot;
  assert.equal(l.status,'registered');assert.equal(l.target,p.structure);assert.equal(p.selection.target,l.target);
  assert.equal(p.selection.provider,'WDA');assert.equal(l.tier,p.effectiveTier);
  assert(n(l.tier,5)>=3);assert(n(l.signedSites)>0);assert(l.access);
  checkAccess(l);
  const spec=scope(l.target,l.tier,l.signedSites);
  assert.equal(l.mode,spec.mode);assert.equal(l.cap36,spec.cap);
  assert.equal(l.gemDebits,l.used.reduce((a,r)=>a+n(r.gemPoints),0));n(l.gemDebits,n(l.gemCap));
  assert.equal(l.goods36,l.used.reduce((a,r)=>a+n(r.goods36),fieldFixed(l)));
  assert.equal(n(l.goods36)+n(l.structure36??0)+n(l.supply36)+36*l.gemDebits+n(l.remaining36),spec.cap);
  assert.equal(l.pendingSites,0,'存在未确认原箱或补给');
  for(const r of l.used) {
    assert.equal(r.finalized,true);assert(spec.roots.includes(r.table),'箱表不属于目标');
    if(r.supply36!=null)assert.equal(r.supplyPaid,true);
  }
  const f=l.growthFloor;
  assert(f,'该实例没有登记成长试验');
  assert.equal(f.item,item);assert.equal(cost,792);
  n(f.order,2147483647);n(f.before,99);n(f.after,99);
  assert(['ARMED','DRY','EXISTING','HELD','PLACED'].includes(f.state));
  const paid=['HELD','PLACED'].includes(f.state);
  assert.equal(f.debit36,paid?cost:0);
  n(l.growth,base.pieces.growth[l.tier-1]);
  if(f.state==='ARMED') {
    assert.equal(f.order+f.before+f.after,0);assert(!Object.hasOwn(f,'site'));
  } else {
    assert(f.order>0);
    const r=l.used.find(r=>pos(r)===pos(f.site));assert(r,'未找到签发箱位');
    assert.equal(r.offeredGoldNuggets,0);
    const total=f.before+Math.round(100*base.ceilings.growth[l.tier-1]);
    if(f.state==='EXISTING')assert(l.growth>0);
    else assert.equal(paid,total>=100,'保底触发条件错误');
    assert.equal(f.after,f.state==='DRY'?total:0);
    if(paid)assert(r.goods36>=cost&&l.growth>=1,'少扣保底费用');
  }
  return {portal:p.id,tier:l.tier,order:f.order,before:f.before,after:f.after,state:f.state,
    debit36:f.debit36,writeConfirmed:f.state==='PLACED',requiresReview:f.state==='HELD',runtimeAcceptancePassed:false};
}
function sequence(docs) {
  const rows=docs.map(inspect);
  assert(rows.length>=2);assert.equal(new Set(rows.map(r=>r.portal)).size,rows.length,'重复实例');
  rows.forEach((r,i)=>{
    assert(r.order>0&&!r.requiresReview,'存在未结算或不确定写入');
    if(i) {assert.equal(r.order,rows[i-1].order+1,'缺少中间实例');assert.equal(r.before,rows[i-1].after)}
  });
  return rows;
}
function repeat(a,b) {
  const first=inspect(a),second=inspect(b);
  assert.deepEqual(first,second);
  assert(!first.requiresReview&&first.order>0,'没有可复验的已完成回执');
  for(const key of ['target','mode','signedSites','usedSites','used','field','growthFloor','goods36','remaining36','structure36','gemDebits','supply36'])
    assert.deepEqual(a.buildingLoot[key],b.buildingLoot[key],key);
  assert.equal(portal(a).destination.nativePocketId,portal(b).destination.nativePocketId);
  return second;
}
function boss(a,b) {
  const p=portal(a),q=portal(b);
  assert.equal(p.id,q.id);
  assert.equal(p.destination.nativePocketId,q.destination.nativePocketId);
  assert.equal(p.structure,q.structure);assert.equal(p.effectiveTier,q.effectiveTier);
  const permit=p.bossDropPermit;
  assert.match(permit,/^(?:budget_boss_(?:0|[1-9][0-9]*)|bic_dark_tower_supreme)$/);
  assert.equal(permit,q.bossDropPermit);
  for(const x of [p,q])assert.deepEqual(x.recordedDefeatedBossIds.filter(k=>/^(?:budget_boss_|bic_dark_tower_supreme)/.test(k)),[permit]);
  return {portal:p.id,permit,finalDeathRecorded:true,runtimeAcceptancePassed:false};
}
module.exports={inspect,sequence,repeat,boss};
if(require.main===module) {
  const read=file=>JSON.parse(fs.readFileSync(file,'utf8'));
  const [flag,...args]=process.argv.slice(2);
  let result;
  if(flag==='--fixture'&&args.length===1) {
    const load=name=>read(path.join(args[0],'growth-'+name+'.json'));
    const docs=[load(1),load(2)];result=sequence(docs);
    assert.deepEqual(result.map(r=>r.state),['DRY','PLACED']);
    docs.forEach((d,i)=>repeat(d,load((i+1)+'-reload')));
  } else if(flag==='--inspect'&&args.length===1)result=inspect(read(args[0]));
  else if(flag==='--sequence')result=sequence(args.map(read));
  else if(flag==='--repeat'&&args.length===2)result=repeat(...args.map(read));
  else if(flag==='--boss'&&args.length===2)result=boss(...args.map(read));
  else throw Error('请用 --inspect 单份、--sequence 多栋、--repeat 或 --boss 重进前后两份指定实例快照');
  console.log(JSON.stringify(result));
}
