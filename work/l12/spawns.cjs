'use strict';
// Read one fixed-radius observation at a time. Two exports can include the same events.
const assert=require('node:assert/strict'),fs=require('node:fs');
const direct={APOTH_NATURAL:'NATURAL',APOTH_MOUNT:'NATURAL',APOTH_SUPPORT:'SUMMON',MUTANT_MINION:'SUMMON',SLIME_SPLIT:'SUMMON',INFESTED_BLOCK:'SUMMON'};
const categories={...direct,NATURAL:'NATURAL',SPAWNER:'CAGE',MOB_SUMMONED:'SUMMON',REINFORCEMENT:'SUMMON',
  EVENT:'EVENT',PATROL:'PATROL',STRUCTURE:'STRUCTURE',CHUNK_GENERATION:'STRUCTURE',JOCKEY:'TRANSFORM',
  BREEDING:'TRANSFORM',CONVERSION:'TRANSFORM',TRIGGERED:'MANUAL',BUCKET:'MANUAL',DISPENSER:'MANUAL',
  SPAWN_EGG:'MANUAL',COMMAND:'MANUAL',UNVERIFIED:'UNVERIFIED'};
const cap={NATURAL:'natural',CAGE:'cage',SUMMON:'summon',EVENT:'event',PATROL:'event'};
const bases={PARK:'QUIET',CITY_OPEN:'QUIET',STREET:'STREET',HIGHWAY:'STREET',ROOF:'STREET',
  BUILDING:'BUILDING',CELLAR:'DEEP',RAIL:'DEEP',RUIN:'DEEP'};
