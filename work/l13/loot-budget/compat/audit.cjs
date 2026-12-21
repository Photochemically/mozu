'use strict';
// Verify local originals, never package an archive, inventory, blueprint payload or saved world.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const pins=require('../../../mod-audit/manifest.json');
const {archive,readNbt}=require('../../audit-lib.cjs');
const {modsDir}=require('../../loot-valuation/sources.cjs');
const {forgeDefault}=require('../../pumpkin-review/audit-pumpkin-review.cjs');
const {engineer}=require('./check.cjs');
const prices=require('../../loot-valuation/values.json').items;
const base=require('../../bridge/src/main/resources/b4/exterior-v1.json');
const file=path.join(__dirname,'audit.json');
function ordered(code,...tokens){
  let i=0;
  for(const token of tokens){const p=code.indexOf(token,i);assert(p>=0,token);i=p+token.length}
}
function extract(jar){
  const table=JSON.parse(jar.read('data/immersiveengineering/loot_tables/chests/engineers_house.json'));
  assert.equal(table.pools.length,1);
  const pool=table.pools[0];assert.equal(pool.rolls,4);assert(!pool.conditions&&!pool.functions&&!pool.bonus_rolls);
  const items=pool.entries.map(e=>{
    assert.equal(e.type,'minecraft:item');assert(!e.conditions&&!e.quality);
    assert(Number.isSafeInteger(e.weight)&&e.weight>0);
    const price=engineer.unit36[e.name]??base.unit36[e.name];assert(price>0,e.name);
    if(prices[e.name])assert.equal(prices[e.name].value*36,price,e.name);
    let min=1,max=1;
    if(e.name.endsWith(':blueprint'))assert.deepEqual(e.functions.map(f=>f.function),['minecraft:set_nbt','immersiveengineering:secret_bluprintz']);
    else{
      assert.deepEqual(e.functions.map(f=>f.function),['minecraft:set_count']);const fn=e.functions[0];
      assert(!fn.add&&!fn.conditions&&fn.count.type==='minecraft:uniform');
      ({min,max}=fn.count);assert(Number.isInteger(min)&&min>0&&Number.isInteger(max)&&max>=min);
    }
    return {id:e.name,weight:e.weight,min,max,unit36:price};
  });
  assert.deepEqual([...new Set(items.map(o=>o.id).filter(s=>s.startsWith('immersiveengineering:')))].sort(),Object.keys(engineer.unit36).sort());
  const total=items.reduce((sum,e)=>sum+e.weight,0);
  const mean=items.reduce((sum,e)=>sum+e.weight*(e.min+e.max)/2*e.unit36,0)*pool.rolls/(total*36);
  return {items,rolls:pool.rolls,total,mean:+mean.toFixed(6)};
}
function audit(){
  const references={};
  const paths=[],classes=[];
  let engineering;
  for(const pin of pins){
    const input=path.join(modsDir(),pin.file),jar=archive(input);
    assert.equal(jar.sha256,pin.sha256.toLowerCase(),pin.file);
    for(const name of jar.names.filter(n=>n.endsWith('.class'))){
      const s=jar.read(name).toString('latin1');
      for(const [key,pattern] of Object.entries({menu:'net/minecraftforge/event/entity/player/PlayerContainerEvent$Open',
        fill:'m_287188_',unpack:'m_59640_',random:'net/minecraft/world/level/block/entity/RandomizableContainerBlockEntity'})){
        if(s.includes(pattern))(references[key]??=[]).push(name.slice(0,-6).replaceAll('/','.'));
      }
    }
    if(!pin.file.startsWith('ImmersiveEngineering-'))continue;
    paths.push(input);
    const layouts=[];
    for(const name of jar.names.filter(n=>n.startsWith('data/immersiveengineering/structures/')&&n.endsWith('.nbt'))){
      const t=readNbt(jar.read(name));let count=0;
      for(const block of t.blocks||[]){
        const id=block.nbt?.LootTable??block.nbt?.lootTable;
        if(!id)continue;
        assert.equal(id,engineer.root);assert.equal(t.palette[block.state].Name,'immersiveengineering:crate');
        assert.equal(block.nbt.id,'immersiveengineering:woodencrate');count++;
      }
      if(count){assert(name.includes('/village/houses/'));assert.equal(count,2);layouts.push(count)}
    }
    engineering={templates:layouts.length,sites:layouts.reduce((s,n)=>s+n,0),...extract(jar)};
  }
  const forge=process.env.MOZU_FORGE_SRG_JAR||forgeDefault('srg');
  assert.equal(archive(forge).sha256,'957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f');
  classes.push('net.minecraft.world.level.levelgen.feature.MonsterRoomFeature','net.minecraft.server.level.ServerPlayer',
   'blusunrize.immersiveengineering.common.blocks.wooden.WoodenCrateBlockEntity',
   'blusunrize.immersiveengineering.common.util.inventory.IEInventoryHandler','blusunrize.immersiveengineering.common.gui.CrateMenu',
   'blusunrize.immersiveengineering.common.gui.IEContainerMenu');
  const dump=execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap',
    ['-p','-c','-classpath',[...paths,forge].join(path.delimiter),...classes],{encoding:'utf8',maxBuffer:5e6});
  const [room,player,box,handler,menu,listener]=dump.split(/Compiled from "[^"]+\.java"/).slice(1);
  ordered(room,'m_142674_','BuiltInLootTables.f_78742_','RandomizableContainerBlockEntity.m_222766_','SpawnerBlockEntity.m_252803_');
  ordered(player,'m_5893_','MenuProvider.m_7208_','PlayerContainerEvent$Open','IEventBus.post','OptionalInt.of');
  ordered(box,'RandomizableContainerBlockEntity','IEInventoryHandler','String lootTable','String LootTable','Method m_59631_',
    'Method m_59634_','CrateMenu','getInventory()','Field inventory','getBlockEntityDrop','ContainerHelper.m_18976_','Consumer.accept:');
  ordered(handler,'getStackInSlot','IIEInventory.getInventory','insertItem','IIEInventory.getInventory','extractItem','IIEInventory.getInventory');
  ordered(menu,'AbstractContainerMenu','Container.m_6643_','bipush        27');
  ordered(listener,'onContainerOpened','PlayerContainerEvent$Open.getContainer','instanceof','IEContainerMenu');
  for(const r of Object.values(references))r.sort();
  return {schema:1,archives:pins.length,references,engineering,
    limit:'Direct class references only. No assumption of runtime injection or frequency.'};
}
if(require.main===module){
  const data=audit();
  if(process.argv.includes('--write'))fs.writeFileSync(file,JSON.stringify(data,null,2)+'\n');
  else assert.deepEqual(data,require(file));
  console.log(data.archives,data.engineering.templates,data.engineering.sites,data.engineering.mean);
}
module.exports={audit,file};
