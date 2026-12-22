'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {inspect,bands,farms}=require('./spawns.cjs');
const read=name=>JSON.parse(fs.readFileSync(path.join(process.env.MOZU_CITY_SAMPLES||
  path.resolve(__dirname,'../l13/bridge/build/tmp/l12City'),'spawn-'+name+'.json'),'utf8'));
const cage=d=>d.rows.find(row=>row.key.source==='CAGE');
test('actual Java schema keeps phase counts, elite markers and uncertain joins separate',()=>{
  const a=inspect(read('enforce'));
  assert.equal(a.stages.POSITION_DENIED,1);assert.equal(a.joins,8);assert.equal(a.cityDenied,2);
  assert.equal(a.apothPresent,2);assert.equal(a.unverifiedPresent,1);assert.equal(a.managedPresent,1);
  assert.equal(a.otherCancelled,2);assert.equal(a.missing,1);assert.equal(a.evidence,'OBSERVED');
  assert.equal(a.current,'SHELTER');assert.equal(a.runtimeAcceptancePassed,false);
});
test('the very same limits in observe mode have no enforcement',()=>{
  const a=inspect(read('observe'));
  assert.equal(a.cityDenied,0);assert.equal(a.wouldDeny,2);assert.equal(a.managedPresent,3);
});
test('empty, partial, missing join and overridden cancellation cannot look like passage',()=>{
  assert.equal(inspect(read('empty')).evidence,'NO_SAMPLE');
  assert.equal(inspect(read('pending')).evidence,'INCOMPLETE');
  const a=read('enforce');a.dropped=3;assert.equal(inspect(a).evidence,'INCOMPLETE');
  a.dropped=0;a.rows=a.rows.filter(r=>r.key.stage!=='JOIN');assert.equal(inspect(a).evidence,'NO_JOIN');
  const b=read('enforce');cage(b).cancelled--;cage(b).present++;assert.equal(inspect(b).evidence,'CHECK_OVERRIDE');
});
test('reject incompatible rules, moved centers, phase confusion or invented success',()=>{
  for(const change of [d=>d.runtimeAcceptancePassed=true,d=>d.dimension='dimdoors:limbo',d=>d.current.position.y++,
    d=>d.until++,d=>d.rows.push(d.rows[0]),d=>d.rules.mode='OFF',d=>d.rows[0].present++,
    d=>cage(d).first.point.z+=40,d=>cage(d).key.deny=false,d=>cage(d).first.counts.source--,
    d=>cage(d).key.raw='COMMAND',d=>cage(d).key.reason='LOCAL',d=>cage(d).seen++,
    d=>cage(d).first.room='LIVING',d=>d.current.forecast.NATURAL='PASS']){
    const d=read('enforce');change(d);assert.throws(()=>inspect(d));
  }
});

const control=require('./control.cjs');
const survey=name=>JSON.parse(fs.readFileSync(path.join(process.env.MOZU_CITY_SAMPLES||
  path.resolve(__dirname,'../l13/bridge/build/tmp/l12City'),name+'.json'),'utf8'));
