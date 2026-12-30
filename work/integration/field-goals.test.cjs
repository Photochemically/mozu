'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const current=release(59),prior=release(58);
const key='kubejs/data/expedition/expedition_exchange/goals.json';
const ui=src('GoalDesk'),reader=src('GoalSurvey'),index=src('GoalRoster');
const folder=path.join(__dirname,'../l13/bridge/src/main/resources/data/expedition_bridge/expedition_dungeons');

test('0.58 remains reproducible and removing goals restores the preceding pack exactly',()=>{
  const {modules,version}=require('../../outputs/联动试用版-v0.58.0/模块清单.json');
  const rebuilt=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.58.0/文件清单.json').files;
  assert.equal(rebuilt.files.size,files.length);
  for(const r of files)assert.equal(createHash('sha256').update(rebuilt.files.get(r.path).content).digest('hex'),r.sha256,r.path);
  assert.deepEqual(release(59,{field_goals:false}).files,prior.files);
  assert.deepEqual([...current.files.keys()].filter(k=>!prior.files.has(k)),[key]);
  for(const [name,value] of prior.files)if(!name.endsWith('.js'))assert.deepEqual(current.files.get(name),value,name);
  for(const field of ['items','recipes','book','materials'])assert.deepEqual(current[field],prior[field]);
});
test('map help follows the route switch and every optional journal combination, without a required trip',()=>{
  for(let i=0;i<64;i++){
    const field_goals=!!(i&1),field_departure=!!(i&2),field_bestiary=!!(i&4),
      field_discoveries=!!(i&8),limbo_trial=!!(i&16),jei_information=!!(i&32);
    const pack=release(59,{field_goals,field_departure,field_discoveries,field_bestiary,limbo_trial,
      jei_information,field_journey:false,field_haul:false,field_logistics:false});
    const on=field_goals && field_departure && (field_discoveries || field_bestiary || limbo_trial);
    assert.equal(pack.files.has(key),field_goals);
    assert.equal(pack.jeiInfo.has('minecraft:map'),on && jei_information);
    assert.equal(pack.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('探索目标'),on);
  }
});
test('only known budgeted maps inform routes and the shipping gate remains off',()=>{
  const actual=[];
  for(const file of fs.readdirSync(folder).filter(k=>k.endsWith('.json'))){
    const doc=JSON.parse(fs.readFileSync(path.join(folder,file),'utf8'));
    if(file==='settings.json')assert.equal(doc.enabled,false);
    if(!doc.encounter_budget)continue;
    assert.equal(doc.target,'dungeons_arise:'+file.slice(0,-5));
    assert.equal(doc.provider,'wda');
    assert(fs.statSync(path.join(folder,file)).size<=65536);
    actual.push(file.slice(0,-5));
  }
  const keys=Array.from(index.matchAll(/"([a-z_]+)",Mode\.(RUIN|PATH)/g),m=>m[1]);
  assert.equal(keys.length,8);
  assert.deepEqual(keys.sort(),actual.sort());
  assert.doesNotMatch(index,/native_abilities|respawn_roster|mechanics\.json|loot_table/);
  assert.match(reader,/reset\(\);[\s\S]*isLoaded\("expedition_bridge"\)[\s\S]*GoalRoster\.load/);
  assert.match(reader,/expedition_bridge:expedition_dungeons\//);
  assert.match(reader,/readNBytes\(65537\)/);
  assert.match(src('Exchange'),/GoalSurvey\.reload\(manager\)[\s\S]+GoalSurvey\.reset\(\)/);
});
test('the short plan, long plan, overview and journey receipt have a way back',()=>{
  const departure=src('DepartureDesk');
  for(const c of ['GoalDesk.route(m,true)','GoalDesk.route(m,false)','GoalDesk.commands()','GoalDesk.shortcut(p,selected,extended)'])
    assert(departure.includes(c),c);
  assert(src('JourneyDesk').includes('GoalDesk.link(j.mode(),j.extended())'));
  for(const c of ['path(mode,extended)','TripCrew.key(mode,extended)','IntegerArgumentType.integer(1,64)','Math.min(total,page)'])
    assert(ui.includes(c),c);
  assert.doesNotMatch(ui,/JourneyLog\.eligible|\.refillSeconds\(|\.haulPage\(/);
});
test('projection never names unseen entities or points at unvisited site pages',()=>{
  assert.match(index,/case UNKNOWN -> unknown\+\+;[\s\S]*case SEEN -> known\.add/);
  assert.match(ui,/if\(stop\.known\(\)==null\)\{hidden\+\+;rumors\.add\(stop\.rumor\(\)\);continue;\}[\s\S]*known\(stop\.known\(\)\)/);
  assert.match(ui,/for\(var animal:study\.revisit\(\)\)[\s\S]+BestiaryDesk\.name\(id\)/);
  assert.match(ui,/for\(var k:info\.found\(\)\)[^\n]+k\.name/);
  assert.match(ui,/for\(var k:info\.earned\(\)\)[^\n]+k\.creature/);
  assert.doesNotMatch(ui,/\.getBlockPos\(|\.getSeed\(|\.getX\(|\.getZ\(|limbo map|limbo rules|limbo relics|\.warning\(|\.story\b|\.hint\(|\.lore\b|\.pairs\b|Section\.values\(\).*literal\(/);
  assert.match(src('GoalBook'),/state==Status\.LOCKED \|\| state==Status\.INVALID\?null:r/);
  const tips=current.jeiInfo.get('minecraft:map').lines.join(' ');
  for(const word of ['剪去足音','井绳末端','退潮以后','叫门的','捧脸的','丧铃鹿','灯腹蛾','跟脚客'])
    assert(!tips.includes(word));
});
test('no new world probes, per-tick storage, claims, teleport, item movements, or command-side data changes',()=>{
  for(const name of ['GoalDesk','GoalRoster','GoalBook','GoalLimbo','GoalSurvey']){
    assert.doesNotMatch(src(name),/getChunk|getBlockEntity|getBlockState|findNearest|locateStructure|\.getSeed\(|\.getGameTime\(|@SubscribeEvent|TickEvent|\.teleport|\.setItem\(|\.grow\(|\.shrink\(|getPersistentData|\.getOrCreateTag|\.putString\(|\.putInt\(|\.deliver\(|\.deliverTo\(|\.award\(|\.collect\(|\.copy\(|\.sendToAll|\.getAllPlayers|\.getEntities|\.getPlayers\(|limbo book confirm|traces copy/,name);
  }
  assert.match(ui,/!\(p instanceof FakePlayer\)[\s\S]*getPlayer\(p\.getUUID\(\)\)==p/);
  assert.match(reader,/GoalBook.read\(loaded\.discovery\(\),tag,owner,valid,leads,bag\)/);
  assert.match(reader,/Bestiary\.Journal\.load\(tag,owner\)/);
  assert.match(src('DiscoveryDesk'),/static Component offer\(Relic r\)[\s\S]+SUGGEST_COMMAND[\s\S]+traces relics [\s\S]+private static int collect/);
});
test('paper clues match the actual record paths and registered map item',()=>{
  const {archive}=require('../l13/audit-lib.cjs');
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const vanilla=archive(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  assert(vanilla.read('assets/minecraft/models/item/map.json').length>0);
  assert.match(src('LimboField'),/Items\.TORCH.*Items\.SOUL_TORCH.*Items\.LANTERN.*Items\.SOUL_LANTERN/);
  assert.match(src('LimboField'),/outcome==Outcome\.FOUND && record\(tag,o\.kind\)/);
  assert.match(src('BestiaryDesk'),/journal\.rank\(id\)==Rank\.UNKNOWN\)return fail/);
  assert.match(src('DiscoveryDesk'),/\.copy\(before,leads,carried\(p\)\)/);
});
