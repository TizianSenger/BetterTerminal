// Baut vorschau.html (interaktive Vorschau) und export.html (GLB und Java-Netz neu erzeugen).
import { build } from 'esbuild';
import { readFileSync, writeFileSync } from 'node:fs';
const bundle = async f => (await build({ entryPoints: [f], bundle: true, minify: true, write: false })).outputFiles[0].text.replaceAll('</script', '<\\/script');
const page = await bundle('src/page.js'), exp = await bundle('src/exportpage.js');
writeFileSync('vorschau.html', readFileSync('page.html', 'utf8').replace('/*JS*/', () => page));
writeFileSync('export.html', `<!DOCTYPE html><html lang="de"><meta charset="utf-8"><title>Gimbal Export</title><body style="font:16px system-ui;padding:40px"><p>Das GLB braucht einige Sekunden.</p><button id="java">figur.bin.gz für Java</button> <button id="glb">gimbal.glb</button><script>${exp}</script></body></html>`);
