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
test('turning off workshop lighting reproduces 0.64 including the full prior guide and all file hashes',()=>{
  const previous=release(64),current=release(65,{industrial_lighting:false,hanging_lights:false});
  assert.deepEqual(current.files,previous.files);
  assert.deepEqual(current.modules,previous.modules);
  const {modules,version}=require('../../outputs/联动试用版-v0.64.0/模块清单.json');
  const old=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.64.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  for(const row of saved)
    assert.equal(createHash('sha256').update(old.files.get(row.path).content).digest('hex'),row.sha256,row.path);
});

test('route preview and the paired current check exit before material estimates or transfers',()=>{
  const entry=src('DepartureDesk'),desk=src('PackingDesk');
  for(const command of ['currentCheck()','check(m,false)','check(m,true)'])
    assert(entry.includes('PackingDesk.'+command));
  order(desk,'!GoalDesk.eligible(p)','!JourneyDesk.clearHands(p)','JourneyBook.get(root,p.getUUID(),false)',
    'JourneyBook.get(root,p.getUUID(),true)','TravelRecord.find(root,trip,live==null)',
    'focus!=notes.focus()','!TravelDesk.accepts(mode,focus)','PackingPlan.inspect(p','new DepartureBag',
    'if(view==Page.CHECK)','report(p,plan,inventory,live!=null,false)','return 1;','HaulBag.inspect');
  const core=src('DepartureCheck');
  order(core,'JourneyLog.target','JourneyLog.stock(bag,mode)','CrewPersonal.Kit.read(bag)','bag.air','target.missing(carried)');
  assert.doesNotMatch(core,/SupplyTeams|HaulBag|ProvisionOrder|SupplyRefill|\.made\(|afterFluid|\.planner\(/);
  assert.doesNotMatch(desk+core,/(?:root|ledger|data|tag)\.put(?:UUID|String|Int)?\(|\.setItem\(|\.give\(|\.shrink\(|\.arm\(|\.award\(|\.broadcastChanges\(/);
  assert.match(src('DepartureBag'),/Items\.BRUSH\) && !FieldWear\.usable\(s\.copy\(\)\)\)continue/);
});
test('optional warning after successful start uses that same bag, and cannot cancel the trip',()=>{
  const journey=src('JourneyDesk'),desk=src('PackingDesk');
  const start=journey.slice(journey.indexOf('private static int begin'),journey.indexOf('private static int finish'));
  assert.equal((start.match(/new DepartureBag/g)||[]).length,1);
  order(start,'!clearHands(p)','JourneyLog.snapshot(p,m,bag)','data.put(LIVE','TravelDesk.begin','SupplyRefill.disarm',
    'PackingDesk.leaving(p,entry,bag,focus)','return 1;');
  order(desk,'static void leaving','if(!enabled())return','TravelRecord.find(ledger(p),entry,false)',
    'notes.focus()!=focus','report(p,plan,bag,true,true)','catch(RuntimeException | LinkageError',
    'if(automatic && result.ready())return','if(!automatic)','if(!live)','照常出发');
  const travel=src('TravelDesk'),begin=travel.slice(travel.indexOf('static void begin'),travel.indexOf('static void finish'));
  assert.equal((begin.match(/sendSystemMessage/g)||[]).length,1);
  order(begin,'var receipt','if(enabled())','TravelRecord.begin','if(captured)','p.sendSystemMessage(receipt');
});
test('links preserve the selected focus, and the current journey never silently switches to ALL',()=>{
  const desk=src('PackingDesk'),journey=src('JourneyDesk');
  assert.match(desk,/\+" check "\+plan\.focus\(\)\.key\(\)/);
  assert.match(desk,/path\+" line "\+f\.key\(\)/);
  assert.match(desk,/path\+" start"\+\(f==Focus.ALL\?"":" "\+f\.key\(\)\)/);
  assert.match(src('SupplyRefill'),/key\+" check "\+intent\.focus\(\)\.key\(\)/);
  order(journey,'if(active && PackingDesk.enabled())','"trip check"','if(!active && PackingDesk.enabled())','key+" check"');
});
