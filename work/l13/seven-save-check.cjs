'use strict';
// Read only after the integrated server has shut down. Compare accounts with their last
// scoped audit by portal identity. --storage adds persisted state, never a live reload test.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs'),{readNbt}=require('./audit-lib.cjs');
const {checkAccess}=require('./loot-budget/automation/access.cjs');
const {transit,collisions}=require('./build-review.cjs');
const {isDeepStrictEqual:equal}=require('node:util');
const targets=new Set(['keep_kayra','heavenly_rider','heavenly_challenger','heavenly_conqueror',
  'aviary','mining_system','foundry'].map(s=>'dungeons_arise:'+s));
function uuid(words){
  assert.equal(words.length,4);assert.ok(words.every(n=>(n|0)===n));
  return words.map(n=>(n>>>0).toString(16).padStart(8,'0')).join('').replace(
    /^(.{8})(.{4})(.{4})(.{4})(.{12})$/,'$1-$2-$3-$4-$5');
}
const coord=p=>[p.X,p.Y,p.Z].join();
const at=p=>[p.x,p.y,p.z].join();
const valid=n=>Number.isSafeInteger(n)&&n>=0;
const saved=s=>[s.Dimension,s.X,s.Y,s.Z];
const site=s=>[s.dimension,s.x,s.y,s.z];
function stable(previous,latest){
  const b=previous.buildingLoot, last=latest.buildingLoot;
  if(previous.portals[0].phase!=='READY'||!b||b.truncated!==false||b.pendingSites!==0||
    !Array.isArray(b.used)||b.used.length!==last.used.length)return false;
  for(const k of ['status','mode','tier','target','signedSites','usedSites','cap36','gemCap','remaining36',
    'pendingSites','goods36','supply36','supplyPaid36','structure36','gemDebits','initial','access'])
    if(!equal(b[k],last[k]))return false;
  const sorted=items=>[...items].sort((a,b)=>at(a).localeCompare(at(b)));
  return equal(sorted(b.used),sorted(last.used));
}
function compare(p,accounts,reports,dir){
  const id=uuid(p.Id);
  const states=reports.filter(a=>a.scope===id).sort((a,b)=>Date.parse(a.capturedAtUtc)-Date.parse(b.capturedAtUtc));
  const last=states.at(-1);
  const matching=accounts.filter(a=>uuid(a.Portal)===id);
  const tier=p.Selection?.Tier??p.Tier;
  const detail={target:p.Structure,phase:p.Phase,snapshots:states.length,pending:[]};
  if(!last){detail.pending.push('no_scoped_report');return detail;}
  let prior;
  const seen=new Set();
  for(const a of states){
    assert.ok(valid(a.gameTime)&&Number.isFinite(Date.parse(a.capturedAtUtc)),'invalid capture');
    if(prior){
      assert.ok(Date.parse(a.capturedAtUtc)>Date.parse(prior.capturedAtUtc)&&a.gameTime>=prior.gameTime,'duplicate or reversed capture');
      if(prior.ledgerLoadId!==a.ledgerLoadId)assert.ok(!seen.has(a.ledgerLoadId),'revisited load');
    }
    seen.add(a.ledgerLoadId);prior=a;
    assert.ok(a.reportSchema===2&&a.source==='current_server_memory'&&a.portals.length===1&&a.ledgerLoadId);
    const q=a.portals[0];
    assert.equal(q.id,id);assert.equal(q.structure,p.Structure);assert.equal(q.seedExact,String(p.Seed));
    assert.equal(a.runtimeAcceptancePassed,false);assert.equal(a.portalCount,1);
    assert.equal(q.configuredTier,p.Tier);assert.equal(q.effectiveTier,tier);
    assert.deepEqual(site(q.entrance),saved(p.Entrance));
    if(!q.destination){
      assert.ok(q.phase!=='READY' && (a!==last||!p.Destination),'missing allocation');
      continue;
    }
    assert.equal(q.destination.nativePocketId,p.Destination.Pocket);
    assert.deepEqual(site(q.destination.arrival),saved(p.Destination.Arrival));
    assert.equal(q.destination.dimension,p.Destination.Dimension);
    assert.deepEqual(q.destination.bounds,p.Destination.Bounds);
  }
  const q=last.portals[0];
  assert.equal(q.phase,p.Phase);
  assert.deepEqual(q.exits.map(site).sort(),p.Exits.map(saved).sort());
  assert.deepEqual([...q.recordedDefeatedBossIds].sort(),[...p.DefeatedBosses].sort());
  if(p.Phase!=='READY'){
    detail.pending.push('not_ready');detail.accounts=matching.length;return detail;
  }
  if(!p.HasArrived||!p.Participants.length||p.Participants.some(x=>x.State!=='EXITED'))detail.pending.push('exit_unconfirmed');
  if(p.BossDropPermit&&!p.DefeatedBosses.includes(p.BossDropPermit))detail.pending.push('drop_without_final_kill');
  assert.equal(matching.length,1);
  const [account]=matching,loot=last.buildingLoot;
  assert.equal(account.Target,p.Structure);assert.equal(account.Tier,tier);
  assert.equal(account.Pocket,p.Destination.Pocket);
  assert.equal(account.Mode,2);assert.equal(loot.tier,tier);
  assert.equal(loot.truncated,false);
  const access=checkAccess(loot);
  if(!access||access.truncated)detail.pending.push('incomplete_access');
  if(access&&access.player===0)detail.pending.push('no_player_open');
  const sites=new Map(account.Sites.map(s=>[coord(s),s]));
  for(const row of loot.access?.pendingExamples??[]){
    const slot=sites.get(at(row));
    assert.ok(slot&&!slot.Used&&slot.Table===row.table,'pending slot disagrees');
  }
  for(const half of loot.access?.pairs??[]){
    for(const [row,peer] of [[half,half.peer],[half.peer,half]]){
      const slot=sites.get(at(row));
      assert.ok(slot&&slot.Table===row.table&&slot.Peer?.join()===at(peer),'double chest disagrees');
    }
  }
  assert.ok(loot.status==='registered'&&loot.mode==='tiers'&&!loot.truncated&&loot.target===account.Target);
  assert.equal(account.Sites.length,loot.signedSites);
  assert.equal(new Set(account.Sites.map(coord)).size,account.Sites.length);
  assert.equal(account.Total36,loot.cap36);assert.equal(loot.supply36,0);
  const stock=account.InitialV1.Stock36;
  assert.equal(stock,loot.initial.initialStock36);
  assert.ok(valid(stock)&&valid(account.Total36)&&valid(loot.remaining36),'negative or inexact budget');
  const used=account.Sites.filter(s=>s.Used), byPos=new Map(loot.used.map(s=>[at(s),s]));
  assert.equal(used.length,loot.usedSites);assert.equal(used.length,loot.used.length);assert.equal(byPos.size,used.length);
  let goods=0,gems=0;
  for(const s of used){
    const row=byPos.get(coord(s));
    assert.ok(row&&row.finalized&&s.Final&&!s.BonusPaid);
    assert.equal(row.table,s.Table);assert.equal(row.goods36,s.Goods[0]);assert.equal(row.gemPoints,s.Paid);
    assert.ok(valid(s.Goods[0])&&valid(s.Paid),'negative or inexact debit');
    if(access)assert.equal(s.Access?.toLowerCase(),row.access);
    goods+=s.Goods[0];gems+=s.Paid;
  }
  assert.equal(loot.pendingSites,0);assert.equal(loot.goods36,goods+stock);assert.equal(loot.gemDebits,gems);
  assert.equal(loot.remaining36,account.Total36-stock-goods-36*gems);assert.ok(loot.remaining36>=0);
  if(dir){
    const disk=detail.storage=require('./seven-storage.cjs').storage(dir,p,account,id,states);
    if(disk.unresolved)detail.pending.push('missing_or_changed_container');
    if('cart' in disk&&(!disk.cart?.matchesLast||!disk.cart.empty||!disk.cart.observedAtOrigin))
      detail.pending.push('supply_cart_unconfirmed');
  }
  if(!used.length)detail.pending.push('no_first_open');
  else {
    // Compare the adjacent load boundary. An older matching ledger must not
    // hide an intervening shortfall, pending settlement or different source.
    const start=states.findIndex(r=>r.ledgerLoadId===last.ledgerLoadId);
    if(start<1||!states.slice(start-1).every(r=>stable(r,last)))detail.pending.push('no_matching_prior_load');
  }
  return {...detail,signed:account.Sites.length,final:used.length,stock36:stock,goods36:goods,gems,remaining36:loot.remaining36};
}
// A failed entrance can retain the destination draw for an administrator-approved
// retry. Keep the receipt pending; even an exact match is not proof of safe release.
function classifyTravel(ledger,trips=transit(ledger)){
  const pending=trips.prepared+trips.landed;
  const summary={heldBeforeArrival:0,otherPending:pending,landed:trips.landed};
  if(trips.issues.length)return summary;
  const owners=new Map(ledger.Portals.map(p=>[uuid(p.Id),p]));
  for(const op of ledger.Travel){
    if(op.Route!=='EXPLORATION_ENTER'||op.State!=='PREPARED'||op.Outcome!=='DESTINATION'||op.Landing)continue;
    const p=owners.get(uuid(op.Portal));
    if(p?.Phase!=='FAILED'||p.Kind!=='EXPLORATION'||p.HasArrived!==0||!p.Destination)continue;
    const visitor=p.Participants.find(v=>uuid(v.Player)===uuid(op.Player));
    if(visitor?.State!=='ENTERING'&&visitor?.State!=='DISCONNECTED')continue;
    summary.heldBeforeArrival++;summary.otherPending--;
  }
  return summary;
}
function review(dir,storage=false){
  const data=name=>readNbt(fs.readFileSync(path.join(dir,name))).data;
  const ledger=data('data/expedition_bridge.dat'),{Portals}=ledger;
  const trips=transit(ledger),issues=[...trips.issues,...collisions(Portals)];
  const {Accounts}=data('dimensions/dimdoors/dungeon_pockets/data/expedition_gem_budget.dat');
  const folder=path.join(dir,'expedition_reports');
  const reports=fs.readdirSync(folder).filter(f=>/^state-[0-9a-f-]+\.json$/.test(f))
    .map(f=>parse(fs.readFileSync(path.join(folder,f),'utf8')));
  const rows=Portals.filter(p=>targets.has(p.Structure)).map(p=>compare(p,Accounts,reports,storage?dir:null));
  const missing=[...targets].filter(t=>!rows.some(row=>row.target===t));
  const signed=new Set(Portals.map(p=>uuid(p.Id)));
  if(Accounts.some(a=>targets.has(a.Target)&&!signed.has(uuid(a.Portal))))issues.push('orphan_budget');
  return {runtimeAcceptancePassed:false,missing,rows,issues,pendingTravel:trips.prepared+trips.landed,travelBreakdown:classifyTravel(ledger,trips)};
}
if(require.main===module){
  const args=process.argv.slice(2),storage=args[0]==='--storage';
  if(storage)args.shift();
  if(args.length!==1||args[0].startsWith('--'))throw Error('Expected [--storage] closed-world-directory');
  const result=review(args[0],storage);
  console.log(JSON.stringify(result,null,2));
  if(result.issues.length)process.exitCode=1;
  else if(result.pendingTravel||result.missing.length||result.rows.some(r=>r.pending.length))process.exitCode=2;
}
module.exports={compare,review,classifyTravel};
