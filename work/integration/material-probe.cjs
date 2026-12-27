'use strict';
// Optional KubeJS server script for an isolated test session. Never installed by build.cjs.
const fs=require('node:fs');
const assert=require('node:assert/strict');
const crypto=require('node:crypto');
const {assemble}=require('./build.cjs');
const {originals,audit}=require('./materials.cjs');

function plan(src=originals()){
  const a=assemble(), proof=audit(src,a), cases=[];
  for(const [name,mat] of Object.entries(a.materials)){
    // A substitute-only rod has no primary ingredient for MaterialManager.from.
    if(mat.crafting_items.main?.item)
      cases.push(['material',mat.crafting_items.main.item,'expedition:'+name,Object.keys(mat.stats).sort()]);
  }
  for(const name of ['brass','electrum','steel','crimson_steel','azure_electrum']){
    const mat=src.read('data/silentgear/silentgear_materials/'+name+'.json');
    cases.push(['material',proof.tags[mat.crafting_items.main.tag][0],'silentgear:'+name,Object.keys(mat.stats).sort()]);
  }
  for(const [tag,items] of Object.entries(proof.tags))for(const item of items)cases.push(['tag',item,tag]);
  for(const [name,r] of Object.entries(a.recipes)){
    if(!['industrial_alloys','gear_alloys','wire_weaving','slate_processing','dark_lining','workshop_assembly','woven_transport',
      'workshop_recovery','sigil_workshop','sheet_finishing','advanced_metallurgy','industrial_kits','powder_finishing','affix_grading','site_recovery','rift_metallurgy','ether_industry',
      'astral_fiber','steelwoven_fiber','apotheosis_support','resource_processing'].some(id=>
        a.modules.find(m=>m.id===id)?.recipes?.[name]))continue;
    const out=(r.results??[r.result])[0];
    const row=['recipe','expedition:'+name,out.item,out.count??1,r.type];
    if(r.type==='create:crushing')row.push(r.results.map(entry=>[entry.item,entry.count??1,entry.chance??1]));
    cases.push(row);
  }
  const tiers=['common','uncommon','rare','epic','mythic'];
  if(a.modules.some(m=>m.id==='affix_salvage'))for(const tier of tiers)
    cases.push(['salvage','apotheosis:salvaging/'+tier+'_material','apotheosis:'+tier+'_material',1,tier==='common'?1:2]);
  if(a.modules.some(m=>m.id==='affix_grading')){
    for(const [i,dust] of ['glowing','blazing','glittery'].entries())cases.push(['grade','silentgear:'+dust+'_dust',i+1]);
    for(const [i,tier] of tiers.slice(2).entries())cases.push(['grade','apotheosis:'+tier+'_material',i+2]);
  }
  return cases;
}

