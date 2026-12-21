'use strict';
// Evidence inventory only. Do not infer an equipment change, full inventory or player ownership from a total.
const {verify,compare}=require('../exterior/verify.cjs');
const {coverage}=require('../compat/check.cjs');
const delivery=require('../delivery/check.cjs');
const fs=require('node:fs');
function review(first,last){
  const comparison=last?compare(first,last):null;
  const after=comparison?comparison.after:verify(first);
  const prior=new Map((last?first.exteriorLoot:[]).map(r=>[r.sample,r]));
  const input=(last||first).exteriorLoot.filter(r=>r.building);
  const byGrade={},bySource={},groups=after.buildings||[];
  const evidence={final:0,unchangedFinal:0,player:0,noPlayer:0,cart:0,partialSlots:0,protectedOver:0,
    conversions:0,gems:0,extras:0,restorePlanned:0,blockPlanned:0,restoreInSettlement:0,blockInSettlement:0,
    ambiguous:0,unpriced:0,watch:0};
  for(const r of input){
    const b=r.building,key=r.mode+' '+b.grade;
    const g=byGrade[key]??={sites:0,final:0,allowed36:0,raw36:0,planned36:0,paid36:0,asked36:0,granted36:0,paidBonus36:0};
    g.sites++;
    if(r.state!=='FINAL')continue;
    const summary=r.host+' '+b.family+' '+r.mode;
    bySource[summary]=(bySource[summary]||0)+1;
    g.final++;evidence.final++;
    for(const k of ['raw36','planned36','paid36'])g[k]+=r[k];
    for(const k of ['allowed36','asked36','granted36','paidBonus36'])g[k]+=b[k];
    if(delivery.stable(prior.get(r.sample)))evidence.unchangedFinal++;
    evidence[r.access==='player'?'player':'noPlayer']++;
    if(r.kind==='cart')evidence.cart++;
    if(r.paid36<r.held36)evidence.partialSlots++;
    if(r.protected36>b.allowed36)evidence.protectedOver++;
    for(const k of ['conversions','gems','extras','ambiguous'])evidence[k]+=b[k];
    evidence.unpriced+=r.unpriced;evidence.watch+=r.watch;
    evidence.restorePlanned+=b.wouldRestore;evidence.blockPlanned+=b.wouldBlock;
    if(r.mode==='SETTLE'){
      evidence.restoreInSettlement+=b.wouldRestore;evidence.blockInSettlement+=b.wouldBlock;
    }
  }
  const gaps=[];
  const remote=groups.reduce((n,g)=>n+(g.detached||0),0);
  const remoteFinal=groups.reduce((n,g)=>n+(g.detachedFinal||0),0);
  if(remote && remoteFinal<remote)gaps.push('unopenedRemote');
  const {arrivals,personal,integrity}=after.discovery||{};
  if(integrity?.issues.length)gaps.push('physicalConflict');
  if(integrity?.unverified)gaps.push('physicalUnchecked');
  if(arrivals?.outstanding)gaps.push('unconfirmedArrival');
  if(arrivals?.unknown||arrivals?.review||arrivals?.refused)gaps.push('arrivalReview');
  if(personal?.unlinked||personal?.archived)gaps.push('privateEvidenceOnly');
  if(personal?.reserved36)gaps.push('sharedReservation');
  const rewards=after.discovery?.rewards;
  if(rewards){
    if(rewards.pending)gaps.push('pendingBrush');
    if(rewards.rejected||rewards.skipped||rewards.altered)gaps.push('sideReview');
    if(Object.keys(rewards.unknownItems).length)gaps.push('unpricedSide');
  }
  if(!groups.length)gaps.push('noBuildings');
  if(after.discovery){
    const s=after.discovery.session;
    if(!after.discovery.batches.some(b=>b.final))gaps.push('noAutoFinal');
    if(s && !s.chunks)gaps.push('noFreshChunks');
    if(s && !s.sites)gaps.push('noAutoCandidates');
    if(s && !s.registered)gaps.push('noAutoGroups');
    if(s && !after.discovery.batches.some(b=>b.run===s.run&&b.final))gaps.push('noSessionFinal');
    if(s?.needsReview)gaps.push('autoCoverage');
    if(s?.pending)gaps.push('autoQueue');
    if(s?.batch?.parked)gaps.push('waitingForLoad');
    if(s?.batch?.paused)gaps.push('autoPaused');
    if(s?.batch?.deferred)gaps.push('waitingForGeneration');
    if(s?.batch?.cursor)gaps.push('inProgressSlice');
    if(s?.expired||s?.abandoned)gaps.push('incompleteAutoScan');
    if(s?.CHANGED||s?.UNSUPPORTED||s?.CONFLICT)gaps.push('autoRejected');
  }
  for(const mode of ['SURVEY','SETTLE'])if(!input.some(r=>r.mode===mode&&r.state==='FINAL'))gaps.push(mode);
  for(let i=1;i<=5;i++)if(!input.some(r=>r.building.grade===i&&r.state==='FINAL'))gaps.push('grade'+i);
  for(const k of ['unchangedFinal','player','noPlayer','cart','conversions','extras','gems','restoreInSettlement','blockInSettlement'])
    if(!evidence[k])gaps.push(k);
  const count=k=>groups.reduce((sum,g)=>sum+g[k],0);
  const pending=count('pending'),held=count('held');
  const sources=after.sources;
  if(sources){
    if(!sources.verified)gaps.push('verifiedCityChild');
    if(!sources.away)gaps.push('travelledCart');
    if(!sources.playerOffers)gaps.push('personalOffers');
  }
  const counts=coverage((last||first).exteriorLoot,prior);
  if(after.compat)after.compat.coverage=counts;
  for(const [row,needed,stable] of [[counts.room,'monsterRoom','stableRoom'],
      [counts.crate,'engineerCrate','stableCrate'],[counts.menuAddition,'menuAddition','stableAddition']]){
    if(!row.final)gaps.push(needed);
    else if(!row.stable)gaps.push(stable);
  }
  const awards=delivery.summarize((last||first).exteriorLoot,prior);
  if(!awards.forgeBound)gaps.push('customScreen');
  for(const k of ['PLAYER/immediate','BOX/delayed','PLAYER/delayed'])
    if(!Object.entries(awards.byPath).some(([name,v])=>name.endsWith('/'+k)&&v.sent>0))gaps.push(k);
  if(awards.offers && awards.stable!==awards.offers)gaps.push('stableDeliveries');
  return {...(after.discovery?{discovery:after.discovery}:{}),...(after.priceGaps?{priceGaps:after.priceGaps}:{}),...(after.recovery?{recovery:after.recovery}:{}),...(after.delivery?{delivery:awards}:{}),...(after.compat?{compat:after.compat}:{}),...(sources?{allExteriorSources:sources}:{}),buildings:groups.length,sites:input.length,completeGroups:groups.filter(g=>!g.pending&&!g.held).length,
    ...(remote?{remote,remoteFinal}:{}),pending,held,missingPendingAllScopes:comparison?.missingPending??null,evidence,gaps,byGrade,bySource};
}
if(require.main===module){
  try{
    const files=process.argv.slice(2);
    if(![1,2].includes(files.length))throw Error('请输入一到两份同档全量快照');
    const summary=review(...files.map(f=>JSON.parse(fs.readFileSync(f,'utf8').replace(/^\uFEFF/,''))));
    console.log(JSON.stringify(summary,null,2));
    const s=summary.allExteriorSources;
    if(summary.discovery?.session?.needsReview||summary.gaps.includes('noSessionFinal')||
       summary.recovery?.cases?.length||summary.delivery?.needsReview||summary.compat?.needsReview||!summary.evidence.final||summary.held||summary.missingPendingAllScopes||summary.evidence.ambiguous||
       s&&(s.unknown||s.unproven||s.held||s.personalMissing||s.dustMissing))process.exitCode=2;
  }catch(e){console.error(e.code==='ERR_ASSERTION'?e.message:'请核对文件与外部建筑快照版本');process.exitCode=1}
}
module.exports={review};
