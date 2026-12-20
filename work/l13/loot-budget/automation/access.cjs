'use strict';
const assert=require('node:assert/strict');
const count=(n,max=Number.MAX_SAFE_INTEGER)=>{assert(Number.isSafeInteger(n)&&n>=0&&n<=max,'非法箱位数量');return n};
function key(row) {
  const xyz=[row.x,row.y,row.z];
  assert(xyz.every(Number.isSafeInteger)&&typeof row.table==='string'&&row.table.length,'缺少箱位或箱表');
  return xyz.join(',');
}
function checkAccess(l) {
  if(!Object.hasOwn(l,'access')) {
    assert(!l.used.some(x=>Object.hasOwn(x,'access')),'缺少首开汇总');
    return null;
  }
  const n=count(l.signedSites),used=count(l.usedSites,n),a=l.access;
  assert.equal(l.truncated,false,'箱位明细截断');
  assert.equal(l.used.length,used);
  const totals={player:0,no_player:0,unknown:0},sites=new Map(),pending=new Map();
  for(const r of l.used) {
    const k=key(r);
    assert(!sites.has(k)&&Object.hasOwn(totals,r.access),'重复箱位或未知上下文');
    sites.set(k,r);totals[r.access]++;
  }
  assert.deepEqual(totals,{player:a.player,no_player:a.noPlayer,unknown:a.unknown},'首开上下文与明细不符');
  const pairs=count(a.signedPairs,Math.floor(n/2));
  count(a.unpairedHalves,n-2*pairs);
  count(a.oneUsed,pairs);count(a.bothUsed,pairs-a.oneUsed);
  const pairedUsed=a.bothUsed*2+a.oneUsed;
  assert(pairedUsed<=used&&2*pairs-pairedUsed<=n-used,'双箱使用数超出登记');
  assert.equal(a.pairsTruncated,pairs>64);assert.equal(a.pairs.length,Math.min(pairs,64));
  assert.equal(a.pendingExamples.length,Math.min(n-used,8));
  for(const row of a.pendingExamples) {
    const k=key(row);assert(!sites.has(k)&&!pending.has(k),'待开示例重复或已经使用');
    pending.set(k,row.table);
  }
  const seen=new Set(),states=[0,0,0];
  for(const r of a.pairs) {
    const p=r.peer;
    assert(p&&p.y===r.y&&Math.abs(p.x-r.x)+Math.abs(p.z-r.z)===1,'双箱不相邻');
    let open=0;
    for(const half of [r,p]) {
      const k=key(half),entry=sites.get(k);
      assert(!seen.has(k),'双箱重复计数');seen.add(k);
      assert.equal(half.access,entry?entry.access:'pending','双箱状态不符');
      if(entry){assert.equal(half.table,entry.table);open++}
      else {
        if(pending.has(k))assert.equal(half.table,pending.get(k));
        pending.set(k,half.table);
      }
    }
    states[open]++;
  }
  assert(pending.size<=n-used,'待开数超出登记');
  assert(states[0]<=pairs-a.oneUsed-a.bothUsed&&states[1]<=a.oneUsed&&states[2]<=a.bothUsed,'双箱进度与汇总不符');
  return {...totals,pairs,truncated:a.pairsTruncated};
}
// These fields describe loaded neighbours, not committed world records.
function account({harvestInspection,hopperPaths,hopperPathsTruncated,...ledger}){return ledger}
module.exports={checkAccess,account};
