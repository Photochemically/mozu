'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {inspect,compare}=require('./city.cjs');
const read=name=>JSON.parse(fs.readFileSync(path.join(process.env.MOZU_CITY_SAMPLES||
  path.resolve(__dirname,'../l13/bridge/build/tmp/l12City'),name+'.json'),'utf8'));
test('Java observations retain negative boundaries, room evidence and no activation',()=>{
  const rows=compare(['dark','lit','occupied','living'].map(read));
  assert.deepEqual(rows.map(r=>r.room),['DARK','LIT','CONTESTED','LIVING']);
  assert.equal(rows[3].unknownNeighbours,8);assert.equal(rows[3].runtimeAcceptancePassed,false);
  assert.equal(inspect(read('street')).priority,'STREET_WATCH');
  assert.equal(inspect(read('excluded')).priority,'OUT_OF_SCOPE');
});
test('a different layer, dimension, footprint, evidence or neighbour cannot masquerade as the original',()=>{
  for(const alter of [d=>d.focus.floor++,d=>d.dimension='dimdoors:limbo',d=>d.focus.column.footprint.width=1,
    d=>d.room.spawner=true,d=>d.room.hostile=true,d=>d.room.workstation=false,d=>d.room.minBlockLight=0,
    d=>d.room.cells=200,d=>d.room.closed=false,d=>d.room.inspected=700,d=>d.runtimeAcceptancePassed=true,
    d=>d.neighbours.pop(),d=>d.neighbours[0]=d.neighbours[1],d=>d.x=1,d=>d.focus.column.railY=71]){
    const d=read('living');alter(d);assert.throws(()=>inspect(d));
  }
});
test('repeat compares the actual point, not the availability of unrelated neighbours',()=>{
  const a=read('living'),b=read('reload');b.neighbours[3].status='INCOMPATIBLE';
  compare([a,b],true);
  b.z++;assert.throws(()=>compare([a,b]));
  assert.throws(()=>compare([a,read('occupied')],true));
  assert.throws(()=>compare([read('excluded'),read('excluded')]));
});
test('height bands include basements, transit and damaged roofs independent of room priority',()=>{
  for(const [y,zone,base] of [[59,'CELLAR',{}],[70,'RAIL',{rail:'HORIZONTAL',railY:65}],
    [72,'HIGHWAY',{highwayZ:71}],[95,'ROOF',{}],[89,'RUIN',{ruinY:82}]]){
    const d=read('living');d.y=y;d.focus.zone=zone;d.focus.floor=Math.floor((y-71)/6);
    Object.assign(d.focus.column,base);
    assert.equal(inspect(d).zone,zone);
  }
});
