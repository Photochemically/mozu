'use strict';
// Verify the exact recipe and status-effect sources used to value the reviewed stacks.
const assert = require('node:assert/strict'), path = require('node:path');
const {createHash} = require('node:crypto');
const {archive} = require('../../audit-lib.cjs');
const {inspect} = require('../../pumpkin-review/audit-pumpkin-review.cjs');
const {openMc,openJar} = require('../../loot-valuation/sources.cjs');
const mc = s=>'minecraft:'+s;
const pins = {
  'item.alchemy.Potions':'9b4f10470e22e024d4673fa5ff71543f09e04f5f1c21a881c3e9505a18d2dbde',
  'effect.MobEffects':'7882f5328d75ebcff91c08f84ae87bb70394c6117af42f9d64432fa7b36ab620',
  'effect.MobEffectInstance':'0fe0c721cb58dac4a3c5a597b8f9945ffe4c4132a80ca02227386dc1b571a483',
  'item.alchemy.PotionUtils':'d5fa817d631e97a83c0bf20ea18fa69b4a1a6f9e44dfab819f74f6fb9ef9c3a4'
};
function integer(line) {
  const m=line.match(/(?:iconst_|(?:bi|si)push\s+)(\d+)$/);
  assert(m,'missing numeric constant: '+line);
  return Number(m[1]);
}
function verifyEffects() {
  const file=process.env.MOZU_FORGE_SRG_JAR||path.resolve(__dirname,
    '../../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-srg.jar');
  const forge=archive(file);
  const names=Object.keys(pins).map(k=>{
    const name='net.minecraft.world.'+k;
    assert.equal(createHash('sha256').update(forge.read(name.replaceAll('.','/')+'.class')).digest('hex'),pins[k],k);
    return name;
  });
  const [potions,effects,instance,utils]=names, api=inspect(file,names);
  assert.match(api.code(utils,'m_43568_').join('\n'),/CustomPotionEffects.*MobEffectInstance.m_19560_.*List.add/s);
  assert.match(api.code(instance,'m_19560_').join('\n'),/String Id.*MobEffect.m_19453_.*ForgeHooks.loadMobEffect.*m_19545_/s);
  assert.match(api.code(instance,'m_19545_').join('\n'),/String Amplifier.*String Duration/s);
  const init=api.code(effects,'<clinit>'), list=api.code(potions,'<clinit>');
  const custom={},base={};
  for(const id of ['slowness','mining_fatigue','nausea','darkness']) {
    const pos=init.findIndex(l=>l.endsWith('// String '+id));
    assert(pos>0);
    custom[integer(init[pos-1])]=id;
  }
  assert.deepEqual(custom,{2:'slowness',4:'mining_fatigue',9:'nausea',33:'darkness'});
  for(const key of ['strong_healing','strong_regeneration','strong_harming','strong_slowness','weakness',
      'long_night_vision','long_slow_falling','strong_poison','strong_leaping']) {
    // The first literal is the registration id. A longer variant may reuse the same display name.
    const start=list.findIndex(l=>l.endsWith('// String '+key));
    const end=list.findIndex((l,i)=>i>start && l.includes('putstatic'));
    assert(start>=0 && end>start);
    const body=list.slice(start,end);
    const refs=body.filter(l=>l.includes('Field net/minecraft/world/effect/MobEffects.'));
    assert.equal(refs.length,1,key);
    const field=refs[0].match(/MobEffects\.(f_\d+_):/)[1], i=body.indexOf(refs[0]);
    const reg=init.findIndex(l=>l.includes('putstatic') && l.includes('Field '+field+':'));
    assert(reg>0);
    const label=init.slice(0,reg).reverse().find(l=>/String [a-z_]+$/.test(l));
    const amp=body[i+2].includes('invokespecial')?0:integer(body[i+2]);
    base[key]={effect:label.split('String ')[1],ticks:integer(body[i+1]),level:amp+1};
  }
  return {custom,base};
}
function processingOutputs(recipe,expected) {
  assert.equal(recipe.type,'create:crushing');
  assert.equal(recipe.results.length,2);
  const [fixed,bonus]=recipe.results;
  assert.deepEqual(fixed,{item:mc(expected),count:fixed.count});
  assert(Number.isInteger(fixed.count)&&fixed.count>0);
  assert.deepEqual(bonus,{item:mc(expected),chance:0.5});
  return {min:fixed.count,mean:fixed.count+bonus.chance,max:fixed.count+1};
}
function verifyRecipes(prices) {
  const vanilla=openMc(),create=openJar('create-'),ie=openJar('ImmersiveEngineering-');
  const get=(jar,ns,id)=>JSON.parse(jar.read('data/'+ns+'/recipes/'+id+'.json'));
  const recipe=id=>get(vanilla,'minecraft',id);
  const worth=id=>prices.economic(mc(id));
  function ingredients(id) {
    const r=recipe(id), quantity={};
    assert.equal(r.type,'minecraft:crafting_shaped');
    assert.equal(r.result.item,mc(id));
    assert.equal(r.result.count??1,1);
    for(const code of r.pattern.join(''))if(code!==' ') {
      const part=r.key[code],item=part.item??'#'+part.tag;
      quantity[item]=(quantity[item]??0)+1;
    }
    return quantity;
  }
  assert.deepEqual(ingredients('hopper'),{'minecraft:iron_ingot':5,'minecraft:chest':1});
  assert.deepEqual(ingredients('chest'),{'#minecraft:planks':8});
  assert.deepEqual(ingredients('spyglass'),{'minecraft:amethyst_shard':1,'minecraft:copper_ingot':2});
  assert.deepEqual(ingredients('turtle_helmet'),{'minecraft:scute':5});
  assert.equal(recipe('cookie').result.count,8);
  assert.equal(recipe('glass_pane').result.count,16);
  for(const method of ['blasting','smelting']) {
    const r=recipe('iron_nugget_from_'+method);
    assert.equal(r.result,mc('iron_nugget'));
    assert.equal(r.type,mc(method));
    for(const slot of ['helmet','chestplate','leggings','boots']) {
      const id=mc('chainmail_'+slot);
      assert(r.ingredient.some(i=>i.item===id));
      assert(!prices.recovered.has(id),'review new direct salvage');
    }
  }
  const crushing=(input,output)=>{
    const r=get(create,'create','crushing/'+input);
    assert.deepEqual(r.ingredients,[{item:mc(input)}]);
    return processingOutputs(r,output);
  };
  const cluster=crushing('amethyst_cluster','amethyst_shard'), glowstone=crushing('glowstone','glowstone_dust');
  const crusher=get(ie,'immersiveengineering','crusher/glowstone');
  assert.deepEqual(crusher.input,{item:mc('glowstone')});
  assert.deepEqual(crusher.result,{count:4,item:mc('glowstone_dust')});
  assert.equal(crusher.type,'immersiveengineering:crusher');
  assert.deepEqual(crusher.secondaries,[]);
  const shard=1; // Advisory, not a new base price or an additional item in the template.
  assert.equal(worth('amethyst_shard'),undefined);
  // Conditional uses supply context only. None of the output prices are counted a second time.
  const apo=openJar('Apotheosis-'),legacy=openJar('EnigmaticLegacy-');
  const shelf=get(apo,'apotheosis','sightshelf'), lamp=get(legacy,'enigmaticlegacy','lamps/big_lamp');
  assert.deepEqual(shelf.conditions,[{type:'apotheosis:module',module:'enchantment'}]);
  assert.deepEqual(shelf.pattern,['GHG','PES','GHG']);
  assert.equal(shelf.key.S.item,mc('spyglass'));
  assert.equal(shelf.key.H.item,'apotheosis:infused_hellshelf');
  assert.equal(shelf.key.G.item,mc('gold_block'));
  assert.equal(shelf.key.P.type,'forge:nbt');
  assert.equal(JSON.parse(shelf.key.P.nbt).Potion,mc('night_vision'));
  assert.equal(shelf.result.item,'apotheosis:sightshelf');
  assert.deepEqual(lamp.conditions,[{type:'enigmaticlegacy:is_enabled',item:'enigmaticlegacy:big_lamp'}]);
  assert.equal(lamp.key.X.item,mc('glowstone'));
  assert.equal(lamp.pattern[1][1],'X');
  assert.deepEqual(lamp.result,{item:'enigmaticlegacy:big_lamp',count:2});
  return {
    create:{cluster,glowstone}, ie:{glowstone:crusher.result.count}, shard,
    ironNugget36:worth('iron_nugget')*36,
    alternatives:{
      amethyst_cluster:cluster.mean*shard,
      glowstone:Math.max(glowstone.mean,crusher.result.count)*worth('glowstone_dust'),
      hopper:5*worth('iron_ingot')+8*worth('spruce_planks'),
      spyglass:2*worth('copper_ingot')+shard
    },
    conditionalUses:{spyglass:'apotheosis:sightshelf',glowstone:'enigmaticlegacy:lamps/big_lamp'},
    sha256:{vanilla:vanilla.sha256,create:create.sha256,ie:ie.sha256,apotheosis:apo.sha256,legacy:legacy.sha256}
  };
}
module.exports={verifyEffects,verifyRecipes,processingOutputs};
