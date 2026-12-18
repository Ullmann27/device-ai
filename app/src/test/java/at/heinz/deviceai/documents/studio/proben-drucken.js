// Prints the sample pages of the document studio to PDF with headless Chromium, the way the pages are judged on
// the desk. The pages come from StudioSampleDocumentsTest (app/build/continuum-documents-proben/*.html).
// Usage: node proben-drucken.js <directory with the pages> <directory for the PDF files>
// Nothing here runs in the app; on the phone the same page is printed by the System WebView.
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

(async () => {
  const [from, to] = process.argv.slice(2).map((dir) => path.resolve(dir));
  if (!from || !to) { console.error('usage: node proben-drucken.js <pages> <output>'); process.exit(2); }
  fs.mkdirSync(to, { recursive: true });
  const browser = await chromium.launch();
  console.log('chromium ' + browser.version());
  let failed = false;
  for (const name of fs.readdirSync(from).filter((file) => file.endsWith('.html')).sort()) {
    const page = await browser.newPage();
    const trouble = [];
    page.on('console', (message) => trouble.push(message.type() + ': ' + message.text()));
    page.on('pageerror', (error) => trouble.push('error: ' + error.message));
    page.on('requestfailed', (request) => trouble.push('not loaded: ' + request.url()));
    const requested = [];
    page.on('request', (request) => requested.push(request.url()));
    await page.goto('file://' + path.join(from, name));
    await page.evaluate(() => document.fonts.ready);
    // Every face a page uses must have loaded from the bundled files; a fallback font would change the look.
    const faces = await page.evaluate(() => [...document.fonts].map((face) => face.family + ' ' + face.weight + ' ' + face.style + ' ' + face.status));
    const used = faces.filter((face) => face.endsWith(' loaded'));
    const broken = faces.filter((face) => face.endsWith(' error'));
    const outside = requested.filter((url) => !url.startsWith('file://') && !url.startsWith('data:'));
    const target = path.join(to, name.replace(/\.html$/, '.pdf'));
    await page.pdf({ path: target, preferCSSPageSize: true, printBackground: true });
    console.log(name + ': fonts loaded ' + used.length + ', failed ' + broken.length + ', requests outside the page ' + outside.length +
      ', messages ' + trouble.length + ' -> ' + target);
    for (const line of [...broken, ...outside, ...trouble]) console.log('  ' + line);
    if (broken.length || outside.length || trouble.length) failed = true;
    await page.close();
  }
  await browser.close();
  process.exit(failed ? 1 : 0);
})();
