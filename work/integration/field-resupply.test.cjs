'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {release}=require('./asset-history.cjs');
const {assemble}=require('./build.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
function order(code,...markers){
  let i=-1;
  for(const marker of markers){
    i=code.indexOf(marker,i+1);
    assert(i>=0,marker);
  }
}
test('0.64 preserves recipes, values, switches and the exact 0.63 release',()=>{
  const previous=release(63),current=release(64);
  assert.deepEqual(current.files,previous.files);
  assert.deepEqual(current.modules,previous.modules);
  const {modules,version}=require('../../outputs/联动试用版-v0.63.0/模块清单.json');
  const old=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.63.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  for(const row of saved)
    assert.equal(createHash('sha256').update(old.files.get(row.path).content).digest('hex'),row.sha256,row.path);
});
test('one protected bill drives personal production, split, in-progress status and refill',()=>{
  const bag=src('HaulBag'),desk=src('PackingDesk'),line=src('SupplyDesk');
  for(const name of ['static ResupplyPlan supplies','static HaulBag inspect(ServerPlayer p,JourneyBook trip,PackingPlan']){
    order(bag.slice(bag.indexOf(name)),'collect(p,','next.target(','protect(base,bag,mode,target,next)',
      'ResupplyPlan.reserve(','SupplyDesk.routes(p,mode)');
  }
  order(bag,'next.tools','SampleCover.select','planner.packed','ResupplyPlan.reserve','PackingTool.prepare','planner.finish');
  order(src('ResupplyPlan'),'planner.ordinary()','new ProvisionOrder(mode','order.assigned','order.grind','Reason.POWDER',
    'Reason.MEAL','order.afterFluid','Reason.FLUID');
  assert.match(src('JourneyDesk'),/TravelRecord\.find[\s\S]*HaulBag\.supplies[\s\S]*trip pack line/);
  order(desk,'!TripCrew.enabled()','TravelRecord.find','focus!=notes.focus()','PackingPlan.inspect','HaulBag.inspect','SupplyDesk.personal');
  assert.match(line,/PackingDesk\.production/);
  assert.match(line,/process\(p,plan\.mode\(\),order,plan\.routes\(\),0,1\)/);
  assert.match(desk,/request\+" full"/);
  assert.match(desk,/s\.afterFluid\(\)\.meals\(\)/);
  assert.match(desk,/!p\.getAbilities\(\)\.instabuild/);
});
test('goal refill rechecks consent before spending, counts only committed withdrawals and reports partial transfers',()=>{
  const s=src('SupplyRefill'),open=s.slice(s.indexOf('public static void open('));
  order(s,'private static int goal','disarm(p)','!JourneyLog.eligible','instabuild','!JourneyDesk.clearHands',
    'ResupplyIntent.active','demand(p','if(need.empty())','new ResupplyIntent','requests.arm');
  order(open,'requests.claim','!valid(p,menu,pos)','intent.check','current=demand','intent.limit(current)',
    'RefillPlan.build','!valid(p,menu,pos)','intent.check','live.refill(plan.withdrawals())','plan.apply(access)',
    'Outcome.APPLIED && receipt!=null','data.put(JourneyBook.LIVE','menu.broadcastChanges()');
  for(const flag of ['!PackingDesk.enabled()','!TripCrew.enabled()','!TravelDesk.accepts','plan.unavailable',
    'plan.noSpace','current.missing(need)','HaulBag.supplies','intent.full()'])assert(s.includes(flag),flag);
  order(src('ResupplyIntent'),'TravelRecord.find','require(notes!=null && notes.focus()==focus',
    'live.mode()==mode && live.extended()==extended','return live.key()');
});
test('preview and ceilings do not persist, watch ticks, expose target names or control team inventory',()=>{
  for(const file of ['ResupplyIntent','ResupplyPlan','PackingDesk','SupplyDesk','RefillRequests']){
    assert.doesNotMatch(src(file),/SupplyTeams|SupplyRefill\.|\.getPersistentData\(|\.putUUID\(|\.putString\(|\.putInt\(|\.setItem\(|\.shrink\(|\.give\(|\.award\(|\.broadcast|\.getChunk\(|\.getBlockEntity\(|\.reveal\(|\.hint\(|\.getEntities|TickEvent|@SubscribeEvent/);
  }
});
