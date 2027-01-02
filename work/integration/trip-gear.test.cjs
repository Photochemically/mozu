'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {assemble}=require('./build.cjs'),config=require('./config.json'),{plain}=require('./guide.cjs');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const current=assemble();
test('departure advice leaves loot, existing advancement requirements, recipe yields and target rows intact',()=>{
  const before=require('../../outputs/联动试用版-v0.92.0/文件清单.json').files;
  assert.equal(current.files.size,before.length);
  const changed=before.filter(f=>crypto.createHash('sha256').update(require('./asset-history.cjs').withLegacyToast(current,f.path)).digest('hex')!==f.sha256);
  assert.deepEqual(changed.map(f=>path.basename(f.path)).sort(),['expedition_guide.js','expedition_items.js','expedition_jei.js','expedition_tooltips.js']);
});
test('the compact anvil page links to a real optional gear command only with the required modules',()=>{
  const use=build=>(build.book?.pages??[]).map(plain).filter(p=>p.includes('/mozu trip dive gear'));
  assert.equal(use(current).length,1);
  assert.match(use(current)[0],/gear compare[\s\S]*穿好/);
  assert(current.jeiInfo.get('minecraft:spyglass').lines.some(s=>s.includes('看穿戴')));
  for(const id of ['field_start','arcane_tempering','milestone_choices','field_path']){
    assert.deepEqual(use(assemble({...config,modules:{...config.modules,[id]:false}})),[],id);
  }
  const command=java('DepartureDesk');
  for(const size of ['false','true'])assert(command.includes('TripGearDesk.route(m,'+size+')'));
});
test('only actual worn slots and the active kit affect the personal view without mutations or passive queries',()=>{
  const wear=java('TripWear'),ui=java('TripGearDesk');
  assert.match(wear,/getItemBySlot\(slot\)[\s\S]*RepairWatch.safe\(stack\)[\s\S]*var copy=stack.copy\(\)[\s\S]*copy.getEnchantmentLevel/);
  assert.doesNotMatch(wear,/getMainHandItem|getOffhandItem|getInventory|setTag\(|getOrCreateTag/);
  assert.doesNotMatch(ui+wear+java('TripGear'),/\.shrink\(|\.grow\(|\.setItem\(|\.setTag\(|\.award\(|\.broadcastChanges\(|TickEvent|\.arm\(|\.deliver\(|getBlockEntity\(|\.addEffect\(/);
  assert.match(ui,/outfit\.uncertain\(\)[\s\S]*outfit\.urgent\(\)[\s\S]*!gap\.empty\(\)[\s\S]*return upgrade\(/);
  assert.match(java('TemperReceipt'),/plan==null\)return[\s\S]*TripGear\.route[\s\S]*穿上再查/);
});
test('personal production, restock, workshops and brewing follow the same target, with unchanged handoff ceilings',()=>{
  for(const [id,patterns] of Object.entries({
    PackingDesk:['plan.target(inv.target(','TripGearDesk.summary'],
    HaulBag:['next.target(bag.target(','var target=bag.target('],
    DepartureCheck:['bag.gear.adjust(mode,JourneyLog.target('],
    SupplyRefill:['full,DepartureBag.personal(p,mode)','new DepartureBag(p,mode==Mode.DIVE)','current=bag.target(','intent.limit(current)'],
    SourceDesk:['DepartureBag.personal(p,stop.kit())','bag.target(kit,true)'],
    StationSurvey:['bag.target(mode,selection.extended())','bag.target(mode,journey.extended())'],
    BrewDesk:['bag.goal(med.ration.mode,longer)'],
    MarketDesk:['pack.goal(med.ration.mode,goal.longer())','pack.goal(FieldKits.Mode.DIVE,goal.longer())','String ext=longer?'],
    JourneyDesk:['DepartureBag.personal(p,j.mode())','bag.target(j.mode(),j.extended())','HaulBag.supplies(p,plan,bag)','bag.goal(f.mode,j.extended())']
  })){
    for(const part of patterns)assert(java(id).includes(part),id+' '+part);
  }
  assert.doesNotMatch(java('MarketDesk'),/ext=coast\.target\(\)==/);
  assert.doesNotMatch(java('JourneyLog'),/TripWear|TripGear/);
});
test('team shopping does not export abilities or borrow another member’s oxygen',()=>{
  assert.match(java('SupplyDesk'),/List.of\(p\),false\)[\s\S]*if\(!shared\)[\s\S]*members.size\(\)!=1[\s\S]*bags.get\(0\).goal/);
  assert.match(java('TripCrew'),/SupplyDesk\.report\(p,g.mode\(\),g.extended\(\),members,true\)/);
  assert.doesNotMatch(java('CrewDesk')+java('CrewBill')+java('CrewPersonal')+java('SupplyTeams'),/TripWear|TripGear|StudyUseProbe/);
});
