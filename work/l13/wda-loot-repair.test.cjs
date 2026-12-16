'use strict';
// Read-only, independent of Forge startup. Run with node --test work/l13/wda-loot-repair.test.cjs.
const test=require('node:test');
const assert=require('node:assert/strict');
const path=require('node:path');
const {archive,readNbt,reachable}=require('./audit-lib.cjs');
const {tables}=require('./silent-gear-review/source-paths.cjs');
const {catalogFacts}=require('./silent-gear-review/audit-silent-gear.cjs');
const baseline=require('./silent-gear-review/silent-gear-review.json');
const overlay=require('./audit/wda-alias-audit.json');
const wda=archive(process.env.MOZU_WDA_JAR||path.join(__dirname,'bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
const mc=archive(process.env.MOZU_MC_JAR||path.join(__dirname,'gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
assert.equal(wda.sha256,baseline.sha256.wda);
assert.equal(wda.sha256,overlay.wdaSha256);
assert.equal(mc.sha256,baseline.sha256.minecraft);
const graph=tables(wda,mc,baseline.injectTargets);
const prefix='data/dungeons_arise/', ns='dungeons_arise:';
const supported=new Map([['bandit_towers',5],['illager_fort',2],['mushroom_house',2]]);
const dormant=new Map([['illager_hall',9],['greenwood_towers',7],['mushroom_village_old',2]]);
const sorted=values=>[...values].sort();
const id=relative=>ns+relative.replace(/^(worldgen\/template_pool|structures)\//,'').replace(/\.(json|nbt)$/,'');

test('All 819 raw templates and 39 roots with the six bridge overlays account for all 27 gaps',()=>{
  const templates=new Map(),pools=new Map(),roots=new Map(),missing=[];
  for(const name of wda.names.filter(n=>n.startsWith(prefix))) {
    const file=name.slice(prefix.length);
    if(file.startsWith('worldgen/structure/') && file.endsWith('.json')) {
      const structure=JSON.parse(wda.read(name));
      const root=file.slice('worldgen/structure/'.length,-5);
      // WDAGenericStructures passes its startPool to ModifiedJigsawPlacement.addPieces.
      const generic=['keep_kayra','lighthouse'].includes(root);
      assert.equal(structure.type,generic?'dungeons_arise:generic_structures':'minecraft:jigsaw',file);
      assert.match(structure.start_pool,/^dungeons_arise:/,file);
      roots.set(root,structure.start_pool);
    }
    if(file.startsWith('worldgen/template_pool/') && file.endsWith('.json'))
      pools.set(id(file),JSON.parse(wda.read(name)));
    if(!file.startsWith('structures/') || !file.endsWith('.nbt'))continue;
    const raw=readNbt(wda.read(name)),jigsawPools=[];
    assert(Array.isArray(raw.blocks) && Array.isArray(raw.palette) && !raw.palettes,file);
    for(const b of raw.blocks) {
      const block=raw.palette[b.state].Name;
      if(block==='minecraft:jigsaw') {
        assert.equal(typeof b.nbt.pool,'string',file);
        jigsawPools.push(b.nbt.pool);
      }
      const loot=b.nbt?.LootTable;
      if(!loot || graph.available(loot))continue;
      assert(['minecraft:chest','minecraft:barrel'].includes(block),file);
      missing.push({file:file.slice('structures/'.length),loot,pos:b.pos});
    }
    templates.set(id(file),{jigsawPools});
  }
  assert.equal(templates.size,819);
  assert.equal(roots.size,39);
  assert.equal(pools.size,159);
  const old=[];
  for(const [loot,files] of Object.entries(baseline.wda.chestRefs.unresolved))
    for(const [file,ref] of Object.entries(files))
      for(const pos of ref.localPositions)old.push({file,loot,pos});
  assert.deepEqual(sorted(missing.map(v=>JSON.stringify(v))),sorted(old.map(v=>JSON.stringify(v))));
  assert.equal(missing.length,27);
  const repairs=[...overlay.aliases,...overlay.substitutions];
  assert.equal(repairs.length,6);
  for(const repair of repairs) {
    const map=repair.pool===true?pools:templates;
    const target=id(repair.missing),source=id(repair.source);
    assert(!map.has(target) && map.has(source),target);
    assert(!missing.some(e=>id('structures/'+e.file)===source),'A substitute duplicates a missing table');
    map.set(target,map.get(source));
  }
  const owners=new Map();
  for(const [root,start] of roots) {
    const result=reachable(start,pools,templates);
    assert.deepEqual(result.missing,[],root);
    assert.deepEqual(result.unsupported,[],root);
    for(const t of result.templates) {
      if(!owners.has(t))owners.set(t,[]);
      owners.get(t).push(root);
    }
  }
  const live=new Set(catalogFacts().entries.map(e=>e.target));
  const counts=new Map(),activeIds=new Set(),inactiveIds=new Set();
  for(const {file,loot} of missing) {
    const group=file.split('/')[0];
    const selected=owners.get(id('structures/'+file))||[];
    counts.set(group,(counts.get(group)||0)+1);
    if(supported.has(group)) {
      assert.deepEqual(selected,[group],file);
      assert(live.has(ns+group),group);
      activeIds.add(loot);
    } else {
      assert(dormant.has(group),group);
      assert.deepEqual(selected,[],'New reachable gap requires a site review: '+file);
      assert(!live.has(ns+group),group);
      inactiveIds.add(loot);
    }
  }
  assert.deepEqual(counts,new Map([...supported,...dormant]));
  assert.equal(activeIds.size,6);
  assert.equal(inactiveIds.size,6);
  assert.equal(new Set([...activeIds,...inactiveIds]).size,12);
});

test('Substitute chest tables resolve recursively without introducing the eight Silent Gear injection targets',()=>{
  assert.equal(graph.count,131);
  for(const [group,kinds] of [['bandit_towers',['barrels','supply','normal']],['illager_fort',['barrels']],['mushroom_house',['barrels','normal']]]) {
    for(const kind of kinds) {
      const table=ns+'chests/'+group+'/'+group+'_'+kind;
      const raw=graph.resolve(table);
      assert.equal(raw.type,'minecraft:chest');
      assert(raw.pools.length>0);
      assert.deepEqual(graph.trace(table),[],table);
    }
  }
});
