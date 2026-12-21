'use strict';
// Replay public evidence without player UUIDs, ticket data, ground NBT or coordinates.
const assert=require('node:assert/strict');
const {tables}=require('../../bridge/src/main/resources/b4/side-rewards-v1.json');
const own=Object.hasOwn;
const scale=require('../../bridge/src/main/resources/b4/supplements-v2.json');
function allowance(grade,earned,prior){
  const cap=grade===0?864:scale.byGrade[grade-1]*36;
  return Math.max(0,cap-prior-Math.max(0,earned-432));
}
const uint=(x,max=Number.MAX_SAFE_INTEGER,min=0)=>assert(Number.isSafeInteger(x)&&x>=min&&x<=max,'到账字段超界');
const keys=(o,names)=>assert.deepEqual(Object.keys(o).sort(),names.sort(),'到账字段缺失或含多余信息');
const protectedKinds=new Set(['guide','award','starter']);
function replay(rewards,host='minecraft:overworld',observe,measured){
  const events=rewards?.receipts??[];
  assert(Array.isArray(events)&&events.length<=4096);
  if(rewards&&own(rewards,'receipts'))assert(events.length>0);
  const lines=new Map(),first=new Map(),income=new Map();
  const result={events:events.length,actors:0,stored:0,picked:0,known36:0,protected36:0,eligible36:0,
    unknown:0,outstanding:0,review:0,refused:0,byKind:{}};
  for(const [index,s] of (rewards?.samples??[]).entries()){
    const kind=tables[s.root].kind,personal=protectedKinds.has(kind);
    if(!((personal||kind==='gift')&&s.stage==='GENERATED'||kind==='brush'&&s.stage==='SPAWNED'))continue;
    for(const [slot,item] of s.items.entries())lines.set((index+1)+'/'+slot,
      {sample:index+1,slot,root:s.root,original:item.item,item:item.item,personal,kind,remaining:item.count,unit:item.unit36,ground:false,direct:false,closed:false});
  }
  const {key,trail,cost:price}=require('./ground.cjs'),physical=trail(lines,host,observe);
  for(const [index,e] of events.entries()){
    const {sample,slot,amount,actor,action,window}=e;
    const gain=action==='STORE'||action==='PICKUP'||action==='COLLECT',user=gain||action==='FULL';
    const relay=action==='DISPATCH'||action==='DELIVER'||action==='RELAY';
    const transform=['RELOAD','QUEUE_GAP','JOIN','MILL_JOIN','DRAW_IE','DRAW_CREATE','PROCESS','SWITCH','FEED','REJOIN','RESUME_MILL','RESUME_CRUSH','RESUME_SAW','RESUME_TUNNEL','RESUME_BASIN','MIX','STACK_GRIND','YIELD','GRIND','DIVERT'].includes(action);
    const motion=transform||relay||['MERGE','TRAVEL','BELT','SAW','MILL','CRUSH','BASIN','EJECT'].includes(action);
    const device=['HOPPER','SPOUT','PULL','CART','FUNNEL','ENGINEERING','BELT_FUNNEL'].includes(action);
    const taking=device||action==='COLLECT'||action==='PICKUP'||action==='REVIEW';
    keys(e,['sample','slot','amount','action','window',...(own(e,'branch')?['branch']:[]),...(action==='MIX'||action==='STACK_GRIND'?['inputs','products']:action==='PROCESS'?['product']:action==='YIELD'||action==='GRIND'?['products']:[]),...(user?['actor']:[]),...(motion?['motion']:[]),
      ...(action==='MIX'&&own(e,'supply')?['supply']:[]),
      ...(action==='MIX'&&own(e,'water')?['water']:[]),
      ...(action==='MIX'&&own(e,'lava')?['lava']:[]),
      ...(action==='RESLOT'&&own(e,'delivered')?['delivered']:[]),
      ...(action==='RESLOT'?['host','through','left','loads','ordinary']:[]),
      ...(action==='DRAIN'?['loads','ordinary','intake',...(own(e,'targets')?['targets']:[])]:[]),...(taking&&own(e,'parts')?['parts']:[]),...(relay||taking&&action!=='REVIEW'&&own(e,'intake')?['intake']:[])]);
    uint(sample,256,1);uint(slot,63);uint(window,Math.floor((2**63-1)/12000));
    if(own(e,'branch')){uint(e.branch,65536,1);assert((e.branch-1)%4096<index)}
    const line=lines.get(key(e));
    if(action==='RELAY'){
      assert(line&&amount===0);
      for(const p of physical.relay(e,index+1)||[])result.attribution[p.origin].device36-=p.value36;
      continue;
    }
    if(action==='RESLOT'){assert(line&&amount===0);physical.reslot(e,index+1);continue}
    if(action==='DRAIN'){assert(line&&amount===0);physical.drain(e);continue}
    assert(line&&!line.closed&&(relay?line.remaining===0:line.remaining>0),'到账未关联有效来源或已结束');
    uint(amount,action==='STORE'?line.remaining:gain||device?65536:0,gain||device?1:0);
    if(user){
      uint(actor,first.size+1,1);
      if(!first.has(actor))first.set(actor,index+1);
    }
    switch(action){
      case 'STORE':case 'FULL':
        assert(line.personal&&!line.ground&&!line.direct,'不允许直接到账');line.direct=true;break;
      case 'DROP':assert(!line.ground);line.ground=true;physical.drop(e,index+1);continue;
      case 'QUEUE_GAP':physical.gap(e);result.review++;line.closed=true;continue;
      case 'RELOAD':case 'JOIN':case 'MILL_JOIN':case 'DRAW_IE':case 'DRAW_CREATE':case 'MIX':case 'STACK_GRIND':case 'RESUME_BASIN':case 'FEED':case 'YIELD':case 'GRIND':case 'REJOIN':case 'RESUME_MILL':case 'RESUME_CRUSH':case 'RESUME_SAW':case 'RESUME_TUNNEL':case 'DIVERT':case 'PROCESS':case 'SWITCH':physical.change(e,index+1);continue;
      case 'DISPATCH':case 'DELIVER':{
        physical.forward(e);
        if(action==='DISPATCH'&&line.basis?.components)for(const p of physical.origins(line,1))
          result.attribution[p.origin].device36-=p.value36;
        continue;
      }
      case 'BASIN':case 'SAW':case 'CRUSH':case 'MILL':case 'BELT':case 'EJECT':case 'MERGE':case 'TRAVEL':physical.move(e);continue;
      case 'SPOUT':
        assert(line.ground&&e.branch&&events[(e.branch-1)%4096].action==='MIX','侧出料须来自搅拌成品');
        break;
      case 'PULL':case 'FUNNEL':case 'ENGINEERING':case 'BELT_FUNNEL':case 'PICKUP':case 'COLLECT':case 'HOPPER':case 'CART':assert(line.ground,'无落地证据');break;
      case 'REVIEW':result.review++;break;
      case 'REFUSED':assert(!line.ground);line.closed=true;result.refused++;continue;
      default:assert.fail('未知到账动作');
    }
    if(action==='FULL')continue;
    for(const part of taking?physical.release(e,index+1):[e]){
      const dest=lines.get(key(part)),n=part.amount;
      if(action==='REVIEW'){dest.closed=true;continue}
      const cost=price(dest,n),sources=physical.origins(dest,n);
      if(sources){
        const rows=result.attribution??={};
        for(const row of sources){
          const a=rows[row.origin]??={root:row.root,item:row.item,personal:row.personal,player36:0,device36:0};
          a[device?'device36':'player36']+=row.value36;
        }
      }
      dest.remaining-=n;
      if(device){
        physical.report[action.toLowerCase()]+=n;
        if(dest.unit)physical.report.device36+=cost;else physical.report.unpricedDevice+=n;
        continue;
      }
      measured?.(index,action,dest,n,cost,sources);
      result[action==='STORE'?'stored':'picked']+=n;
      const branch=result.byKind[sources?'mixed':dest.kind]??={count:0,known36:0,unknown:0};
      branch.count+=n;
      if(!dest.unit){result.unknown+=n;branch.unknown+=n;continue}
      result.known36+=cost;branch.known36+=cost;
      const exempt=sources?sources.reduce((v,s)=>v+(s.personal?s.value36:0),0):dest.personal?cost:0;
      result.protected36+=exempt;result.eligible36+=cost-exempt;
      const id=actor+'/'+window;
      if(!income.has(id))income.set(id,[]);
      income.get(id).push({index:index+1,cost:cost-exempt});
    }
  }
  result.ground=physical.finish();
  result.actors=first.size;
  for(const line of lines.values())if(!line.closed)result.outstanding+=line.remaining;
  function earned(q){
    assert(q.through<=events.length,'缺失历史收据');
    if(!q.actor)return 0;
    assert(first.get(q.actor)<=q.through,'决策时尚无该领取人');
    return (income.get(q.actor+'/'+q.window)||[]).reduce((v,e)=>v+(e.index<=q.through?e.cost:0),0);
  }
  return {result,earned};
}

