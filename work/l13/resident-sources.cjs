'use strict';
// Traverse from real start pools. A referenced template is not a guarantee of a successful jigsaw placement.
const assert=require('node:assert/strict');
const path=require('node:path');
const {archive,readNbt}=require('./audit-lib.cjs');
const pin=require('../mod-audit/manifest.json').find(x=>x.file.startsWith('DungeonsArise-'));
const jobs={barrel:'fisherman',lectern:'librarian',smoker:'butcher',brewing_stand:'cleric',
  cauldron:'leatherworker',water_cauldron:'leatherworker',lava_cauldron:'leatherworker',powder_snow_cauldron:'leatherworker'};
const themes=['merchant_campsite','greenwood_pub','monastery'];
function kind(id){
  if(!id.startsWith('minecraft:'))return;
  const block=id.slice(10);
  if(Object.hasOwn(jobs,block))return 'JOB';
  if(/^(light_blue|cyan|lime|light_gray|brown)_bed$/.test(block))return 'BED';
  if(block==='bell')return 'BELL';
  if(/^(furnace|crafting_table|anvil|chipped_anvil|damaged_anvil)$/.test(block))return 'UTILITY';
}
function survey(file){
  const a=archive(file||process.env.MOZU_WDA_JAR||path.join(process.env.MOZU_MODS,pin.file));
  assert.equal(a.sha256.toUpperCase(),pin.sha256);
  function read(dir,id,ext='json'){
    assert.match(id,/^dungeons_arise:[a-z0-9_/]+$/);
    const buf=a.read('data/dungeons_arise/'+dir+'/'+id.split(':')[1]+'.'+ext);
    return ext==='json'?JSON.parse(buf):readNbt(buf);
  }
  const maps={};
  for(const name of themes){
    const start=read('worldgen/structure','dungeons_arise:'+name);
    const waiting=[start.start_pool],pools=new Set(),pieces=new Set(),processors=new Set();
    const sites={},populations={},potential=[],villagers={},hostiles={};
    const count=(o,k)=>o[k]=(o[k]||0)+1;
    while(waiting.length){
      const id=waiting.shift();
      if(id==='minecraft:empty'||pools.has(id))continue;
      pools.add(id);
      const group=read('worldgen/template_pool',id);
      waiting.push(group.fallback);
      for(const {element:e,weight} of group.elements){
        assert.ok(Number.isInteger(weight)&&weight>0);
        if(e.element_type==='minecraft:empty_pool_element')continue;
        assert.ok(['minecraft:legacy_single_pool_element','minecraft:single_pool_element'].includes(e.element_type));
        if(e.processors!=='minecraft:empty')processors.add(e.processors);
        if(pieces.has(e.location))continue;
        pieces.add(e.location);
        const t=read('structures',e.location,'nbt');
        for(const b of t.blocks){
          const {Name:block,Properties:props}=t.palette[b.state],role=kind(block);
          if(block==='minecraft:jigsaw'){
            waiting.push(b.nbt.pool);
            assert.ok(!kind(b.nbt.final_state.split('[')[0]),'inspect workstation from connector');
          }
          if(role&&(role!=='BED'||props.part==='head'))count(sites,block);
          if(block==='minecraft:spawner'&&b.nbt?.SpawnData?.entity?.id)count(hostiles,b.nbt.SpawnData.entity.id);
        }
        for(const {nbt:v} of t.entities){
          count(populations,v.id);
          if(v.id!=='minecraft:villager')continue;
          count(villagers,e.location);
          assert.equal(v.VillagerData.profession,'minecraft:none');
          assert.ok(!v.NoAI&&!v.Offers&&v.Xp===0&&v.Age===0);
          for(const [key,memory] of Object.entries(v.Brain?.memories??{})){
            assert.equal(key,'minecraft:potential_job_site');
            assert.equal(memory.value.dimension,'minecraft:overworld');
            potential.push(memory.value.pos.join(','));
          }
        }
      }
    }
    for(const id of processors){
      const list=read('worldgen/processor_list',id);
      for(const processor of list.processors){
        assert.equal(processor.processor_type,'minecraft:rule');
        for(const rule of processor.rules){
          assert.ok(!kind(rule.output_state.Name)&&!kind(rule.input_predicate.block??''),'review workstation replacement');
        }
      }
    }
    const unreferenced=a.names.filter(x=>x.startsWith('data/dungeons_arise/structures/'+name+'/')&&x.endsWith('.nbt'))
      .map(x=>'dungeons_arise:'+x.split('/structures/')[1].slice(0,-4)).filter(k=>!pieces.has(k));
    maps[name]={pools:pools.size,templates:pieces.size,unreferenced,sites,populations,villagers,potential,spawnerTypes:hostiles};
  }
  return {maps,perDistinctTemplate:true,runtimeAcceptancePassed:false};
}
module.exports={kind,jobs,themes,survey};
if(require.main===module)console.log(JSON.stringify(survey(process.argv[2]),null,2));
