'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const cfg=require('./config.json');
const {swaps,original,path:recipePath,grid,audit}=require('./shelf-workshop.cjs');
const lootTables=new Map();
const src=require('./economy.cjs').sources({lootTables});
const pack=assemble(),ids=Object.keys(swaps);
const rows=audit(pack,src.read);
const parts=k=>src.read('data/'+k+'.json');
const at=id=>rows.find(row=>row.id===id);

test('one optional module, seven new files, all earlier non-script hashes unchanged',()=>{
  const old=release(33);
  const off=assemble({...cfg,modules:{...cfg.modules,shelf_workshop:false}});
  assert.deepEqual(audit(off,src.read),[]);
  assert.deepEqual(off.files,old.files);
  assert.deepEqual([...pack.files.keys()].filter(k=>!old.files.has(k)).sort(),ids.map(recipePath).sort());
  assert.deepEqual([...pack.jeiInfo.keys()].filter(k=>!old.jeiInfo.has(k)).sort(),ids.map(k=>'apotheosis:'+k).sort());
  assert.deepEqual(pack.book,old.book);
  const hashes=new Map(require('../../outputs/联动试用版-v0.33.0/文件清单.json').files.map(e=>[e.path,e.sha256]));
  for(const [key,sha] of hashes){
    if(key.endsWith('.js'))continue;
    assert.equal(require('node:crypto').createHash('sha256').update(pack.files.get(key).content).digest('hex'),sha,key);
  }
  for(const row of rows){
    assert.equal(row.after.length,9);
    assert.equal(row.after.filter(e=>e.type==='forge:nbt' && e.item===swaps[row.id][3]).length,2);
    assert(!pack.files.has('kubejs/'+original(row.id)));
    assert(JSON.stringify(pack.jeiInfo.get('apotheosis:'+row.id)).includes('/mozu shelves'));
  }
});

test('reject removing the module gate, bypassing infusion, accepting configured parts, altered potions or extra yield',()=>{
  function reject(id,change){
    const key='workshop_'+id,r=structuredClone(pack.recipes[key]);
    change(r);
    const files=new Map(pack.files).set(recipePath(id),{content:JSON.stringify(r)});
    assert.throws(()=>audit({...pack,files,recipes:{...pack.recipes,[key]:r}},src.read),assert.AssertionError);
  }
  reject('library',r=>r.conditions=[]);
  reject('rectifier',r=>r.key.S={item:'minecraft:bookshelf'});
  reject('library',r=>r.key.S={item:'minecraft:bookshelf'});
  reject('filtering_shelf',r=>delete r.key[r.pattern[2][0]].type);
  reject('sightshelf_t2',r=>r.key.P.nbt='{"Potion":"minecraft:night_vision"}');
  reject('treasure_shelf',r=>r.result.count=2);
  reject('rectifier_t2',r=>r.key[r.pattern[1][1]]={item:'apotheosis:infused_seashelf'});
  reject('library',r=>r.pattern[0]=r.pattern[2]);
});

test('both upgrades preserve all four two-step paths, correct potion length and non-substitutable materials',()=>{
  for(const name of ['rectifier','sightshelf']){
    for(const first of ['before','after'])for(const last of ['before','after']){
      const cells=at(name+'_t2')[last].slice();
      assert.deepEqual(cells.splice(4,1,...at(name)[first]),[{item:'apotheosis:'+name}]);
      const count=k=>cells.filter(e=>(e.item||e.tag)===k).length;
      assert.equal(cells.length,17);
      if(name==='rectifier'){
        assert.equal(count('minecraft:amethyst_block'),8);
        assert.equal(count('apotheosis:infused_seashelf'),1);
        assert.equal(count('minecraft:honeycomb_block'),first==='before'?4:2);
        assert.equal(count('minecraft:gilded_blackstone'),last==='before'?4:2);
      }else{
        assert.equal(count('forge:ingots/netherite'),2);
        assert.equal(count('apotheosis:infused_hellshelf'),2);
        assert.equal(count('minecraft:gold_block'),first==='before'?4:2);
        assert.equal(count('minecraft:emerald_block'),last==='before'?4:2);
        assert.deepEqual(cells.filter(e=>e.item==='minecraft:potion').map(e=>JSON.parse(e.nbt).Potion).sort(),
          ['minecraft:long_night_vision','minecraft:long_night_vision','minecraft:night_vision']);
      }
    }
  }
});

