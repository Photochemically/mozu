'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {assemble}=require('./build.cjs'),config=require('./config.json');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
function section(file,start,end){
  const source=java(file),i=source.indexOf(start),j=source.indexOf(end,i+start.length);
  assert(i>=0 && j>i,file+' '+start);
  return source.slice(i,j);
}
const sends=text=>(text.match(/\.sendSystemMessage\(/g)||[]).length;
test('single-step advice is read-only and independent of inventory access and world ticks',()=>{
  const pure=java('NextAdvice');
  assert.doesNotMatch(pure,/net\.minecraft|ServerPlayer|\.put\(|\.remove\(|\.setItem|\.award\(|\.apply\(|TickEvent|\.arm\(/);
  const desk=section('PackingDesk','private static void brief','private static void overview');
  assert.equal(sends(desk),1);
  assert.match(desk,/DepartureCheck.inspect[\s\S]*NextAdvice.pack[\s\S]*核对余单[\s\S]*随身缺项/);
  assert.deepEqual(desk.match(/\w+\.inspect\([^)]*\)/g),['DepartureCheck.inspect(plan,inv)']);
  assert.doesNotMatch(desk,/\.arm\(|trip receive |trip track |trip catchup |trip release | refill /);
  const options=section('PackingDesk','private static void options','private static void personal');
  assert.match(options,/TransitDesk.pending\(p\)[\s\S]*return;[\s\S]*incoming.linked\(\)[\s\S]*return;[\s\S]*request\+" full"/);
  const preview=section('TransitDesk','static NextAdvice.Delivery preview','static void register');
  assert.match(preview,/trip.mode\(\)!=plan.mode\(\)[\s\S]*trip.extended\(\)!=plan.extended\(\)[\s\S]*TravelRecord.find[\s\S]*notes.focus\(\)!=plan.focus\(\)[\s\S]*ReturnOrder.current[\s\S]*requireCurrent[\s\S]*JourneyBalance.plan/);
  assert.doesNotMatch(preview,/offers\.|\.put\(|\.cancel\(|Transfer\.|new DepartureBag|\.supplies\(/);
});
test('source overview and production receipts do not expand the route list or suggest another transfer',()=>{
  const focus=section('SourceDesk','private static void focus','private static void display');
  assert.match(focus,/!TransitDesk.pending\(p\)[\s\S]*NextAdvice.workshop[\s\S]*case LOCAL -> row.append\(WorkDesk.brief/);
  assert.doesNotMatch(focus,/packing\(p|WorkScan\.inspect|SourceProbe\.read| take"|\.materials\(/);
  assert.match(java('SourceDesk'),/op.equals\("list"\)\)display[\s\S]*focus\(p,job,quote,order\)/);
  const receipt=java('SourceDesk').split('static void report(')[1];
  assert.equal(sends(receipt),1);
  assert.match(receipt,/!executed && !plan.moved\(\).isEmpty\(\)[^\n]*confirm\("按缺口取料"/);
  assert.match(receipt,/plan.blocked\(\)[\s\S]*plan.deferred\(\)[\s\S]*plan.absent\(\)/);
  assert.match(java('WorkFollow'),/row.append\(" · "\).append\(WorkDesk.brief[\s\S]*p.sendSystemMessage\(row\)/);
});
test('depot planning shares the current allocation, avoids duplicating forecast rows, and leaves shipment confirmation separate',()=>{
  const batch=java('BatchDesk'),solo=java('TaskDesk');
  for(const code of [batch,solo]){
    assert.match(code,/StationDesk.next\([\s\S]*report.extraSlots\(\)[\s\S]*StationDesk.detail\([\s\S]*report.match\(\).show/);
    assert.doesNotMatch(code,/DepotTransfer\.arm|\.apply\(access|\.setItem\(|openMenu\(/);
  }
  assert.match(batch,/actual.lines\(\)\)combined.rows.add[\s\S]*StationDesk.next\(\s*combined.rows,forecast/);
  assert.equal((batch.match(/StationDesk.detail\(/g)||[]).length,1);
  assert.doesNotMatch(batch,/sendSystemMessage\(split\)/);
  assert.equal(sends(section('DepotDesk','static void report','private static int show')),1);
  assert.equal((java('DepotDesk').match(/StationDesk.choices\(false\)/g)||[]).length,1);
  assert.doesNotMatch(java('StationDesk'),/choices\(false\)|\.arm\(/);
});
test('JEI points to quick packing only when it can actually be requested',()=>{
  const lines=b=>b.jeiInfo.get('minecraft:barrel')?.lines.join(' ')||'';
  assert.match(lines(assemble()),/trip pack.*查在途.*快补/);
  for(const key of ['field_start','field_goals','field_notes','field_logistics','field_journey','jei_information','base_depot','task_lists']){
    const help=lines(assemble({...config,modules:{...config.modules,[key]:false}}));
    if(key==='base_depot' || key==='task_lists')assert.match(help,/trip pack.*快补/,key);
    else assert(!help.includes('/mozu trip pack'),key);
    assert(!help.includes('查在途'),key);
  }
});
