'use strict';
const assert=require('node:assert/strict');
const compat=require('../compat/check.cjs');
const {debited}=require('../delivery/check.cjs');
const policy=require('../../bridge/src/main/resources/b4/exterior-buildings-v1.json');
const rules=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const number=(n,max=512)=>{assert(Number.isSafeInteger(n)&&n>=0&&n<=max,'计数超界');return n};
const fixed=['id','family','grade','floor','sites','limit36','budget36','dynamic36','share36','bonusShare36'];
const variable=['allowed36','bonusLimit36','asked36','granted36','conversions','extras','gems','wouldRestore','wouldBlock','ambiguous'];
function risk(root,floor,group='') {
  if(root===compat.engineer.root){assert.equal(floor,0);return ['village',1,compat.engineer.limit]}
  if(root===compat.room && group.startsWith('room/'))return ['room',...policy.monsterRoom];
  const rule=rules.roots[root];
  assert(rule&&Number.isInteger(floor)&&Math.abs(floor)<=128,'楼层或来源不符');
  if(['city','rail'].includes(rule.profile)){
    const kind=rule.profile==='rail'?'rail':floor<0?'cellar':floor>=3?'upper':'street';
    return [kind,...policy.city[kind]];
  }
  assert.equal(floor,0);
  const name=root.slice('minecraft:chests/'.length);
  return policy.vanilla[name]??(name.startsWith('village/')?policy.vanilla['village/*']:null);
}
function samePart(a,b) {
  assert.equal(!!a.building,!!b.building,'建筑归属改变');
  if(a.building)assert.equal(a.building.detached,b.building.detached,'卸载凭证来源发生变化');
  if(a.building)assert.equal(a.building.discovery,b.building.discovery,'自动登记批次改变');
  assert.equal(a.building?.scale,b.building?.scale,'分档版本改变');
  assert.equal(!!a.building?.shared,!!b.building?.shared,'个人限额模式改变');
  for(const [key,q] of Object.entries(a.building?.shared||{}))
    assert.deepEqual(b.building.shared[key],q,'不能重算已有决策');
  if(a.building)for(const key of fixed)assert.equal(a.building[key],b.building[key],'登记份额改变');
  if(a.building&&a.state==='HELD')for(const key of variable)
    assert.equal(a.building[key],b.building[key],'已预留神化记录改变');
}
function check(rows) {
  const groups=new Map();
  for(const row of rows) {
    if(!Object.hasOwn(row,'building'))continue;
    const b=row.building;
    if(Object.hasOwn(b,'detached'))assert(b.detached===true && b.discovery && row.kind!=='cart' && /^(vanilla|city)\//.test(b.id),'无效离线成员');
    if(Object.hasOwn(b,'discovery'))assert(typeof b.discovery==='string' && /^[a-f0-9]{16}$/.test(b.discovery),'无效自动登记批次');
    if(Object.hasOwn(b,'scale'))assert([2,3,4].includes(b.scale)&&b.shared);
    if(Object.hasOwn(b,'shared'))assert(b.discovery&&row.mode==='SETTLE'&&b.shared&&typeof b.shared==='object'&&!Array.isArray(b.shared));
    assert.deepEqual(Object.keys(b).sort(),[...fixed,...(b.scale?['scale']:[]),...(b.shared?['shared']:[]),...(b.discovery?['discovery']:[]),...(b.detached?['detached']:[]),...(row.state==='PENDING'?[]:variable),
      ...(row.state==='FINAL'?['paidBonus36']:[])].sort(),'建筑回执不完整');
    const [family,grade,cap]=risk(row.root,b.floor,b.id);
    assert.deepEqual([b.family,b.grade,b.limit36],[family,grade,cap*36]);
    const pieces=b.id.split('/');
    if(family==='room')compat.roomGroup(row);
    else assert(pieces.length===(family==='rail'?5:4)&&pieces[1].trim()&&
      pieces.slice(2,4).every(x=>String(Number(x)|0)===x),'无效建筑身份');
    if(policy.families[family]) {
      assert.equal(pieces[0],'vanilla');
      assert(policy.families[family].some(name=>'minecraft:'+name===pieces[1]),'原版结构不匹配');
    } else {
      if(family!=='room')assert.equal(pieces[0],rules.roots[row.root].profile);
      if(family==='rail'){assert.equal(pieces[1],'lostcities:rail');assert.equal(String(b.floor),pieces[4])}
    }
    const key=row.host+' '+b.id;
    if(!groups.has(key))groups.set(key,[]);
    groups.get(key).push(row);
  }
  const report=[];
  for(const [building,members] of groups) {
    const mode=members[0].mode,discovery=members[0].building.discovery;
    const rates=members.map(r=>r.building.limit36).sort((a,b)=>b-a);
    const cap=rates.reduce((v,n,i)=>v+Math.floor(n*policy.marginalPercent[i===0?0:i<4?1:i<12?2:3]/100),0);
    let total=0,bonus=0,used=0,dynamic=0,exempt=0,reserved=0,reservedDynamic=0,pending=0,held=0,restored=0,refused=0,uncertain=0;
    const nominal=rates.reduce((s,x)=>s+x,0);
    let left=nominal,opening=0,claimed=false;
    for(const r of members) {
      const b=r.building;
      assert.equal(b.discovery,discovery,'不能混合手工和自动批次');
      if(discovery)assert.equal(b.share36,Math.floor((cap-total)*b.limit36/left),'自动份额分配或顺序变化');
      left-=b.limit36;
      assert.equal(mode,r.mode);assert.equal(b.sites,members.length);assert.equal(b.budget36,cap);
      const dynamicLimit=Math.floor(b.limit36*policy.dynamicPercent[b.grade-1]/100);
      number(b.share36,b.limit36);
      assert(Math.abs(b.share36-cap*b.limit36/nominal)<=members.length,'份额与权重不符');
      assert.equal(b.bonusShare36,Math.floor(b.share36*dynamicLimit/b.limit36));
      total+=b.share36;bonus+=b.bonusShare36;
      if(r.state==='PENDING'){pending++;reserved+=b.share36;reservedDynamic+=b.bonusShare36;continue}
      const ceiling=(own,full)=>own+Math.floor((full-own)*policy.carryPercent/100);
      number(b.allowed36,ceiling(b.share36,b.limit36));
      number(b.bonusLimit36,Math.min(ceiling(b.bonusShare36,dynamicLimit),b.allowed36));
      number(b.asked36,r.raw36);number(b.granted36,Math.min(b.asked36,b.bonusLimit36,r.planned36));
      assert(r.planned36<=Math.max(r.protected36,b.allowed36));
      assert(r.planned36-b.granted36>=r.protected36&&r.planned36-b.granted36<=r.raw36-b.asked36);
      const changes=number(b.conversions)+number(b.extras)+number(b.gems);
      assert(changes<=512&&((changes===0)===(b.asked36===0)));
      number(b.wouldRestore,b.conversions);number(b.wouldBlock,Math.min(r.wouldRemove,b.extras+b.gems));
      if(r.state==='FINAL'){
        const bonusHold=mode==='SURVEY'?b.asked36:b.granted36;
        number(b.paidBonus36,Math.min(r.paid36,bonusHold));
        assert(r.paid36+(r.parcel?.debit36??0)-b.paidBonus36<=r.held36-bonusHold,'普通实付超过预留');
      }
      else held++;
      const settled=mode==='SETTLE'&&r.state==='FINAL';
      const charge=settled?r.paid36+(r.parcel?.debit36??0):r.planned36;
      for(const [key,q] of Object.entries(b.shared||{})){
        if(!Object.hasOwn(q.reserve||{},'opener36'))continue;
        assert(b.scale===4&&!claimed&&q.reserve.opener36===36&&Object.keys(b.shared)[0]===key,'非首笔或重复预支');
        const g=r.deliveries.find(x=>x.key===key);
        assert(g&&g.to==='PLAYER'&&g.debit36<=36&&g.room36<=36,'预支超额');
        opening=g.debit36;claimed=true;
      }
      used+=charge+(r.menu?.debit36??0)+debited(r);
      dynamic+=settled?b.paidBonus36:b.granted36;
      exempt+=Math.max(0,charge-b.allowed36);
      restored+=b.wouldRestore;refused+=b.wouldBlock;uncertain+=number(b.ambiguous);
    }
    assert.equal(total,cap,'份额总和不符');
    for(const r of members)assert.equal(r.building.dynamic36,bonus);
    assert(used+reserved<=cap+exempt+opening&&dynamic+reservedDynamic<=bonus,'建筑总额或神化子额度透支');
    const remote=members.filter(r=>r.building.detached);
    assert(remote.length<members.length,'整栋缺少现场箱位');
    report.push({building,mode,...(remote.length?{detached:remote.length,detachedFinal:remote.filter(r=>r.state==='FINAL').length}:{}),...(discovery?{discovery}:{}),sites:members.length,pending,held,budget36:cap,reserved36:reserved,
      ...(claimed?{opening36:opening,aboveBase36:Math.max(0,used+reserved-cap-exempt)}:{}),
      debited36:used,protectedException36:exempt,dynamic36:bonus,dynamicReserved36:reservedDynamic,dynamicDebit36:dynamic,
      wouldRestore:restored,wouldBlock:refused,uncertain});
  }
  return report;
}
module.exports={risk,check,samePart};
