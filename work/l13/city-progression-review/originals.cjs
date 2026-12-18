'use strict';
const assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const path=require('node:path');
const {openJar,modsDir}=require('../loot-valuation/sources.cjs');
const manifest=require('../../mod-audit/manifest.json');
const dust='enigmaticlegacy:astral_dust',block='enigmaticlegacy:astral_block';

function ingredients(el) {
  const read=(jar,id)=>JSON.parse(jar.read('data/'+id+'.json').toString());
  const dd=openJar('dimdoors-'),ie=openJar('ImmersiveEngineering-');
  const fabric=read(dd,'dimdoors/recipes/tesselating/stable_fabric');
  assert.equal(fabric.type,'dimdoors:shaped_tesselating');
  assert.deepEqual(fabric.pattern,['XX','XX']);
  assert.deepEqual(fabric.key.X,{item:'dimdoors:world_thread'});
  assert.deepEqual(fabric.result,{item:'dimdoors:stable_fabric'});
  assert.equal(fabric.weavingtime,200);
  const plate=read(ie,'immersiveengineering/recipes/metalpress/plate_steel');
  assert.deepEqual(plate,{type:'immersiveengineering:metal_press',input:{tag:'forge:ingots/steel'},
    result:{tag:'forge:plates/steel'},mold:'immersiveengineering:mold_plate',energy:2400});
  assert(read(ie,'forge/tags/items/plates/steel').values.includes('immersiveengineering:plate_steel'));
  const pack=read(el,'enigmaticlegacy/recipes/astral_block');
  const unpack=read(el,'enigmaticlegacy/recipes/astral_block_uncrafting');
  for(const r of [pack,unpack]) {
    assert.equal(r.type,'minecraft:crafting_shapeless');
    assert.deepEqual(r.conditions,[{type:'enigmaticlegacy:is_enabled',item:block}]);
  }
  assert.deepEqual(pack.ingredients,Array(9).fill({item:dust}));
  assert.deepEqual(pack.result,{item:block});
  assert.deepEqual(unpack.ingredients,[{item:block}]);
  assert.deepEqual(unpack.result,{item:dust,count:9});
  return {fabric:{worldThread:4,count:1,ticks:fabric.weavingtime},steelPress:plate,
    storage:{item:block,requiresBlockEnabled:true,dustPerBlock:unpack.result.count,netDust:0}};
}

// Offsets only apply to this SHA-pinned build. A changed branch must invalidate the receipt.
function validateDrops(event,ring,add,chance) {
  const check=(text,entries)=>{
    for(const [offset,needles] of Object.entries(entries)) {
      const line=text.find(x=>x.startsWith(offset+':'));
      assert(line && needles.every(n=>line.includes(n)),'Verify EL branch at '+offset+': '+needles.join(' '));
    }
  };
  check(event,{
    726:['LivingDropsEvent.isRecentlyHit'],729:['ifeq 1941'],733:['getSource'],736:['ifnull 1941'],
    743:['DamageSource.m_7639_'],746:['instanceof','/Player'],749:['ifeq 1941'],
    762:['SuperpositionHandler.isTheCursedOne'],765:['ifeq 1941'],780:['LivingDropsEvent.getEntity'],
    856:['CursedRing.enableSpecialDrops'],859:['getValue:()Z'],862:['ifne 866'],865:['return'],
    867:['Object.getClass'],870:['/Shulker'],873:['if_acmpne 897'],882:['EnigmaticItems.ASTRAL_DUST'],
    885:['iconst_1'],889:['bipush 20'],891:['addDropWithChance:'],894:['goto 1941']
  });
  check(ring,{1:['EnigmaticItems.CURSED_RING'],4:['hasCurio'],7:['ireturn']});
  check(chance,{3:['bipush 100'],5:['Random.nextInt'],8:['iload_3'],9:['if_icmpge 18'],15:['addDrop:'],18:['return']});
  check(add,{44:['LivingDropsEvent.getDrops'],48:['Collection.add']});
  return {event:'LivingDropsEvent',recentlyHit:true,source:'player',curio:'enigmaticlegacy:cursed_ring',
    setting:'CursedRingEnableSpecialDrops',exactClass:'net.minecraft.world.entity.monster.Shulker',
    item:dust,count:1,conditionalAttempt:0.2};
}

function originals() {
  const prefix='EnigmaticLegacy-',el=openJar(prefix);
  const file=path.join(modsDir(),manifest.find(v=>v.file.startsWith(prefix)).file);
  function methods(cls) {
    const text=execFileSync('javap',['-p','-c','-classpath',file,
      'com.aizistral.enigmaticlegacy.handlers.'+cls],{encoding:'utf8',maxBuffer:4*1024*1024});
    const sections=text.split(/\r?\n\s*\r?\n/);
    return name=>{
      const found=sections.filter(s=>s.split(/\r?\n/)[0].includes(' '+name+'('));
      assert.equal(found.length,1,name);
      return found[0].split(/\r?\n/).map(l=>l.trim().replace(/\s+/g,' '));
    };
  }
  const handler=methods('EnigmaticEventHandler'),superposition=methods('SuperpositionHandler');
  return {...ingredients(el),drop:validateDrops(handler('onLivingDrops'),superposition('isTheCursedOne'),
    handler('addDrop'),handler('addDropWithChance'))};
}
module.exports={originals};
