'use strict';
// Compare a terminal build measurement and one scoped audit. Does not load a save or grant acceptance.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const {checkAccess}=require('./loot-budget/automation/access.cjs');
const templates = new Map(fs.readFileSync(path.join(__dirname, 'bridge/src/main/resources/field-v1.tsv'), 'utf8')
  .trim().split(/\r?\n/).map(row => {
    const [id, , , , , , , tier, cost] = row.split('\t');
    return [id, { tier:+tier, cost:+cost }];
  }));
const fauna = new Set(['grave_mike_and_rory', 'grave_nino_4416', 'grave_the_gentleman_frog']);
const companions=new Set(['grave_mike_and_rory','grave_the_gentleman_frog']);
const animalAllowed=(id,tier,funded)=>tier===1||!fauna.has(id)||(funded===true&&tier>=3&&companions.has(id));
const rates = new Map(fs.readFileSync(path.join(__dirname,'bridge/src/main/resources/b4/field-stock-v1.tsv'),'utf8')
  .trim().split(/\r?\n/).map(line=>{
    const [id,terrain,total,growth,apex,artifact,gear,loose,potential,books,secondary]=line.split('\t');
    return [id,{terrain:+terrain,total:+total,growth:+growth,apex:+apex,artifact:+artifact,
      gear:+gear,loose:+loose,potential:+potential,books:+books,secondary:+secondary}];
  }));
