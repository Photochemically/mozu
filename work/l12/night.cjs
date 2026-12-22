'use strict';
// Count hook calls at their OWN positions. A pack can make multiple draws,
// enter another room or leave the cylinder. These are not a conversion funnel.
const assert=require('node:assert/strict');
const steps=['SEARCH','EMPTY_DRAW','DRAW','TYPE_PASS','TYPE_FAIL','MOB_PASS','MOB_FAIL'];
const urban=['CITY_OPEN','STREET','PARK','RAIL','HIGHWAY','CELLAR','BUILDING','ROOF','RUIN'];
const zones=[...urban,'EXCLUDED','OUTSIDE','UNAVAILABLE','BELOW','ABOVE'];
function bucket(){
  return {calls:{},joins:0,eligible:0,active:0,elite:0,departed:0,l12Cancelled:0,otherCancelled:0,
    overridden:0,pending:0,missing:0,exempt:0,byEntity:{},byReason:{}};
}
function add(map,key,n){map[key]=(map[key]||0)+n;}
function validate(d){
  const within=t=>Number.isSafeInteger(t)&&t>=d.start&&t<=d.until&&t<d.start+2400;
  const light=x=>Number.isInteger(x)&&x>=-1&&x<=15;
  const {frames,phases}=d.night;
  assert(Array.isArray(frames)&&frames.length<=120);
  let previous=-Infinity;
  for(const f of frames){
    assert(within(f.tick)&&f.tick>previous&&(f.tick-d.start)%20===0);
    previous=f.tick;
    assert(Number.isInteger(f.clock)&&f.clock>=0&&f.clock<24000&&light(f.blockLight));
    assert(['CLOSE','IN_RANGE','FAR','NO_PLAYER'].includes(f.nearest));
    for(const field of ['spawning','ticking','peaceful'])assert.equal(typeof f[field],'boolean');
  }
  const keys=new Set();
  assert(Array.isArray(phases)&&phases.length<=steps.length*zones.length*2);
  for(const p of phases){
    const k=p.key,id=[k.step,k.zone,k.night].join('/');
    assert(steps.includes(k.step)&&zones.includes(k.zone)&&typeof k.night==='boolean'&&!keys.has(id));
    keys.add(id);
    assert(Number.isSafeInteger(p.count)&&p.count>0&&within(p.firstTick)&&light(p.firstBlockLight));
    const a=p.firstPoint,b=d.initial.position;
    for(const x of [a.x,a.y,a.z])assert(Number.isSafeInteger(x)&&Math.abs(x)<=30000000);
    assert(Math.abs(a.y-b.y)<=10&&(a.x-b.x)**2+(a.z-b.z)**2<=32**2);
  }
}
function review(d){
  assert.equal(d.schema,4,'需要第 4 版城市观察，旧版没有夜间和早期候选证据');
  const summary=bucket(),byZone={},frames=d.night.frames;
  const conditions={samples:frames.length,night:0,close:0,far:0,noPlayer:0,disabled:0,peaceful:0,
    notTicking:0,unknownLight:0,lit:0,unlitInRange:0};
  for(const f of frames){
    if(f.clock<13000||f.clock>=23000)continue;
    conditions.night++;
    if(!f.ticking)conditions.notTicking++;
    if(f.peaceful)conditions.peaceful++;
    if(!f.spawning)conditions.disabled++;
    if(f.blockLight<0)conditions.unknownLight++;
    if(f.blockLight>0)conditions.lit++;
    if(f.nearest==='CLOSE')conditions.close++;
    if(f.nearest==='FAR')conditions.far++;
    if(f.nearest==='NO_PLAYER')conditions.noPlayer++;
    if(f.ticking&&f.spawning&&!f.peaceful&&f.nearest==='IN_RANGE'&&f.blockLight===0)conditions.unlitInRange++;
  }
  function at(zone){
    assert(zones.includes(zone));
    const site=byZone[zone]??=bucket();
    return urban.includes(zone)?[summary,site]:[site];
  }
  for(const {key:k,count} of d.night.phases)if(k.night)
    for(const b of at(k.zone))add(b.calls,k.step,count);
  for(const r of d.rows){
    const k=r.key;
    // Exclude direct Apotheosis injections (source=NATURAL), spawners, loads and summons.
    if(!k.night||k.raw!=='NATURAL')continue;
    for(const b of at(k.zone)){
      if(k.stage!=='JOIN'){add(b.calls,k.stage,r.seen);continue;}
      b.joins+=r.seen;
      b.missing+=r.missing;b.pending+=r.pending;
      if(r.first.exempt||k.band==='OUTSIDE'){
        b.exempt+=r.seen;
        b.otherCancelled+=r.cancelled;
        continue;
      }
      b.eligible+=r.seen;
      b.departed+=r.departed;
      if(k.deny){
        b.l12Cancelled+=r.cancelled;b.overridden+=r.present;
        if(r.cancelled)add(b.byReason,k.reason,r.cancelled);
      }else{
        b.otherCancelled+=r.cancelled;b.active+=r.present;
        if(r.present)add(b.byEntity,k.entity,r.present);
        if(k.mark!=='NONE')b.elite+=r.present;
      }
    }
  }
  const verdict=summary.overridden?'CHECK_OVERRIDE':d.dropped||summary.pending||summary.missing?'INCOMPLETE':
    summary.active?'PRESENT':summary.departed?'LEFT_SAME_TICK':summary.l12Cancelled?'CITY_CANCELLED':
    summary.otherCancelled?'OTHER_CANCELLED':summary.joins?'ONLY_EXEMPT':
    Object.keys(summary.calls).length?'NO_JOIN':conditions.night?'NO_CITY_SAMPLE':'NO_NIGHT_SAMPLE';
  return {dimension:d.dimension,mode:d.rules.mode,center:d.initial.position,verdict,conditions,urban:summary,byZone,
    dropped:d.dropped,runtimeAcceptancePassed:false};
}
module.exports={validate,review};
