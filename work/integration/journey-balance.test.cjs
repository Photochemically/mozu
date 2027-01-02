'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const {assemble}=require('./build.cjs'),config=require('./config.json');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const ordered=(s,...steps)=>{
  let pos=0;
  for(const step of steps){
    const at=s.indexOf(step,pos);
    assert(at>=pos,'missing or out of order: '+step);
    pos=at+step.length;
  }
};
test('barrel and ender chest explain the same personal quote with no dangling hints in a reduced pack',()=>{
  const hints=b=>['minecraft:barrel','minecraft:ender_chest'].filter(id=>b.jeiInfo.get(id)?.lines.some(t=>t.includes('快补')));
  const live=assemble();
  assert.equal(hints(live).length,2);
  const end=live.jeiInfo.get('minecraft:ender_chest').lines.join(' ');
  for(const s of ['trip status','trip return','trip log','亲自开箱'])assert(end.includes(s));
  for(const disabled of [['field_start'],['field_notes'],['field_journey'],['field_departure'],['field_logistics'],['field_goals'],
    ['field_discoveries','field_bestiary','limbo_trial'],['jei_information']]){
    const modules={...config.modules,...Object.fromEntries(disabled.map(id=>[id,false]))};
    assert.deepEqual(hints(assemble({...config,modules})),[],disabled.join(','));
  }
});
test('use counters precede a single queued inventory read and no threshold comparison survives',()=>{
  const log=java('JourneyLog');
  ordered(log,'live.use(use)','ledger.put(LIVE,next.write())','!next.notified(use)','p.server.tell','p.level()==level','checkEmpty(p,key,use,count)');
  ordered(log,'private static void checkEmpty','!eligible(p)','!JourneyDesk.clearHands','live.key().equals(key)','DepartureBag.supplies',
    'JourneyBalance.depleted','plan.powder()','notifiedOnce','sendSystemMessage');
  assert(!log.includes('spent==carried'));
  assert(!log.includes('start().carried()'));
});
test('return record stays historical and preparation is projected only while current and after hands are clear',()=>{
  const s=java('JourneyDesk');
  ordered(s,'boolean current=page==1','!ledger(p).contains(LIVE)','if(current && clearHands(p))','DepartureBag.personal','if(!closed)j=j.finish',
    'JourneyBalance.flows(j)','if(bag!=null)goalStatus');
  ordered(s,'private static void goalStatus','TravelRecord.find','PackingPlan.inspect','HaulBag.supplies','JourneyBalance.plan',
    'TransitDesk.status','!quick.empty()','!p.getAbilities().instabuild','new JourneySlip','trip catchup ');
  assert(!s.includes('回程时按通用量'));
});
test('opening cannot broaden a displayed quote and cannot spend from stale or unpaired notes',()=>{
  const s=java('SupplyRefill');
  ordered(s,'static int quoted','disarm(p)','JourneySlip.parse','slip.resolve','return goal','ResupplyIntent.active',
    'var need=demand','slip.limit(need)','new ResupplyIntent','requests.arm');
  ordered(s,'public static void open','requests.claim','intent.check','current=demand','intent.slip()','intent.limit(current)',
    'RefillPlan.build','intent.check','plan.apply(access)','Outcome.APPLIED && receipt!=null','menu.broadcastChanges');
  ordered(java('ResupplyIntent'),'owner.equals(player)','slip.resolve','match.trip().mode()','match.focus()==focus');
  ordered(java('JourneySlip'),'root.contains(JourneyBook.LIVE)!=closed','JourneyBook.get','key.equals(book.key())','TravelRecord.find','notes!=null');
});
test('new per-trip data never stores item details, locations, party information or a pending withdrawal',()=>{
  for(const id of ['JourneyBalance','JourneyBook','JourneySlip','JourneyLog','JourneyDesk']){
    const text=java(id);
    for(const word of ['TickEvent','getAllPlayers','SupplyTeams','getBlockEntity(','setItem(','giveExperience','getChunk('])
      assert(!text.includes(word),id+' '+word);
  }
  for(const word of ['JourneySlip','ResupplyIntent','BlockPos','ItemStack','ServerPlayer'])assert(!java('JourneyBook').includes(word));
  for(const id of ['CrewDesk','TripCrew','CrewPersonal','SupplyTeams'])assert(!java(id).includes('JourneyBalance'));
});
