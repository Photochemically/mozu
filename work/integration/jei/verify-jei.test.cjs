'use strict';
// Optional real inputs. Run explicitly with MOZU_JEI_JAR and MOZU_MODS_DIR.
const {test} = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const {archive} = require('../../l13/audit-lib.cjs');
const pins = require('../../mod-audit/manifest.json');
const {assemble} = require('../build.cjs');
const built = assemble();
function jar(prefix) {
  const pin = pins.find(p=>p.file.startsWith(prefix));
  const file = path.join(process.env.MOZU_MODS_DIR || 'C:/mods', pin.file);
  const a = archive(file);
  assert.equal(a.sha256,pin.sha256.toLowerCase());
  return {file,a};
}
const file = process.env.MOZU_JEI_JAR;
assert(file,'Set MOZU_JEI_JAR to JEI 15.24.0.151 for the optional integration check');
const jei = archive(file);
assert.equal(jei.sha256,'11ee21888d321a697a9c6c23a10520eeb78b7962e3f481a28bb23a2fa52667a5');
const parse = (a,f)=>JSON.parse(a.read(f).toString('utf8'));
function javap(file,...classes) {
  const exe = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap') : 'javap';
  return execFileSync(exe,['-J-Duser.language=en','-classpath',file,'-c','-s','-p',...classes],{encoding:'utf8',maxBuffer:4e6});
}
test('Only fill missing JEI translations without overwriting existing ones',()=>{
  const en = parse(jei,'assets/jei/lang/en_us.json'), zh = parse(jei,'assets/jei/lang/zh_cn.json');
  assert.equal(Object.keys(en).length,135);
  assert.equal(Object.keys(zh).length,132);
  const extra = JSON.parse(built.files.get('kubejs/assets/jei/lang/zh_cn.json').content);
  assert.deepEqual(Object.keys(extra).sort(),Object.keys(en).filter(k=>!Object.hasOwn(zh,k)).sort());
  for (const key of Object.keys(extra)) assert(!en[key].includes('%'));
});
test('KubeJS checks JEI before registering and calls the list overload available in the locked JEI',()=>{
  const base='dev.latvian.mods.kubejs.', pkg=base+'integration.forge.jei.';
  const api=javap(jar('kubejs-').file,base+'forge.BuiltinKubeJSForgePlugin',base+'script.ScriptFileInfo',
    pkg+'JEIPlugin',pkg+'InformationJEIEventJS');
  assert.match(api,/String jei\s+12:.*ModList\.isLoaded:.*\s+15: ifeq\s+21\s+18:.*JEIEvents\.register:/);
  assert.match(api,/String requires[\s\S]+?requiredMods[\s\S]+?Platform\.isModLoaded:/);
  assert.match(api,/JEIEvents\.INFORMATION:[\s\S]+?InformationJEIEventJS\."<init>"/);
  const sig='(Ljava/util/List;Lmezz/jei/api/ingredients/IIngredientType;[Lnet/minecraft/network/chat/Component;)V';
  assert(api.includes('IRecipeRegistration.addIngredientInfo:'+sig));
  assert(javap(file,'mezz.jei.api.registration.IRecipeRegistration').includes('descriptor: '+sig));
});
test('Stable fabric recipe has the four-thread weaving pattern documented on the info page',()=>{
  const recipe = parse(jar('dimdoors-').a,'data/dimdoors/recipes/tesselating/stable_fabric.json');
  assert.equal(recipe.type,'dimdoors:shaped_tesselating');
  assert.deepEqual(recipe.pattern,['XX','XX']);
  assert.equal(recipe.key.X.item,'dimdoors:world_thread');
  assert.equal(recipe.result.item,'dimdoors:stable_fabric');
  assert(built.jeiInfo.get(recipe.result.item).lines.join('').includes('4 个世界纤维排成正方形'));
});
