'use strict';
// B4 神化词缀装备拆解与回收估值（静态）。
// 只读锁定 Apotheosis 7.4.8 JAR（data/apotheosis/recipes/salvaging|reforging|rarities）与已提交证据
// （loot-gear-review / loot-gem-review / loot-budget/quality）。核对拆解配方、匹配与消耗方法、
// 稀有度材料、耐久折算与随机区间；区分拆解与先取宝石。默认只读，--write 才重建 results.json。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const { archive } = require('../audit-lib.cjs');
const values = require('../loot-valuation/values.json');

const OUT = path.join(__dirname, 'results.json');
const APO_DEFAULT = 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
const APO_SHA = '5ed8c17cf62837bb649d1054e3e4fe93c4d9bdec98fe9f332e2637a260da30da';

function openApo(file = process.env.MOZU_APO_JAR || APO_DEFAULT) {
  const jar = archive(file);
  assert.equal(jar.sha256, APO_SHA, 'Apotheosis JAR digest mismatch');
  return jar;
}
function readJson(jar, file) { return JSON.parse(jar.read(file).toString('utf8')); }

// —— 拆解配方：data/apotheosis/recipes/salvaging/*.json ——
// 输入两类：gem（→ 尘）与 affix_item（→ 稀有度材料）；另有马铠硬编码条目。
function readSalvageRecipes(jar) {
  const files = jar.names.filter(n => n.startsWith('data/apotheosis/recipes/salvaging/') && n.endsWith('.json')).sort();
  const gemDust = {}, material = {}, horseArmor = [];
  for (const f of files) {
    const j = readJson(jar, f);
    assert(j.input && Array.isArray(j.outputs) && j.type==='apotheosis:salvaging', f);
    assert.deepEqual(j.conditions,[{type:'apotheosis:module',module:'adventure'}]);
    const rec = {
      file: f.replace('data/apotheosis/recipes/salvaging/', ''),
      input: j.input,
      outputs: j.outputs.map(o => ({ item: o.stack.item, min: o.min_count, max: o.max_count })),
    };
    if (j.input.type === 'apotheosis:gem') gemDust[j.input.rarity] = rec;
    else if (j.input.type === 'apotheosis:affix_item') material[j.input.rarity] = rec;
    else if (j.input.item && /horse_armor$/.test(j.input.item)) horseArmor.push(rec);
    else throw Error('Unrecognized salvage input: ' + f);
  }
  return { gemDust, material, horseArmor };
}

const {inspect}=require('../pumpkin-review/audit-pumpkin-review.cjs');
const {encode}=require('../loot-budget/analyze.cjs');
const gem=require('../loot-gem-review/results.json');
const gear=require('../loot-gear-review/results.json');
const quality=require('../loot-budget/quality/policy.json');
const {upgrade}=require('../loot-gem-review/audit.cjs');

