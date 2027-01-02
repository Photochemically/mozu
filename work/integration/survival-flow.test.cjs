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
test('one start entry, placed stations and focused reward usage without grants',()=>{
  const logic=java('SurvivalFlow');
  assert.doesNotMatch(logic,/net\.minecraft|ServerPlayer|\.put\(|\.remove\(|\.award\(|\.apply\(|TickEvent|\.arm\(/);
  const desk=java('FirstDesk');
  assert.match(desk,/SurvivalFlow\.home[\s\S]*case TRIP[\s\S]*JourneyDesk.onRoad[\s\S]*FirstBag.read\(p,!pocket/);
  assert.match(desk,/if\(pocket\(p\)\)\{[\s\S]*return;[\s\S]*var counts=Component.empty/);
  assert.match(desk,/SurvivalFlow.showReward[\s\S]*n.reward\(pick\)[\s\S]*!focus.isEmpty\(\)\)return/);
  assert.equal((java('Exchange').match(/"怎么用","start kit "\+(?:choice|node).id\(\)/g)||[]).length,3);
  assert.match(java('FirstBag'),/getChunkNow[\s\S]*Blocks.CRAFTING_TABLE[\s\S]*b.add\(BENCH/);
  assert.match(java('FirstSteps'),/crafting_table" -> add\(CARRIED_BENCH[\s\S]*furnace" -> add\(CARRIED_FURNACE/);
});
test('preflight protects an open transfer and a revision-bound order before any trip mutation',()=>{
  const departure=section('DepartureDesk','boolean more){','if(selected==null){');
  assert.match(departure,/JourneyDesk.active[\s\S]*JourneyDesk.onRoad[\s\S]*return 1;[\s\S]*new DepartureBag/);
  const begin=section('JourneyDesk','private static int begin','private static int review');
  assert.match(begin,/ReturnOrder.load[\s\S]*SurvivalFlow.gate\(TransitDesk.pending[\s\S]*PENDING[\s\S]*STALE[\s\S]*REMINDER[\s\S]*SurvivalFlow.replace[\s\S]*SUGGEST_COMMAND[\s\S]*return 0;[\s\S]*new DepartureBag/);
  assert.doesNotMatch(begin.split('case OPEN')[0],/\.put\(|\.remove\(|\.disarm\(|\.leave\(|RUN_COMMAND/);
  assert.equal((begin.match(/new DepartureBag/g)||[]).length,1);
  assert.match(begin,/data.put\(LIVE[\s\S]*ReturnOrder.leave\(data[\s\S]*PackingDesk.leaving/);
});
test('a preview never closes a journey and confirmation takes a fresh snapshot exactly once',()=>{
  const preview=section('JourneyDesk','private static int review','private static int finish');
  assert.match(preview,/SurvivalFlow.matches[\s\S]*TransitDesk.pending[\s\S]*JourneyLog.snapshot[\s\S]*确认收队","trip return "\+live.key/);
  assert.doesNotMatch(preview,/close\(|disarm\(|\.put\(|\.remove\(|goalStatus|TravelDesk\.finish|HaulBag/);
  const finish=section('JourneyDesk','private static int finish','static String title');
  assert.equal((finish.match(/JourneyLog.snapshot/g)||[]).length,1);
  assert.equal(sends(finish),1);
  assert.doesNotMatch(finish,/return view\(|HaulBag|\.apply\(|\.arm\(/);
  assert.match(finish,/TransitDesk.pending[\s\S]*live.key[\s\S]*JourneyLog.snapshot[\s\S]*close\(data[\s\S]*TravelDesk.finish[\s\S]*result.next[\s\S]*明细与补货/);
  assert.match(java('TravelDesk'),/trip return check "\+trip.key/);
});
test('return categories, nested items and pages retain their receipt before inspecting current materials',()=>{
  for(const desk of ['ReturnDesk','HaulDesk']){
    const body=java(desk);
    assert.match(body,/literal\("from"\)[\s\S]*JourneyBook.get[\s\S]*SurvivalFlow.matches\(trip,expected\)[\s\S]*HaulBag.inspect/);
    assert.doesNotMatch(body,/"trip sort (keep|item|work|trade|hand) /);
  }
  assert.match(java('HaulDesk'),/if\(!keep.isEmpty\(\)\)[\s\S]*if\(!work.isEmpty\(\)\)[\s\S]*if\(!bids.isEmpty\(\)\)/);
  const summary=section('ReturnDesk','private static void overview','private static int list');
  assert.match(summary,/result.first\(\)[\s\S]*result.gap\(\)[\s\S]*if\(rows.isEmpty\(\)\)continue;[\s\S]*HoverEvent/);
  assert.doesNotMatch(summary,/path master|path mid|start kit/);
  assert.match(java('JourneyDesk'),/SurvivalFlow.matches\(j,expected\)[\s\S]*"trip log last "\+j.key\(\)\+" "\+\(page\+1\)/);
});