test('library tag and dedicated shelves compete for real stock, advanced library still requires native infusion',()=>{
  assert.equal(at('filtering_shelf').after.filter(e=>e.item==='minecraft:prismarine_brick_slab').length,3);
  assert.deepEqual(src.tags['apotheosis:infused_shelves'],
    ['apotheosis:deepshelf','apotheosis:infused_hellshelf','apotheosis:infused_seashelf']);
  for(const route of ['before','after']){
    const lib=at('library')[route];
    assert.equal(lib.filter(e=>e.tag==='apotheosis:infused_shelves').length,4);
    assert.equal(lib[4].item,'minecraft:enchanting_table');
    for(const [id,shelf] of [['filtering_shelf','infused_seashelf'],['treasure_shelf','deepshelf']])
      assert.equal(at(id)[route].filter(e=>e.item==='apotheosis:'+shelf).length,2);
  }
  const end=src.read(original('enchanting/ender_library'));
  assert.equal(end.type,'apotheosis:keep_nbt_enchanting');
  assert.equal(end.input.item,'apotheosis:library');
  assert.deepEqual(end.requirements,{eterna:50,quanta:45,arcana:100});
  assert.deepEqual(end.max_requirements,{eterna:50,quanta:50,arcana:100});
  assert.equal(grid(src.read(original('rectifier_t3')))[4].item,'apotheosis:rectifier_t2');
});

test('workshop parts have actual production paths and batch sizes in locked originals',()=>{
  const filter=parts('create/recipes/crafting/kinetics/filter');
  assert.deepEqual(filter.result,{item:'create:filter'});
  assert.equal(parts('create/recipes/crafting/materials/electron_tube').result.item,swaps.rectifier[3]);
  const mech=parts('create/recipes/sequenced_assembly/precision_mechanism');
  assert.equal(mech.loops,5);
  assert.deepEqual(mech.results[0],{chance:120,item:swaps.sightshelf[3]});
  assert.equal(mech.results.reduce((n,r)=>n+(r.chance??1),0),150);
  const plan=k=>parts('immersiveengineering/recipes/blueprint/'+k);
  assert.equal(plan('component_steel').result.item,swaps.rectifier_t2[3]);
  assert.deepEqual(plan('component_steel').inputs[0],{base_ingredient:{tag:'forge:plates/steel'},count:2});
  const circuit=plan('component_electronic_adv');
  assert.equal(circuit.result.item,swaps.library[3]);
  assert.deepEqual(circuit.inputs[1],{base_ingredient:{item:'immersiveengineering:electron_tube'},count:2});
  assert.equal(plan('electron_tube').result.count,3);
  const metal=k=>parts('silentgear/recipes/compounding/metal/'+k);
  assert.deepEqual(metal('tyrian_steel_ingot').result,{count:4,item:swaps.sightshelf_t2[3]});
  assert.equal(metal('tyrian_steel_ingot').ingredients[3].item,'minecraft:netherite_scrap');
  assert.deepEqual(metal('blaze_gold_ingot').result,{item:swaps.treasure_shelf[3]});
  assert.equal(metal('blaze_gold_ingot').ingredients.filter(e=>e.item==='minecraft:blaze_powder').length,2);
  assert.equal(parts('silentgear/recipes/blaze_gold_ingot').ingredients.filter(e=>e.item==='minecraft:blaze_powder').length,4);
});