function verifyMethods() {
  const p='dev.shadowsoffire.apotheosis.', a=p+'adventure.';
  const menu=a+'affix.salvaging.SalvagingMenu', recipe=a+'affix.salvaging.SalvagingRecipe';
  const forge=a+'affix.reforging.ReforgingMenu', slot=forge+'$ReforgingResultSlot';
  const test=p+'util.AffixItemIngredient',withdraw=a+'socket.WithdrawalRecipe';
  const api=inspect(process.env.MOZU_APO_JAR||APO_DEFAULT,[menu,recipe,forge,slot,test,withdraw]);
  const verified=[];
  function check(cls,method,...tokens) {
    const body=api.code(cls,method).map(l=>l.replace(/\s+/g,' '));
    let i=0;
    for(const t of tokens) {
      while(i<body.length && !body[i].includes(t))i++;
      assert(i++<body.length,cls+'.'+method+' missing step '+t);
    }
    verified.push(cls.split('.').pop()+'.'+method);
  }
  check(test,'test','AffixHelper.getRarity','AffixHelper.getAffixes','Map.size','ifle','isBound','ifeq','rarity:','if_acmpne');
  check(recipe,'matches','Ingredient.test');
  check(menu,'findMatch','m_44013_','SalvagingRecipe.matches','ifeq','areturn','aconst_null','areturn');
  check(menu,'getSalvageCounts','OutputData.min','OutputData.max','m_41763_','ifeq','m_41776_','m_41773_','isub',
    'imul','m_41776_','idiv','i2f','Math.round','Math.max');
  check(menu,'getSalvageCount','getSalvageCounts','iconst_1','iadd','RandomSource.m_216339_');
  check(menu,'salvageItem','findMatch','Collections.emptyList','getOutputs','getSalvageCount','m_41764_','List.add');
  check(menu,'salvageAll','salvageItem','ItemStack.f_41583_','Slot.m_5852_','insertItem','giveItem');
  check(withdraw,'m_5818_','SIGIL_OF_WITHDRAWAL','SocketHelper.getGems');
  check(withdraw,'onCraft','SocketedGems.size','SocketedGems.get','gemStack','uuids','Player.m_36356_',
    'Block.m_49840_','iinc','goto','SocketedGems.EMPTY','SocketHelper.setGems');
  check(forge,'getRarity','iconst_1','RarityRegistry.getMaterialRarity');
  check(forge,'m_6199_','getRarity','getRecipeFor','ReforgingRecipe.sigilCost','ReforgingRecipe.matCost','ReforgingRecipe.levelCost');
  for(const [i,method] of ['getSigilCost','getMatCost','getLevelCost'].entries())
    check(forge,method,'iconst_'+i,'iaload','iinc 1, 1','imul');
  check(slot,'m_8010_','getSigilCost','getMatCost','getLevelCost');
  check(slot,'m_142406_','Player.m_7500_','ifne','getSigilCost','getMatCost','getLevelCost','m_41774_','m_41774_',
    'getExpCostForSlot','chargeExperience');
  return verified;
}

// The matching recipe is the first matching ingredient. Never sum horse armor and affix outputs.
function findRecipe(ordered,stack) {
  return ordered.find(({input:i})=>{
    if(i.item)return i.item===stack.id;
    if(i.type!=='apotheosis:affix_item')throw Error('Expected gear input');
    return stack.affixes>0 && stack.bound===true && i.rarity===stack.rarity;
  }) ?? null;
}

function scaledMax(min,max,remainingFrac) {
  assert(Number.isFinite(remainingFrac)&&remainingFrac>=0&&remainingFrac<=1);
  return Math.max(min,Math.floor(max*remainingFrac));
}
function byDamage(min,max,maximum,damage) {
  assert(Number.isInteger(maximum)&&maximum>=0&&Number.isInteger(damage)&&damage>=0&&damage<=maximum);
  return maximum===0 ? max : Math.max(min, Math.trunc(max*(maximum-damage)/maximum));
}
function durabilityScenarios(min = 1, max = 4) {
  const rows = [];
  for (const [label, frac] of [['满耐久', 1.0], ['四分之三', 0.75], ['半损', 0.5], ['四分之一', 0.25], ['近损坏', 0.001]]) {
    const hi = byDamage(min,max,1000,1000-frac*1000);
    const avg = (min + hi) / 2;
    rows.push({ label, remainingFrac: frac, range: [min, hi], avg });
  }
  return rows;
}

// —— 稀有度材料候选价（提案，非原件事实）——
// 锚点：gem_dust = 2（values.json 已定价）。材料按稀有度单调递增，与 values.json 锚点一致。
// 未知项保留 null；ancient_material 无拆解配方（只有 5 份 material 配方），未发现这种材料的拆解产出。
const MATERIAL_CANDIDATE = {
  'apotheosis:common_material': 2,
  'apotheosis:uncommon_material': 3,
  'apotheosis:rare_material': 5,
  'apotheosis:epic_material': 8,
  'apotheosis:mythic_material': 12,
  'apotheosis:ancient_material': null, // 无拆解配方，候选价暂不给出
};
function existingValue(item) {
  const v = values.items[item];
  return v ? v.value : null;
}

// —— 每件词缀装备的拆解回收价 = 材料候选价 × 期望材料数（按耐久情景）——
function salvageValuePerItem(materialValue, scenarioAvg) {
  return materialValue == null ? null : Math.round(materialValue * scenarioAvg * 100) / 100;
}


