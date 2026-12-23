'use strict';
// Read only after the integrated server has shut down. Compare accounts with their last
// scoped audit by portal identity. This is not a block, inventory or live reload test.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {parse}=require('./field-check.cjs'),{readNbt}=require('./audit-lib.cjs');
const targets=new Set(['keep_kayra','heavenly_rider','heavenly_challenger','heavenly_conqueror',
  'aviary','mining_system','foundry'].map(s=>'dungeons_arise:'+s));
function uuid(words){
  assert.equal(words.length,4);
  return words.map(n=>(n>>>0).toString(16).padStart(8,'0')).join('').replace(
    /^(.{8})(.{4})(.{4})(.{4})(.{12})$/,'$1-$2-$3-$4-$5');
}
const coord=p=>[p.X,p.Y,p.Z].join();
const at=p=>[p.x,p.y,p.z].join();
function compare(p,accounts,reports){
  const id=uuid(p.Id);
  const states=reports.filter(a=>a.scope===id).sort((a,b)=>Date.parse(a.capturedAtUtc)-Date.parse(b.capturedAtUtc));
  const last=states.at(-1);
  const matching=accounts.filter(a=>uuid(a.Portal)===id);
  const detail={target:p.Structure,phase:p.Phase,snapshots:states.length,pending:[]};
  if(!last){detail.pending.push('no_scoped_report');return detail;}
  for(const a of states){
    assert.ok(a.reportSchema===2&&a.source==='current_server_memory'&&a.portals.length===1&&a.ledgerLoadId);
    const q=a.portals[0];
    assert.equal(q.id,id);assert.equal(q.structure,p.Structure);assert.equal(q.seedExact,String(p.Seed));
    assert.equal(q.effectiveTier,p.Tier);assert.equal(q.destination.nativePocketId,p.Destination.Pocket);
    assert.equal(q.destination.dimension,p.Destination.Dimension);
    assert.deepEqual(q.destination.bounds,p.Destination.Bounds);
  }
  const q=last.portals[0];
  assert.equal(q.phase,p.Phase);
  assert.deepEqual(q.exits.map(at).sort(),p.Exits.map(coord).sort());
  assert.deepEqual([...q.recordedDefeatedBossIds].sort(),[...p.DefeatedBosses].sort());
  if(p.Phase!=='READY'){
    detail.pending.push('not_ready');detail.accounts=matching.length;return detail;
  }
  if(!p.HasArrived||!p.Participants.length||p.Participants.some(x=>x.State!=='EXITED'))detail.pending.push('exit_unconfirmed');
  if(p.BossDropPermit&&!p.DefeatedBosses.includes(p.BossDropPermit))detail.pending.push('drop_without_final_kill');
  assert.equal(matching.length,1);
  const [account]=matching,loot=last.buildingLoot;
  assert.equal(account.Target,p.Structure);assert.equal(account.Tier,p.Tier);
  assert.equal(account.Pocket,p.Destination.Pocket);
  assert.ok(loot.status==='registered'&&loot.mode==='tiers'&&!loot.truncated&&loot.target===account.Target);
  assert.equal(account.Sites.length,loot.signedSites);
  assert.equal(new Set(account.Sites.map(coord)).size,account.Sites.length);
  assert.equal(account.Total36,loot.cap36);assert.equal(loot.supply36,0);
  const stock=account.InitialV1.Stock36;
  assert.equal(stock,loot.initial.initialStock36);
  const used=account.Sites.filter(s=>s.Used), byPos=new Map(loot.used.map(s=>[at(s),s]));
  assert.equal(used.length,loot.usedSites);assert.equal(used.length,loot.used.length);assert.equal(byPos.size,used.length);
  let goods=0,gems=0;
  for(const s of used){
    const row=byPos.get(coord(s));
    assert.ok(row&&row.finalized&&s.Final&&!s.BonusPaid);
    assert.equal(row.table,s.Table);assert.equal(row.goods36,s.Goods[0]);assert.equal(row.gemPoints,s.Paid);
    goods+=s.Goods[0];gems+=s.Paid;
  }
  assert.equal(loot.pendingSites,0);assert.equal(loot.goods36,goods+stock);assert.equal(loot.gemDebits,gems);
  assert.equal(loot.remaining36,account.Total36-stock-goods-36*gems);assert.ok(loot.remaining36>=0);
  if(!used.length)detail.pending.push('no_first_open');
  else if(!states.slice(0,-1).some(a=>{
    const b=a.buildingLoot;
    return a.ledgerLoadId!==last.ledgerLoadId && a.gameTime<=last.gameTime && b?.status==='registered' &&
      b.usedSites===used.length && !b.truncated && b.pendingSites===0 && b.remaining36===loot.remaining36 &&
      b.used.length===used.length && new Set(b.used.map(at)).size===used.length &&
      b.used.every(r=>r.finalized && r.table===byPos.get(at(r))?.table &&
        r.goods36===byPos.get(at(r)).goods36 && r.gemPoints===byPos.get(at(r)).gemPoints);
  }))detail.pending.push('no_matching_prior_load');
  return {...detail,signed:account.Sites.length,final:used.length,stock36:stock,goods36:goods,gems,remaining36:loot.remaining36};
}
function review(dir){
  const data=name=>readNbt(fs.readFileSync(path.join(dir,name))).data;
  const {Portals}=data('data/expedition_bridge.dat');
  const {Accounts}=data('dimensions/dimdoors/dungeon_pockets/data/expedition_gem_budget.dat');
  const folder=path.join(dir,'expedition_reports');
  const reports=fs.readdirSync(folder).filter(f=>/^state-[0-9a-f-]+\.json$/.test(f))
    .map(f=>parse(fs.readFileSync(path.join(folder,f),'utf8')));
  const rows=Portals.filter(p=>targets.has(p.Structure)).map(p=>compare(p,Accounts,reports));
  const missing=[...targets].filter(t=>!rows.some(row=>row.target===t));
  return {runtimeAcceptancePassed:false,missing,rows};
}
if(require.main===module){
  if(!process.argv[2])throw Error('Expected a closed test world directory');
  console.log(JSON.stringify(review(process.argv[2]),null,2));
}
module.exports={compare,review};
