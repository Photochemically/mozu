'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {assemble}=require('./build.cjs'),config=require('./config.json');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
function ordered(source,...tokens){
  let cursor=0;
  for(const token of tokens){
    const i=source.indexOf(token,cursor);
    assert(i>=0,'missing or misplaced '+token);
    cursor=i+token.length;
  }
}
test('shipment help requires both the depot planner and the personal trip controls',()=>{
  const inspect=pack=>['minecraft:barrel','minecraft:ender_chest'].filter(k=>pack.jeiInfo.get(k)?.lines.some(line=>/查在途|开桶收货/.test(line)));
  assert.equal(inspect(assemble()).length,2);
  for(const key of ['base_depot','station_demand','task_lists','field_goals','field_notes','field_journey','field_logistics','field_start','jei_information']){
    const pack=assemble({...config,modules:{...config.modules,[key]:false}});
    assert.deepEqual(inspect(pack),[],key);
    if(['base_depot','station_demand','task_lists'].includes(key))
      assert(pack.jeiInfo.get('minecraft:ender_chest').lines.some(line=>line.includes('快补')));
  }
});
test('only a focused, verified, same-destination parcel forecast can issue a private tracking suggestion',()=>{
  ordered(java('StationSurvey'),'TaskParcels.scan(p,menu,jobs)','TaskStock.count(job,found).sealed()','dedicated.getOrDefault(Job.TRIP,Map.of())');
  ordered(java('BatchDesk'),'report.match()!=null','line.row().job==StationPlan.Job.TRIP','report.tripParcels(),line.row().picked');
  ordered(java('TaskDesk'),'report.match()!=null','boxes.sealed(),row.picked');
  const desk=java('TransitDesk');
  ordered(desk,'static Match match','data.contains(JourneyBook.LIVE)','j.mode()!=job.mode()','j.extended()!=job.extended()',
    'TravelRecord.find','PackingPlan.inspect','JourneyBalance.plan','ReturnOrder.current');
  ordered(desk,'void show','offers.forget','ReturnOrder.finished','if(order!=null)','order.view','ReturnOrder.increase','offers.preview','trip track ');
  ordered(java('StationTrip'),'row.picked=','ReturnOrder.postpone','new ProvisionOrder');
  for(const name of ['ReturnOrder','TransitDesk']){
    assert.doesNotMatch(java(name),/setItem\(|giveExperience|getBlockEntity\(|getChunk\(|getCapability|SupplyTeams|TickEvent|ServerTick|setChanged\(|getAllPlayers/);
  }
});
test('a cancellation invalidates the pending open and old receipts cannot settle a replacement',()=>{
  ordered(java('TransitDesk'),'ReturnOrder.cancel','SupplyRefill.disarm','offers.take','SupplyRefill.demand','offer.confirm','SupplyRefill.disarm');
  ordered(java('JourneyDesk'),'data.put(LIVE','JourneyLog.attach','TravelDesk.begin','ReturnOrder.leave','SupplyRefill.disarm');
  ordered(java('TaskDesk'),'offers.reset','offers.forget');
  ordered(java('ResupplyIntent'),'slip.resolve','ReturnOrder.requireCurrent','order.claim(ceiling)');
  ordered(java('SupplyRefill'),'need=reserved','slip.limit','new ResupplyIntent','requests.arm','public static void open',
    'intent.check','!valid(p,menu,pos,BARREL)','current=demand','current=reserved','intent.limit(current)','RefillPlan.build',
    'if(plan.moved.empty())','intent.check','ReturnOrder.Change.prepare','plan.moved','plan.apply(access)','delivery.publish','menu.broadcastChanges');
  ordered(java('ReturnOrder'),'boolean publish','Outcome.APPLIED','before.write().equals','data.remove(KEY)','data.put(KEY');
});