function number(n){assert(Number.isSafeInteger(n)&&n>=0,'Invalid counter');return n;}
function point(p){for(const n of [p.x,p.y,p.z])assert(Number.isSafeInteger(n)&&Math.abs(n)<=30000000);}
function classify(site,room){
  assert(['UNCHECKED','UNKNOWN','OPEN','SMALL','DARK','LIT','LIVING','CONTESTED'].includes(room));
  assert(['OK','NO_API','NO_PROFILE','UNLOADED','OUT_OF_BOUNDS','INCOMPATIBLE'].includes(site.status));
  if(site.status!=='OK'){assert.equal(site.zone,'UNAVAILABLE');return 'OUTSIDE';}
  if(['OUTSIDE','BELOW','ABOVE'].includes(site.zone))return 'OUTSIDE';
  assert(Object.hasOwn(bases,site.zone));
  return room==='LIVING'?'SHELTER':room==='LIT'?'LIT':bases[site.zone];
}
function limit(rules,band){return band==='SHELTER'?0:band==='OUTSIDE'?-1:rules[band.toLowerCase()];}
function reason(r,b,source,c,exempt){
  for(const k of ['local','district','source','dimension'])number(c[k]);
  assert(c.local<=c.district&&c.source<=c.dimension);
  if(b==='OUTSIDE')return 'OUTSIDE';
  if(exempt)return 'EXEMPT';
  if(b==='SHELTER')return 'PROTECTED';
  return c.local>=limit(r,b)?'LOCAL':c.district>=r.district?'DISTRICT':
    c.source>=r[cap[source]]?'SOURCE':c.dimension>=r.dimension?'DIMENSION':'PASS';
}
const roles=['FRONT','RANGED','BLAST','CONTROL','FLANK'];
const lines=['LIT','QUIET','STREET','BUILDING','DEEP'];
function policy(p){
  assert(number(p.districtElite)<=512);
  assert.deepEqual(Object.keys(p.bands).sort(),[...lines].sort());
  for(const band of Object.values(p.bands))for(const k of ['elite','specialists','ranged','blast','control','flank'])
    assert(number(band[k])<=512);
}
function stock(s,c){
  const specials=roles.slice(1).reduce((sum,k)=>sum+number(s[k.toLowerCase()]),0);
  assert(specials<=c.local&&number(s.elite)<=c.local&&number(s.districtElite)<=c.district&&s.elite<=s.districtElite);
  assert(s.districtElite-s.elite<=c.district-c.local);
  return specials;
}
function check(d,k,f,base){
  if(d.schema===1)return base;
  const s=f.stock,specials=stock(s,f.counts),p=d.formation;
  assert(roles.includes(k.role));
  if(base!=='PASS')return base;
  const row=p.bands[k.band],role=k.role.toLowerCase();
  if(k.source==='NATURAL'&&d.dimension==='minecraft:overworld'&&!k.entity.startsWith('minecraft:'))return 'MOD_NATURAL';
  if(k.mark!=='NONE'){
    if(s.elite>=row.elite)return 'ELITE';
    if(s.districtElite>=p.districtElite)return 'DISTRICT_ELITE';
  }
  if(k.role!=='FRONT'){
    if(s[role]>=row[role])return 'ROLE';
    if(specials>=row.specialists)return 'SPECIALISTS';
  }
  return base;
}
function inspect(d){
  assert([1,2].includes(d.schema));
  if(d.schema===2)policy(d.formation);
  else assert(!d.formation&&!d.current.stock&&!d.initial.stock);
  assert.equal(d.runtimeAcceptancePassed,false);
  assert(['minecraft:overworld','lostcities:lostcity'].includes(d.dimension));
  assert.equal(d.radius,32);assert.equal(d.vertical,10);
  for(const t of [d.start,d.until,d.exportedAt])assert(Number.isSafeInteger(t));
  assert(d.exportedAt>=d.start);assert.equal(d.until,Math.min(d.exportedAt,d.start+2400));
  const r=d.rules;assert(['OBSERVE','ENFORCE'].includes(r.mode));
  for(const name of ['lit','quiet','street','building','deep','district','natural','cage','summon','event','dimension'])
    assert(number(r[name])>=1&&r[name]<=512);
  const center=d.initial.position;point(center);assert.deepEqual(center,d.current.position);
  for(const p of [d.initial,d.current]){
    if(d.schema===2)stock(p.stock,p.natural);
    assert.equal(p.band,classify(p,p.room));
    assert.equal(p.localLimit,limit(r,p.band));
    assert.equal(p.forecast.NATURAL,reason(r,p.band,'NATURAL',p.natural,false));
  }
  assert(Array.isArray(d.rows)&&d.rows.length<=2048);
  const summary={dimension:d.dimension,center,ticks:d.until-d.start,mode:r.mode,
    initial:d.initial.band,current:d.current.band,stages:{},joins:0,managedPresent:0,unverifiedPresent:0,
    apothPresent:0,rolesPresent:{},directPresent:{},bossRefused:0,bossReasons:{},cityDenied:0,wouldDeny:0,otherCancelled:0,missing:0,pending:0,overridden:0,
    dropped:number(d.dropped),groups:[],runtimeAcceptancePassed:false};
  const seenKeys=new Set();
  for(const row of d.rows){
    const k=row.key;
    const id=JSON.stringify(Object.entries(k).sort(([a],[b])=>a.localeCompare(b)));
    assert(!seenKeys.has(id),'Duplicate bucket');seenKeys.add(id);
    const preflight=k.stage==='BOSS_REJECTED';
    assert(['POSITION','POSITION_DENIED','FINALIZE','SPAWN_STOPPED','JOIN'].includes(k.stage)||preflight);
    if(d.schema===1)assert(!preflight&&!Object.hasOwn(direct,k.raw)&&!k.role&&!row.first?.stock);
    if(preflight)assert(['APOTH_NATURAL','APOTH_MOUNT'].includes(k.raw)&&k.deny&&!k.priorCancel);
    if(k.raw==='APOTH_NATURAL')assert.equal(k.mark,'APOTH_BOSS');
    assert(['APOTH_MINIBOSS','APOTH_BOSS','NONE'].includes(k.mark));
    assert(typeof k.raw==='string'&&/^[A-Z_]+$/.test(k.raw));
    assert.equal(k.source,Object.hasOwn(categories,k.raw)?categories[k.raw]:'OTHER');
    assert(/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(k.entity));
    for(const flag of [k.deny,k.wouldDeny,k.priorCancel,k.control])assert.equal(typeof flag,'boolean');
    const n=number(row.seen);assert(n>0);
    summary.stages[k.stage]=(summary.stages[k.stage]||0)+n;
    const total=number(row.present)+number(row.cancelled)+number(row.missing)+number(row.pending);
    if(k.stage!=='JOIN'&&!preflight){
      classify(k,'UNCHECKED');assert.equal(total,0);assert(!row.first&&!k.deny&&!k.wouldDeny&&!k.priorCancel&&!k.control&&!k.reason&&!k.band);
      continue;
    }
    assert.equal(preflight?0:n,total,'Join outcome imbalance');
    const f=row.first,p=f.point;point(p);assert.equal(typeof f.exempt,'boolean');
    assert(Number.isSafeInteger(f.tick)&&f.tick>=d.start&&f.tick<=d.until&&f.tick<d.start+2400);
    assert(Math.abs(p.y-center.y)<=10&&(p.x-center.x)**2+(p.z-center.z)**2<=32**2);
    if(k.control){
      assert.equal(k.source,'CAGE');assert.equal(k.entity,'minecraft:zombie');
      assert.deepEqual(p,center);
    }
    if(k.priorCancel||!Object.hasOwn(cap,k.source))assert(f.exempt);
    assert.equal(k.band,classify(k,f.room));
    assert.equal(k.reason,check(d,k,f,reason(r,k.band,k.source,f.counts,f.exempt)));
    assert.equal(k.wouldDeny,['LOCAL','SOURCE','DISTRICT','DIMENSION','PROTECTED','MOD_NATURAL','ROLE','ELITE','DISTRICT_ELITE','SPECIALISTS'].includes(k.reason));
    assert.equal(k.deny,k.wouldDeny&&r.mode==='ENFORCE');
    if(preflight){
      summary.bossRefused+=n;
      summary.bossReasons[k.reason]=(summary.bossReasons[k.reason]||0)+n;
      continue;
    }
    if(d.schema===2&&row.present){
      summary.rolesPresent[k.role]=(summary.rolesPresent[k.role]||0)+row.present;
      if(Object.hasOwn(direct,k.raw))summary.directPresent[k.raw]=(summary.directPresent[k.raw]||0)+row.present;
    }
    summary.joins+=n;summary.pending+=row.pending;summary.missing+=row.missing;
    if(k.deny){summary.cityDenied+=n;summary.overridden+=row.present;}
    else summary.otherCancelled+=row.cancelled;
    if(k.wouldDeny)summary.wouldDeny+=n;
    if(!f.exempt&&k.band!=='OUTSIDE')summary.managedPresent+=row.present;
    if(k.source==='UNVERIFIED')summary.unverifiedPresent+=row.present;
    if(k.mark!=='NONE')summary.apothPresent+=row.present;
    summary.groups.push({control:k.control,zone:k.zone,band:k.band,entity:k.entity,source:k.raw,mark:k.mark,role:k.role,
      reason:k.reason,seen:n,present:row.present,cancelled:row.cancelled,missing:row.missing,pending:row.pending});
  }
  summary.evidence=summary.overridden?'CHECK_OVERRIDE':summary.pending||summary.dropped?'INCOMPLETE':
    summary.joins?'OBSERVED':d.rows.length?'NO_JOIN':'NO_SAMPLE';
  return summary;
}
// Each report covers several rooms. Attribute decisions to the actual
// admission site, never to the observer's initial or final position.
function bands(d){
  const {dimension,mode,center,ticks,evidence,dropped}=inspect(d);
  assert.equal(d.schema,2,'Role breakdown requires a version 2 report');
  const rows={};let outside=0;
  for(const row of d.rows){
    const k=row.key;
    if(k.stage!=='JOIN'&&k.stage!=='BOSS_REJECTED')continue;
    if(k.band==='OUTSIDE'){outside+=row.seen;continue;}
    const r=rows[k.band]??={joins:0,exempt:0,unverified:0,managedPresent:0,elitePresent:0,byRole:{},byOrigin:{},
      refusedBoss:{},cancelledByCity:{},otherCancelled:0,override:0,wouldDeny:0,missing:0,pending:0};
    if(k.stage==='BOSS_REJECTED'){
      r.refusedBoss[k.reason]=(r.refusedBoss[k.reason]||0)+row.seen;continue;
    }
    r.joins+=row.seen;
    if(row.first.exempt){
      r.exempt+=row.seen;
      if(k.source==='UNVERIFIED')r.unverified+=row.seen;
      continue;
    }
    if(k.wouldDeny)r.wouldDeny+=row.seen;
    if(k.deny){
      r.override+=row.present;
      if(row.cancelled)r.cancelledByCity[k.reason]=(r.cancelledByCity[k.reason]||0)+row.cancelled;
    }else r.otherCancelled+=row.cancelled;
    r.missing+=row.missing;r.pending+=row.pending;
    if(row.present){
      r.managedPresent+=row.present;
      if(k.mark!=='NONE')r.elitePresent+=row.present;
      r.byRole[k.role]=(r.byRole[k.role]||0)+row.present;
      r.byOrigin[k.raw]=(r.byOrigin[k.raw]||0)+row.present;
    }
  }
  return {dimension,mode,center,ticks,evidence,dropped,outside,rows,runtimeAcceptancePassed:false};
}
if(require.main===module){
  if(process.argv[2]==='bands'&&process.argv.length===4){
    console.log(JSON.stringify(bands(JSON.parse(fs.readFileSync(process.argv[3],'utf8'))),null,2));
  }else{
    if(process.argv.length!==3)throw new Error('node work/l12/spawns.cjs [bands] <city-spawns-....json>');
    console.log(JSON.stringify(inspect(JSON.parse(fs.readFileSync(process.argv[2],'utf8'))),null,2));
  }
}
module.exports={inspect,bands};
