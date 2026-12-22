'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {execFileSync}=require('node:child_process');
const {allowed,payload,deliver,run}=require('./deliver.cjs');
const {manualDelta,fixedNames,checkedJar,manifest,languages,read}=require('./assemble-module.cjs');
const {assemble}=require('../build.cjs');
const dir=process.env.MOZU_MODS_DIR;
const pin=name=>manifest.find(p=>p.file.startsWith(name));
const ie=checkedJar(dir,pin('ImmersiveEngineering-')),ap=checkedJar(dir,pin('Apotheosis-'));
const shipped=payload();
function instance(t){
  const temp=fs.mkdtempSync(path.join(fs.realpathSync(os.tmpdir()),'mozu-zh-'));
  const root=path.join(temp,'fixture');
  t.after(()=>{
    assert.equal(fs.realpathSync(temp),temp);
    assert.equal(path.dirname(temp),fs.realpathSync(os.tmpdir()));
    assert.match(path.basename(temp),/^mozu-zh-[A-Za-z0-9]{6}$/);
    fs.rmSync(temp,{recursive:true,force:true});
  });
  for(const sub of ['mods','kubejs','saves'])fs.mkdirSync(path.join(root,sub),{recursive:true});
  return root;
}
function disassemble(name,...classes){
  const tool=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',process.platform==='win32'?'javap.exe':'javap'):'javap';
  return execFileSync(tool,['-J-Duser.language=en','-classpath',path.join(dir,pin(name).file),'-p','-c','-v',...classes],
    {encoding:'utf8',maxBuffer:6e6});
}
test('the pinned client reads localized manual pages and sends languages through a separate loader',()=>{
  const builder=disassemble('ImmersiveEngineering-','blusunrize.lib.manual.ManualEntry$ManualEntryBuilder');
  assert(builder.includes('manual/\\u0001/\\u0001.txt')&&builder.includes('manual/en_us/\\u0001.txt'));
  assert.match(builder,/LanguageManager\.m_264236_/);
  checkedJar(dir,pin('kubejs-'));
  const client=disassemble('kubejs-','dev.latvian.mods.kubejs.client.GeneratedClientResourcePack');
  assert.match(client,/KubeJSPaths\.ASSETS[\s\S]*String lang\r?\n[\s\S]*String \.json[\s\S]*Files\.newBufferedReader[\s\S]*JsonObject\.entrySet[\s\S]*LangEventJS\$Key\."<init>"[\s\S]*HashMap\.put/);
  assert.match(client,/protected boolean skipFile[\s\S]*String lang\/[\s\S]*startsWith/);
  const pack=disassemble('kubejs-','dev.latvian.mods.kubejs.script.data.GeneratedResourcePack');
  assert.match(pack,/Files\.walk[\s\S]*GeneratedData\."<init>"[\s\S]*skipFile:[\s\S]*Map\.put/);
});
test('only three new pages, all links exist and names follow the item overlays',()=>{
  const pages=Object.fromEntries(shipped.filter(r=>r.rel.endsWith('.txt')).map(r=>[path.basename(r.rel),r.bytes.toString()]));
  assert.deepEqual(manualDelta(ie,pages).coverage,{english:84,inherited:81,added:['clinker_brick.txt','dyes.txt','electromagnet.txt']});
  const lang=JSON.parse(shipped.find(r=>r.rel.includes('/immersiveengineering/lang/')).bytes);
  for(const id of ['electromagnet','clinker_brick'])assert.equal(pages[id+'.txt'].split('\n')[0],lang['block.immersiveengineering.'+id]);
  const white=JSON.parse(ie.read('data/immersiveengineering/recipes/crafting/lead_white.json'));
  assert.equal(white.result.count,16);
  assert(pages['dyes.txt'].includes('16 份'));
  assert.throws(()=>manualDelta(ie,{...pages,'dyes.txt':pages['dyes.txt'].replace('<&lead_red>','')}),/markup/);
  assert.throws(()=>manualDelta(ie,{...pages,'accumulators.txt':'不覆盖'}),/coverage/);
});
test('Apotheosis fixed names use translation components, but names generated at random do not',()=>{
  const api=disassemble('Apotheosis-','dev.shadowsoffire.apotheosis.adventure.boss.ApothMiniboss');
  assert.match(api,/String use_name_generation[\s\S]*NameHelper\.setEntityName:[\s\S]*Strings\.isNullOrEmpty:[\s\S]*Field name:Ljava\/lang\/String;[^\n]*\n.*Component\.m_237115_:[^\n]*\n.*Mob\.m_6593_:/);
  const names=read(path.join(__dirname,'src/names/apotheosis.json'));
  const langs=languages(ap,'apotheosis');
  const keys=fixedNames(ap,langs,names);
  assert.equal(keys.length,4);
  const data=JSON.parse(shipped.find(r=>r.rel.includes('/apotheosis/')).bytes);
  for(const k of keys)assert.equal(data[k],names[k]);
  for(const key of ['use_name_generation',''])assert(!Object.hasOwn(data,key));
  assert.throws(()=>fixedNames(ap,langs,{...names,Extra:'额外'}),/Stale/);
  assert.throws(()=>fixedNames(ap,{...langs,zh:{'Honeyed Archer':'旧译'}},names),/Existing/);
});
test('check is read-only, delivery is add-only and idempotent, JEI independently optional',t=>{
  const root=instance(t);
  assert.equal(deliver(root,shipped).missing.length,18);
  assert.deepEqual(fs.readdirSync(path.join(root,'kubejs')),[]);
  const plain=shipped.filter(r=>!r.optional);
  assert.equal(deliver(root,plain,true).created,17);
  assert.equal(deliver(root,shipped,true).created,1);
  assert.equal(deliver(root,shipped,true).created,0);
  const built=assemble();
  for(const {rel} of shipped)assert.deepEqual(fs.readFileSync(path.join(root,rel)),Buffer.from(built.files.get(rel).content));
  assert.deepEqual(fs.readdirSync(path.join(root,'saves')),[]);
  assert.deepEqual(fs.readdirSync(path.join(root,'kubejs')),['assets']);
});
test('a changed file at the end of the list prevents earlier writes and is never replaced',t=>{
  const root=instance(t),last=shipped.at(-1),file=path.join(root,last.rel);
  fs.mkdirSync(path.dirname(file),{recursive:true});
  fs.writeFileSync(file,'local work');
  assert.deepEqual(deliver(root,shipped).conflicts,[last.rel]);
  assert.throws(()=>deliver(root,shipped,true),/no overwrite/);
  assert.equal(fs.readFileSync(file,'utf8'),'local work');
  assert(!fs.existsSync(path.join(root,shipped[0].rel)));
});
test('unsafe destinations, reparse points, damaged input and missing pins stop delivery',t=>{
  const root=instance(t);
  for(const rel of ['kubejs/assets/../lang/zh_cn.json','kubejs/assets/jei/lang/en_us.json',
    'kubejs/server_scripts/a.js','kubejs/assets/minecraft/manual/zh_cn/x.txt','saves/level.dat'])assert(!allowed(rel));
  assert.throws(()=>deliver(root,[{...shipped[0],bytes:Buffer.from('tampered')}],true),/changed language/);
  assert.throws(()=>run('install-missing',root),/pin mismatch/);
  const saves=path.join(root,'saves');
  fs.symlinkSync(saves,path.join(root,'kubejs','assets'),process.platform==='win32'?'junction':'dir');
  assert.throws(()=>deliver(root,shipped,true),/link/);
  assert.deepEqual(fs.readdirSync(saves),[]);
});
