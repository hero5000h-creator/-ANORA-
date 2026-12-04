// CI (r8-analyzer): opens the R8 Configuration Analyzer's HTML report in a headless browser (the page works its
// scores out from data embedded in it) and prints the lines with percentages, for the job log and summary.
// Usage: node r8-scores.mjs <report.html>
import { chromium } from 'playwright';
import { pathToFileURL } from 'node:url';

const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1400, height: 1000 } });
await page.goto(pathToFileURL(process.argv[2]).href);
await page.waitForTimeout(4000);
const text = await page.evaluate(() => document.body.innerText);
await browser.close();
const lines = text.split('\n').map(s => s.trim()).filter(Boolean);
let shown = 0;
for (let i = 0; i < lines.length && shown < 40; i++) {
  if (/%/.test(lines[i]) || /^(shrink|optimi|obfusc|overall|classes|methods|fields)/i.test(lines[i])) {
    console.log(lines[i].slice(0, 160)); shown++;
  }
}
if (!shown) console.log(lines.slice(0, 60).join('\n'));
