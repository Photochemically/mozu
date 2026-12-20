'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {checkAccess,account}=require('./access.cjs');
function report() {
  const l={x:-1,y:5,z:3,table:'a',access:'no_player'},r={x:0,y:5,z:3,table:'b',access:'pending'};
  return {signedSites:2,usedSites:1,truncated:false,used:[l],access:{player:0,noPlayer:1,unknown:0,
    signedPairs:1,oneUsed:1,bothUsed:0,unpairedHalves:0,pairsTruncated:false,
    pendingExamples:[{...r}],pairs:[{...l,peer:r}]}};
}
test('first fill with no player does not consume the other half',()=>{
  const r=report();assert.equal(checkAccess(r).no_player,1);
  const p=r.access.pairs[0].peer;p.access='player';r.used.push(p);r.usedSites++;
  Object.assign(r.access,{pendingExamples:[],oneUsed:0,bothUsed:1,player:1});
  assert.equal(checkAccess(r).player,1);
});
test('legacy snapshots remain unknown, incomplete new snapshots fail',()=>{
  const r=report();delete r.access;assert.throws(()=>checkAccess(r));delete r.used[0].access;
  assert.equal(checkAccess(r),null);
});
test('reject mismatched contexts, stale counts, pending collisions, foreign halves and truncated records',()=>{
  for(const edit of [a=>a.player++,a=>a.pairs[0].access='player',a=>a.pairs[0].peer.x++,
      a=>a.oneUsed--,a=>a.pendingExamples[0].x--,a=>a.pendingExamples[0].table='a',a=>a.pairsTruncated=true]) {
    const r=report();edit(r.access);assert.throws(()=>checkAccess(r));
  }
});
test('dynamic hopper state does not change ledger identity but first access does',()=>{
  const r=report();
  assert.deepEqual(account({...r,hopperPaths:[],hopperPathsTruncated:false,harvestInspection:{}}),account(r));
  assert.notDeepEqual(account({...r,used:[]}),account(r));
});