// Serialized verbatim. Keep this function compatible with the pinned Rhino.
function inspect(event, cases, stamp){
  console.info('[MOZU_MATERIAL_BEGIN] '+stamp);
  const server=event.server;
  const failures=[];
  cases.forEach(row=>{
    try {
      if(row[0]==='tag'){
        if(!Ingredient.of('#'+row[2]).test(Item.of(row[1])))throw Error('tag '+row[2]);
      }else if(row[0]==='grade'){
        const Grader=Java.loadClass('net.silentchaos512.gear.block.grader.GraderTileEntity');
        const sample=Item.of(row[1]);
        if(sample.isEmpty()||!Ingredient.of('#silentgear:grader_catalysts').test(sample)
            ||Grader.getCatalystTier(sample)!==row[2])throw Error('wrong catalyst tier');
      }else if(row[0]==='material'){
        const Manager=Java.loadClass('net.silentchaos512.gear.gear.material.MaterialManager');
        const Instance=Java.loadClass('net.silentchaos512.gear.gear.material.MaterialInstance');
        const mat=Manager.from(Item.of(row[1]));
        if(!mat||String(mat.getId())!==row[2])throw Error('material '+(mat?mat.getId():'missing'));
        const it=mat.getPartTypes(Instance.of(mat)).iterator();
        const parts=[];
        while(it.hasNext())parts.push(String(it.next().getName()));
        if(parts.sort().join(',')!==row[3].map(p=>'silentgear:'+p).join(','))throw Error('parts '+parts);
      }else{
        const RL=Java.loadClass('net.minecraft.resources.ResourceLocation');
        const lookup=server.getRecipeManager().byKey(new RL(row[1]));
        if(!lookup.isPresent())throw Error('missing');
        const recipe=lookup.get();
        if(row[0]==='salvage'){
          const outputs=recipe.getOutputs();
          if(outputs.size()!==1)throw Error('duplicate salvage output');
          const output=outputs.get(0);
          if(output.getMin()!==row[3]||output.getMax()!==row[4]||output.getStack().getCount()!==1||
              !output.getStack().getItem().equals(Item.of(row[2]).getItem()))throw Error('unexpected salvage rule');
          return;
        }
        if(row[5]){
          const drops=recipe.getRollableResults();
          if(drops.size()!==row[5].length)throw Error('wrong recovery output count');
          for(let j=0;j<drops.size();j++){
            const entry=drops.get(j), item=entry.getStack(), expected=row[5][j];
            if(item.isEmpty()||!item.getItem().equals(Item.of(expected[0]).getItem())
                ||item.getCount()!==expected[1]||Math.abs(entry.getChance()-expected[2])>0.000001)
              throw Error('wrong recovery output '+j);
          }
        }
        const stack=row[4]==='immersiveengineering:arc_furnace'?recipe.getBaseOutputs().get(0):
          recipe.getResultItem(server.registryAccess());
        if(!stack||stack.isEmpty()||!stack.getItem().equals(Item.of(row[2]).getItem())||stack.getCount()!==row[3])
          throw Error('unexpected output '+stack);
      }
    }catch(err){
      failures.push(row[0]+' '+row[1]+' '+row[2]);
      console.error('[MOZU_MATERIAL_ERROR] '+row[0]+' '+row[1]+' '+err);
    }
  });
  console.info('[MOZU_MATERIAL_RESULT] '+JSON.stringify({stamp:stamp,checked:cases.length,failures:failures}));
}
function stampFor(rows){
  return crypto.createHash('sha256').update(JSON.stringify(rows)).update(inspect.toString().replace(/\r/g,'')).digest('hex').slice(0,16);
}
function script(rows){
  return '// Temporary, read-only. One report per login. Remove after the test.\n'+
    'PlayerEvents.loggedIn(event => {\n  ('+inspect.toString()+')(event, '+
    JSON.stringify(rows)+', "'+stampFor(rows)+'");\n});\n';
}
function result(log,rows){
  const marker='[MOZU_MATERIAL_RESULT] ';
  const recent=log.split(/\r?\n/).filter(l=>l.includes(marker)||l.includes('[MOZU_MATERIAL_BEGIN] ')).slice(-2);
  const [begin,line]=recent;
  assert(begin?.includes('[MOZU_MATERIAL_BEGIN] '+stampFor(rows))&&line?.includes(marker),'no completed material observation');
  const r=JSON.parse(line.slice(line.indexOf(marker)+marker.length));
  assert.equal(r.stamp,stampFor(rows),'different probe version');
  assert.equal(r.checked,rows.length,'incomplete observation');
  assert.deepEqual(r.failures,[],'unresolved checks: '+JSON.stringify(r.failures));
  return r;
}
module.exports={plan,script,result};
if(require.main===module){
  const [mode,file,...rest]=process.argv.slice(2);
  assert(['--emit','--read'].includes(mode)&&file&&!rest.length,'--emit NEW_FILE.js | --read latest.log');
  const rows=plan();
  if(mode==='--emit'){
    assert(file.endsWith('.js'));
    fs.writeFileSync(file,script(rows),{flag:'wx'});
    console.log('Generated '+rows.length+' checks. No installation performed.');
  }else console.log(result(fs.readFileSync(file,'utf8'),rows));
}