function recyclingSinks(jar) {
  const reforging={},cutting={};
  const token=readJson(jar,'data/apotheosis/recipes/sigil_of_withdrawal.json');
  const cost={};
  for(const ch of token.pattern.join('')) {
    const key=token.key[ch],id=key.item||'#'+key.tag;
    cost[id]=(cost[id]??0)+1;
  }
  assert.deepEqual(token.result,{item:'apotheosis:sigil_of_withdrawal',count:4});
  for(const r of gem.rarities) {
    const u=upgrade(r.ordinal), observed=gem.valuation.rows[r.ordinal].upgrade;
    if(!u) {assert.equal(observed,null);continue;}
    assert.deepEqual(u.oneOf,observed.oneOf);
    assert.equal(u.dust,observed.dust);
    cutting[r.id]=u;
    const j=readJson(jar,'data/apotheosis/recipes/reforging/'+r.id+'.json');
    assert.equal(j.type,'apotheosis:reforging');
    assert.equal(j.rarity,'apotheosis:'+r.id);
    assert.deepEqual(j.conditions,[{type:'apotheosis:module',module:'adventure'}]);
    reforging[j.rarity]=[1,2,3].map(slot=>({slot,materialCost:slot*j.material_cost,
      sigilCost:slot*j.sigil_cost,levelRequirement:slot*j.level_cost}));
  }
  return {cutting,reforging,withdrawal:{cost,result:token.result}};
}

function representatives() {
  return gear.structures.flatMap(g=>{
    const items={
      shiraz_palace:['diamond_chestplate','netherite_chestplate'],
      bandit_towers:['iron_chestplate','diamond_chestplate'],
      plague_asylum:['iron_chestplate','chainmail_chestplate']
    }[g.structure];
    return items.map(id=>{
      const item='minecraft:'+id;
      const states=g.tables.flatMap(t=>t.gear.filter(s=>s.item===item && s.directTable===t.table && s.source==='base'));
      assert(states.length>0,item);
      const {face,economic}=states[0];
      assert(states.every(s=>s.face===face&&s.economic===economic));
      return {structure:g.structure,item,primaryDictionary:existingValue(item),face,economic,
        direct:states.map(s=>({table:s.directTable,pool:s.poolIndex,expected:s.expected,enchantedRequest:!!s.enchant,remaining:s.remaining}))};
    });
  });
}

function main({write=false}={}) {
  const jar=openApo(), verified=verifyMethods(),recipes=readSalvageRecipes(jar);
  assert.equal(gem.evidence.sha256.apotheosis,jar.sha256);
  assert.equal(Object.keys(recipes.material).length,5);
  const salvageMatrix=gem.rarities.map(r=>{
    const id='apotheosis:'+r.id, mat=r.material, value=MATERIAL_CANDIDATE[mat];
    const recipe=recipes.material[id];
    if(!recipe) {
      assert.equal(r.id,'ancient');
      assert.equal(value,null);
      return {rarity:id,material:mat,recipe:null,candidate:null,perItem:null};
    }
    const [out]=recipe.outputs;
    assert.equal(out.item,mat);
    assert.equal(recipe.outputs.length,1);
    assert.equal(existingValue(mat),null);
    assert(value>0 && out.min>0 && out.max>=out.min);
    return {rarity:id,material:mat,recipe:recipe.file,candidate:value,
      affixPremiumForComparison:quality.affixPremium[r.id],
      perItem:durabilityScenarios(out.min,out.max).map(s=>({...s,salvageValue:salvageValuePerItem(value,s.avg)}))};
  });
  const result={schema:2,mode:'conditional-estimates',sha256:jar.sha256,verified,
    horseArmor:recipes.horseArmor,salvageMatrix,recycling:recyclingSinks(jar),representative:representatives()};
  if(write)fs.writeFileSync(OUT,encode(result));
  return result;
}

module.exports={openApo,readSalvageRecipes,scaledMax,byDamage,durabilityScenarios,salvageValuePerItem,
  recyclingSinks,existingValue,findRecipe,main,APO_SHA,MATERIAL_CANDIDATE};
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(!args.length || (args.length===1 && args[0]==='--write'));
  const out=main({write:!!args.length});
  if(!args.length)assert.deepEqual(out,JSON.parse(fs.readFileSync(OUT,'utf8')));
  console.log('Verified',out.verified.length,'methods and',out.representative.length,'representatives');
}
