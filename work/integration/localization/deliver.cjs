// Standalone, client-only delivery for a stopped test instance. Never update
// gameplay scripts, other languages, or a file the player may have changed.
'use strict';
const fs=require('node:fs'), path=require('node:path'), crypto=require('node:crypto');
const assert=require('node:assert/strict');
const {assemble}=require('../build.cjs');
const config=require('../config.json');
const {manifest,read}=require('./assemble-module.cjs');
const coverage=require('./coverage-report.json');
const jei={file:'jei-1.20.1-forge-15.24.0.151.jar',sha256:'11ee21888d321a697a9c6c23a10520eeb78b7962e3f481a28bb23a2fa52667a5'};
const sha=bytes=>crypto.createHash('sha256').update(bytes).digest('hex');
const owner='localization_zh_cn', optional='jei_information';
const output=path.resolve(__dirname,'../../../outputs','联动试用版-v'+config.version);

function allowed(rel) {
  return /^kubejs\/assets\/[a-z0-9_-]+\/lang\/zh_cn\.json$/.test(rel)
    || /^kubejs\/assets\/immersiveengineering\/manual\/zh_cn\/[a-z0-9_]+\.txt$/.test(rel);
}
function payload(dir=output) {
  const built=assemble(), list=read(path.join(dir,'文件清单.json'));
  assert.equal(list.version,config.version);
  const entries=new Map(list.files.map(row=>[row.path,row]));
  assert.equal(entries.size,list.files.length,'duplicate package entries');
  const rows=[];
  for(const [rel,entry] of built.files) {
    if(!entry.modules.includes(owner) && !(rel==='kubejs/assets/jei/lang/zh_cn.json' && entry.modules.includes(optional)))continue;
    assert(allowed(rel),'unexpected language output: '+rel);
    const row=entries.get(rel);
    assert(row,'missing language manifest entry: '+rel);
    assert.deepEqual(row.modules,entry.modules);
    const bytes=fs.readFileSync(path.join(dir,'安装内容',rel));
    assert(sha(bytes)===row.sha256 && sha(entry.content)===row.sha256,'stale language payload: '+rel);
    rows.push({rel,bytes,hash:row.sha256,optional:entry.modules.includes(optional)});
  }
  assert(rows.some(r=>!r.optional),'Chinese overlays disabled');
  return rows;
}

function status(file,kind) {
  const s=fs.lstatSync(file,{throwIfNoEntry:false});
  if(!s)return false;
  assert(!s.isSymbolicLink() && (kind==='dir'?s.isDirectory():s.isFile()),'unexpected file or link: '+file);
  return true;
}
function checkRoot(root) {
  assert(root && path.isAbsolute(root),'supply an absolute test instance directory');
  for(let p=path.resolve(root);p!==path.dirname(p);p=path.dirname(p))assert(status(p,'dir'),'missing instance directory');
  for(const name of ['mods','kubejs'])assert(status(path.join(root,name),'dir'),'missing '+name);
}
function pinMods(root,rows) {
  const mods=path.join(root,'mods'), names=fs.readdirSync(mods);
  const pins=new Map();
  const kube=manifest.find(row=>row.file.startsWith('kubejs-'));
  pins.set(kube.file,kube.sha256);
  for(const row of rows) {
    const ns=row.rel.split('/')[2];
    const pin=row.optional?jei:coverage.namespaces[ns];
    assert(pin,'unverified namespace: '+ns);
    pins.set(pin.file,pin.sha256);
  }
  for(const [file,hash] of pins) {
    const jar=path.join(mods,file);
    assert(names.includes(file)&&status(jar,'file')&&sha(fs.readFileSync(jar))===hash.toLowerCase(),'mod pin mismatch: '+file);
  }
}

function folderFor(root,rel,create=false) {
  assert(allowed(rel),'not a Chinese client resource: '+rel);
  let current=root;
  for(const segment of rel.split('/').slice(0,-1)) {
    current=path.join(current,segment);
    if(!status(current,'dir') && create)fs.mkdirSync(current);
  }
  return path.join(root,rel);
}
function deliver(root,rows,install=false) {
  checkRoot(root);
  const seen=new Set(),missing=[],conflicts=[];
  for(const row of rows) {
    assert(!seen.has(row.rel),'duplicate destination');
    seen.add(row.rel);
    assert.equal(sha(row.bytes),row.hash,'changed language bytes');
    const file=folderFor(root,row.rel);
    if(!status(file,'file'))missing.push(row);
    else if(sha(fs.readFileSync(file))!==row.hash)conflicts.push(row.rel);
  }
  const summary={expected:rows.length,matching:rows.length-missing.length-conflicts.length,
    missing:missing.map(r=>r.rel),conflicts,created:0};
  if(!install)return summary;
  assert(!conflicts.length,'existing resources differ, no overwrite: '+conflicts.join(', '));
  // Preflight the entire set first. A concurrent creator cannot be overwritten.
  // A partial run can be resumed, and any damaged file will stop a later run.
  for(const {rel,bytes} of missing)fs.writeFileSync(folderFor(root,rel,true),bytes,{flag:'wx'});
  const after=deliver(root,rows);
  assert.equal(after.matching,rows.length,'delivery incomplete: run check');
  return {...after,created:missing.length};
}
function run(action,root) {
  assert(['check','install-missing'].includes(action),'use check or install-missing');
  checkRoot(root);
  const hasJei=fs.readdirSync(path.join(root,'mods')).some(n=>/^jei-.*\.jar$/i.test(n));
  const rows=payload().filter(r=>!r.optional||hasJei);
  pinMods(root,rows);
  return {...deliver(root,rows,action==='install-missing'),jeiIncluded:rows.some(r=>r.optional),
    languageKeys:rows.filter(r=>r.rel.endsWith('.json')).reduce((s,r)=>s+Object.keys(JSON.parse(r.bytes)).length,0),
    manualPages:rows.filter(r=>r.rel.endsWith('.txt')).length};
}
if(require.main===module) {
  const [action,root]=process.argv.slice(2);
  const result=run(action,root);
  console.log(JSON.stringify(result,null,2));
  if(result.matching!==result.expected)process.exitCode=2;
}
module.exports={allowed,payload,deliver,run};
