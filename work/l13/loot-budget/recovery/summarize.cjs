'use strict';
// Export only the summary emitted by ReviewedSourcesTest. Never touch a world or a trial pack.
const fs=require('node:fs'), path=require('node:path'), assert=require('node:assert/strict');
const siteStats=JSON.parse(fs.readFileSync(path.resolve(__dirname,'../../bridge/build/reports/b4-reviewed-slots.json')));
assert.equal(siteStats.length,40);
assert(siteStats.every(r=>r.oldKeptBefore===r.oldKeptAfter && r.kept+r.substituted+r.empty===28));
const report={schema:1,scope:'12 independent pieces, not a rolled building or a spawn probability',
  trialSharePercent:30,sitesPerBand:[1,7,17,41],rareMasks:[0,15],siteStats};
const file=path.join(__dirname,'results.json'), args=process.argv.slice(2);
if (!args.length)assert.deepEqual(report,JSON.parse(fs.readFileSync(file)));
else {
  assert.deepEqual(args,['--write']);
  fs.writeFileSync(file,JSON.stringify(report,null,2)+'\n');
}
