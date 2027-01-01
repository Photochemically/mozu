'use strict';
// Offline, operator-invoked fixtures only. No load/tick hook, world discovery, installation or inventory clearing.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const chips='immersiveengineering:dust_wood',fibre='immersiveengineering:hemp_fiber';
const cases={
  priority:{oak_sapling:1,dark_oak_sapling:4,[chips]:4,bone_meal:4,rotten_flesh:2,book:2,paper:1,
    leather:1,oak_planks:6,chiseled_bookshelf:1,crafting_table:1},
  timber:{oak_log:2,stripped_oak_log:1,oak_planks:1,book:3},
  coast:{cooked_salmon:1,cod:1,dried_kelp:1,kelp:4,sweet_berries:2,pufferfish:2,[fibre]:2},
  fruit:{oak_sapling:1,dark_oak_sapling:1,rooted_dirt:2,apple:6,emerald:1,oak_log:2,
    stripped_oak_log:1,bone_meal:2,rotten_flesh:1,[chips]:2},
  care:{honey_bottle:1,milk_bucket:1,glass_bottle:2,bucket:1,pufferfish:1,nether_wart:2,
    blaze_powder:1,redstone:1,sugar_cane:2,glowstone:1}
};
function pack(){
  const files={'pack.mcmeta':JSON.stringify({pack:{pack_format:15,description:'隔离工坊 0.78 · 手动领取试验木桶'}})};
  for(const [key,stocks] of Object.entries(cases)){
    const items=Object.entries(stocks).map(([name,count],slot)=>{
      const id=name.includes(':')?name:'minecraft:'+name;
      assert(/^[a-z0-9_]+:[a-z0-9_]+$/.test(id) && slot<27 && Number.isInteger(count) && count>0 && count<=64);
      return '{Slot:'+slot+'b,id:"'+id+'",Count:'+count+'b}';
    });
    const title=JSON.stringify({text:'基地分拣'});
    files['data/workshop078/functions/'+key+'.mcfunction']=
      'give @s minecraft:barrel{display:{Name:\''+title+'\'},BlockEntityTag:{CustomName:\''+title+'\',Items:['+items.join(',')+']}} 1\n';
  }
  return files;
}
function write(folder){
  const target=path.resolve(folder);
  const parent=fs.realpathSync(path.dirname(target));
  const relative=path.relative(fs.realpathSync(path.join(__dirname,'../..')),parent);
  assert(relative.startsWith('..'+path.sep) || relative==='..' || path.isAbsolute(relative),'Use a new external staging directory');
  assert(!/(^|[\\/])(saves|datapacks|world|mods|kubejs|\.minecraft)([\\/]|$)/i.test(path.join(parent,path.basename(target))),'Stage outside game directories');
  const files=pack();
  fs.mkdirSync(target);
  for(const [key,data] of Object.entries(files)){
    const name=path.join(target,key);
    fs.mkdirSync(path.dirname(name),{recursive:true});
    fs.writeFileSync(name,data,{flag:'wx'});
  }
}
module.exports={pack,cases};
if(require.main===module){
  assert.equal(process.argv.length,3,'node orchard-smoke.cjs <new staging folder>');
  write(process.argv[2]);
}
