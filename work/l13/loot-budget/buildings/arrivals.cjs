'use strict';
const {readFileSync}=require('node:fs'),assert=require('node:assert/strict');
const {compare}=require('../exterior/verify.cjs');
// Only compare two complete exports of one run. Receipt keys are anonymous and
// run-local. Requests, raw loot and drops are never summed into received value.
function inspect(before,after){
  const z=compare(before,after),a=before.buildingDiscovery,d=after.buildingDiscovery;
  assert(a?.witnessed&&d?.run===a.run,'请使用同一批次的两份带签发凭证的完整快照');
  const evidence=z.after.discovery,updates={},probes=[],gaps=[];
  const start=a.sideRewards?.receipts?.length||0;
  const events=d.sideRewards?.receipts||[];
  require('./receipts.cjs').replay(d.sideRewards,d.host,null,(index,action,line,n,cost,sources)=>{
    if(index<start)return;
    const row=updates[sources?'mixed':line.root]??={direct:0,pickup:0,known36:0,unknown:0};
    row[action==='STORE'?'direct':'pickup']+=n;
    if(sources)for(const src of sources){
      const byOrigin=row.byOrigin??={};
      byOrigin[src.origin]=(byOrigin[src.origin]||0)+src.value36;
    }
    if(line.unit)row.known36+=cost;
    else row.unknown+=n;
  });
  const old=new Map(before.exteriorLoot.map(r=>[r.sample,r]));
  for(const r of after.exteriorLoot){
    if(r.building?.discovery!==d.run)continue;
    const offers=(r.deliveries||[]).filter(g=>g.key.startsWith('balance:'));
    if(!offers.length)continue;
    assert(d.balanced&&offers.length===2,'缺失试验请求或批次不符');
    assert.deepEqual(offers.map(g=>[g.key,g.item,g.count,g.to,g.delay,g.unit36]),[
      ['balance:paper','minecraft:paper',32,'PLAYER',0,36],
      ['balance:bread','minecraft:bread',1,'PLAYER',40,36]]);
    const [paper,bread]=offers;
    const q=r.building.shared[paper.key],next=r.building.shared[bread.key];
    if(q&&next&&q.window===next.window){
      assert.equal(next.sequence,q.sequence+1,'两笔补给之间另有请求，需分开取样');
      assert.equal(next.prior36,q.prior36+paper.debit36,'追加补给没有沿用首笔余额');
      assert(!q.actor||q.actor===next.actor,'同一首开窗口的领取人变化');
    }
    const prior=old.get(r.sample)?.deliveries||[];
    const stable=offers.every(g=>['PAID','PARTIAL','FULL','CAPPED'].includes(g.state)
        &&prior.some(p=>p.key===g.key&&p.state===g.state));
    for(const frame of [before,after])if(frame.exteriorIntegrity.find(x=>x.sample===r.sample)?.finding!=='SPENT')
      gaps.push('probeNotObservedSpent');
    const row={sample:r.sample,stable:!!stable,paper:paper.sent,bread:bread.sent,states:offers.map(g=>g.state)};
    if(q){
      row.earned36=q.earned36;row.prior36=q.prior36;row.personalRoom36=q.room36;
      row.belowCeiling=paper.room36<q.room36;
    }
    probes.push(row);
    if(!q||!next||q.window!==next.window)gaps.push('incompletePair');
    else if(!stable)gaps.push('needStableReopen');
  }
  if(!events.some(e=>e.action==='PICKUP'||e.action==='COLLECT'||e.action==='STORE'))gaps.push('noConfirmedGain');
  if(evidence.personal?.reserved36)gaps.push('sharedReservation');
  if(evidence.arrivals?.outstanding)gaps.push('unconfirmed');
  if(evidence.session.needsReview||z.missingPending)gaps.push('review');
  if(d.balanced){
    if(!probes.length)gaps.push('noProbe');
    if(!probes.some(p=>p.earned36>432&&p.prior36===0&&!p.belowCeiling
        &&p.paper===Math.floor(p.personalRoom36/36)))gaps.push('noReductionSample');
  }
  return {newEvents:events.length-start,newGains:updates,arrivals:evidence.arrivals,personal:evidence.personal,
    physical:evidence.integrity,probes,gaps:[...new Set(gaps)]};
}
if(require.main===module)try{
  const args=process.argv.slice(2);assert.equal(args.length,2,'请输入两份完整快照');
  const r=inspect(...args.map(p=>JSON.parse(readFileSync(p,'utf8').replace(/^\uFEFF/,''))));
  console.log(JSON.stringify(r,null,2));if(r.gaps.length)process.exitCode=2;
}catch(e){console.error(e.code==='ERR_ASSERTION'?e.message:'快照读取或字段检查失败');process.exitCode=1}
module.exports={inspect};
