'use strict'
// Read the pinned release, not an active world. Villagers and workstations are leads for gameplay review only.
const test = require('node:test')
const assert = require('node:assert/strict')
const path = require('node:path')
const {archive,readNbt,reachable} = require('../audit-lib.cjs')
const catalog = require('../audit/content-catalog-audit.json')
const jar = archive(path.join(__dirname,'../bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'))
assert.equal(jar.sha256,catalog.inputs.wda.sha256)
const sets = jar.names.filter(n=>/^data\/dungeons_arise\/worldgen\/structure_set\/.*\.json$/.test(n))
const entries = sets.flatMap(n=>JSON.parse(jar.read(n)).structures)
const known = new Set(entries.map(e=>e.structure))

test('WDA release separates natural membership from registered maps',()=>{
  assert.equal(sets.length,2)
  assert.equal(entries.length,37)
  assert.equal(known.size,37)
  assert.equal(catalog.structures.length,39)
  const omitted=catalog.structures.filter(s=>!known.has(s.id)).map(s=>s.id).sort()
  assert.deepEqual(omitted,['dungeons_arise:giant_mushroom','dungeons_arise:small_prairie_house'])
  for(const e of entries)assert.ok(e.weight>0 && catalog.structures.some(s=>s.id===e.structure))
})

test('legacy keeps three functional draws, grass_v1 routes all adapted natural WDA starts',()=>{
  const fs=require('node:fs')
  const dir=path.join(__dirname,'../bridge/src/main/resources/data/expedition_bridge/expedition_dungeons')
  const targets=new Set(fs.readdirSync(dir).filter(f=>f.endsWith('.json')).map(f=>JSON.parse(fs.readFileSync(path.join(dir,f),'utf8')))
    .filter(s=>s.provider==='wda').map(s=>s.target))
  assert.equal(targets.size,29)
  const exempt=['greenwood_pub','merchant_campsite','monastery'].map(s=>'dungeons_arise:'+s)
  const major=JSON.parse(jar.read(sets.find(s=>s.endsWith('/major_structures.json')))).structures
  assert.equal(major.reduce((sum,s)=>sum+s.weight,0),41)
  assert.deepEqual(exempt.map(id=>major.find(s=>s.structure===id).weight),[2,3,1])
  assert.equal(entries.filter(e=>!exempt.includes(e.structure)&&targets.has(e.structure)).length,24)
  assert.equal(entries.filter(e=>targets.has(e.structure)).length,27)
  assert.deepEqual(entries.filter(e=>!targets.has(e.structure)).map(e=>e.structure.split(':')[1]).sort(),
    ['aviary','foundry','heavenly_challenger','heavenly_conqueror','heavenly_rider','illager_corsair',
      'illager_galley','keep_kayra','mining_system','undead_pirate_ship'])
})

test('directly embedded villagers in reachable templates require functional review before overworld filtering',t=>{
  const stations = new Set(['barrel','blast_furnace','brewing_stand','cartography_table','cauldron',
    'composter','fletching_table','grindstone','lectern','loom','smithing_table','smoker','stonecutter']
    .map(id=>'minecraft:'+id))
  const repairs=require('../audit/wda-alias-audit.json')
  assert.equal(repairs.wdaSha256,jar.sha256)
  const templates=new Map(Object.entries(require('../audit/wda-template-metadata.json')))
  const pools=new Map(), actual=new Map()
  for(const file of jar.names) {
    const match=file.match(/^data\/([^/]+)\/worldgen\/template_pool\/(.+)\.json$/)
    if(match)pools.set(match[1]+':'+match[2],JSON.parse(jar.read(file)))
  }
  const idOf=file=>'dungeons_arise:'+file.replace(/^(worldgen\/template_pool|structures)\//,'').replace(/\.(json|nbt)$/,'')
  for(const a of [...repairs.aliases,...repairs.substitutions]) {
    const missing=idOf(a.missing), source=idOf(a.source)
    // For substitutions 'pool' is a path to the referencing pool. Only alias records use a boolean.
    if(a.pool===true) {
      assert.ok(pools.has(source))
      pools.set(missing,pools.get(source))
    } else {
      assert.ok(templates.has(source))
      templates.set(missing,templates.get(source))
      actual.set(missing,source)
    }
  }
  const totals = {}
  for(const structure of catalog.structures.filter(s=>known.has(s.id))) {
    const residents=[],jobs=new Set()
    const graph=reachable(structure.startPool,pools,templates)
    assert.deepEqual(graph.missing,[])
    assert.deepEqual(graph.unsupported,[])
    for(const id of new Set(graph.templates.map(key=>actual.get(key)??key))) {
      const file='data/'+id.replace(':','/structures/')+'.nbt'
      const nbt=readNbt(jar.read(file))
      for(const entity of nbt.entities||[]) {
        const v=entity.nbt
        if(v.id==='minecraft:villager'||v.id==='minecraft:wandering_trader')residents.push(v)
      }
      const palette=nbt.palettes?.[0]||nbt.palette
      for(const block of nbt.blocks||[]) {
        const name=palette[block.state]?.Name
        if(stations.has(name))jobs.add(name.slice('minecraft:'.length))
      }
    }
    if(!residents.length)continue
    totals[structure.id]=residents.length
    for(const v of residents) {
      assert.equal(v.id,'minecraft:villager')
      assert.equal(v.VillagerData?.profession,'minecraft:none')
      assert.equal(v.Offers?.Recipes?.length??0,0)
      assert.ok(!v.Brain?.memories?.['minecraft:job_site'])
      assert.ok(!v.NoAI)
    }
    t.diagnostic(structure.id+' first-palette workstations in union: '+[...jobs].sort().join(', '))
  }
  assert.deepEqual(totals,{'dungeons_arise:greenwood_pub':18,'dungeons_arise:merchant_campsite':1,'dungeons_arise:monastery':1})
})
