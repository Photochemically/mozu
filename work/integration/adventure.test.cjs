'use strict';
const assert=require('node:assert/strict'),test=require('node:test'),vm=require('node:vm');
const {assemble}=require('./build.cjs'),config=require('./config.json');
const fs=require('node:fs'),path=require('node:path');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',id+'.java'),'utf8');
const guide='kubejs/server_scripts/expedition_guide.js';
function recipes(pack){
  const results=new Map();
  const script=pack.files.get(guide).content;
  assert.doesNotMatch(script,/loggedIn|\.give\(|persistentData/);
  vm.runInNewContext(script,{Item:{of:(item,tag)=>({item,tag})},ServerEvents:{recipes:fn=>fn({
    shapeless:(out,inputs)=>({id:key=>{assert(!results.has(key));results.set(key,{out,inputs:[...inputs]});}})
  })}});
  return results;
}
test('quiet starts run no login script, both manuals require deliberate crafting',()=>{
  const pack=assemble(),rs=recipes(pack);
  assert.equal(rs.size,2);
  const small=rs.get('expedition:field_notes'),archive=rs.get('expedition:field_guide');
  assert.deepEqual(small.inputs,['minecraft:book','minecraft:copper_ingot']);
  assert.deepEqual(archive.inputs,[...small.inputs,'minecraft:paper']);
  assert.equal(small.out.item,'minecraft:written_book');
  assert.equal(small.out.tag.pages.length,6);
  const page=JSON.parse(small.out.tag.pages[0]).text;
  assert.match(page,/夜里站进窗下影圈，主手持火把，蹲下对空右键/);
  const former=recipes(assemble({...config,version:'0.100.0'}));
  assert.match(JSON.parse(former.get('expedition:field_notes').out.tag.pages[0]).text,/如今灯下只剩门/);
  const last=recipes(assemble({...config,version:'0.101.0'}));
  const old=last.get('expedition:field_notes').out.tag.pages;
  assert.match(JSON.parse(old[3]).text,/消失片刻/);
  const added=small.out.tag.pages.map(p=>JSON.parse(p).text);
  assert.match(added[1],/水门.*后来者/);
  assert.match(added[1],/光束.*墙后.*高音.*近身重击/);
  assert.match(added[2],/凋灵.*高音.*世界见闻/);
  const previous=recipes(assemble({...config,version:'0.102.0'})).get('expedition:field_notes').out.tag.pages;
  assert.doesNotMatch(previous.join(''),/高音|近身重击/);
  const lastPack=recipes(assemble({...config,version:'0.103.0'})).get('expedition:field_notes').out.tag.pages;
  assert.deepEqual([...previous].slice(3),[...lastPack].slice(3));
  assert.deepEqual([...lastPack].slice(0,3),[...small.out.tag.pages].slice(0,3));
  assert.equal(lastPack[5],small.out.tag.pages[5]);
  assert.match(added[3],/余响.*副手.*末地石/);
  assert.match(added[4],/白门.*边狱.*裂隙珍珠/);
  assert.match(added[4],/双手空着.*mozu boss/);
  const seventh=recipes(assemble({...config,version:'0.104.0'})).get('expedition:field_notes').out.tag.pages;
  assert.match(JSON.parse(seventh[4]).text,/册上早有你的名字/);
  for(const i of [0,1,2,3,5])assert.equal(small.out.tag.pages[i],seventh[i]);
  assert.match(added[4],/点名后.*遗址.*空椅子.*主手持余响.*副手空着/);
  assert.match(added[2],/灰渡.*灭火/);
  assert.match(added[3],/紫框.*迎面举盾.*红影/);
  for(const raw of small.out.tag.pages){
    const text=JSON.parse(raw).text;
    assert(text.split('\n').reduce((n,line)=>n+Math.max(1,Math.ceil([...line].length/10)),0)<=14,text);
  }
  assert.equal(JSON.stringify(archive.out.tag),JSON.stringify(pack.book));
  assert.equal(archive.out.tag.pages.length,99);
});
test('no ration promises in cuts, no scripts when guide is absent, classic generator still available',()=>{
  const off=key=>assemble({...config,modules:{...config.modules,[key]:false}});
  assert.doesNotMatch(JSON.stringify(recipes(off('field_rations')).get('expedition:field_notes')),/行粮|潜潮莓果|余烬蜜果/);
  assert.doesNotMatch(JSON.stringify(recipes(off('limbo_trial')).get('expedition:field_notes')),/白门|第七声|去外岛|点名|副手|空椅子/);
  assert(!off('field_guide').files.has(guide));
  assert.match(off('quiet_progress').files.get(guide).content,/PlayerEvents.loggedIn/);
});
test('all progression goals keep the exact criteria and rewards from 0.99 without a toast or chat',()=>{
  const old=assemble({...config,version:'0.99.0'}),now=assemble();
  let count=0,muted=0;
  for(const [f,entry] of old.files){
    if(!f.includes('/advancements/progression/'))continue;
    const original=JSON.parse(entry.content);
    if(original.display.show_toast)muted++;
    original.display.show_toast=false;
    assert.equal(original.display.announce_to_chat,false);
    assert.deepEqual(JSON.parse(now.files.get(f).content),original,f);
    count++;
  }
  assert.equal(count,15);
  assert.equal(muted,13);
});
test('home, menu and gear do not start a checklist or nag about the inbox by default',()=>{
  const src=java('Exchange'),desk=java('AdventureDesk');
  assert.equal(src.match(/AdventureDesk\.home\(c\.getSource/g).length,2);
  assert.match(src,/literal\("boss"\).*AdventureDesk\.boss/);
  assert.match(src,/literal\("gear"\).*AdventureDesk\.gear/);
  assert.match(src,/void login\([^}]*AdventureDesk\.assists\(p\)[^}]*notices\.queue/);
  assert.match(src,/void earned\([^}]*!AdventureDesk\.assists\(player\)\)return;/);
  const home=desk.slice(desk.indexOf('static int home'),desk.indexOf('static int gear'));
  assert.equal(home.match(/sendSystemMessage/g).length,2);
  assert.doesNotMatch(home,/Journey|Supply|reward|FirstDesk|Depot|Transit|inventory|bag|Receipt|give\(/i);
  assert.match(java('WorkshopFlow'),/if\(!AdventureDesk.assists\(p\)\)return;/);
});
test('boss proofs, food extensions, outer island drops and active relic are wired to real event boundaries',()=>{
  const src=java('WorldEvents');
  assert.match(java('Exchange'),/register\(WorldEvents.class\)/);
  assert.match(src,/overworld\(\).getDataStorage\(\).computeIfAbsent/);
  assert.match(src,/EntityLeaveLevelEvent[\s\S]*RemovalReason.KILLED[\s\S]*isDeadOrDying\(\)[\s\S]*getKillCredit/);
  assert.match(src,/hasPreviouslyKilledDragon/);
  assert.match(java('LimboTrial'),/if\(win\(Exchange.ledger\(p\),receipts.getOrDefault\(id,0L\)\)\)\{\s*WorldEvents.victory\(p.server,WorldChapter.Mark.NAME\)/);
  assert.match(java('CampMeal'),/!matches\(r,stack,p\)\)return;[\s\S]*if\(old==null\)return;\s*WorldEvents.meal/);
  assert.match(src,/MobSpawnType.NATURAL[\s\S]*isSpawnCancelled[\s\S]*getSpawner\(\)!=null[\s\S]*Level.END[\s\S]*nextInt\(24\)/);
  assert.match(src,/LivingDropsEvent[\s\S]*RULE_DOMOBLOOT[\s\S]*WorldRules.take[\s\S]*getDrops\(\).add/);
  assert.match(src,/RightClickItem[\s\S]*WorldRules.relic[\s\S]*isOnCooldown[\s\S]*if\(!changed\)return;[\s\S]*addCooldown/);
  assert.match(src,/MAIN_HAND[\s\S]*HEART_OF_THE_SEA[\s\S]*NETHER_STAR[\s\S]*power\.available[\s\S]*p\.clearFire\(\)/);
  assert.doesNotMatch(src,/\.shrink\(|\.hurtAndBreak\(|\.setCount\(/);
  assert.doesNotMatch(src,/addFreshEntity|spawnAtLocation|forceChunk|setPersistenceRequired|setHealth/);
});
