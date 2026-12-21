'use strict';
const assert=require('node:assert/strict');
const engineer=require('../../bridge/src/main/resources/b4/engineer-v1.json');
const {unit36}=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const base=['iron_ingot','copper_ingot','bread','torch','coal','paper','string','redstone'].map(s=>'minecraft:'+s);
const ie=['stick_treated','hemp_fabric','coal_coke'].map(s=>'immersiveengineering:'+s);
const immutable=['key','item','to','count','delay','unit36'];
const active=g=>g.state==='WAITING'||g.state==='WRITING';
const proofStates={
  WAITING:['BOUND'],WRITING:['CHECKED'],FULL:['CHECKED'],CAPPED:['CHECKED'],
  PARTIAL:['READ_BACK'],PAID:['READ_BACK'],STOPPED:['ABORTED','RESTART'],UNCERTAIN:['INTERRUPTED','RESTART'],
  DETACHED:['OWNER_LOST','MENU_CLOSED','FOREIGN_MENU','SOURCE_LOST','VIEW_CHANGED']
};
function check(r){
  if(Object.hasOwn(r,'forgeScreen'))assert(r.forgeScreen===true&&r.access==='player'&&r.menu&&r.menu.status!=='OUTSIDE_MENU');
  if(Object.hasOwn(r,'menuOwner'))assert(r.menuPath&&['PLAYER_SLOTS','OPENER_ONLY'].includes(r.menuOwner),'无菜单归属证据');
  if(!Object.hasOwn(r,'deliveries'))return;
  assert(r.state==='FINAL'&&r.access==='player'&&['CLEAN','ADDED'].includes(r.menu?.status));
  const list=r.deliveries,ids=new Set();
  assert(Array.isArray(list)&&list.length>0&&list.length<=8);
  const left=Math.max(0,(r.building?.allowed36??r.cap36)-(r.mode==='SURVEY'?r.planned36:r.paid36+(r.parcel?.debit36??0))-r.menu.debit36);
  let cost=0;
  for(const g of list){
    const signed=Object.hasOwn(g,'proof');
    assert.deepEqual(Object.keys(g).sort(),[...immutable,'state','room36','sent','debit36',...(signed?['proof']:[])].sort());
    assert.equal(signed,Object.hasOwn(r,'menuOwner'),'请求与菜单归属版本不匹配');
    if(signed)assert(r.menuPath && Object.hasOwn(proofStates,g.state) && proofStates[g.state].includes(g.proof),'归属凭据与交付阶段不符');
    assert(typeof g.key==='string'&&g.key.length<=80&&/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(g.key)&&!ids.has(g.key));
    ids.add(g.key);
    assert(['PLAYER','BOX'].includes(g.to));
    for(const k of ['count','delay','unit36','room36','sent','debit36'])assert(Number.isSafeInteger(g[k])&&g[k]>=0);
    assert(g.count>=1&&g.count<=64&&g.delay<=200&&g.unit36>0);
    assert.equal(g.unit36,base.includes(g.item)?unit36[g.item]:r.root===engineer.root&&ie.includes(g.item)?engineer.unit36[g.item]:0);
    assert(g.room36<=Math.min(left,g.count*g.unit36));
    const priced=Math.floor(g.room36/g.unit36);
    const limit=r.mode==='SURVEY'?g.count:priced;
    if(['WAITING','DETACHED','STOPPED'].includes(g.state))assert(!g.room36&&!g.sent);
    else if(g.state==='CAPPED')assert(!limit&&!g.sent);
    else if(['WRITING','UNCERTAIN','FULL'].includes(g.state))assert(limit>0&&!g.sent);
    else if(g.state==='PARTIAL')assert(g.sent>0&&g.sent<limit);
    else assert(g.state==='PAID'&&g.sent>0&&g.sent===limit);
    assert.equal(g.debit36,g.unit36*(['WRITING','UNCERTAIN'].includes(g.state)?priced:Math.min(g.sent,priced)));
    cost+=g.debit36;
  }
  assert(cost<=left,'额外发奖透支箱位额度');
}
const debited=r=>(r.deliveries||[]).reduce((sum,g)=>sum+g.debit36,0);
function stable(row){
  return row?.state==='FINAL'&&(!row.parcel||row.parcel.state==='CLAIMED')&&row.menu?.status!=='OBSERVING'&&!row.deliveries?.some(active);
}
function compare(before,after){
  // Parcel transitions are independently verified by the recovery checker.
  const {parcel:p1,interrupted:i1,...left}=before,{parcel:p2,interrupted:i2,...right}=after;
  // New personal limits are validated in buildings/receipts. The offer may
  // leave WAITING after the base payment, but historical decisions are immutable.
  if(left.building?.shared&&right.building?.shared)
    right.building={...right.building,shared:left.building.shared};
  before=left;after=right;
  if(before.menu?.status==='OBSERVING' && after.menu && after.menu.status!=='OUTSIDE_MENU'){
    const {deliveries,menuPath,menuOwner,...current}=after;
    assert.deepEqual({...current,menu:before.menu},before,'观察期间原结算变化');return;
  }
  const {deliveries:old,...a}=before,{deliveries:now,...b}=after;
  assert.deepEqual(a,b,'已结算箱位改变');
  assert.equal(old?.length,now?.length,'已关窗后添加或移除发奖');
  for(let i=0;i<(old||[]).length;i++){
    const p=old[i],g=now[i];
    for(const k of immutable)assert.equal(p[k],g[k]);
    assert.equal(Object.hasOwn(p,'proof'),Object.hasOwn(g,'proof'),'不能事后补造或移除归属凭据');
    if(!active(p))assert.deepEqual(p,g,'不能重发或重算');
    if(p.state==='WRITING'){
      assert(!['WAITING','CAPPED','STOPPED','DETACHED'].includes(g.state));
      assert.equal(p.room36,g.room36);
    }
  }
}
function summarize(rows,prior){
  const result={forgeScreens:0,forgeBound:0,offers:0,stable:0,inFlight:0,needsReview:0,byMenuOwner:{},byProof:{},byStatus:{},byPath:{}};
  for(const r of rows){
    if(r.menuPath){
      const source=r.menuOwner??'LEGACY';
      result.byMenuOwner[source]=(result.byMenuOwner[source]||0)+1;
    }
    if(r.forgeScreen){
      result.forgeScreens++;
      if(['ADDED','CLEAN','MIXED'].includes(r.menu.status))result.forgeBound++;
    }
    for(const g of r.deliveries||[]){
      result.offers++;
      const proof=g.proof??'LEGACY';
      result.byProof[proof]=(result.byProof[proof]||0)+1;
      result.byStatus[g.state]=(result.byStatus[g.state]||0)+1;
      const old=prior?.get(r.sample)?.deliveries?.find(d=>d.key===g.key);
      if(old&&!active(old))result.stable++;
      if(active(g))result.inFlight++;
      if(!['PAID','CAPPED'].includes(g.state))result.needsReview++;
      const k=[r.mode,g.to,g.delay?'delayed':'immediate'].join('/');
      const line=result.byPath[k]??={offered:0,sent:0,debit36:0,paid36:0,held36:0,capped:0,short:0};
      line.offered+=g.count;line.sent+=g.sent;line.paid36+=g.sent*g.unit36;
      if(['WRITING','UNCERTAIN'].includes(g.state))line.held36+=g.debit36;
      else if(['CAPPED','FULL','PARTIAL','PAID'].includes(g.state)){
        line.debit36+=g.debit36;
        const n=r.mode==='SURVEY'?g.count:Math.floor(g.room36/g.unit36);
        line.capped+=g.count-n;line.short+=n-g.sent;
      }
    }
  }
  return result;
}
module.exports={check,compare,debited,stable,summarize};
