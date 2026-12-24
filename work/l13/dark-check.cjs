'use strict';
// Audit proposals and building reservations only. Neither a grant nor a client pickup is inferred.
const assert=require('node:assert/strict'),fs=require('node:fs');
const {parse}=require('./field-check.cjs');
const site=require('./pumpkin-check.cjs');
function current(r){
  assert.ok(r.reportSchema===2&&r.runtimeAcceptancePassed===false&&r.source==='current_server_memory');
  assert.ok(r.ledgerLoadId&&Number.isSafeInteger(r.gameTime));
}
function pumpkin(reports){
  assert.equal(reports.length,2,'依次提供首领最终移除后、重载后同门快照');
  let identity,first;
  for(const [i,r] of reports.entries()){
    current(r);
    assert.ok(r.portalCount===1&&r.portals.length===1);
    const p=r.portals[0],a=p.pumpkinTrigger;
    assert.ok(r.scope===p.id&&p.phase==='READY'&&p.effectiveTier===5);
    assert.equal(p.structure,'born_in_chaos_v1:infernal_pumpkin');
    let followers;
    if(p.selection.id===site.ID){
      site.inspect(r);
      followers=a.minions.members.map(({state,...x})=>x);
      if(i){
        const before=reports[0].portals[0].pumpkinTrigger.minions;
        assert.ok(before&&before.members.length===followers.length);
        for(const [j,m] of before.members.entries())
          if(m.state!=='ACTIVE')assert.equal(a.minions.members[j].state,m.state,'已退场仆从状态变化');
      }
    }else assert.equal(p.selection.id,'expedition_bridge:acceptance/bic_pumpkin_v');
    assert.equal(p.destination.dimension,'dimdoors:dungeon_pockets');
    assert.ok(a.state==='JOINED'&&['SIR','LORD'].includes(a.branch));
    const family=a.branch.toLowerCase(),id='bic_pumpkin_'+family;
    assert.equal(a.encounterId,id);
    assert.ok(a.defeated);
    assert.deepEqual(p.recordedDefeatedBossIds,[id]);
    const heads=a.stageAdmissions.filter(s=>s.role==='HEAD');
    assert.equal(heads.length,1);
    const head=heads[0],reward=a.rewardV1;
    assert.ok(head.status==='JOINED'&&head.entityUuid&&head.entityUuid===a.acceptedHeadDeathUuid);
    assert.equal(head.type,'born_in_chaos_v1:'+(family==='lord'?'lord_pumpkinhead_head':'pumpkinhead'));
    assert.ok(reward&&reward.stage==='FINAL','终态缺少原掉落事件，不推断奖励已发');
    assert.equal(reward.type,head.type);
    assert.equal(reward.head,head.entityUuid);
    assert.equal(typeof reward.cancelledAtObservation,'boolean');
    assert.ok(reward.proposedItems&&typeof reward.proposedItems==='object'&&!Array.isArray(reward.proposedItems));
    for(const [key,n] of Object.entries(reward.proposedItems))
      assert.ok(/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(key)&&Number.isSafeInteger(n)&&n>0);
    const pair=[r.scope,p.selection.id,p.seedExact,p.destination,a.source,a.branch,a.rootUuid,a.operatorUuid,a.admissionStep,
      a.stageAdmissions,followers,reward];
    if(i)assert.deepEqual(pair,identity,'首领、来源或掉落观察已改变');
    else {identity=pair;first=reward;}
  }
  assert.ok(reports[0].ledgerLoadId!==reports[1].ledgerLoadId&&reports[1].gameTime>=reports[0].gameTime,'未观察到重载');
  return {status:first.cancelledAtObservation?'CANCELLED':Object.keys(first.proposedItems).length?'STABLE_PROPOSAL':'EMPTY',
    head:first.type,proposed:first.proposedItems,pickupVerified:false,runtimeAcceptancePassed:false};
}
function foundry(report){
  current(report);
  assert.equal(report.scope,'all_instances');
  const groups=new Map(),labels=new Set();
  for(const e of report.exteriorLoot){
    if(e.profile!=='foundry')continue;
    const b=e.building;
    assert.ok(e.host==='minecraft:overworld'&&b?.family==='foundry'&&b.grade===5);
    assert.match(b.id,/^vanilla\/dungeons_arise:foundry\/-?\d+\/-?\d+$/);
    assert.match(e.root,/^dungeons_arise:chests\/foundry\/foundry_(treasure|chains|lava_pit|normal|passage_exterior|passage_normal)$/);
    assert.ok(e.sample&&!labels.has(e.sample));labels.add(e.sample);
    const terms=[b.sites,b.budget36,b.foundryStock36,b.foundryDebris,b.foundryGoldBlocks,b.foundryGoldOre];
    for(const n of [...terms,b.share36,b.foundryScrapUnits,b.foundryLooseDiamonds])assert.ok(Number.isSafeInteger(n)&&n>=0);
    assert.equal(b.foundryStock36,360*b.foundryDebris+1944*b.foundryGoldBlocks+216*b.foundryGoldOre);
    assert.ok(b.budget36<=Math.max(0,480*36-b.foundryStock36));
    if(!groups.has(b.id))groups.set(b.id,{terms,mode:e.mode,sites:0,opened:0,interrupted:0,shares:0,fragments:0,diamonds:0});
    const g=groups.get(b.id);
    assert.deepEqual(g.terms,terms);assert.equal(g.mode,e.mode);
    assert.ok(['SURVEY','SETTLE'].includes(e.mode)&&['PENDING','HELD','FINAL'].includes(e.state));
    g.sites++;g.shares+=b.share36;g.fragments+=b.foundryScrapUnits;g.diamonds+=b.foundryLooseDiamonds;
    if(e.state!=='PENDING'){
      assert.ok(e.planned36<=Math.max(e.protected36,b.allowed36)&&e.planned36<=e.raw36);
      if(e.state==='FINAL')g.opened++;
      if(e.interrupted||e.state==='HELD')g.interrupted++;
    }
  }
  assert.ok(groups.size,'未找到整栋铸造厂记录');
  for(const g of groups.values()){
    assert.equal(g.sites,g.terms[0]);assert.equal(g.shares,g.terms[1]);
    assert.ok(g.fragments<=Math.max(0,4-g.terms[3])&&g.diamonds<=9);
  }
  return {reservations:Object.fromEntries(groups),runtimeAcceptancePassed:false};
}
module.exports={pumpkin,foundry};
if(require.main===module){
  const [mode,...files]=process.argv.slice(2);
  const reports=files.map(file=>parse(fs.readFileSync(file,'utf8')));
  assert.ok(mode==='pumpkin'||mode==='foundry'&&files.length===1,'node dark-check.cjs pumpkin 终态.json 重载.json 或 foundry 全局.json');
  console.log(JSON.stringify(mode==='pumpkin'?pumpkin(reports):foundry(reports[0]),null,2));
}
