// Compare the exact client language paths. Other resource formats and hard-coded strings are out of scope.
'use strict';
const {manifest, checkedJar} = require('./assemble-module.cjs');
const dir = process.argv[2] || process.env.MOZU_MODS_DIR;
const rows = [];
for (const pin of manifest) {
  const jar = checkedJar(dir, pin);
  const row = {jar: pin.file, en: 0, zh: 0, missing: 0, emptyMissing: 0, extra: 0, sameLatin: 0};
  // Some upstream files repeat keys. Count the final value once, as the JSON object loader does.
  const load = key => JSON.parse(new TextDecoder('utf-8', {fatal:true}).decode(jar.read(key)));
  for (const file of jar.names.filter(n => /^assets\/[^/]+\/lang\/en_us\.json$/.test(n))) {
    const zhFile = file.replace('/en_us.json', '/zh_cn.json');
    const en = load(file), zh = jar.names.includes(zhFile) ? load(zhFile) : {};
    const missing = Object.keys(en).filter(key => !Object.hasOwn(zh,key));
    row.en += Object.keys(en).length;
    row.zh += Object.keys(zh).length;
    row.missing += missing.length;
    row.emptyMissing += missing.filter(key => !en[key]).length;
    row.extra += Object.keys(zh).filter(key => !Object.hasOwn(en,key)).length;
    row.sameLatin += Object.keys(en).filter(key => en[key] === zh[key] && /[A-Za-z]{3}/.test(en[key])).length;
  }
  rows.push(row);
}
console.log(JSON.stringify(rows,null,2));
