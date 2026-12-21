'use strict';
const assert=require('node:assert/strict');
const next={READY:['READY','WRITING','CLAIMED','UNCERTAIN'],WRITING:['WRITING','CLAIMED','UNCERTAIN'],
  UNCERTAIN:['UNCERTAIN','CLAIMED'],CLAIMED:['CLAIMED']};
function check(r){
  if(Object.hasOwn(r,'interrupted')){
    assert(r.interrupted===true&&(r.state==='HELD'||r.menu?.status==='OBSERVING'),'冻结阶段不符');
  }
  if(Object.hasOwn(r,'menuPath')){
    const v=r.menuPath;
    assert(r.access==='player'&&['CLEAN','ADDED','MIXED'].includes(r.menu?.status));
    assert(typeof v==='string'&&/^(slot|pair|gui|(recipe|handler)([.](range|combined|version|create|equal|band)){0,8}[.](inv|pair|engineer|mounted|mountedpair|gui))$/.test(v));
    if(v.endsWith('pair'))assert(['chest','trapped'].includes(r.kind));
    if(v.endsWith('.engineer')||v.endsWith('gui'))assert(['crate','reinforced'].includes(r.kind));
  }
  if(!Object.hasOwn(r,'parcel'))return;
  const p=r.parcel;
  assert(r.mode==='SETTLE'&&r.access==='player'&&r.state==='FINAL'&&r.sources&&r.root.startsWith('minecraft:chests/'));
  assert.deepEqual(Object.keys(p).sort(),['count','debit36','stacks','state']);
  assert(typeof p.state==='string'&&Object.hasOwn(next,p.state));
  for(const key of ['stacks','count','debit36'])assert(Number.isSafeInteger(p[key])&&p[key]>=0);
  assert(p.stacks>=1&&p.stacks<=36&&p.count>=p.stacks&&p.count<=64*p.stacks);
  assert.equal(p.count,r.sources.personal-r.sources.paidPersonal,'暂存必须精确对应未入槽的个人奖励');
  assert(p.debit36<=Math.min(r.protected36,p.count*720*36,r.held36-r.paid36),'个人奖励占款越界');
}
function transition(a,b){
  if(a.interrupted){
    assert(b.interrupted&&a.state===b.state&&a.menu?.status===b.menu?.status,'中断记录不得重启或清除');
  }
  if(a.state!=='FINAL')return;
  assert.equal(!!a.parcel,!!b.parcel,'已开箱不可重新创建或丢弃暂存');
  if(a.parcel){
    assert.deepEqual({...a.parcel,state:b.parcel.state},b.parcel,'原物数量或占款变化');
    assert(next[a.parcel.state].includes(b.parcel.state),'暂存状态回退');
  }
}
function audit(rows){
  const out={byMenuPath:{},frozen:0,claimable:0,claimed:0,uncertain:0,retained36:0,unproven:0,cases:[]};
  for(const r of rows){
    const flags=[];
    if(r.menuPath)out.byMenuPath[r.menuPath]=(out.byMenuPath[r.menuPath]||0)+1;
    if(r.interrupted)out.frozen++;
    if(r.state==='HELD')flags.push(r.interrupted?'FROZEN_FILL':'FILL_IN_FLIGHT');
    if(r.menu?.status==='OBSERVING')flags.push(r.interrupted?'FROZEN_MENU':'MENU_IN_FLIGHT');
    const p=r.parcel;
    if(p){
      out.retained36+=p.debit36;
      if(p.state==='READY')out.claimable+=p.count;
      if(p.state==='CLAIMED')out.claimed+=p.count;
      if(p.state==='UNCERTAIN')out.uncertain+=p.count;
      if(p.state!=='CLAIMED')flags.push('PARCEL_'+p.state);
    }else if(r.sources?.personal>r.sources?.paidPersonal){
      out.unproven+=r.sources.personal-r.sources.paidPersonal;
      flags.push(r.mode==='SURVEY'?'SURVEY_SHORT':'NO_PROVEN_PARCEL');
    }
    for(const g of r.deliveries||[])if(!['PAID','CAPPED'].includes(g.state))flags.push('GRANT_'+g.state);
    if(flags.length)out.cases.push({sample:r.sample,flags});
  }
  return out;
}
module.exports={check,transition,audit};