test('published hints agree with the two component families and optional industrial recipes',()=>{
  const steel=parts('immersiveengineering/recipes/crafting/component_steel');
  assert.deepEqual(steel.key,{c:{tag:'forge:ingots/copper'},i:{tag:'forge:plates/steel'}});
  assert.equal(steel.pattern.join('').split('i').length-1,4);
  assert.deepEqual(parts('create/recipes/crafting/kinetics/filter').key,
    {A:{tag:'forge:nuggets/iron'},S:{tag:'minecraft:wool'}});
  assert.deepEqual(parts('create/recipes/crafting/materials/electron_tube').key,
    {L:{item:'create:polished_rose_quartz'},N:{tag:'forge:plates/iron'}});
  const r=pack.recipes;
  assert.equal(r.blaze_gold_heated.ingredients.filter(x=>x.item==='minecraft:blaze_powder').length,3);
  assert.deepEqual(r.blaze_gold_arc.additives,[{base_ingredient:{item:'minecraft:blaze_powder'},count:3}]);
  for(const id of ['tyrian_superheated','tyrian_arc'])
    assert.deepEqual(r[id].results,[{item:swaps.sightshelf_t2[3],count:4}]);
  const notes=id=>pack.jeiInfo.get('apotheosis:'+id).lines.join(' ');
  assert.match(notes('library'),/四只真空管.*电子管不能替用/);
  assert.match(notes('rectifier_t2'),/四张钢板.*八张/);
  assert.match(notes('treasure_shelf'),/四份烈焰粉.*八份/);
  assert.match(notes('sightshelf_t2'),/四锭.*还剩两锭/);
});

test('pinned Forge uses share tags and IE checks output eligibility after recipe type',()=>{
  const path=require('node:path');
  const exe=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  const code=(jar,...names)=>require('node:child_process').execFileSync(exe,
    ['-p','-c','-classpath',jar,...names],{encoding:'utf8',windowsHide:true});
  const forge=process.env.MOZU_FORGE_JAR||path.resolve(__dirname,
    '../l13/gradle-cache/caches/forge_gradle/maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10',src.files[0]);
  const nbt='net.minecraftforge.common.crafting.StrictNBTIngredient';
  const matcher=code(forge,nbt,nbt+'$Serializer');
  assert.match(matcher,/boolean test\(net\.minecraft\.world\.item\.ItemStack\);[^]*?ItemStack\.m_41720_[^]*?ItemStack\.m_41773_[^]*?ItemStack\.areShareTagsEqual/);
  assert.match(matcher,/parse\(com\.google\.gson\.JsonObject\);[^]*?CraftingHelper\.getItemStack/);
  const ie=require('../mod-audit/manifest.json').find(p=>p.file.startsWith('ImmersiveEngineering-'));
  const policy=code(path.join(process.env.MOZU_MODS_DIR,ie.file),
    'blusunrize.immersiveengineering.api.crafting.ArcRecyclingChecker','blusunrize.immersiveengineering.ImmersiveEngineering');
  assert.match(policy,/lambda\$assembleRecyclingFilter\$\d+[^]*?RECYCLING_RECIPE_TYPES[^]*?Recipe\.m_8043_[^]*?Method isAllowed:/);
  assert.match(policy,/IETags\.recyclingWhitelist[^]*?ArcRecyclingChecker\.allowItemTagForRecycling/);
  assert(!policy.includes('apotheosis:'));
});

test('all pinned static recipe, item tag and loot references reviewed for reverse conversion',()=>{
  const refs=new RegExp('"apotheosis:('+ids.join('|')+')"');
  assert.equal(src.archives,27);
  const referenced=map=>[...map].filter(([,s])=>refs.test(s)).map(([k])=>k).sort();
  assert.deepEqual(referenced(src.data),[...ids,'rectifier_t3','enchanting/ender_library'].map(original).sort());
  assert.deepEqual(referenced(lootTables),[]);
  assert.deepEqual(referenced(new Map(Object.entries(src.tags).map(([k,t])=>[k,JSON.stringify(t)]))),[]);
  assert.deepEqual(referenced(new Map(Object.entries(pack.recipes).map(([k,r])=>[k,JSON.stringify(r)]))),
    ids.map(id=>'workshop_'+id).sort());
  // This does not cover generated arc furnace recipes, custom drops or live tag overrides.
});
