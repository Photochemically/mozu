'use strict';
// Discovery counters describe attempts in one command session. The signed groups survive restart.
const assert=require('node:assert/strict');
const policy=require('../../bridge/src/main/resources/b4/exterior-buildings-v1.json');
const filters=new Set(['all','city','rail','room',...Object.keys(policy.families)]);
const failures=['CHANGED','UNSUPPORTED','CONFLICT','LIMIT','ERROR','expired'];
const counters=['NO_EVIDENCE','UNLOADED','NOT_READY','chunks','rejectedChunks','sites','pending','attempts','retries','abandoned','groups','registered',...failures];
const side=require('./side.cjs');
const cycles=require('./cycles.cjs');
const nativeRoots={PYRAMID:'desert',WELL:'',OCEAN_COLD:'ocean',OCEAN_WARM:'ocean',TRAIL_COMMON:'',TRAIL_RARE:'',TEMPLE:'jungle'};
function batch(d){
  const p=d.batch;
  assert(p && typeof p==='object' && !Array.isArray(p));
  assert.deepEqual(Object.keys(p).sort(),['cursor','deferrals','deferred','length','nativeOnly',...(Object.hasOwn(p,'parked')?['parked']:[]),'paused','resumes','slices']);
  for(const k of ['cursor','deferrals','deferred','length','resumes','slices'])
    assert(Number.isSafeInteger(p[k])&&p[k]>=0&&p[k]<=2147483647,k);
  assert(typeof p.paused==='boolean'&&(!p.paused||d.running));
  assert(p.deferred<=Math.min(d.pending,p.deferrals)&&p.deferrals<=d.sites*4096);
  if(Object.hasOwn(p,'parked'))assert(Number.isSafeInteger(p.parked)&&p.parked>0&&d.running&&!p.paused&&p.parked+p.deferred<=d.pending);
  assert(p.length===0?p.cursor===0:
    d.running&&!p.paused&&d.pending>p.deferred+(p.parked||0)&&p.length<=Math.min(1024,d.chunks)
      &&p.cursor>0&&p.cursor%8===0&&p.cursor<p.length&&p.cursor/8<=p.slices,'分段游标无效');
  assert(p.nativeOnly&&typeof p.nativeOnly==='object'&&!Array.isArray(p.nativeOnly));
  let total=0;
  for(const [name,count] of Object.entries(p.nativeOnly)){
    assert(Object.hasOwn(nativeRoots,name)&&Number.isSafeInteger(count)&&count>0);
    assert(d.host==='minecraft:overworld'&&(d.filter==='all'||nativeRoots[name]===d.filter));
    total+=count;
  }
  assert(total<=d.chunks*2048);
}
function validate(d){
  assert(d && typeof d==='object' && !Array.isArray(d));
  assert.deepEqual(Object.keys(d).sort(),[...counters,...(d.scale?['scale']:[]),...(d.witnessed?['witnessed']:[]),...(d.balanced?['balanced','decisions']:[]),...(Object.hasOwn(d,'liquidJournal')?['liquidJournal']:[]),...(Object.hasOwn(d,'sideRewards')?['sideRewards']:[]),...(Object.hasOwn(d,'batch')?['batch']:[]),'run','host','mode','running','stopped','filter'].sort());
  assert(typeof d.run==='string' && /^[a-f0-9]{16}$/.test(d.run));
  assert(['minecraft:overworld','minecraft:the_nether','minecraft:the_end'].includes(d.host));
  assert(['SURVEY','SETTLE'].includes(d.mode));
  if(d.scale)assert([2,3,4].includes(d.scale)&&d.balanced);
  if(d.witnessed)assert(d.witnessed===true&&d.batch);
  if(d.balanced)assert(d.balanced===true&&d.witnessed&&d.mode==='SETTLE'&&d.filter==='all'
    &&Number.isInteger(d.decisions)&&d.decisions>=0&&d.decisions<=d.registered*8);
  assert(filters.has(d.filter),'未知观测类别');
  assert(typeof d.running==='boolean' && (d.running?d.stopped==='': ['operator','dimension','marker'].includes(d.stopped)));
  for(const k of counters)assert(Number.isSafeInteger(d[k])&&d[k]>=0&&d[k]<=2147483647,k);
  if(Object.hasOwn(d,"batch"))batch(d);
  const rejected=failures.reduce((n,k)=>n+d[k],0);
  assert(d.chunks<=4096 && d.sites<=Math.min(d.chunks*256,2048));
  assert(d.groups<=d.registered && d.registered<=256*d.groups);
  assert(d.running?d.abandoned===0:d.pending===0);
  assert.equal(d.sites,d.pending+d.registered+d.abandoned+rejected,'候选去向不守恒');
  assert.equal(d.attempts,d.groups+d.retries+rejected,'整组探测次数不符');
  assert.equal(d.retries+d.expired,d.NO_EVIDENCE+d.UNLOADED+d.NOT_READY,'等待原因总计不符');
  assert(d.retries<=7*d.sites && d.retries>=7*d.expired,'重试计数不符');
}
function summarize(snapshot,groups){
  const active=Object.hasOwn(snapshot,'buildingDiscovery');
  const d=snapshot.buildingDiscovery;
  if(active)validate(d);
  const sessions=new Map();
  for(const g of groups){
    if(!g.discovery)continue;
    const host=g.building.split(' ')[0];
    let batch=sessions.get(g.discovery);
    if(!batch){
      batch={run:g.discovery,host,mode:g.mode,groups:0,sites:0,pending:0,held:0,final:0,
        budget36:0,dynamic36:0,debited36:0,dynamicDebit36:0};
      sessions.set(g.discovery,batch);
    }
    assert(batch.host===host && batch.mode===g.mode,'同批次跨维度或跨模式');
    batch.groups++;batch.final+=g.sites-g.pending-g.held;
    for(const k of ['sites','pending','held','budget36','dynamic36','debited36','dynamicDebit36'])batch[k]+=g[k];
  }
  if(!active && !sessions.size && !Object.hasOwn(snapshot,'exteriorIntegrity'))return;
  const out={batches:[...sessions.values()]};
  if(active){
    if(Object.hasOwn(d,'liquidJournal')){
      assert(d.witnessed);out.liquids=cycles.summary(d.liquidJournal);
    }
    if(Object.hasOwn(d,'sideRewards'))out.rewards=side.summary(d);
    const batch=sessions.get(d.run);
    if(batch)assert(batch.host===d.host && batch.mode===d.mode,'自动登记与当前账本矛盾');
    if(d.filter!=='all')for(const r of snapshot.exteriorLoot)if(r.building?.discovery===d.run){
      const kind=r.building.id.split('/')[0];
      assert.equal(kind==='vanilla'?r.building.family:kind,d.filter,'自动登记越过选定的类别');
    }
    const missingGroups=d.groups-(batch?.groups??0),missingSites=d.registered-(batch?.sites??0);
    assert(missingGroups>=0 && missingGroups<=missingSites && missingSites<=256*missingGroups,'本轮签发量与账本不符');
    // A whole PENDING group may have been explicitly cancelled. Never count it as delivered.
    out.session={...d,missingGroups,missingSites,needsReview:!!(out.liquids?.limited||out.rewards?.skipped||out.rewards?.rejected||out.rewards?.altered||missingGroups||d.ERROR||d.rejectedChunks||d.LIMIT)};
  }
  Object.assign(out,require('./receipts.cjs').inspect(snapshot));
  if(out.session&&(out.integrity?.issues.length||out.arrivals?.review||out.arrivals?.refused||out.arrivals?.unknown||out.arrivals?.ground?.unpricedDevice||out.personal?.reserved36))
    out.session.needsReview=true;
  return out;
}
function transition(a,b){
  if(!a || !b || a.run!==b.run)return;
  side.transition(a,b);
  cycles.transition(a,b);
  if(!a.running)assert.deepEqual(b,a,'已停的自动观测仍有进展');
  if(a.balanced)assert(b.decisions>=a.decisions);
  for(const k of ['host','mode','filter','witnessed','balanced','scale'])assert.equal(a[k],b[k]);
  if(a.batch){
    assert(b.batch,'新的续办信息消失');
    for(const k of ['resumes','slices','deferrals'])assert(b.batch[k]>=a.batch[k],'续办计数回退');
    for(const [name,n] of Object.entries(a.batch.nativeOnly))assert(b.batch.nativeOnly[name]>=n,'只读来源计数回退');
    if(a.batch.paused && b.running && a.batch.resumes===b.batch.resumes)
      assert.deepEqual(b,a,'未明确续办却继续登记');
  }
  for(const k of counters)if(k!=='pending')assert(b[k]>=a[k],'自动观测计数回退 '+k);
}
module.exports={summarize,transition};
