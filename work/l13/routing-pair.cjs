'use strict';
// Compare current-memory exports. No world reads or player identities needed here.
const fs=require('node:fs'),{isDeepStrictEqual:equal}=require('node:util');
const {parse}=require('./field-check.cjs');
const ids=require('./routing-sources.json');
const farm='born_in_chaos_v1:farm',graves=new Set(ids.filter(x=>x.startsWith('born_in_chaos_v1:grave')));
const wda=new Set(ids.filter(x=>x.startsWith('dungeons_arise:')));
const external=ids.filter(x=>!wda.has(x)&&!graves.has(x)&&x!==farm);
const houses=['engineer','machinist','electrician','outfitter','gunsmith'];
const cherry=['small_prairie_house','merchant_campsite','monastery'].map(x=>'dungeons_arise:'+x);
const fixed=['CHERRY','OAK','DARK_OAK','WARPED','CRIMSON'];
const gateway=new Set(['gateway','endstone_gateway','mud_gateway','prismarine_gateway','quartz_gateway','red_sandstone_gateway','sandstone_gateway']
  .map(path=>'dimdoors:enclosed_'+path));
const roles=[...fixed,'GOLD','UNSTABLE'];
const policy={regionChunks:12,minAttempts:1,maxAttempts:2,minDistance:48,weights:[150,300,300,150,50,25,25]};
const uuid=x=>typeof x==='string'&&/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(x)&&!/^[0-]+$/.test(x);
const int=Number.isSafeInteger,count=x=>int(x)&&x>=0;
function check(ok,why){if(!ok)throw Error(why);}
const key=(x,z)=>x+','+z;
const increment=(obj,name)=>{obj[name]=(obj[name]||0)+1;};
function proposal(s){
  const {id,x,z,door,spaced,alternates,predictedTier:t,predictedMap:map,job}=s;
  return {id,x,z,door,spaced,alternates,t,map,job,wildTicket:s.wildTicket,pads:s.pads};
}
const {infill}=require('./settlement-grid.cjs');
const outcomes=new Set(['GEOMETRY','HEIGHT','BORDER','FLOOR','RIM','VILLAGE_FLOOR','UTILITY','SPACE','LANE','OCCUPIED','NEARBY','RESERVED','WAIT','OK']);
function extended(s){
  const x=Math.abs(s.placedX-s.x),z=Math.abs(s.placedZ-s.z);
  return !!s.matches&&x*x+z*z>0&&x*x+z*z!==9;
}
function checkPads(s,rural){
  const {pads,decision:d,probes:p,land}=s;
  if(s.attempted&&d!=='SPACING'&&d!=='UNOBSERVED')check(land!==undefined,'land_missing');
  const town=land==='CITY'||land==='VILLAGE';
  check(Array.isArray(pads)&&pads.length<=64+(rural?.infillLimit??0)&&(!pads.length||s.spaced)&&new Set(pads).size===pads.length,'pad_list');
  let previous=0,previousCode=-1,short=0,extra=0,pass=0;
  for(const code of pads){
    const x=code>>4,z=code&15,r=(x-(s.x&15))**2+(z-(s.z&15))**2;
    const dense=infill(code,s.x,s.z);
    if(dense){
      check(++extra<=(rural?.infillLimit??0),'pad_geometry');
      check(dense>=pass,'pad_order');
      if(dense!==pass){pass=dense;previous=0;previousCode=-1;}
    }else check(!extra,'pad_order');
    check(count(code)&&code<=255&&x>=2&&x<=13&&z>=2&&z<=13&&r>0&&r!==9&&r<=(dense?242:64)&&r>=previous,'pad_geometry');
    if(rural)check(r>previous||code>previousCode,'pad_tie_order');
    if(!dense&&rural&&s.wildTicket&&r<=rural.wildRadius**2&&short<rural.wildLimit)short++;
    previous=r;previousCode=code;
  }
  const index=pads.indexOf(((s.placedX&15)<<4)|(s.placedZ&15));
  if(extended(s))check(index>=0&&(town||land==='WILD'&&index<short||d==='UNOBSERVED'&&land===undefined),'pad_site');
  if(p===undefined){
    check(!['TERRAIN','SHIFTED','PLACED'].includes(d),'probes_missing');
    return;
  }
  check(s.spaced&&(town||land==='WILD'&&s.wildTicket)&&['PLACED','SHIFTED','TERRAIN','WAIT_ROOF','UNOBSERVED'].includes(d)
    &&p?.attempts&&typeof p.attempts==='object'&&!Array.isArray(p.attempts),'probe_source');
  let tests=0;
  for(const [why,n] of Object.entries(p.attempts)){
    check(outcomes.has(why)&&count(n)&&n>0,'probe_reason');
    tests+=n;
  }
  if('clipped' in p||'sealed' in p){
    check(count(p.clipped)&&p.clipped<=(p.attempts.GEOMETRY??0)&&typeof p.sealed==='boolean'
      &&(!(p.sealed||p.clipped)||land==='VILLAGE')
      &&(!p.sealed||!p.clipped&&tests===1&&p.attempts.GEOMETRY===1&&!p.reads&&!p.hits&&d==='TERRAIN'&&!s.matches),'invalid_village_mask');
  }
  const possible=1+s.alternates+(town?pads.length:short);
  check(tests>0&&tests<=possible&&count(p.hits)&&count(p.reads)&&p.hits+p.reads<=25*tests
    &&(!p.hits||p.reads>0),'probe_count');
  check((p.attempts.OK||0)===(s.matches?1:0)&&(!s.matches||p.hits+p.reads>=25)
    &&(d==='UNOBSERVED'||(p.attempts.WAIT||0)===(d==='WAIT_ROOF'?1:0)),'probe_result');
  if(rural?.infillChecks!==undefined){
    const {extraTried:n,extraClipped:m,capped}=p;
    const used=Math.max(0,tests-(possible-(town?extra:0)));
    check(count(n)&&count(m)&&n<=rural.infillChecks&&m<=p.clipped&&n+m===used&&typeof capped==='boolean'
      &&(!used||!s.matches||n>0)&&(!capped||town&&!p.sealed&&!s.matches&&n===rural.infillChecks
      &&tests<possible&&['TERRAIN','UNOBSERVED'].includes(d)),'invalid_infill_checks');
  }else check(!('extraTried' in p||'extraClipped' in p||'capped' in p),'unexpected_infill_checks');
  if(d==='TERRAIN')check(p.sealed||p.capped||tests===possible,'probe_truncated');
  if(s.matches){
    if(extended(s))check(tests===2+s.alternates+index,'pad_order');
    else check(s.placedX===s.x&&s.placedZ===s.z?tests===1:tests>=2&&tests<=1+s.alternates,'probe_order');
  }
}
function slot(s,c,routed,v2,calibrated,rural){
  const {id,x,z,door,spaced,alternates,t,map,job}=proposal(s);
  const inside=v=>int(v)&&(v&15)>=2&&(v&15)<=13;
  check(uuid(id)&&inside(x)&&inside(z)&&Math.floor(x/16)===c.x&&Math.floor(z/16)===c.z&&roles.includes(door),'slot_identity');
  check(typeof spaced==='boolean'&&count(alternates)&&alternates<=4&&(spaced||!alternates),'slot_layout');
  if(door==='GOLD')check(t===undefined&&map===undefined,'gold_prediction');
  else check(int(t)&&t>=1&&t<=5&&typeof map==='string'&&map.includes(':')
        &&(door==='UNSTABLE'||t===fixed.indexOf(door)+1),'wrong_tier');
  check(door==='CHERRY'?houses.includes(job)&&cherry.includes(map):job===undefined,'career_allocation');
  const d=s.decision;
  check(typeof s.attempted==='boolean'&&typeof s.pendingChunk==='boolean','attempt_missing');
  check(['UNOBSERVED','SPACING','CITY','ROOF','NEARBY','STRUCTURE','TERRAIN','WAIT_CITY','WAIT_ROOF','PLACED','SHIFTED'].includes(d)||v2&&['WILDERNESS','WAIT_VILLAGE'].includes(d),'decision_invalid_or_interrupted');
  if(v2){
    check(typeof s.wildTicket==='boolean','ticket_missing');
    const site=s.land;
    if(site!==undefined)check(routed&&spaced&&['CITY','WILD','VILLAGE','BUILDING','OTHER_STRUCTURE','UNRESOLVED'].includes(site),'land_invalid');
    if(d==='WILDERNESS')check(site==='WILD'&&!s.wildTicket,'wild_refusal');
    if(d==='WAIT_VILLAGE')check(site==='UNRESOLVED'&&c.land.villages>0&&s.pendingChunk,'village_missing');
    if(site==='WILD'&&!s.wildTicket)check(d==='WILDERNESS'||d==='UNOBSERVED'&&!s.matches,'wild_roll');
    if(d==='PLACED'||d==='SHIFTED'||s.matches&&site!==undefined)
      check(['CITY','VILLAGE','WILD'].includes(site),'land_missing');
    if(s.matches){
      check(!c.land.farms&&!c.land.other,'protected_ref');
      if(site!==undefined)check((site==='VILLAGE')===(c.land.villages>0),'village_label');
    }
  }else check(s.land===undefined&&s.wildTicket===undefined,'unexpected_layout');
  if(calibrated){
    if(['VILLAGE','WILD','CITY'].includes(s.land)){
      check(!c.land.farms&&!c.land.other,'protected_ref');
      check((s.land==='VILLAGE')===(c.land.villages>0),'village_label');
    }
    checkPads(s,rural);
  }
  else check(s.pads===undefined&&s.probes===undefined,'unexpected_probes');
  if(!routed)check(!s.attempted&&!s.pendingChunk&&d==='UNOBSERVED','control_wrote');
  if(d!=='UNOBSERVED'){
    check(spaced===(d!=='SPACING'),'spacing_conflict');
    check(s.attempted!==d.startsWith('WAIT_'),'attempt_conflict');
  }
  if(s.matches===undefined){
    check(!['phase','placedX','placedY','placedZ','physical'].some(k=>k in s)
       &&d!=='PLACED'&&d!=='SHIFTED','missing_record');
    return;
  }
  check(routed&&s.attempted&&spaced&&s.matches===true&&s.physical==='INTACT'
     &&['NEW','GENERATING','READY'].includes(s.phase),'broken_or_unexpected_entry');
  const dx=Math.abs(x-s.placedX),dz=Math.abs(z-s.placedZ),moved=dx+dz>0;
  check(inside(s.placedX)&&inside(s.placedZ)&&int(s.placedY)&&Math.floor(s.placedX/16)===c.x&&Math.floor(s.placedZ/16)===c.z
    &&(!moved||alternates>0&&dx+dz===3&&dx*dz===0||calibrated&&extended(s))
    &&(d==='UNOBSERVED'||d===(moved?'SHIFTED':'PLACED')),'unsafe_shift');
}
// First fresh chunks dequeued in one session. No sample from an old or
// unloaded window is inserted retroactively. WRITING is not a successful door.
function census(s){
  const c=s.census;
  check(c&&count(c.chunks)&&c.chunks<=8192&&typeof c.capped==='boolean'&&(!c.capped||c.chunks===8192)
    &&count(c.candidates)&&c.candidates<=2*c.chunks&&count(c.revision)&&c.byLand&&typeof c.byLand==='object'
    &&!Array.isArray(c.byLand),'census_header');
  let total=0,placed=0,waiting=0,writing=0;
  const final=['ROOF','NEARBY','CITY','TERRAIN','WRITING','PLACED','SHIFTED'];
  const allowed=new Map([['UNKNOWN',['WAIT','SPACING']],['OTHER_STRUCTURE',['STRUCTURE']],['BUILDING',['CITY']],
    ['WILD',[...final,'WILDERNESS','tickets']],['CITY',final],['VILLAGE',final]]);
  for(const [land,counts] of Object.entries(c.byLand)){
    check(allowed.has(land)&&counts&&typeof counts==='object'&&!Array.isArray(counts)&&Object.keys(counts).length,'census_land');
    let n=0;
    for(const [name,v] of Object.entries(counts)){
      check(allowed.get(land).includes(name)&&count(v)&&v>0&&v<=c.candidates,'census_count');
      if(name!=='tickets')n+=v;
    }
    if(land==='WILD')check(n===(counts.tickets??0)+(counts.WILDERNESS??0),'census_wild');
    total+=n;
    placed+=(counts.PLACED??0)+(counts.SHIFTED??0);
    waiting+=counts.WAIT??0;
    writing+=counts.WRITING??0;
  }
  check(total===c.candidates&&c.revision===c.chunks+Number(c.capped)+total-waiting+placed,'census_balance');
  return {placed,waiting,writing};
}
function inspect(r,side){
  const routed=side==='routed',route=r.towerRouting,q=route?.comparison;
  check(r.reportSchema===2&&r.source==='current_server_memory'&&r.runtimeAcceptancePassed===false
       &&r.scope==='all_instances'&&uuid(r.ledgerLoadId)&&r.catalogEnabled===false&&r.naturalEntrancesEnabled===false,'wrong_export');
  check(q?.schema===1&&q.side===side&&uuid(q.pair)&&uuid(q.session)&&uuid(q.seedGroup)&&q.maps===51
    &&route.mode===(routed?'REDIRECT_SITES':'OBSERVE_SITES')&&route.expired===false,'inactive_trial');
  const v2=q.settlements!==undefined,calibrated=q.settlements?.padRadius!==undefined;
  const rural=(q.settlements?.wildRadius!==undefined||q.settlements?.wildLimit!==undefined)?q.settlements:null;
  if(q.settlements?.infillLimit!==undefined||q.settlements?.infillChecks!==undefined)
    check(rural?.wildRadius===8&&(rural.infillLimit===48&&rural.infillChecks===undefined
      ||rural.infillLimit===80&&[28,32].includes(rural.infillChecks)),'infill_limit');
  if(rural)check(calibrated&&(rural.wildRadius===4&&rural.wildLimit===4
    ||rural.wildRadius===8&&rural.wildLimit===32),'wild_limits');
  if(calibrated){
    const stats=q.settlements.villagePreviews;
    check(q.settlements.padRadius===8&&stats&&count(stats.hits)&&count(stats.misses)&&count(stats.entries)
      &&stats.entries<=Math.min(64,stats.misses)&&(routed||!stats.misses&&!stats.hits),'preview_stats');
  }
  if(v2&&q.settlements&&'census' in q.settlements){
    check(routed,'census_side');
    census(q.settlements);
  }
  if(v2)check(q.settlements?.version===2&&q.settlements.wildDivisor===128
      &&Array.isArray(q.settlements.buffers)&&Array.isArray(q.settlements.preserved)&&Array.isArray(q.settlements.farmConflicts),'layout_version');
  check(q.cityPreset===true&&equal(q.policy,v2?{...policy,regionChunks:4,settlements:true}:policy)&&q.radius===8&&int(q.centerX)&&int(q.centerZ)
     &&route.probe?.loaded===true&&q.centerX===route.probe.chunkX&&q.centerZ===route.probe.chunkZ,'incorrect_layout');
  check(count(q.careerOffers)&&q.careerFiltered===(routed?q.careerOffers:0),'career_filter');
  check(q.startEvidence===undefined||q.startEvidence===1,'unknown_start_evidence');
  const chunks=new Map(),slots=new Map(),observed=new Map(),unwitnessed=[];
  for(const c of q.chunks){
    const k=key(c.x,c.z);
    check(int(c.x)&&int(c.z)&&Math.max(Math.abs(c.x-q.centerX),Math.abs(c.z-q.centerZ))<=8
      &&typeof c.fresh==='boolean'&&!chunks.has(k),'invalid_chunk');
    chunks.set(k,c);
    if(v2){
      check(c.land&&[c.land.villages,c.land.farms,c.land.other].every(count),'land_counts');
      const both=c.land.villages&&c.land.farms;
      check(both?['CLEAR','CONFLICT','UNLOADED','INVALID'].includes(c.land.overlap):c.land.overlap===undefined,'land_overlap');
    }
    check(Array.isArray(c.starts)&&c.starts.every(x=>typeof x==='string')&&new Set(c.starts).size===c.starts.length
      &&count(c.careerPieces)&&(!c.careerPieces||c.starts.some(x=>x.startsWith('minecraft:village_'))),'invalid_start');
    check(q.startEvidence===1?typeof c.startsThisSession==='boolean':c.startsThisSession===undefined,'start_evidence_missing');
    if(c.fresh&&c.startsThisSession===false)unwitnessed.push(k);
    if(routed&&(q.startEvidence===1?c.startsThisSession:c.fresh)){
      check(!c.careerPieces,'career_leak');
      check(!c.starts.some(x=>gateway.has(x)||ids.includes(x)&&x!==farm),'routed_start_leak');
    }
    for(const s of c.slots){
      slot(s,c,routed,v2,calibrated,rural);
      check(!slots.has(s.id),'duplicate_entry');
      if(s.matches)for(const p of slots.values())if(p.matches)
        check(Math.hypot(s.placedX-p.placedX,s.placedZ-p.placedZ)>=q.policy.minDistance,'entry_spacing');
      slots.set(s.id,s);
    }
  }
  check(chunks.has(key(q.centerX,q.centerZ)),'center_missing');
  check(equal(Object.keys(route.sources).sort(),external),'external_index');
  for(const group of ['sources','wda','fieldSites'])for(const [id,row] of Object.entries(route[group])){
    if(group==='sources')check(row.preflight===true&&typeof row.gate==='string'&&typeof row.target==='string','preflight_failed');
    if(group==='wda')check(wda.has(id)&&row.fieldStarts===(routed?row.validStarts:0)
      &&row.functionalExemption===(!routed&&['greenwood_pub','monastery','merchant_campsite'].includes(id.split(':')[1])),'wda_fields');
    if(group==='fieldSites')check((graves.has(id)||id===farm)&&row.functionalExemption===(id===farm),'farm_policy');
    const deny=routed&&id!==farm;
    check(count(row.validStarts)&&row.suppressedStarts===(deny?row.validStarts:0),'suppression_count');
    check(row.lastStartChunks.length===Math.min(16,row.validStarts)&&row.startStates?.length===row.lastStartChunks.length,'missing_probes');
    for(const [i,pos] of row.lastStartChunks.entries()){
      check(Array.isArray(pos)&&pos.length===2&&pos.every(int),'bad_position');
      const k=key(...pos),state=row.startStates[i];
      check(state==='UNLOADED'||state===(deny?'ABSENT':'PRESENT'),'start_mismatch');
      const c=chunks.get(k);
      if(!c||state==='UNLOADED')continue;
      check(c.starts.includes(id)===(state==='PRESENT'),'start_evidence_conflict');
      if(!observed.has(k))observed.set(k,new Set());
      observed.get(k).add(id);
    }
  }
  return {chunks,slots,observed,q,unwitnessed,load:r.ledgerLoadId};
}
function verifyPlan(run,layout){
  const q=run.q;
  check(layout.schema===1&&layout.pair===q.pair&&layout.settlements===q.settlements?.version,'wrong_layout_file');
  const window=layout.windows.find(w=>w.centerX===q.centerX&&w.centerZ===q.centerZ);
  check(window,'outside_layout');
  const seen=new Map();
  for(const s of window.slots){
    const k=key(Math.floor(s.x/16),Math.floor(s.z/16));
    if(!seen.has(k))seen.set(k,[]);
    seen.get(k).push(s);
  }
  for(const [k,c] of run.chunks){
    const actual=c.slots.map(({id,x,z,door,spaced,alternates,wildTicket,pads})=>({id,x,z,door,spaced,alternates,
      ...(q.settlements?{wildTicket}:{}),...(pads?{pads}:{})}));
    check(equal(actual,seen.get(k)||[]),'offline_layout_mismatch');
    if(window.careers)for(const s of c.slots)if(s.door==='CHERRY'&&s.spaced){
      const hits=window.careers.filter(h=>h.id===s.id);
      check(hits.length===1&&hits[0].map===s.predictedMap&&hits[0].job===s.job,'offline_career_mismatch');
    }
  }
}
function locate(report,layout){
  const run=inspect(report,'routed');
  if(layout)verifyPlan(run,layout);
  const doors=[];
  for(const s of run.slots.values())if(s.matches)doors.push({
    portal:s.id,door:s.door,position:[s.placedX,s.placedY,s.placedZ],phase:s.phase,
    forecast:{tier:s.predictedTier,map:s.predictedMap,job:s.job},
    newChunkThisSession:run.chunks.get(key(Math.floor(s.x/16),Math.floor(s.z/16))).fresh
  });
  return {doors,runtimeAcceptancePassed:false};
}
function compare(control,routed,reloaded,layout){
  const a=inspect(control,'control'),b=inspect(routed,'routed'),again=reloaded&&inspect(reloaded,'routed');
  const runs=again?[a,b,again]:[a,b];
  check(runs.every(r=>r.q.startEvidence===a.q.startEvidence&&r.q.settlements?.version===a.q.settlements?.version&&r.q.settlements?.padRadius===a.q.settlements?.padRadius
    &&r.q.settlements?.wildRadius===a.q.settlements?.wildRadius
    &&r.q.settlements?.infillLimit===a.q.settlements?.infillLimit
    &&r.q.settlements?.infillChecks===a.q.settlements?.infillChecks),'different_layout_version');
  if(layout)for(const run of runs)verifyPlan(run,layout);
  for(const k of ['session','load'])check(new Set(runs.map(r=>k==='load'?r.load:r.q.session)).size===runs.length,'same_session');
  for(const k of ['pair','seedGroup','centerX','centerZ'])check(runs.every(r=>r.q[k]===a.q[k]),'different_pair_or_center');
  for(const id of external)for(const k of ['gate','target'])
    check([routed,...(again?[reloaded]:[])].every(r=>r.towerRouting.sources[id][k]===control.towerRouting.sources[id][k]),'external_mapping_drift');
  const paired={},doors={},reasons={},jobs={},missing=[],legacy=[];
  const vanilla={shared:{},onlyControl:{},onlyRouted:{}},otherOrigins=new Set();
  let fresh=0,villages=0,careerPieces=0,common=0,placed=0,moved=0,verified=0,proposed=0,unresolved=0;
  for(const [k,l] of a.chunks){
    const c=b.chunks.get(k);
    if(!c)continue;
    common++;
    check(equal(l.slots.map(proposal),c.slots.map(proposal)),'changed_draw');
    if(!c.fresh||!l.fresh||c.startsThisSession===false||l.startsThisSession===false){
      if(c.starts.some(x=>ids.includes(x)&&x!==farm)||c.careerPieces)legacy.push(k);
      continue;
    }
    fresh++;
    const after=again?.chunks.get(k);
    if(after){
      check(!after.fresh,'regenerated_on_reload');
      check(equal(c.slots.map(proposal),after.slots.map(proposal)),'changed_after_reload');
      check(equal([...c.starts].sort(),[...after.starts].sort())&&c.careerPieces===after.careerPieces,'starts_changed_after_reload');
      for(const s of c.slots)if(s.attempted){
        const p=again.slots.get(s.id);
        check(p?.attempted&&!!p.matches===!!s.matches,'changed_attempt_after_reload');
      }
    }
    for(const id of new Set([...l.starts,...c.starts])){
      if(id.startsWith('minecraft:')){
        const group=!l.starts.includes(id)?vanilla.onlyRouted:!c.starts.includes(id)?vanilla.onlyControl:vanilla.shared;
        increment(group,id);
      }else if(!ids.includes(id))otherOrigins.add(id);
    }
    if(l.starts.some(x=>x.startsWith('minecraft:village_')&&c.starts.includes(x))){
      villages++;careerPieces+=l.careerPieces;
    }
    for(const id of a.observed.get(k)||[])if(b.observed.get(k)?.has(id))increment(paired,id);
    for(const s of c.slots){
      proposed++;
      increment(reasons,s.decision);
      if(!s.attempted||s.decision==='UNOBSERVED'&&!s.matches)unresolved++;
      if(!s.matches)continue;
      placed++;increment(doors,s.door);
      if(s.job)increment(jobs,s.job);
      if(s.placedX!==s.x||s.placedZ!==s.z)moved++;
      if(again){
        const p=again.slots.get(s.id);
        if(!again.chunks.has(k))continue;
        check(p?.matches&&equal(proposal(s),proposal(p))&&p.placedX===s.placedX&&p.placedY===s.placedY&&p.placedZ===s.placedZ,
          'lost_or_replaced_entry');
        verified++;
      }
    }
  }
  if(!fresh)missing.push('shared_new_chunks');
  const unwitnessed={control:a.unwitnessed,routed:b.unwitnessed};
  if(a.unwitnessed.length||b.unwitnessed.length)missing.push('unwitnessed_structure_pass');
  for(const [label,test] of Object.entries({
    farm:id=>id===farm,memorial:id=>graves.has(id),external:id=>external.includes(id),wda:id=>wda.has(id),
    camp:id=>id==='dungeons_arise:merchant_campsite',pub:id=>id==='dungeons_arise:greenwood_pub',monastery:id=>id==='dungeons_arise:monastery'
  }))if(!Object.keys(paired).some(test))missing.push(label);
  if(!careerPieces||!b.q.careerFiltered)missing.push('career_piece_comparison');
  if(!placed)missing.push('natural_entrance');
  if(!doors.CHERRY)missing.push('cherry_assignment');
  if(!verified||verified!==placed)missing.push('reload');
  if(unresolved)missing.push('pending_or_unobserved');
  if(Object.keys(vanilla.onlyControl).length||Object.keys(vanilla.onlyRouted).length)missing.push('review_vanilla_differences');
  return {schema:1,comparedOfflineLayout:!!layout,common,fresh,paired,legacy,unwitnessed,vanilla,otherOrigins:[...otherOrigins].sort(),villages,careerPieces,
    offers:[a.q.careerOffers,b.q.careerOffers],filtered:b.q.careerFiltered,
    proposed,placed,moved,doors,jobs,reasons,verifiedAfterReload:verified,unresolved,missing,
    runtimeAcceptancePassed:false};
}
module.exports={census,extended,compare,locate,inspect};
if(require.main===module){
  const files=process.argv.slice(2);
  let layout;
  if(files[0]==='--layout'){
    files.shift();layout=JSON.parse(fs.readFileSync(files.shift(),'utf8'));
    check(layout?.schema===1,'layout_required');
  }
  if(files.length===2&&files[0]==='locate'){
    const result=locate(parse(fs.readFileSync(files[1],'utf8')),layout);
    console.log(JSON.stringify(result,null,2));
    if(!result.doors.length)process.exitCode=2;
    return;
  }
  if(files.length<2||files.length>3)throw Error('routing-pair.cjs [--layout layout.json] <control.json> <routed.json> [reloaded.json]');
  const [control,routed,again]=files.map(f=>parse(fs.readFileSync(f,'utf8')));
  const result=compare(control,routed,again,layout);
  console.log(JSON.stringify(result,null,2));
  if(result.missing.length)process.exitCode=2;
}
