// Kopiert die installierten Sprachserver ohne Ballast: node pack.js <ziel>
const fs = require('fs');
const path = require('path');

const source = path.join(__dirname, 'node_modules');
const target = path.resolve(process.argv[2], 'node_modules');
// Von den extrahierten VS-Code-Servern braucht Gimbal nur HTML, CSS und JSON
const unused = ['.bin', 'vscode-markdown-languageservice', 'node-html-parser', 'css-select', 'css-what',
  'vscode-langservers-extracted/lib/eslint-language-server', 'vscode-langservers-extracted/lib/markdown-language-server']
  .map(p => path.join(source, p));

fs.cpSync(source, target, {
  recursive: true,
  filter: f => !f.endsWith('.map') && !unused.includes(f),
});
