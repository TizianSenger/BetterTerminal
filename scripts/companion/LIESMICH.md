# Figur des Companions

Quelltext der 3D-Figur. Gimbal braucht ihn nicht zum Bauen, sondern nur, wer die Figur ändern will. Was die App lädt, liegt fertig in `src/main/resources/dev/gimbal/companion`.

| Ändern | Wo | Danach |
|---|---|---|
| Bewegung und Gesicht | `pose()` und `face()` in `src/bot.js` | dasselbe in `FigurePose.java` nachziehen |
| Form und Material | `makeBot()` in `src/bot.js` | `npm install && npm run build`, `export.html` öffnen, neue `figur.bin.gz` zu den Ressourcen kopieren |
| Licht | `licht.py` (braucht numpy) und `makeEnv()` in `src/bot.js` | neue `licht.bin.gz` zu den Ressourcen kopieren |

`npm run build` erzeugt auch `vorschau.html`, eine Vorschau mit allen Bewegungen. Auf der Seite `export.html` lässt sich außerdem ein GLB für Blender und andere 3D-Programme speichern.
