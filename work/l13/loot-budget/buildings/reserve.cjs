'use strict';
const fs=require('node:fs'),assert=require('node:assert/strict');
const {compare}=require('../exterior/verify.cjs');

// Require a fully blocked decision followed by an actual payment after
// another member settles. The beneficiary may differ. This is a building
// observation, not permission to infer a player from an anonymous receipt.
function inspect(first,later,reloaded){
  const a=compare(first,later),z=compare(later,reloaded);
  const d=first.buildingDiscovery;
  for(const s of [first,later,reloaded]){
    assert(d?.witnessed&&d.balanced&&[3,4].includes(d.scale)&&s.buildingDiscovery?.run===d.run,'需要同批第三或四版个人补给记录');
  }
  function decisions(s){
    const out=new Map();
    for(const r of s.exteriorLoot){
      const b=r.building;
      if(b?.discovery!==d.run)continue;
      for(const g of r.deliveries||[]){
        const q=b.shared[g.key];
        if(!q?.reserve)continue;
        const key=r.sample+'/'+g.key,guard=q.reserve;
        out.set(key,{building:b.id,guard,room:q.room36,g,sample:r.sample});
      }
    }
    return out;
  }
  const before=decisions(first),after=decisions(later),again=decisions(reloaded);
  const held=[...before].filter(([,x])=>x.guard.free36>0&&x.guard.free36<=x.guard.locked36
    &&x.room>=x.g.unit36&&((x.g.state==='CAPPED'&&x.g.room36===0)||
      (x.guard.opener36===36&&x.g.sent>0&&x.g.debit36<=36)));
  const gaps=new Set(),paid=[];
  if(!held.length)gaps.add('noProtectedClaim');
  for(const [key,p] of after){
    if(before.has(key)||!['PAID','PARTIAL'].includes(p.g.state)||!p.g.sent)continue;
    const match=held.find(([,h])=>h.building===p.building
      &&p.guard.locked36<h.guard.locked36&&p.guard.pending.length<h.guard.pending.length
      &&p.guard.pending.every(i=>h.guard.pending.includes(i)));
    if(!match)continue;
    const [old,h]=match;
    if(!again.has(key)||!again.has(old)||!after.has(old))gaps.add('missingReopen');
    else {
      assert.deepEqual(after.get(old),h);assert.deepEqual(again.get(old),h);assert.deepEqual(again.get(key),p);
    }
    for(const [frame,x] of [[first,h],[later,h],[later,p],[reloaded,h],[reloaded,p]])
      if(frame.exteriorIntegrity.find(i=>i.sample===x.sample)?.finding!=='SPENT')gaps.add('notObservedSpent');
    paid.push({held:h.g.key,opening36:h.guard.opener36?h.g.debit36:0,paid:p.g.key,sent:p.g.sent,from:h.guard.pending.length,to:p.guard.pending.length,
      lockedBefore36:h.guard.locked36,lockedAfter36:p.guard.locked36});
  }
  if(!paid.length)gaps.add('noLaterPayment');
  for(const pair of [a,z])if(pair.missingPending||pair.after.discovery.session.needsReview||
      pair.after.discovery.personal.reserved36||pair.after.discovery.integrity.issues.length)gaps.add('review');
  return {blocked:held.length,paid,gaps:[...gaps]};
}
if(require.main===module)try{
  const files=process.argv.slice(2);assert.equal(files.length,3,'请输入受限、后续实发和重载三份完整快照');
  const result=inspect(...files.map(f=>JSON.parse(fs.readFileSync(f,'utf8').replace(/^﻿/,''))));
  console.log(JSON.stringify(result));if(result.gaps.length)process.exitCode=2;
}catch(e){console.error(e.code==='ERR_ASSERTION'?e.message:'快照核验失败');process.exitCode=1}
module.exports={inspect};
