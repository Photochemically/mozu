'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const {archive}=require('../l13/audit-lib.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const live=release(60),prior=release(59);
const key='kubejs/data/expedition/expedition_exchange/coordination.json';
const desk=src('CrewDesk'),plan=src('CrewPlan'),teams=src('SupplyTeams'),personal=src('CrewPersonal');

test('0.59 still reproduces and opting out removes only the new policy and its two hints',()=>{
  const {modules,version}=require('../../outputs/联动试用版-v0.59.0/模块清单.json');
  const built=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.59.0/文件清单.json').files;
  assert.equal(built.files.size,files.length);
  for(const row of files)assert.equal(createHash('sha256').update(built.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.deepEqual(release(60,{field_coordination:false}).files,prior.files);
  assert.deepEqual([...live.files.keys()].filter(k=>!prior.files.has(k)),[key]);
  for(const k of ['items','recipes','book','materials'])assert.deepEqual(live[k],prior[k]);
  for(const [p,f] of prior.files)if(!p.endsWith('.js'))assert.deepEqual(live.files.get(p),f,p);
});
test('team menu help only when a temporary group can be created and independent of the personal journal',()=>{
  for(let i=0;i<32;i++){
    const field_coordination=!!(i&1),field_logistics=!!(i&2),field_departure=!!(i&4),
      field_goals=!!(i&8),jei_information=!!(i&16);
    const output=release(60,{field_coordination,field_logistics,field_departure,field_goals,jei_information,
      field_bestiary:false,field_discoveries:false,limbo_trial:false,field_journey:false,field_finds:false,field_haul:false});
    assert.equal(output.files.has(key),field_coordination);
    const active=field_coordination && field_logistics && field_departure;
    assert.equal(output.jeiInfo.has('minecraft:white_banner'),active && jei_information);
    assert.equal(output.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('/mozu trip plan'),active);
  }
});
test('banner, two reading tools and the brush exist in the pinned game and match observation',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const vanilla=archive(path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  for(const id of ['white_banner','book','writable_book','brush','spyglass','compass'])
    assert(vanilla.read('assets/minecraft/models/item/'+id+'.json').length>0,id);
  assert.match(src('BestiaryWatch'),/Items\.BOOK.*Items\.WRITABLE_BOOK/);
  for(const file of [personal,src('GoalDesk')])assert.match(file,/minecraft:book.*minecraft:writable_book/);
  assert.match(src('DepartureBag'),/personal && FieldSurvey\.compass\(s\)/);
});
test('read-only command surface keeps personal records out of public views and does not send invitations',()=>{
  for(const name of ['CrewDesk','CrewPlan','CrewRules','CrewBill','CrewPersonal','TripCrew','SupplyTeams']){
    // Exclude standalone comments such as "No ... chat broadcast". Keep inline calls in the scan.
    const code=src(name).split('\n').filter(line=>!/^\s*(?:\/\/|\/\*\*.*\*\/\s*$)/.test(line)).join('\n');
    assert.doesNotMatch(code,/getPersistentData|getOrCreateTag|\.shrink\(|\.setItem\(|\.give\(|\.addItem\(|TickEvent|broadcast|EntityArgument|addFreshEntity|\.drop\(|\.teleport|\.getAllPlayers\(|\.award\(|\.getBlockPos\(|\.getChunk\(|saveData|\.sendToAll|\.getX\(|\.getZ\(/,name);
  }
  for(const name of ['CrewPlan','CrewBill','CrewRules','SupplyTeams'])
    assert.doesNotMatch(src(name),/ServerPlayer|ItemStack|GoalBook|GoalRoster|\.ledger\(|Bestiary|\.journal\(|\.getInventory\(|Component\.|CompoundTag/);
  assert.doesNotMatch(desk,/\.code\(|\.ledger\(|\.study\(|\.journal\(|GoalSurvey|\.patterns\(|\.present\(|\.getInventory\(|greedyString|\.getItem\(/);
  for(const line of (desk+personal).split('\n').filter(l=>l.includes('.sendSystemMessage(')))assert.match(line,/^\s*(?:if\(.*\))?p\.sendSystemMessage\(/);
  assert.match(desk,/case ME -> CrewPersonal\.show\(p,g/);
  assert.match(personal,/GoalSurvey\.inspect\(p\)/);
  assert.doesNotMatch(personal,/getPlayer\(|getPlayerList|\.edit\(|\.change\(/);
});
test('only the invoking player can edit membership-scoped assignments with a fresh revision',()=>{
  assert.match(desk,/!TripCrew\.eligible\(p\).*p\.containerMenu!=p\.inventoryMenu/);
  assert.match(desk,/var me=p\.getUUID\(\);[\s\S]+teams\.refresh\(me,[\s\S]+\.equals\(revision\)[\s\S]+teams\.change\(me,[\s\S]+TripCrew\.near\(p,a,b\)/);
  assert.match(teams,/var g=refresh\(player,now,nearby\);[\s\S]+!g\.plan\.revision\(\)\.equals\(revision\).*edit\.allowed\(options\)[\s\S]+g\.plan\.edit\(player,edit\)/);
  assert.match(teams,/record Invite\(UUID leader,Mode mode,boolean extended\)/);
  assert.match(teams,/g\.with\(list,CrewPlan\.fresh\(\)\)/);
  assert.match(teams,/g\.plan\.depart\(player\)/);
  assert.match(plan,/return new CrewPlan\(UUID.randomUUID\(\),next,jobs,Set.of\(\)\)/);
  assert.equal(src('Exchange').split('TripCrew.reset();').length,3);
});
test('crew stocks use the same finished counts, wet lights and signed hand-offs as production',()=>{
  const bill=src('CrewBill');
  assert.match(desk,/DepartureBag\.supplies\(member\)/);
  assert.match(src('DepartureBag'),/if\(!personal\).*return;[\s\S]+var worn=worn\(p\)/);
  assert.match(bill,/packed\(mode==Mode.DIVE\).*bag\.food\(r\)\+bag\.bottles\(r\)/);
  assert.equal(bill.split('ProvisionOrder.Split.of(').length,4);
  assert.match(bill,/split\.transfer\(\).get\(self\)/);
  assert.doesNotMatch(bill,/\.air|\.kits|\.raw\(|\.compass|\.lens|\.stock\(\)/);
  assert.match(personal,/bag\.air\.advice\(\)/);
});
test('no individual station, creature, reward name or secret instructions in team menus',()=>{
  const text=live.jeiInfo.get('minecraft:white_banner').lines.join(' ')+desk+plan+personal;
  for(const word of ['剪去足音','井绳末端','退潮以后','叫门的','捧脸的','丧铃鹿','灯腹蛾','跟脚客','minecraft:zombie','traces copy','traces relics','limbo book confirm'])
    assert(!text.includes(word),word);
  for(const name of ['GoalDesk','DepartureDesk','TripCrew'])assert(src(name).includes('CrewDesk.link()'));
  assert.match(src('TripCrew'),/CrewDesk\.commands\(teams\)/);
  assert.match(src('TripCrew'),/仅限本队查阅/);
});
