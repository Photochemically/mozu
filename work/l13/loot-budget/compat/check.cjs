'use strict';
const assert=require('node:assert/strict');
const engineer=require('../../bridge/src/main/resources/b4/engineer-v1.json');
const {stable}=require('../delivery/check.cjs');
const room='minecraft:chests/simple_dungeon';
const crates=['crate','reinforced'];
function eligible(r,rules){
  if(r.root===engineer.root){
    assert(r.profile==='engineer'&&r.cap36===36*engineer.limit&&r.host==='minecraft:overworld'&&crates.includes(r.kind),
      '工程木箱与签发规则不一致');
  }else{
    const p=rules.roots[r.root];
    assert(p?.hosts?.includes(r.host)&&r.profile===p.profile&&rules.limits[r.profile]*36===r.cap36,'来源、宿主或上限不符');
    const small=['hopper','dropper'].includes(r.kind);
    assert((['barrel','chest','trapped','cart'].includes(r.kind)||small&&r.root!==room)&&
      (r.kind==='cart')===(r.root==='minecraft:chests/abandoned_mineshaft'),'容器类型不符');
  }
}
function roomGroup(r){
  const b=r.building,parts=b.id.split('/');
  assert(r.root===room&&r.kind==='chest'&&r.host==='minecraft:overworld'&&b.floor===0&&b.sites<=2,
    '普通地牢需要主世界原生箱位');
  assert(parts.length===5&&parts[0]==='room'&&parts[1]==='minecraft:monster_room'&&
    parts.slice(2).every((s,i)=>String(Number(s)|0)===s&&Math.abs(Number(s))<=(i===2?2048:30000000)),
    '怪物房身份无效');
}
function menu(r){
  if(!Object.hasOwn(r,'menu'))return;
  const m=r.menu;
  assert(r.state==='FINAL'&&m&&typeof m==='object','尚未首开');
  assert.deepEqual(Object.keys(m).sort(),['added','debit36','removed','status','unpriced','value36']);
  for(const key of ['added','removed','unpriced','value36','debit36'])assert(Number.isSafeInteger(m[key])&&m[key]>=0);
  const capacity=64*(r.kind==='hopper'?5:r.kind==='dropper'?9:27);
  assert(m.unpriced<=m.added&&m.added<=capacity&&m.removed<=capacity);
  assert.equal(m.status==='NO_PLAYER',r.access==='no_player');
  if(m.status==='ADDED')assert(m.added>0&&!m.removed);
  else {
    assert.equal(m.debit36,0);
    if(m.status==='MIXED')assert(m.removed>0);
    else assert(['NO_PLAYER','OBSERVING','UNBOUND','OUTSIDE_MENU','UNSUPPORTED','CLEAN'].includes(m.status)&&!m.added&&!m.removed);
  }
  const priced=m.added-m.unpriced;
  const base=r.mode==='SURVEY'?r.planned36:r.paid36+(r.parcel?.debit36??0);
  const balance=Math.max(0,(r.building?.allowed36??r.cap36)-base);
  assert(priced<=m.value36&&m.value36<=priced*720*36&&m.debit36<=Math.min(balance,m.value36),'追加金额越界');
  if(!r.building && m.status==='ADDED')assert.equal(m.debit36,Math.min(balance,m.value36));
}
function summary(rows){
  const result={rooms:0,crates:0,observations:0,needsReview:0,byStatus:{},byMode:{}};
  const groups=new Set();
  for(const r of rows){
    if(r.building?.family==='room')groups.add(r.building.id);
    if(crates.includes(r.kind))result.crates++;
    if(!r.menu)continue;
    const m=r.menu;
    result.observations++;
    result.byStatus[m.status]=(result.byStatus[m.status]||0)+1;
    const mode=result.byMode[r.mode]??={added:0,removed:0,unpriced:0,value36:0,debit36:0,outside36:0};
    for(const k of ['added','removed','unpriced','value36','debit36'])mode[k]+=m[k];
    mode.outside36+=m.value36-m.debit36;
    if(!['NO_PLAYER','CLEAN','ADDED'].includes(m.status)||m.unpriced||m.value36>m.debit36)result.needsReview++;
  }
  result.rooms=groups.size;
  return result;
}
// Registration can be observed before any roll. A second export can show stability, not prove a reboot.
function coverage(rows,prior){
  const tally=()=>({registered:0,final:0,stable:0,player:0,noPlayer:0,menuRead:0});
  const counts={room:tally(),crate:tally(),menuAddition:tally(),hopper:tally(),dropper:tally()};
  for(const r of rows){
    const kinds=[];
    if(r.building?.family==='room')kinds.push('room');
    if(crates.includes(r.kind))kinds.push('crate');
    if(['hopper','dropper'].includes(r.kind))kinds.push(r.kind);
    if(r.menu?.status==='ADDED')kinds.push('menuAddition');
    for(const key of kinds){
      const out=counts[key];
      out.registered++;
      if(r.state!=='FINAL')continue;
      out.final++;out[r.access==='player'?'player':'noPlayer']++;
      if(['CLEAN','ADDED','MIXED'].includes(r.menu?.status))out.menuRead++;
      const old=prior.get(r.sample);
      // review() already checked that a completed row is immutable.
      if(stable(old))out.stable++;
    }
  }
  return counts;
}
module.exports={engineer,room,eligible,roomGroup,menu,summary,coverage};
