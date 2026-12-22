'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {inspect}=require('./spawns.cjs');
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
