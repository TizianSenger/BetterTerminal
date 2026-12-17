// Baut src/page.js + page.html zu einer einzigen Datei: vorschau.html
import { build } from 'esbuild';
import { readFileSync, writeFileSync } from 'node:fs';
const r = await build({ entryPoints: ['src/page.js'], bundle: true, minify: true, write: false });
const js = r.outputFiles[0].text.replaceAll('</script', '<\\/script');
writeFileSync('vorschau.html', readFileSync('page.html', 'utf8').replace('/*JS*/', () => js));
