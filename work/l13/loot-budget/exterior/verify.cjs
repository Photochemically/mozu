'use strict';
const assert=require('node:assert/strict');
const sources=require('../sources/verify.cjs');
const compat=require('../compat/check.cjs');
const rescue=require('../rescue/check.cjs');
const grants=require('../delivery/check.cjs');
const buildings=require('../buildings/check.cjs');
const discovery=require('../buildings/discovery.cjs');
const rules=require('../../bridge/src/main/resources/b4/exterior-v1.json');
function integer(value,max=32768) {
  assert(Number.isSafeInteger(value)&&value>=0&&value<=max,'计数或点数不合法');
  return value;
}
const identity=['host','kind','root','profile','cap36','mode','sample'];
const common=['access','raw36','planned36','protected36','held36','wouldRemove','removed','unpriced','watch'];
function prices(row,summary) {
  if(!Object.hasOwn(row,'priceGaps')) {
    if(row.state!=='PENDING')summary.legacy+=integer(row.unpriced);
    return;
  }
  assert(row.state!=='PENDING' && integer(row.unpriced)>0,'无未知物品时不能报告明细');
  const value=row.priceGaps;
  assert(value && typeof value==='object' && !Array.isArray(value));
  assert.deepEqual(Object.keys(value).sort(),['items','remainder']);
  assert(value.items && typeof value.items==='object' && !Array.isArray(value.items));
  const pairs=Object.entries(value.items);
  assert(pairs.length<=16,'明细超出上限');
  let count=integer(value.remainder);
  summary.remainder+=count;
  for(const [id,n] of pairs){
    assert(id.length<=128 && /^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(id) && integer(n)>0,'无效物品明细');
    count+=n;summary.items[id]=(summary.items[id]??0)+n;
  }
  assert.equal(count,row.unpriced,'未知件数不符');
}
function verify(snapshot) {
  assert(snapshot.scope==='all_instances'&&Array.isArray(snapshot.exteriorLoot),'请使用不附实例编号的完整快照');
  const seen=new Set(),rows=snapshot.exteriorLoot;
  assert(rows.length<=768,'登记总数超限');
  const byHost={},groups={},priceGaps={items:{},remainder:0,legacy:0};
  for(const row of rows) {
    const {sample,profile,mode,state,host}=row;
    compat.eligible(row,rules);compat.menu(row);grants.check(row);
    assert(typeof sample==='string'&&/^[a-f0-9]{1,16}$/.test(sample)&&!seen.has(sample),'重复或无效样本');
    seen.add(sample);
    assert((byHost[host]=(byHost[host]||0)+1)<=256,'维度登记超限');
    assert(['SURVEY','SETTLE'].includes(mode)&&['PENDING','HELD','FINAL'].includes(state),'非法模式或阶段');
    assert.deepEqual(Object.keys(row).sort(),[...identity,'state',...['priceGaps','deliveries','forgeScreen','interrupted','parcel','menuPath','menuOwner'].filter(k=>Object.hasOwn(row,k)),...(Object.hasOwn(row,'menu')?['menu']:[]),...(Object.hasOwn(row,'building')?['building']:[]),...(Object.hasOwn(row,'sources')?['sources']:[]),...(state==='PENDING'?[]:common),
      ...(state==='FINAL'?['paid36']:[])].sort(),'未完成记录不能推断实付');
    prices(row,priceGaps);sources.check(row);rescue.check(row);
    const key=host+' '+profile+' '+mode+(row.building?' building':'');
    const g=groups[key]??={pending:0,held:0,final:0,noPlayer:0,player:0,unknownItems:0,watch:0,removed:0,
      protectedOver:0,plannedCut36:0,paid36:0,missingFromSlots36:0};
    g[state.toLowerCase()]++;
    if(state==='PENDING')continue;
    assert(['player','no_player'].includes(row.access),'非法首开上下文');
    g[row.access==='player'?'player':'noPlayer']++;
    const raw=integer(row.raw36,512*64*720*36),planned=integer(row.planned36,raw);
    assert(planned<=Math.max(integer(row.protected36,planned),row.building?.allowed36??row.cap36),'结算超限');
    assert.equal(row.held36,mode==='SURVEY'?raw:planned,'预留不符');
    assert.equal(integer(row.wouldRemove)===0&&!row.building?.wouldRestore,raw===planned,'扣减件数与计划矛盾');
    assert.equal(row.removed,mode==='SURVEY'?0:row.wouldRemove,'调查组不得扣减');
    g.unknownItems+=integer(row.unpriced);g.watch+=integer(row.watch);g.removed+=row.removed;
    if(row.protected36>(row.building?.allowed36??row.cap36))g.protectedOver++;
    g.plannedCut36+=raw-planned;
    if(state==='FINAL') {
      g.paid36+=integer(row.paid36,row.held36);
      g.missingFromSlots36+=row.held36-row.paid36;
    }
  }
  const grouped=buildings.check(rows);
  const coverage=discovery.summarize(snapshot,grouped);
  return {samples:rows.length,groups,...(coverage?{discovery:coverage}:{}),...(rows.some(r=>r.unpriced)?{priceGaps}:{}),...(grouped.length?{buildings:grouped}:{}),
    ...(rows.some(r=>r.menuPath||r.interrupted||r.parcel||r.deliveries||r.sources?.personal>r.sources?.paidPersonal)?{recovery:rescue.audit(rows)}:{}),
    ...(rows.some(r=>r.forgeScreen||r.deliveries||r.menuOwner)?{delivery:grants.summarize(rows)}:{}),
    ...(rows.some(r=>r.menu||r.profile==='engineer'||r.building?.family==='room'||['hopper','dropper'].includes(r.kind))?{compat:compat.summary(rows)}:{}),
    ...(rows.some(r=>r.sources)?{sources:sources.summarize(rows)}:{})};
}
function compare(first,last) {
  const before=verify(first),after=verify(last);
  discovery.transition(first.buildingDiscovery,last.buildingDiscovery);
  const current=new Map(last.exteriorLoot.map(v=>[v.sample,v]));
  let missingPending=0,advanced=0;
  for(const prev of first.exteriorLoot) {
    const row=current.get(prev.sample);
    if(!row&&prev.state==='PENDING'){missingPending++;continue}
    assert(row,'已消耗记录丢失');
    buildings.samePart(prev,row);sources.same(prev,row);rescue.transition(prev,row);
    for(const k of identity)assert.equal(row[k],prev[k],'签发身份改变');
    if(prev.state==='FINAL'){
      grants.compare(prev,row);
    }
    if(prev.state==='HELD') {
      assert.notEqual(row.state,'PENDING','已消耗样本回退');
      assert.deepEqual(prev.priceGaps,row.priceGaps,'预留报价缺项发生变化');
      for(const k of common)assert.equal(prev[k],row[k],'预留回执改变');
    }
    if(row.state!==prev.state)advanced++;
  }
  return {before,after,advanced,missingPending};
}
if(require.main===module) {
  try {
    const files=process.argv.slice(2);assert(files.length===1||files.length===2,'用法 node verify.cjs 完整快照 [同一存档后续完整快照]');
    const snapshots=files.map(f=>JSON.parse(require('node:fs').readFileSync(f,'utf8').replace(/^\uFEFF/,'')));
    console.log(JSON.stringify(files.length===1?verify(snapshots[0]):compare(...snapshots),null,2));
  }catch(e){console.error(e.code==='ERR_ASSERTION'?e.message:'无法读取样本，请检查路径和快照版本');process.exitCode=1}
}
module.exports={verify,compare};