const rules=require('./bridge/src/main/resources/b4/settlement-v1.json');
const careerRoot='immersiveengineering:chests/engineers_house';
function fieldFixed(ledger){
  if(!Object.hasOwn(ledger,'field'))return 0;
  const s=ledger.field,tier=ledger.tier,t=tier-1;
  assert.ok(count(tier)>=1&&tier<=5 && typeof s.house==='string');
  if(s.house)assert.ok(tier===1 && templates.get(s.house)?.tier===0 &&
    ['dungeons_arise:small_prairie_house','dungeons_arise:merchant_campsite','dungeons_arise:monastery'].includes(ledger.target));
  assert.equal(s.crates,s.house?2:0);
  assert.equal(s.house36,s.house?108:0);
  assert.ok(count(s.opened)<=s.crates && s.crates<=count(ledger.signedSites));
  assert.ok(Array.isArray(s.graves)&&s.graves.length<=3&&new Set(s.graves).size===s.graves.length);
  assert.ok(s.graves.every(id=>rates.has(id)&&templates.get(id).tier<=tier&&animalAllowed(id,tier,true)));
  const pair=s.graves.includes('grave_tem_187');
  assert.equal(s.wholePlot,pair||s.graves.some(id=>companions.has(id))?1:undefined);
  assert.deepEqual([s.scrapPieces,s.pairApex,s.pairGrowth],pair?[2,1,1]:[undefined,undefined,undefined]);
  const sum=fn=>s.graves.reduce((n,id)=>n+fn(id),0);
  assert.equal(s.credits,sum(id=>templates.get(id).cost));
  assert.ok(s.credits<=[1,2,4,6,8][t]);
  for(const [group,caps] of Object.entries(rules.pieces)){
    const paid=sum(id=>rates.get(id)[group])+(pair?(group==='growth'?1:group==='apex'?-1:0):0);
    assert.ok(paid<=caps[t]);
    if(pair)assert.ok(count(ledger[group])>=paid&&ledger[group]<=caps[t]);
  }
  assert.ok(sum(id=>rates.get(id).loose)<=rules.looseDiamondUnits[t]);
  assert.ok(sum(id=>rates.get(id).potential)<=rules.diamondWithSalvage[t]);
  assert.equal(s.terrain36,sum(id=>rates.get(id).terrain));
  assert.equal(count(s.fixed36)+s.terrain36,sum(id=>rates.get(id).total));
  const base=s.house36+s.fixed36+s.terrain36;
  assert.equal(s.total36,base+count(s.crate36));
  assert.ok((base-s.house36)*4<=3*(count(ledger.cap36)-count(ledger.structure36??0)-count(ledger.supply36)-s.house36));
  if(!ledger.truncated){
    const crates=ledger.used.filter(row=>row.table===careerRoot);
    assert.equal(crates.length,s.opened);
    assert.equal(crates.reduce((n,row)=>n+count(row.goods36)+36*count(row.gemPoints),0),s.crate36);
  }
  return base;
}
function budget(f,ledger,tier,target,summary){
  assert.ok(Array.isArray(f.unfunded) && Array.isArray(f.exhausted));
  for(const list of [f.unfunded,f.exhausted]){
    assert.equal(list.length,new Set(list).size);
    assert.ok(list.every(id=>rates.has(id)&&!f.placed.includes(id)));
  }
  assert.ok(f.unfunded.every(id=>!f.planned.includes(id)) && f.exhausted.every(id=>f.planned.includes(id)));
  if(!f.house && !f.placed.length && !ledger?.field)return;
  assert.ok(ledger?.status==='registered' && ledger.tier===tier && ledger.target===target);
  const s=ledger.field;
  assert.equal(s?.house,f.house??'');
  assert.deepEqual(s.graves,f.placed);
  const fixed=fieldFixed(ledger);
  if(!ledger.truncated){
    checkAccess(ledger);
    assert.equal(ledger.used.reduce((n,row)=>n+count(row.goods36),0)+fixed,ledger.goods36);
    assert.equal(ledger.used.reduce((n,row)=>n+count(row.gemPoints),0),ledger.gemDebits);
  }else summary.pending.push('箱位明细截断，待独立核对职业房木箱');
  assert.equal(count(ledger.cap36),count(ledger.goods36)+36*count(ledger.gemDebits)
    +count(ledger.structure36??0)+count(ledger.supply36)+count(ledger.remaining36));
  assert.ok(s.total36<=ledger.goods36+36*ledger.gemDebits);
  summary.field36=s.total36;
  summary.opened=s.opened;
  if(s.opened<s.crates)summary.pending.push('尚有职业房木箱未开');
  if(ledger.pendingSites)summary.pending.push('有未完成结算的箱位');
}
function coverage(b,summary){
  assert.ok(Array.isArray(b.fieldWings)&&count(b.fieldProbes)<=4096);
  let available=0,wings=0;
  const feet=[];
  for(const w of b.fieldWings){
    available+=count(w.available);
    assert.ok(Array.isArray(w.placed)&&w.placed.length<=w.available && w.available<=24);
    if(w.placed.length)wings++;
    for(const xyz of w.placed){
      assert.ok(Array.isArray(xyz)&&xyz.length===3&&xyz.every(Number.isSafeInteger));
      assert.ok(feet.every(q=>xyz.reduce((s,x,i)=>s+(x-q[i])**2,0)>=9));
      feet.push(xyz);
    }
  }
  assert.ok(available<=b.fieldProbes);
  if(b.fieldClear!==undefined||b.fieldPassages!==undefined||b.pubReserve!==undefined||b.pubYardSites!==undefined){
    const clear=count(b.fieldClear),passages=count(b.fieldPassages);
    assert.ok(available<=clear&&clear+passages<=b.fieldProbes,'通行格不能计为驻军候选');
    summary.fieldCells={clear,passages,blocked:b.fieldProbes-clear-passages,spaced:available};
    if(b.pubReserve!==undefined||b.pubYardSites!==undefined){
      assert.equal(summary.name,'greenwood_pub');
      const yard=count(b.pubYardSites);
      assert.ok(b.pubReserve==='ROOMS'&&yard===0||b.pubReserve==='YARD'&&yard<=available);
      Object.assign(summary.fieldCells,{reserve:b.pubReserve,yard});
    }
  }
  assert.equal(available,b.positions);
  assert.equal(feet.length,b.placedMembers);
  summary.wings=wings;
  summary.levels=new Set(feet.map(p=>p[1])).size;
  summary.missingPositions=Math.max(0,summary.target-summary.retained-b.positions);
  summary.failedPlacement=b.unplacedMembers;
  // Filtered residents seed a search. They do not each own an authored deployment zone.
  const dense=b.garrisonEdition===2;
  if(dense||summary.fieldCells&&['merchant_campsite','monastery','greenwood_pub'].includes(summary.name)){
    const wanted=Math.max(0,summary.target-summary.retained);
    assert.ok(b.plannedMembers<=wanted,'计划超出扣除原怪后的全图名额');
    const allocation=summary.allocation={
      wanted,searchGroups:b.fieldWings.length,usedGroups:wings,
      noSpace:summary.missingPositions,notPlanned:Math.min(wanted,available)-b.plannedMembers,
      failed:b.unplacedMembers,missing:wanted-b.placedMembers
    };
    assert.equal(allocation.noSpace+allocation.notPlanned+allocation.failed,allocation.missing);
    if(!dense)return;
    // Count placements, never current sightings. Retained entities have no
    // assigned wing and must not be inferred from missing actor IDs.
    const floors=new Map();
    for(const [,y] of feet)floors.set(y,1+(floors.get(y)??0));
    summary.deployment={
      byY:[...floors.entries()].sort((a,b)=>a[0]-b[0]),
      perWing:b.fieldWings.map(w=>w.placed.length),
      mechanics:b.placedMechanicPoints,refunded:b.refundedPoints
    };
    const reference={infested_temple:[12,12],plague_asylum:[7,2],ceryneian_hind:[3,1],
      shiraz_palace:[10,4],thornborn_towers:[6,3],keep_kayra:[12,10]}[summary.name];
    // Optional branches and live obstructions can legitimately reduce this.
    if(reference&&(wings<reference[0]||floors.size<reference[1]))
      summary.pending.push('分区或标高覆盖低于原件样本，核对本次拼图');
  }
  if(wings<b.fieldWings.length)summary.pending.push('部分驻军区没有实际落位');
}
function watches(pop,b,summary){
  if(pop&&'playerFooting' in pop){
    assert.ok(Array.isArray(pop.playerFooting),'missing player footing');
    const players=new Set();
    for(const row of pop.playerFooting){
      assert.ok(Number.isSafeInteger(row.entityId)&&!players.has(row.entityId)&&typeof row.onGround==='boolean'
        &&[row.x,row.y,row.z].every(Number.isFinite)
        &&[row.support,row.feet,row.head].every(x=>typeof x==='string'&&x)
        &&['UNAVAILABLE','FULL','MIXED','AIR'].includes(row.body),'invalid player footing');
      players.add(row.entityId);
    }
    summary.playerFooting=pop.playerFooting;
  }
  if(pop&&'chillingImpact' in pop){
    const hit=pop.chillingImpact;
    assert.ok(hit&&['entityMoves','playerMoves','playerSyncs'].every(k=>Number.isSafeInteger(hit[k])&&hit[k]>=0)
      &&hit.playerMoves<=hit.entityMoves&&hit.playerMoves===hit.playerSyncs,'unpaired chilling impact stops');
    const s=hit.lastPlayer;
    assert.equal(Boolean(s),hit.playerMoves>0,'missing chilling impact sample');
    if(s){
      assert.ok(Number.isSafeInteger(s.tick)&&s.tick>=0&&[s.x,s.y,s.z,s.minY,s.maxY].every(Number.isFinite)
        &&s.maxY>s.minY&&[s.support,s.feet,s.head,s.attacker,s.attackerType].every(x=>typeof x==='string'&&x)
        &&typeof s.samePocket==='boolean'&&typeof s.onGround==='boolean','invalid chilling impact sample');
    }
    if('playerFooting' in pop || 'windowId' in hit)
      assert.ok(typeof hit.windowId==='string'&&hit.windowId.length&&(!s||Number.isSafeInteger(s.victimId)),
        'unidentified impact sample');
    summary.chillingImpact=hit;
  }
  if(pop&&'fieldPaths' in pop){
    const v=pop.fieldPaths;
    assert.ok(v&&Array.isArray(pop.fieldWatch),'missing path population');
    for(const key of ['offered','pending','stale','limited','blocked','started','rejected','overflow'])
      assert.ok(Number.isSafeInteger(v[key])&&v[key]>=0,'invalid field paths '+key);
    const congested='congested' in v?v.congested:0;
    assert.ok(Number.isSafeInteger(congested)&&congested>=0,'invalid field paths congested');
    assert.ok(v.pending<=128&&v.offered===v.pending+v.stale+v.limited+v.blocked+v.started+v.rejected+congested,
      'field path balance');
    if('stops' in v){
      assert.ok(v.stops&&typeof v.stops==='object'&&!Array.isArray(v.stops),'invalid path stops');
      let total=0;
      for(const [reason,count] of Object.entries(v.stops)){
        assert.ok(['RANGE','START','TARGET','BLOCKED'].includes(reason)&&Number.isSafeInteger(count)&&count>0,'invalid path stop');
        total+=count;
      }
      assert.equal(total,v.blocked,'field path stop balance');
    }
    summary.paths={...v};
  }
  if(pop&&'fieldSight' in pop){
    const v=pop.fieldSight;
    assert.ok(v&&Array.isArray(pop.fieldWatch),'missing field watch');
    for(const key of ['queued','repeated','cached','overflow','outstanding','invalid','unloaded','blocked','visible','peak'])
      assert.ok(Number.isSafeInteger(v[key])&&v[key]>=0,'invalid field sight '+key);
    assert.ok(v.outstanding<=512&&v.peak<=4&&v.peak<=v.blocked+v.visible
      &&(v.peak>0)===(v.blocked+v.visible>0),'sight limits');
    assert.equal(v.queued,v.outstanding+v.invalid+v.unloaded+v.blocked+v.visible,'sight accounting');
    if(v.cached)assert.ok(v.blocked>0,'sight cache without a blocked pair');
    summary.sight=v;
  }
  if(!pop?.fieldWatch)return;
  assert.ok(pop.available===true&&pop.loadedOnly===true&&Array.isArray(pop.fieldWatch));
  const slots=new Map(),ids=new Set(),signals={WAIT:0,NEAR:0,VISIBLE:0,HIT:0};
  for(const wing of b.fieldWings)for(const [,y] of wing.placed)slots.set(y,(slots.get(y)||0)+1);
  for(const row of pop.fieldWatch){
    assert.ok(typeof row.unit==='string'&&row.unit.length>0&&!ids.has(row.unit));
    ids.add(row.unit);
    assert.ok(Number.isSafeInteger(row.currentY)&&slots.get(row.startY)>0);
    slots.set(row.startY,slots.get(row.startY)-1);
    assert.ok(Object.hasOwn(signals,row.signal));
    assert.equal(row.waiting,row.signal==='WAIT');
    assert.equal(row.noAI,row.waiting);
    if('pursuit' in row){
      const t=row.pursuit;
      assert.ok(t&&!row.waiting&&Number.isSafeInteger(row.entityId)&&[row.x,row.y,row.z].every(Number.isFinite)
        &&Math.floor(row.y)===row.currentY&&typeof row.onGround==='boolean'
        &&['NO_TARGET','INELIGIBLE','RANGE','COOLDOWN','IDLE','VANILLA','IDLE_REQUEST','STUCK_REQUEST','FOLLOWING','RELEASED'].includes(t.decision)
        &&['IDLE','VANILLA','ASSISTED'].includes(t.navigation)
        &&[t.sampleTick,t.offers,t.starts].every(x=>Number.isSafeInteger(x)&&x>=0)
        &&t.starts<=t.offers&&(t.navigation!=='ASSISTED'||t.starts>0)
        &&(t.starts>0?Number.isSafeInteger(t.lastStartTick)&&t.lastStartTick>=0:!('lastStartTick' in t))
        &&(t.navigation==='IDLE'||Number.isSafeInteger(t.nodes)&&Number.isSafeInteger(t.index)&&t.index>=0&&t.index<t.nodes),
        'invalid pursuit observation');
      const detailed='stationaryTicks' in t
      if(detailed){
        assert.ok(Number.isSafeInteger(t.stationaryTicks)&&t.stationaryTicks>=0&&t.stationaryTicks%10===0,'invalid pursuit stall')
        const planned='lastResultTick' in t&&t.lastResult!=='INVALID'
        for(const key of ['lastStationaryTicks','lastVisited','lastSteps','lastDetour'])
          assert.equal(key in t,planned,'incomplete pursuit search')
        if(planned){
          const {lastStationaryTicks:stall,lastVisited:visits,lastSteps:steps,lastDetour:detour}=t
          assert.ok([stall,visits,steps].every(n=>Number.isSafeInteger(n)&&n>=0)
            &&stall>=10&&stall%10===0&&visits<=192&&steps<=36&&steps<=visits
            &&typeof detour==='boolean'&&(!detour||stall>=40&&steps>0)
            &&(steps>0)===['STARTED','REJECTED','CONGESTED'].includes(t.lastResult)
            &&(visits>0)===['STARTED','REJECTED','CONGESTED','BLOCKED','LIMITED'].includes(t.lastResult),
            'invalid pursuit search')
        }
      }
      if('lastResultTick' in t){
        assert.ok(t.offers>0&&Number.isSafeInteger(t.lastResultTick)&&t.lastResultTick>=0
          &&['INVALID','LIMITED','RANGE','START','TARGET','BLOCKED','STARTED','REJECTED','CONGESTED'].includes(t.lastResult),
          'invalid pursuit result');
        if(t.lastResult!=='INVALID'){
          assert.ok([t.lastHeightGap,t.lastHorizontalSquared].every(n=>Number.isSafeInteger(n)&&n>=0),
            'missing normalized distance');
          const inRange=t.lastHeightGap>=2&&t.lastHeightGap<=10&&t.lastHorizontalSquared<=784;
          assert.equal(inRange,t.lastResult!=='RANGE','inconsistent pursuit range');
        }
      }
      const totals=summary.navigation??={IDLE:0,VANILLA:0,ASSISTED:0};
      totals[t.navigation]++;
    }
    signals[row.signal]++;
  }
  summary.signals=signals;
  summary.unobserved=b.placedMembers-ids.size;
}
const groups = [
  // Maps, tier, total points, ranks (melee, ranged, mobile, elite, boss), boss cost
  [['merchant_campsite'], 2, 10, [10,0,0,0,0], 0],
  [['merchant_campsite'], 5, 46, [5,3,1,2,1], 10],
  [['monastery','greenwood_pub'], 2, 12, [12,0,0,0,0], 0],
  [['monastery','greenwood_pub'], 3, 34, [10,5,3,0,0], 0],
  [['infested_temple','plague_asylum','ceryneian_hind'], 4, 72, [17,7,5,3,0], 0],
  [['shiraz_palace','thornborn_towers'], 3, 60, [22,9,5,0,0], 0],
  [['shiraz_palace','thornborn_towers'], 5, 144, [30,15,8,6,1], 12]
];
const giant=['shiraz_palace','thornborn_towers','keep_kayra'];
const upgraded=[
  [['infested_temple','ceryneian_hind'],4,82,[23,8,6,3,0],0,16],
  [['plague_asylum'],4,78,[19,8,6,3,0],0,16],
  [giant,3,70,[28,10,6,0,0],0,10],
  [['keep_kayra'],4,110,[31,14,7,4,0],0,18],
  [giant,5,160,[38,18,9,6,1],12,26]
];
function denseProfile(name,tier,b,selection){
  const edition=selection.garrisonEdition;
  assert.equal(b?.garrisonEdition,edition,'驻军版本与选图不符');
  if(edition===undefined)return null;
  assert.equal(edition,2,'未知驻军版本');
  const profile=upgraded.find(([names,t])=>names.includes(name)&&t===tier);
  assert.ok(profile,'地图或等级没有此驻军版本');
  return profile;
}
function verifyBudget(profile,b,tier,summary){
  const [, , points, caps, boss]=profile;
  assert.equal(b.battlePoints,points);
  assert.equal(b.reinforcementWaves,Math.max(0,tier-3));
  assert.equal(b.reservedPoints,3*b.reinforcementWaves);
  assert.equal(b.budget,points-b.reservedPoints);
  assert.equal(b.retainedCost,1);
  assert.equal(b.deducted,Math.min(b.budget,count(b.retainedHostiles)));
  const roles=['melee','ranged','mobile','elite','boss'];
  for(const prefix of ['planned','placed']){
    const rows=b[prefix+'Roles'];
    assert.ok(Object.keys(rows).every(k=>roles.includes(k)));
    let used=b.deducted+count(b[prefix+'MechanicPoints']), members=0;
    for(const [i,key] of roles.entries()){
      const n=count(rows[key]??0);
      assert.ok(n<=caps[i] && n<=(b.plannedRoles[key]??0));
      used+=n*[1,2,2,4,boss][i];
      members+=n;
    }
    assert.equal(members,b[prefix+'Members']);
    assert.equal(used,prefix==='planned'?b.plannedPoints:b.usedPoints);
    assert.ok(used<=b.budget);
  }
  assert.equal(b.refundedPoints,b.plannedPoints-b.usedPoints);
  assert.equal(b.unplacedMembers,b.plannedMembers-b.placedMembers);
  assert.ok(b.plannedMembers<=count(b.positions));
  summary.target=caps.reduce((a,b)=>a+b,0);
  summary.retained=b.retainedHostiles;
  summary.placed=b.placedMembers;
  if(profile[5]!==undefined){
    assert.ok(b.plannedMechanicPoints<=profile[5]&&b.placedMechanicPoints<=b.plannedMechanicPoints);
    assert.ok(b.plannedMembers<=Math.max(0,summary.target-summary.retained));
    assert.ok(count(b.refundedPoints)<=b.budget);
  }
}
function count(n) {
  assert.ok(Number.isSafeInteger(n) && n >= 0, '缺失或无效计数');
  return n;
}
function parse(raw) {
  return JSON.parse(raw, (key, value, ctx) => {
    if (key !== 'seed') return value;
    if (typeof value === 'number' && ctx?.source) return ctx.source;
    assert.ok(Number.isSafeInteger(value), '大种子需要支持 JSON.parse 源值的 Node');
    return String(value);
  });
}
function check(r, a, {annexOnly=false}={}) {
  assert.ok(r.reportSchema===1 && r.runtimeAcceptancePassed===false && r.state==='READY' && r.portalPhaseAtFinish==='READY');
  assert.ok(a.reportSchema===2 && a.source==='current_server_memory' && a.runtimeAcceptancePassed===false);
  assert.ok(a.scope && a.portalCount===1 && a.portals.length===1);
  const p = a.portals[0], tier = count(p.effectiveTier);
  assert.ok(tier>=1 && tier<=5 && p.id===a.scope && p.id===r.portal && p.phase==='READY');
  assert.equal(r.seed,p.seedExact);
  assert.equal(p.destination.dimension,'dimdoors:dungeon_pockets');
  assert.equal(p.structure,r.structure);
  assert.equal(p.selection.target,r.structure);
  assert.ok(r.structure.startsWith('dungeons_arise:'));
  const name=r.structure.split(':')[1], f=r.field, pending=[];
  const summary = { portal:p.id, name, tier, pending, runtimeAcceptancePassed:false };
  if (name!=='plague_asylum'||annexOnly) {
    assert.equal(f?.edition,'grass_v1');
    if(f.survey)summary.survey=require('./field-survey.cjs').inspectSurvey(r,tier);
    assert.ok(count(f.ground)>0 && count(f.usable)<=f.ground);
    assert.equal(f.chancePerTenThousand,Math.min(9000,Math.floor(10000*f.usable/f.ground)));
    if (p.doorType==='CHERRY') {
      assert.ok(tier===1 && ['small_prairie_house','merchant_campsite','monastery'].includes(name));
      assert.ok(f.residentAdded===true && templates.get(f.house)?.tier===0 && f.house.split('_')[1]===f.job);
      summary.house=f.house;
    } else assert.ok(f.house===undefined && f.job===undefined && f.residentAdded===undefined);
    assert.ok(Array.isArray(f.planned) && Array.isArray(f.placed));
    assert.ok(f.planned.length<=3 && (f.planned.length===0 || f.chancePerTenThousand>0));
    for (const ids of [f.planned,f.placed]) assert.equal(ids.length,new Set(ids).size);
    let price=0;
    for(const id of f.planned) {
      const site=templates.get(id);
      assert.ok(site && site.tier>0 && site.tier<=tier && animalAllowed(id,tier,f.budgeted));
      price+=site.cost;
    }
    assert.ok(price<=[0,1,2,4,6,8][tier]);
    assert.deepEqual(f.placed,f.planned.filter(id=>f.placed.includes(id)));
    if(f.budgeted!==undefined){
      assert.equal(typeof f.budgeted,'boolean');
      summary.budgeted=f.budgeted;
    }
    if(f.budgeted)budget(f,a.buildingLoot,tier,r.structure,summary);
    else if(a.buildingLoot?.field)assert.fail('附属预算标记与账本不一致');
    if(f.placed.length+(f.exhausted?.length??0)!==f.planned.length)pending.push('计划墓地有未落地项，查占位日志');
    summary.chance=f.chancePerTenThousand/10000;
    summary.graves=f.placed;
  }
  if(annexOnly)return summary;
  const upgrade=denseProfile(name,tier,r.encounterBudget,p.selection);
  const profile=upgrade??groups.find(([names,t])=>names.includes(name)&&t===tier);
  if(profile){
    const b=r.encounterBudget;
    verifyBudget(profile,b,tier,summary);
    if(upgrade){
      assert.equal(b.siteSource,'grass_v1');
      summary.garrisonEdition=2;
    }
    if(f?.budgeted!==undefined || b.fieldWings!==undefined)assert.equal(b.siteSource,'grass_v1');
    if(b.siteSource==='grass_v1'){
      coverage(b,summary);
      watches(a.pocketPopulation,b,summary);
    }
    assert.ok(summary.placed<=Math.max(0,summary.target-summary.retained));
    if (summary.placed+summary.retained!==summary.target) pending.push('实际人数偏离目标，核对原怪和安全站位');
    if (profile[4] && (b.bossStatus!=='placed'||b.placedRoles.boss!==1)) pending.push('首领未确认落位');
  } else assert.ok(summary.house, '仅适用于本批 18 扇验收门');
  return summary;
}
// Match actual observed units. Queue totals are session-local, not a substitute for the same UUID.
function transitions(before,after){
  if('gameTime' in before||'gameTime' in after)assert.ok(Number.isSafeInteger(before.gameTime)
    &&Number.isSafeInteger(after.gameTime)&&after.gameTime>=before.gameTime,'驻军快照时间倒退');
  const destination=before.portals[0].destination;
  assert.ok(Number.isSafeInteger(destination.nativePocketId)&&destination.nativePocketId>=0);
  assert.equal(after.portals[0].destination.nativePocketId,destination.nativePocketId);
  const bySignal={VISIBLE:0,NEAR:0,HIT:0};
  const previous=new Map((before.pocketPopulation?.fieldWatch??[]).map(r=>[r.unit,r]));
  // Observed displacement can also come from ordinary AI, falls or knockback.
  const elevation={up:0,down:0,withinOne:0,waiting:0};
  const walking={comparable:0,samePlayer:0,activeAssists:0,newStarts:0};
  const sameLoad=Boolean(before.ledgerLoadId)&&before.ledgerLoadId===after.ledgerLoadId;
  let compared=0,awakened=0;
  for(const now of after.pocketPopulation?.fieldWatch??[]){
    const prior=previous.get(now.unit);
    if(!prior)continue;
    assert.equal(now.startY,prior.startY);
    if(!prior.waiting)assert.equal(now.signal,prior.signal);
    compared++;
    if(prior.waiting&&!now.waiting){awakened++;bySignal[now.signal]++;}
    if(sameLoad&&prior.pursuit&&now.pursuit&&Number.isInteger(now.entityId)&&prior.entityId===now.entityId){
      const a=prior.pursuit,b=now.pursuit;
      assert.ok(a.sampleTick<=b.sampleTick&&a.starts<=b.starts&&a.offers<=b.offers,'pursuit counters reversed');
      walking.comparable++;
      if(now.targetHere&&prior.targetHere&&Number.isInteger(now.targetId)&&now.targetId===prior.targetId)walking.samePlayer++;
      if(b.navigation==='ASSISTED')walking.activeAssists++;
      // A still-visible decision is not proof of a new search. Pair the result
      // with the same loaded unit, not with its possibly different current target.
      if(Number.isSafeInteger(before.gameTime)&&Number.isSafeInteger(after.gameTime)
          &&b.lastResultTick>before.gameTime&&b.lastResultTick<=after.gameTime
          &&Number.isSafeInteger(b.lastVisited)&&b.lastVisited>0){
        const observed=walking.latestSearches??={units:0,visits:0,detours:0,detoursStarted:0}
        observed.units++
        observed.visits+=b.lastVisited
        if(b.lastDetour){
          observed.detours++
          if(b.lastResult==='STARTED'&&b.lastStartTick===b.lastResultTick&&b.starts>a.starts)observed.detoursStarted++
        }
      }
      walking.newStarts+=b.starts-a.starts;
    }
    const dy=now.currentY-prior.currentY;
    elevation[now.waiting?'waiting':dy>=2?'up':dy<=-2?'down':'withinOne']++;
  }
  const result={compared,awakened,bySignal,elevation,...(walking.comparable?{walking}:{})};
  // Counters can be lost on reload or eviction. A historical hit in the same
  // pocket is not evidence of a new one in the requested observation window.
  const previousHit=before.pocketPopulation?.chillingImpact;
  const hit=after.pocketPopulation?.chillingImpact;
  if(sameLoad&&hit&&Number.isSafeInteger(before.gameTime)&&Number.isSafeInteger(after.gameTime)){
    const delta=hit.playerMoves-(previousHit?.playerMoves??0);
    const sample=hit.lastPlayer;
    const uninterrupted=!previousHit||previousHit.windowId===hit.windowId;
    if(uninterrupted&&delta>0&&sample&&sample.tick>before.gameTime&&sample.tick<=after.gameTime){
      result.impactWindow={newPlayerStops:delta,samePocket:sample.samePocket,onGround:sample.onGround,
        support:sample.support,feet:sample.feet,head:sample.head,y:sample.y};
      if(Number.isSafeInteger(sample.victimId)){
        const find=r=>r.pocketPopulation?.playerFooting?.find(v=>v.entityId===sample.victimId);
        const start=find(before),end=find(after);
        // Only describe the most recent victim. The delta covers the entire instance.
        const evidence={bothSamples:Boolean(start&&end),elapsedTicks:after.gameTime-sample.tick};
        if(end){
          evidence.body=end.body;
          evidence.deltaY=end.y-sample.y;
          evidence.sameColumn=Math.floor(end.x)===Math.floor(sample.x)&&Math.floor(end.z)===Math.floor(sample.z);
          evidence.sameSupport=end.support===sample.support&&end.support!=='unloaded';
          evidence.grounded=end.onGround;
          if(start)evidence.startY=start.y;
        }
        result.impactWindow.lastVictim=evidence;
      }
    }
  }
  return result;
}
function wake(build,before,after){
  const left=check(build,before),right=check(build,after);
  assert.equal(left.portal,right.portal);
  assert.equal(left.tier,right.tier);
  return {...right,...transitions(before,after)};
}
function compareWake(build,before,after){
  const result=wake(build,before,after);
  assert.ok(result.signals&&result.compared>0,'两份快照需要有共同加载的驻军');
  return result;
}
function repeat(build,before,after){
  const right=wake(build,before,after);
  const a=before.buildingLoot,b=after.buildingLoot;
  assert.ok(build.field?.budgeted&&a?.field&&b?.field,'需要启用分级预算的两份附属账本');
  for(const ledger of [a,b]){
    assert.ok(ledger.truncated===false&&ledger.access,'需要完整箱位明细');
    assert.equal(ledger.field.opened,ledger.field.crates,'先打开两只木箱，再做重载对照');
    assert.ok(ledger.field.crates||ledger.field.graves.length,'没有职业房或已放置的墓地');
    assert.equal(ledger.pendingSites??0,0);
  }
  for(const key of ['field','mode','signedSites','usedSites','used','access','cap36','goods36','supply36',
      'structure36','gemCap','gemDebits','remaining36','growthFloor'])
    assert.deepEqual(a[key],b[key],'重载后账本发生变化 '+key);
  return {...right,unchangedLedger:true};
}
module.exports={watches,transitions,check,parse,denseProfile,verifyBudget,coverage,fieldFixed,careerRoot,repeat,compareWake};
if(require.main===module){
  const args=process.argv.slice(2),watch=args[0]==='--watch';
  if(watch)args.shift();
  assert.ok(args.length===3||(!watch&&args.length===2),'node field-check.cjs [--watch] wda-build-*.json state-*.json [state-after.json]');
  const inspect=watch?compareWake:args.length===3?repeat:check;
  console.log(JSON.stringify(inspect(...args.map(f=>parse(fs.readFileSync(f,'utf8')))),null,2));
}