function integrity(snapshot){
  const rows=snapshot.exteriorLoot;
  const remaining=new Map(rows.map(r=>[r.sample,r])),findings=snapshot.exteriorIntegrity;
  assert(Array.isArray(findings)&&findings.length===remaining.size,'现场对账缺行');
  const counts={},issues=[];
  for(const entry of findings){
    keys(entry,['sample','finding']);
    const {sample,finding}=entry,row=remaining.get(sample);assert(row&&remaining.delete(sample),'未知或重复箱位');
    if(row.kind==='cart')assert.equal(finding,'VEHICLE');
    else assert(['UNLOADED','ERROR',...(row.state==='PENDING'?['MATCH','MISSING','CHANGED','CONSUMED']:['SPENT','OTHER','REPLAY'])].includes(finding),'现场状态与账本矛盾');
    counts[finding]=(counts[finding]||0)+1;
    if(['MISSING','CHANGED','CONSUMED','REPLAY','ERROR'].includes(finding)||row.interrupted)issues.push(sample);
  }
  return {counts,issues,unverified:(counts.UNLOADED||0)+(counts.VEHICLE||0)+(counts.OTHER||0)};
}

function reserve(rows,row,q,g){
  const guard=q.reserve;
  const opening=own(guard,'opener36');
  keys(guard,['free36','locked36','pending',...(opening?['opener36']:[])]);
  const {carryPercent}=require('../../bridge/src/main/resources/b4/exterior-buildings-v1.json');
  const b=row.building,group=rows.filter(r=>r.host===row.host&&r.building?.id===b.id);
  const high=group.some(r=>r.building.grade>=4);
  let locked=0,free=b.budget36,last=-1;
  assert(Array.isArray(guard.pending)&&guard.pending.length<group.length);
  for(const i of guard.pending){
    uint(i,group.length-1,last+1);last=i;
    assert(group[i]!==row,'当前箱不能计入未开箱');
    const item=group[i].building;
    free-=item.share36;
    if(high)locked+=Math.floor((item.limit36-item.share36)*carryPercent/100);
  }
  group.forEach((x,i)=>{if(x.state==='PENDING')assert(guard.pending.includes(i),'漏记待开箱')});
  uint(guard.free36,free);assert.equal(guard.locked36,locked,'后续可借额度不符');
  if(opening)assert(b.scale===4&&high&&guard.opener36===36&&guard.pending.length>0&&
    guard.pending.length===group.length-1&&guard.free36>0&&guard.free36<=locked,'首箱预支条件不成立');
  assert(g.room36<=(opening?36:Math.max(0,guard.free36-locked)),'个人补给动用了后续箱位保护额');
}
function inspect(snapshot){
  const d=snapshot.buildingDiscovery,live=replay(d?.sideRewards,d?.host);
  const report={};
  if(own(snapshot,'exteriorIntegrity'))report.integrity=integrity(snapshot);
  if(d?.witnessed)assert(report.integrity,'缺少现场对账');
  if(d?.sideRewards&&(d.witnessed||own(d.sideRewards,'receipts')))report.arrivals=live.result;
  const budget={decisions:0,checked:0,unlinked:0,archived:0,debited36:0,reserved36:0,limited:0};
  const buckets=new Map(),runs=new Map(),anonymous=new Map(),sequences=[];
  for(const row of snapshot.exteriorLoot){
    const b=row.building;if(!b?.discovery)continue;
    const shared=own(b,'shared'),current=d?.run===b.discovery;
    if(current)assert.equal(shared,!!d.balanced,'个人限额开关与账本不一致');
    if(current)assert.equal(d.scale,b.scale,'分档版本与观测批次不一致');
    const version=b.scale||Number(shared);
    if(runs.has(b.discovery))assert.equal(runs.get(b.discovery),version,'一批中不能混用限额版本');
    runs.set(b.discovery,version);
    if(!shared)continue;
    const grants=(row.deliveries||[]).filter(g=>g.to==='PLAYER'&&!['WAITING','DETACHED','STOPPED'].includes(g.state));
    keys(b.shared,grants.map(g=>g.key));
    for(const g of grants){
      const q=b.shared[g.key];
      keys(q,['window','through','actor','earned36','prior36','room36','sequence',...(b.scale>=3?['reserve']:[])]);
      if(b.scale>=3){
        reserve(snapshot.exteriorLoot,row,q,g);
        if(q.reserve.opener36)budget.opening36=(budget.opening36||0)+g.debit36;
        budget.guarded=(budget.guarded||0)+1;
        if(q.reserve.locked36>0 && Math.max(0,q.reserve.free36-q.reserve.locked36)<q.room36)
          budget.carryLimited=(budget.carryLimited||0)+1;
      }
      uint(q.window,Math.floor((2**63-1)/12000));uint(q.through,4096);uint(q.actor,q.through);
      uint(q.earned36);uint(q.prior36,864);uint(q.sequence,2047);uint(q.room36,864);
      if(!q.actor)assert.equal(q.earned36,0);
      if(!q.sequence)assert.equal(q.prior36,0);
      assert.equal(q.room36,allowance(b.scale?b.grade:0,q.earned36,q.prior36),'个人余额与到账不符');
      assert(g.room36<=q.room36,'超额补给');
      if(current){
        assert.equal(q.earned36,live.earned(q),'签发时点的到账金额不符');
        budget.checked++;
      }else budget.archived++; // Old session evidence is not in the current export.
      budget.decisions++;budget.debited36+=g.debit36;
      if(['WRITING','UNCERTAIN'].includes(g.state))budget.reserved36+=g.debit36;
      if(q.room36<g.count*g.unit36)budget.limited++;
      // Zero means this player had no event yet. It is NOT a shared identity.
      const window=b.discovery+'/'+q.window;
      sequences.push({window,q});
      if(!q.actor){
        budget.unlinked++;
        if(!anonymous.has(window))anonymous.set(window,new Map());
        const hist=anonymous.get(window);
        hist.set(q.sequence,(hist.get(q.sequence)||0)+1);
        continue;
      }
      const id=b.discovery+'/'+q.window+'/'+q.actor;
      if(!buckets.has(id))buckets.set(id,[]);
      buckets.get(id).push({window,q,g});
    }
  }
  // Decisions before the first linked receipt are anonymous. Check that
  // enough earlier slots exist without merging unidentified players.
  const required=new Map();
  for(const bucket of buckets.values()){
    bucket.sort((a,b)=>a.q.sequence-b.q.sequence);
    const first=bucket[0];
    if(!first.q.sequence)continue;
    const prior=first.q.sequence-1;
    const need=required.get(first.window)||new Map();
    need.set(prior,(need.get(prior)||0)+1);required.set(first.window,need);
  }
  for(const {window,q} of sequences){
    if(q.actor||!q.sequence)continue;
    const need=required.get(window)||new Map();
    need.set(q.sequence-1,(need.get(q.sequence-1)||0)+1);required.set(window,need);
  }
  for(const [window,need] of required)for(const [seq,n] of need)
    assert((anonymous.get(window)?.get(seq)||0)>=n,'缺少前序匿名决策');
  for(const bucket of buckets.values()){
    let prev,min=0,max=0;
    for(const {q,g} of bucket){
      if(prev)assert(q.sequence===prev.sequence+1&&q.through>=prev.through&&q.earned36>=prev.earned36,'追加补给序号或证据回退');
      assert(q.prior36>=min&&(q.prior36<=max||bucket[0].q.sequence>0),'已占额度不匹配');
      min+=g.debit36;max+=g.room36;prev=q;
    }
  }
  if(d?.balanced)assert.equal(budget.checked,d.decisions,'个人补给凭据数与登记不符');
  if(d?.balanced||[...runs.values()].some(Boolean))report.personal=budget;
  return report;
}
module.exports={inspect,replay,allowance};
