'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const {archive}=require('../l13/audit-lib.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const live=release(61),prior=release(60);
const key='kubejs/data/expedition/expedition_exchange/notes.json';
const desk=src('TravelDesk'),report=src('TravelReport'),frame=src('TravelFrame');

test('0.60 still reproduces and opting out removes only the new policy and its two hints',()=>{
  const {modules,version}=require('../../outputs/联动试用版-v0.60.0/模块清单.json');
  const built=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.60.0/文件清单.json').files;
  assert.equal(built.files.size,files.length);
  for(const row of files)assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.deepEqual(release(61,{field_notes:false}).files,prior.files);
  assert.deepEqual([...live.files.keys()].filter(k=>!prior.files.has(k)),[key]);
  for(const k of ['items','recipes','book','materials'])assert.deepEqual(live[k],prior[k]);
  for(const [p,f] of prior.files)if(!p.endsWith('.js'))assert.deepEqual(live.files.get(p),f,p);
});
test('feather and its help require the journal, one readable source and the departure menu',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const vanilla=archive(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  assert(vanilla.read('assets/minecraft/models/item/feather.json').length>0);
  for(let i=0;i<32;i++){
    const field_notes=!!(i&1),field_journey=!!(i&2),field_departure=!!(i&4),jei_information=!!(i&8);
    const book=i&16?['field_bestiary','field_discoveries','limbo_trial'][i%3]:null;
    const output=release(61,{field_notes,field_journey,field_departure,jei_information,
      field_haul:false,field_goals:false,field_coordination:false,
      field_discoveries:book==='field_discoveries',limbo_trial:book==='limbo_trial',field_bestiary:book==='field_bestiary'});
    const active=field_notes && field_departure && field_journey && !!book;
    assert.equal(output.files.has(key),field_notes);
    assert.equal(output.jeiInfo.has('minecraft:feather'),active && jei_information);
    assert.equal(output.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('/mozu trip notes'),active);
  }
});
test('the original journey is validated first and a failed close never publishes field notes',()=>{
  const j=src('JourneyDesk');
  assert.match(j,/data\.put\(LIVE,entry.write\(\)\);\s+JourneyLog.attach\(p,data\);\s+TravelDesk.begin\(p,data,entry,focus\)/);
  assert.match(j,/if\(!close\(data,.*return fail\(p,.*\s+TravelDesk.finish\(p,data,live\)/);
  assert.match(j,/TravelDesk.summary\(p,j,closed\)/);
  assert.match(src('GoalDesk'),/TravelDesk.aimLink\(mode,extended\)/);
  assert.match(src('HaulDesk'),/trip notes last 1 /);
  assert.match(desk,/active && view==TravelView.LATER/);
  assert.match(desk,/TravelView.LAST\?null:capture/);
  assert.match(desk,/view.matches\(trip,key\)/);
  assert.match(desk,/p\.getUUID\(\),view.closed\(\)/);
});
test('no team access, passive polling, material accounting or delivery when comparing records',()=>{
  for(const code of [desk,frame,report,src('TravelRecord'),src('TravelView')]){
    assert.doesNotMatch(code,/CrewPlan|SupplyTeams|SupplyRefill|@SubscribeEvent|TickEvent|broadcast|\.getInventory\(|\.level\(|\.deliver|setItem|giveExperience|\.snapshot\(|\.getPlayers\(|\.getPersistentData\(/);
  }
  for(const name of ['CrewPlan','CrewDesk','SupplyTeams','JourneyBook'])
    assert.doesNotMatch(src(name),/Travel(Frame|Record|Report|View|Desk)/);
  assert.doesNotMatch(desk,/\.put\(|\.remove\(|\.putString\(|\.claim\(|EntityArgument|\.getPlayer\(/);
  assert.doesNotMatch(desk,/action\([^;]*\bclaim\b|\.append\(key\)|Component\.literal\(g\.key\(\)\)/);
  assert.match(desk,/if\(BestiaryDesk.present\(key\)\)/);
  assert.match(frame,/Claims.status/);
  assert.match(report,/Topic.PROGRESS,prior/);
});
