'use strict';
// Verify that the same settled source and its budget survived all five observations.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {compare}=require('../exterior/verify.cjs');
const length={TRACKED:1,MOUNTED:2,UNLOADING:3,LANDED:4,CHECKED:5};
const steps=['mount','inTransit','unmount','afterLanding'];
function read(s){
  const p=s.transportProbe;
  if(p===undefined)return;
  assert(p && typeof p==='object' && Array.isArray(p.changedSlots) && Array.isArray(p.counts));
  const done=p.phase==='CHECKED',error=p.phase==='ERROR';
  assert(typeof p.run==='string' && /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(p.run));
  assert.deepEqual(Object.keys(p).sort(),['run','sample','kind','phase','counts','changedSlots',
    ...(done?['moved']:error?['issue']:[])].sort());
  if(done)assert.equal(typeof p.moved,'boolean');
  if(error)assert(['UNSUPPORTED','WRONG_CARRIER','REPLACED','SOURCE_OCCUPIED','ACCOUNT_CHANGED','WRONG_DESTINATION'].includes(p.issue));
  const n=p.counts.length;
  assert(error?n>0&&n<=4:Object.hasOwn(length,p.phase)&&length[p.phase]===n);
  assert(n===1+p.changedSlots.length && p.counts[0]>0);
  for(const v of p.counts)assert(Number.isInteger(v)&&v>=0&&v<=27*64);
  for(const [i,v] of p.changedSlots.entries()){
    assert(Number.isInteger(v)&&v>=0&&v<=27);
    assert(Math.abs(p.counts[i]-p.counts[i+1])<=v*64);
  }
  const row=s.exteriorLoot.find(r=>r.sample===p.sample);
  assert(row && row.state==='FINAL' && !row.interrupted && row.kind===p.kind && ['barrel','chest','trapped'].includes(row.kind));
  assert(row.menu && row.menu.status!=='OBSERVING');
  return {p,row};
}
function inspect(before,after){
  compare(before,after);
  const first=read(before),last=read(after);
  if(!first||!last)return {status:'missing'};
  const {p,row}=last;
  assert.equal(first.p.sample,p.sample);
  assert.equal(first.p.run,p.run,'同一原箱的不同搬运轮次不可拼接');
  assert.equal(first.p.phase,'TRACKED','需使用装载前的原箱快照');
  assert.equal(first.p.counts[0],p.counts[0]);
  const changes=steps.filter((_,i)=>p.changedSlots[i]>0);
  const unresolved=row.deliveries?.some(g=>['WAITING','WRITING','UNCERTAIN'].includes(g.state));
  const debit=r=>(r.deliveries||[]).reduce((sum,g)=>sum+g.debit36,0);
  const status=p.phase==='ERROR'?p.issue:p.phase!=='CHECKED'?'incomplete':!p.moved?'samePosition':
    changes.length?'inventoryChanged':unresolved||debit(first.row)!==debit(row)?'reviewAccount':'consistent';
  return {sample:p.sample,phase:p.phase,status,changes,counts:p.counts};
}
if(require.main===module){
  try{
    assert(process.argv.length===4);
    const result=inspect(...process.argv.slice(2).map(f=>JSON.parse(fs.readFileSync(f,'utf8').replace(/^\uFEFF/,''))));
    console.log(JSON.stringify(result,null,2));
    if(result.status!=='consistent')process.exitCode=2;
  }catch{console.error('请输入装载前与落地核对后的两份全量快照，核对样本号和库存记录');process.exitCode=1}
}
module.exports={inspect};
