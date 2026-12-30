'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const {archive}=require('../l13/audit-lib.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const live=release(62),prior=release(61);
const key='kubejs/data/expedition/expedition_exchange/outlook.json';
const desk=src('OutlookDesk'),study=src('OutlookResearch'),history=src('OutlookHistory'),plan=src('OutlookPlan');

test('0.61 still reproduces and opting out removes only the new policy and its two hints',()=>{
  const {modules,version}=require('../../outputs/联动试用版-v0.61.0/模块清单.json');
  const built=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.61.0/文件清单.json').files;
  assert.equal(built.files.size,files.length);
  for(const row of files)assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.deepEqual(release(62,{field_outlook:false}).files,prior.files);
  assert.deepEqual([...live.files.keys()].filter(k=>!prior.files.has(k)),[key]);
  for(const k of ['items','recipes','book','materials'])assert.deepEqual(live[k],prior[k]);
  for(const [p,f] of prior.files)if(!p.endsWith('.js'))assert.deepEqual(live.files.get(p),f,p);
});
test('optional paper help follows the personal goals and works without history or a party',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const vanilla=archive(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  assert(vanilla.read('assets/minecraft/models/item/paper.json').length>0);
  for(let n=0;n<64;n++){
    const field_outlook=!!(n&1),field_goals=!!(n&2),field_departure=!!(n&4),jei_information=!!(n&8);
    const source=['none','field_discoveries','field_bestiary','limbo_trial'][n>>4];
    const built=release(62,{field_outlook,field_goals,field_departure,jei_information,
      field_journey:false,field_notes:false,field_logistics:false,field_coordination:false,field_haul:false,
      field_discoveries:source==='field_discoveries',field_bestiary:source==='field_bestiary',limbo_trial:source==='limbo_trial'});
    const active=field_outlook && field_departure && field_goals && source!=='none';
    assert.equal(built.files.has(key),field_outlook);
    assert.equal(built.jeiInfo.has('minecraft:paper'),active && jei_information);
    assert.equal(built.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('/mozu trip next'),active);
  }
});
test('the personal route and both return screens offer live replanning',()=>{
  for(const name of ['JourneyDesk','TravelDesk','HaulDesk','DiscoveryDesk','GoalDesk'])
    assert.match(src(name),/OutlookDesk\.link\(/,name);
  assert.match(src('DepartureDesk'),/root\.then\(OutlookDesk\.commands\(\)\)/);
  assert.match(desk,/!GoalDesk\.eligible\(p\)/);
  assert.match(desk,/GoalSurvey\.leads\(p,valid\)/);
  assert.match(desk,/TripCrew\.key\(r\.mode\(\),longer\)/);
  assert.match(desk,/GoalDesk\.link\(r\.mode\(\),longer\)/);
  assert.match(history,/JourneyBook\.get\(tag,owner,true\)/);
  assert.match(history,/TravelRecord\.find\(tag,trip,true\)/);
  assert.match(history,/TravelView\.LAST.report/);
  assert.match(study,/data\.copy\(before,personal,bag\)/);
  assert.match(study,/GoalBook\.plan\(data,tag,after,valid,personal,Set\.of\(\)\)/);
  assert.match(desk,/GoalLimbo\.read\(tag,/);
});
test('suggestions do not act for a player or expose the unknown',()=>{
  for(const code of [desk,study,history,plan]){
    assert.doesNotMatch(code,/\.getInventory\(|getPersistentData|\.put(Int|Boolean|String|UUID)\(|\.write\(|\.deliver|\.award|\.getPlayers\(|\.getSeed\(|\.getChunk|\.getBlock|\.sendToAll|\.teleport|\.getEntities|@SubscribeEvent|TickEvent|CrewPlan|SupplyTeams|RUN_COMMAND|SupplyRefill|\.setItem\(|\.getOrCreateTag\(/);
  }
  assert.match(desk,/SUGGEST_COMMAND,"\/mozu traces copy"/);
  assert.doesNotMatch(desk,/\.reveal\(|\.choices\(|\.hint\(|\.pairs\b|\.story\b|BestiaryDesk\.name|traces relics|\.unknown\(\)\.toString/);
  assert.match(desk,/stop\.known\(\)!=null && stop\.needsWork\(\)/);
  assert.match(study,/personal\.retainAll\(valid\)/);
  assert.match(study,/state==Status\.READY\)rewards\.add\(new Reward\(null,r\.node,r,false\)\)/);
  const info=live.jeiInfo.get('minecraft:paper').lines.join(' ');
  for(const word of ['剪去足音','井绳末端','退潮以后','叫门的','捧脸的','丧铃鹿','灯腹蛾','跟脚客'])
    assert(!info.includes(word));
});
