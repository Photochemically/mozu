'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {release}=require('./asset-history.cjs');
const {assemble}=require('./build.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const desk=src('PackingDesk'),plan=src('PackingPlan'),split=src('PackingSplit'),haul=src('HaulBag');
function order(code,...markers){
  let cur=-1;
  for(const marker of markers){
    cur=code.indexOf(marker,cur+1);
    assert(cur>=0,marker);
  }
}

test('0.63 extends existing commands without changing any recipes, unlocks, modules or prices',()=>{
  const previous=release(62),current=release(63);
  assert.deepEqual(current.files,previous.files);
  assert.deepEqual(current.modules,previous.modules);
  const {modules,version}=require('../../outputs/联动试用版-v0.62.0/模块清单.json');
  const old=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const saved=require('../../outputs/联动试用版-v0.62.0/文件清单.json').files;
  assert.equal(old.files.size,saved.length);
  for(const row of saved)
    assert.equal(createHash('sha256').update(old.files.get(row.path).content).digest('hex'),row.sha256,row.path);
});

test('the brush, lens and book bills match the locked base game and Forge substitutions',()=>{
  const {archive}=require('../l13/audit-lib.cjs');
  const cache=path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),'caches/forge_gradle');
  const vanilla=archive(path.join(cache,'minecraft_repo/versions/1.20.1/client.jar'));
  assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const v='1.20.1-47.4.10_mapped_official_1.20.1';
  const forge=archive(path.join(cache,'minecraft_user_repo/net/minecraftforge/forge',v,'forge-'+v+'.jar'));
  const code=src('PackingTool');
  const rows=[...code.matchAll(/^\s*(BRUSH|SPYGLASS|BOOK)\("[^"]+",([^)]+)\)/gm)];
  assert.equal(rows.length,3);
  for(const [,name,slots] of rows){
    const expected=JSON.parse('['+slots+']').map(k=>'minecraft:'+k);
    const id='minecraft:'+name.toLowerCase(),file='data/minecraft/recipes/'+name.toLowerCase()+'.json';
    assert.equal(forge.names.includes(file),name!=='BOOK');
    for(const jar of [vanilla,forge]){
      if(!jar.names.includes(file))continue;
      const r=JSON.parse(jar.read(file));
      assert.equal(r.result.item,id);
      assert.equal(r.result.count??1,1);
      if(name==='BOOK'){
        assert.equal(r.type,'minecraft:crafting_shapeless');
        assert.deepEqual(r.ingredients.map(x=>x.item).sort(),expected.sort());
        continue;
      }
      assert.equal(r.type,'minecraft:crafting_shaped');
      const cells=r.pattern.map(line=>line.trim());
      assert.equal(cells.length,3);
      cells.forEach((c,i)=>{
        assert.equal(c.length,1);
        const cell=r.key[c];
        if(cell.tag)assert(code.includes('case "'+expected[i]+'" -> "'+cell.tag+'"'),cell.tag);
        else assert.equal(cell.item,expected[i]);
      });
    }
  }
  order(haul,'planner.lamps','PackingTool.prepare','planner.meals','planner.powders');
  order(code,'if(!valid)','if(!missing.isEmpty())','planner.hold(');
  assert.match(code,/cell\.test\(stack\)/);
  assert.doesNotMatch(code,/\.assemble\(|\.setItem\(|\.shrink\(|giveItem|\.award\(|setCount\(/);
});
test('focus previews and the active shortcut only read matched personal receipts',()=>{
  for(const entry of ['TravelDesk','DepartureDesk','HaulDesk','JourneyDesk','OutlookDesk'])
    assert.match(src(entry),/PackingDesk\./);
  assert.match(desk,/TravelDesk.enabled\(\) && GoalDesk.enabled\(\)/);
  order(desk,'!GoalDesk.eligible(p)','!JourneyDesk.clearHands(p)','JourneyBook.get(root,p.getUUID(),false)',
    'if(live==null &&','JourneyBook.get(root,p.getUUID(),true)','TravelRecord.find(root,trip,live==null)',
    'focus!=notes.focus()','!TravelDesk.accepts(mode,focus)','PackingPlan.inspect(p','HaulDesk.enabled()?last:null');
  for(const flag of ['mode!=trip.mode()','longer!=trip.extended()','page>0 && !HaulDesk.enabled()','inv.air.advice()',
    'JourneyLog.stock(inv,m)','tools.brush()','tools.book()','m==Mode.DIVE?l.lanterns()'])assert(desk.includes(flag),flag);
  assert.match(plan,/s\.study\(focus==Focus.WILD\?null:mode\)/);
});
test('allocation respects sample, lighting, cooking, powder, market and leftover precedence',()=>{
  order(haul,'next.tools','DiscoveryDesk.seen','SampleCover.select','planner.sample(id)','planner.packed',
    'planner.lamps','planner.meals','planner.powders','planner.finish()');
  order(split,'HaulMarket.plan(bids,plan.returned())','pick.bid().take(free','order.add(next)',
    'Departure.cook','add(free,batches','source.possible()==0','Math.min(free.getOrDefault','new PackingSplit');
  order(src('JourneyDesk'),'private static int reuse','get(root,p.getUUID(),false)','HaulBag.collect',
    'materials.surplus()','materials.raw(s.id())','FindShelf.supply');
  assert.match(desk,/RationRecipes\.valid\(p,r,route\)/);
  assert.match(src('HaulPlan'),/target.missing\(ready.missing/);
});
test('no writes, passive tracking, container reads, team postings or disclosure of secret page names',()=>{
  for(const code of [desk,plan,split,src('SampleCover')]){
    assert.doesNotMatch(code,/\.getInventory\(|getPersistentData|\.put(Int|Boolean|String|UUID)\(|\.write\(|\.deliver|\.award|\.getPlayers\(|\.getChunk|\.getBlock|\.sendToAll|\.getEntities|@SubscribeEvent|TickEvent|SupplyTeams|SupplyRefill|setItem\(|\.shrink\(|\.grow\(|\.setCount\(|\.setChanged\(|\.getOrCreateTag\(/);
    assert.doesNotMatch(code,/\.reveal\(|\.choices\(|\.hint\(|\.pairs\b|\.story\b|BestiaryDesk\.name|\.known\(|\.rumor\(|\.getLevel\(/);
  }
  assert.doesNotMatch(desk,/traces copy|\.begin\(|\.finish\(|\.attach\(|\.refill\(|\.claim\(/);
});
