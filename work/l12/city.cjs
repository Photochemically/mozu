'use strict';
const fs=require('node:fs'),assert=require('node:assert/strict');
const dimensions=new Set(['minecraft:overworld','lostcities:lostcity']);
const nonUrban=new Set(['OUTSIDE','ABOVE','BELOW','UNAVAILABLE','EXCLUDED']);
function integer(n,a=-30000000,b=30000000) {
  assert(Number.isSafeInteger(n)&&n>=a&&n<=b,'数值不在允许范围');
  return n;
}
function checkRow(r,y) {
  integer(r.chunkX);integer(r.chunkZ);
  if(r.status!=='OK'){
    assert(['EXCLUDED','NO_API','NO_PROFILE','UNLOADED','OUT_OF_BOUNDS','INCOMPATIBLE'].includes(r.status));
    assert.equal(r.zone,r.status==='EXCLUDED'?'EXCLUDED':'UNAVAILABLE');
    assert.equal(r.column,undefined);assert.equal(r.floor,undefined);
    return;
  }
  const c=r.column;
  assert.equal(c.chunkX,r.chunkX);assert.equal(c.chunkZ,r.chunkZ);assert.equal(typeof c.city,'boolean');
  const band=Math.floor((y-integer(c.ground))/6);
  assert(['UNKNOWN','OPEN','STREET','PARK'].includes(c.surface));
  integer(c.floors,0,256);integer(c.cellars,0,256);
  assert.equal(!!c.rail,c.railY!=null);
  if(c.building!=null){
    assert(c.city&&typeof c.building==='string'&&c.building.length);
    assert.equal(r.floor,band);
    const f=c.footprint;
    assert(typeof f.id==='string'&&f.id.length);
    integer(r.chunkX-integer(f.x),0,integer(f.width,1,16)-1);
    integer(r.chunkZ-integer(f.z),0,integer(f.depth,1,16)-1);
  } else {
    assert.equal(c.footprint,undefined);assert.equal(r.floor,undefined);
  }
  const inside=base=>base!=null&&y>=integer(base)&&y<base+6;
  let expected;
  if(!c.city)expected='OUTSIDE';
  else if(inside(c.railY))expected='RAIL';
  else if(inside(c.highwayX)||inside(c.highwayZ))expected='HIGHWAY';
  else if(c.building!=null){
    if(band < -c.cellars)expected='BELOW';
    else if(band>c.floors)expected='ABOVE';
    else if(c.ruinY!=null&&y>=integer(c.ruinY))expected='RUIN';
    else expected=band<0?'CELLAR':band===c.floors?'ROOF':'BUILDING';
  } else expected=band<0?'BELOW':band>0?'ABOVE':['PARK','STREET'].includes(c.surface)?c.surface:'CITY_OPEN';
  assert.equal(r.zone,expected,'城市高度带不符');
}
function roomState(r,z) {
  for(const k of ['bed','workstation','spawner','hostile','closed'])assert.equal(typeof r[k],'boolean',k);
  integer(r.cells,0,192);integer(r.inspected,r.cells,625);
  if(r.cells) {integer(r.minBlockLight,0,15);integer(r.maxBlockLight,r.minBlockLight,15)}
  else {assert.equal(r.minBlockLight,-1);assert.equal(r.maxBlockLight,-1)}
  if(nonUrban.has(z)){
    assert(!r.closed&&!r.inspected&&!r.bed&&!r.workstation&&!r.spawner&&!r.hostile);
    return ['UNCHECKED','OUTSIDE',z==='UNAVAILABLE'?'UNKNOWN':'OUT_OF_SCOPE'];
  }
  const watch=({CELLAR:'INTERIOR_WATCH',BUILDING:'BUILDING_WATCH',STREET:'STREET_WATCH'})[z]||'BASELINE';
  assert(r.inspected>0);
  if(!r.closed){
    assert(!r.hostile);
    if(['GAP','NO_ROOF','WET'].includes(r.reason))return ['OPEN',r.reason,watch];
    assert(['OBSTRUCTION','ORIGIN','UNLOADED','RADIUS','AREA'].includes(r.reason));
    return ['UNKNOWN',r.reason,'UNKNOWN'];
  }
  if(r.cells<6)return ['SMALL','TINY',watch];
  if(r.minBlockLight<1)return ['DARK','DARK_SPOT',watch];
  if(r.maxBlockLight<8)return ['DARK','WEAK_LIGHT',watch];
  if(r.spawner||r.hostile)return ['CONTESTED','THREAT','CONTESTED'];
  if(!r.bed||!r.workstation)return ['LIT',r.bed?'NO_WORK':'NO_BED','LIT_ROOM'];
  return ['LIVING','SECURED','LIVING'];
}
function inspect(d) {
  assert.equal(d.schema,1);assert.equal(d.gameplayChanged,false);assert.equal(d.runtimeAcceptancePassed,false);
  assert(typeof d.dimension==='string'&&d.dimension.includes(':'));
  integer(d.y,-1000000,1000000);
  const x=Math.floor(integer(d.x)/16),z=Math.floor(integer(d.z)/16);
  assert.equal(d.focus.chunkX,x);assert.equal(d.focus.chunkZ,z);
  assert.equal(d.focus.status==='EXCLUDED',!dimensions.has(d.dimension),'维度隔离错误');
  checkRow(d.focus,d.y);
  assert.equal(d.neighbours.length,d.focus.status==='OK'?8:0);
  const seen=new Set();
  for(const row of d.neighbours){
    checkRow(row,d.y);assert.notEqual(row.status,'EXCLUDED');
    assert.equal(Math.max(Math.abs(row.chunkX-x),Math.abs(row.chunkZ-z)),1);
    const key=[row.chunkX,row.chunkZ].join(',');
    assert(!seen.has(key),'重复区块');seen.add(key);
  }
  const expected=roomState(d.room,d.focus.zone);
  assert.deepEqual([d.room.state,d.room.reason,d.priority],expected,'房间证据与结果不一致');
  return {status:d.focus.status,zone:d.focus.zone,room:d.room.state,reason:d.room.reason,priority:d.priority,
    unknownNeighbours:d.neighbours.filter(r=>r.status!=='OK').length,runtimeAcceptancePassed:false};
}
function compare(docs,repeat=false) {
  assert(docs.length>=2);
  const a=docs[0],rows=docs.map(inspect);
  for(const d of docs){
    for(const field of ['dimension','x','y','z','focus'])assert.deepEqual(a[field],d[field],'位置或城市规划改变');
    assert.equal(d.focus.status,'OK');assert(!['UNKNOWN','UNCHECKED'].includes(d.room.state),'缺少可比数据');
    if(repeat)assert.deepEqual(d.room,a.room,'重测房间不同');
  }
  return rows;
}
module.exports={inspect,compare};
if(require.main===module) {
  const [action,...files]=process.argv.slice(2);
  const docs=files.map(p=>JSON.parse(fs.readFileSync(p,'utf8')));
  assert(['inspect','compare','repeat'].includes(action)&&docs.length,'使用 inspect、compare 或 repeat 加调查文件');
  console.log(JSON.stringify(action==='inspect'?docs.map(inspect):compare(docs,action==='repeat'),null,2));
}