test('manual cage steps keep air-only placement, explicit coordinates, dimension and tagged removal',()=>{
  const a=control.plan(survey('living'));
  assert.equal(a.block,'5 72 65');
  if(process.env.MOZU_CITY_COMMAND)fs.writeFileSync(process.env.MOZU_CITY_COMMAND,a.commands.place);
  assert(a.commands.place.includes('Pos:[-1.5,72.0,65.5]'));
  assert(a.commands.place.endsWith(' keep'));assert(a.commands.place.includes('custom_spawn_rules:{}'));
  assert(a.commands.remove.includes('if block 5 72 65 spawner{SpawnData:{entity:{Tags:[L12C]}}}'));
  for(const key of ['remove','place'])assert(a.commands[key].startsWith('/execute if dimension minecraft:overworld '));
  for(const bad of ['dark','street','occupied','excluded'])assert.throws(()=>control.plan(survey(bad)));
  assert.throws(()=>control.plan(survey('living'),'east run'));
  assert.equal(control.plan(survey('lit'),'north').block,'-2 72 58');
});
test('living versus lit requires the same target and one actually cancelled versus present tagged zombie',()=>{
  const a=read('control-LIVING'),b=read('control-LIT');
  assert.equal(control.compare(a,b).litPresent,1);
  assert.throws(()=>control.compare(a,a));
  for(const change of [d=>cage(d).key.control=false,d=>cage(d).first.point.z++,
    d=>{cage(d).present--;cage(d).missing++;},d=>d.rules.event++,d=>d.dimension='minecraft:overworld']){
    const d=read('control-LIT');change(d);assert.throws(()=>control.compare(a,d));
  }
});
test('preflight refusal never invents a join, late cancellation or second counted elite',()=>{
  const d=read('formation'),s=inspect(d);
  assert.equal(s.bossRefused,1);assert.deepEqual(s.bossReasons,{ELITE:1});
  assert.equal(s.joins,2);assert.equal(s.cityDenied,1);assert.equal(s.apothPresent,0);
  assert.deepEqual(s.directPresent,{SLIME_SPLIT:1});assert.deepEqual(s.rolesPresent,{FRONT:1});
  d.rows=d.rows.slice(0,1);assert.equal(inspect(d).evidence,'NO_JOIN');
});
test('replay checks policy, distinct sources, within-radius populations and real outcomes',()=>{
  for(const change of [d=>d.formation.bands.BUILDING.elite++,d=>delete d.formation.bands.STREET,
    d=>d.rows[0].cancelled++,d=>d.rows[0].first.stock.districtElite++,
    d=>d.rows[0].key.mark='NONE',d=>d.rows[1].key.role='FRONT',d=>d.rows[1].first.stock.blast++,
    d=>d.rows[2].key.source='NATURAL',d=>d.rows[2].key.role='UNKNOWN',d=>delete d.current.stock]){
    const d=read('formation');change(d);assert.throws(()=>inspect(d));
  }
});
test('legacy reports remain readable without making up formation details',()=>{
  const d=read('enforce');d.schema=2;
  delete d.farm;delete d.windowId;delete d.initial.load;delete d.current.load;
  for(const row of d.rows){delete row.departed;delete row.key.cage;if(row.first){delete row.first.load;delete row.first.controlEvent;}}
  assert.equal(bands(d).rows.BUILDING.managedPresent,1);assert.throws(()=>farms(d));
  d.schema=1;delete d.formation;delete d.initial.stock;delete d.current.stock;
  for(const row of d.rows){delete row.key.role;if(row.first)delete row.first.stock;}
  const a=inspect(d);assert.deepEqual(a.rolesPresent,{});assert.equal(a.joins,8);
  d.rows[0].key.role='FRONT';assert.throws(()=>inspect(d));
});
test('separate rooms in one observation, exclude manual, unknown and previously cancelled mobs from role counts',()=>{
  const d=bands(read('enforce')),r=d.rows.BUILDING;
  assert.equal(r.joins,7);assert.equal(r.exempt,3);assert.equal(r.unverified,1);
  assert.equal(r.elitePresent,1);assert.equal(r.managedPresent,1);assert.equal(r.otherCancelled,1);
  assert.deepEqual(r.byRole,{FRONT:1});assert.deepEqual(r.byOrigin,{NATURAL:1});
  assert.equal(d.rows.SHELTER.cancelledByCity.PROTECTED,1);
  assert.equal(bands(read('observe')).rows.SHELTER.wouldDeny,1);
});
test('no fake elite counts, no fake successful cancellation after override',()=>{
  const d=read('formation'),r=bands(d).rows.BUILDING;
  assert.deepEqual(r.refusedBoss,{ELITE:1});assert.equal(r.elitePresent,0);
  assert.deepEqual(r.cancelledByCity,{ROLE:1});assert.deepEqual(r.byOrigin,{SLIME_SPLIT:1});
  d.rows[1].cancelled=0;d.rows[1].present=1;
  const overridden=bands(d);assert.equal(overridden.evidence,'CHECK_OVERRIDE');
  assert.equal(overridden.rows.BUILDING.override,1);assert.deepEqual(overridden.rows.BUILDING.cancelledByCity,{});
});
test('no samples or pending arrivals are never inferred to be balanced',()=>{
  assert.deepEqual(bands(read('empty')).rows,{});
  assert.equal(bands(read('pending')).rows.SHELTER.pending,1);
  assert.equal(bands(read('pending')).runtimeAcceptancePassed,false);
});
test('same-tick departure, failed spawn and live counts remain separate',()=>{
  const d=read('farm'),r=farms(d).origins['4 71 22'];
  assert.equal(r.attempts,5);assert.equal(r.departed,4);assert.equal(r.present,0);
  assert.deepEqual(r.blocked,{CAGE_ORIGIN:1});assert.equal(r.missing,0);
  assert.equal(inspect(d).departed,4);assert.equal(bands(d).rows.BUILDING.departed,4);
  assert.equal(r.firstByGroup[1].load.otherFloorSource,4);
  assert.equal(r.firstByGroup[1].load.otherFloor,1);
});
test('replay rejects fabricated per-cage attribution, double outcomes and impossible floor counts',()=>{
  for(const change of [d=>delete d.rows[1].key.cage,d=>d.rows[1].first.load.cages.origin++,
    d=>d.rows[0].first.load.otherFloor++,d=>d.rows[1].first.load.otherFloorSource++,
    d=>d.farm.perCage=0,d=>d.farm.separateFloors=false,d=>d.rows[1].key.reason='CAGE_DISTRICT',
    d=>d.rows[0].missing++,d=>{d.rows[1].cancelled=0;d.rows[1].departed++;},
    d=>d.farm.district=-1,d=>delete d.current.load]){
    const d=read('farm');change(d);assert.throws(()=>farms(d));
  }
});
test('shared limits still apply without a stationary origin',()=>{
  const d=read('farm');const denied=d.rows[1];delete denied.key.cage;denied.first.load.cages.origin=0;
  d.farm.district=4;denied.key.reason='CAGE_DISTRICT';
  assert.deepEqual(farms(d).origins.UNKNOWN.blocked,{CAGE_DISTRICT:1});
  d.farm.district=0;d.farm.dimension=4;denied.key.reason='CAGE_TOTAL';
  assert.deepEqual(farms(d).origins.UNKNOWN.blocked,{CAGE_TOTAL:1});
  d.rules.mode='OBSERVE';denied.key.deny=false;denied.present=1;denied.cancelled=0;
  const r=farms(d).origins.UNKNOWN;assert.equal(r.wouldDeny,1);assert.equal(r.present,1);
  assert.deepEqual(r.blocked,{});
});
test('a real shelter control needs the same verified block and load policy',()=>{
  const a=read('control-LIVING');
  for(const change of [d=>delete cage(d).key.cage,d=>cage(d).key.cage.x-=14,
    d=>cage(d).key.cage.y++,d=>d.farm.perCage++]) {
    const d=read('control-LIT');change(d);assert.throws(()=>control.compare(a,d));
  }
});
test('two real windows witness one control, never combine unrelated attempts or repeated exports',()=>{
  const a=read('control-LIT'),b=read('shared');
  const summary=control.shared(a,b);
  assert.equal(summary.windows,2);assert.equal(summary.uniqueAttempts,1);assert.equal(summary.present,1);
  assert.throws(()=>control.shared(a,a));
  for(const change of [d=>d.windowId=a.windowId,d=>cage(d).first.controlEvent=d.windowId,
      d=>cage(d).first.tick++,d=>d.rules.event++,d=>delete cage(d).first.controlEvent,
      d=>cage(d).key.cage.z++,d=>d.dropped++]){
    const d=read('shared');change(d);assert.throws(()=>control.shared(a,d));
  }
});
