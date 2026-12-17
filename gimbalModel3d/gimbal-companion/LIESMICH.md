# Gimbal Companion

Desktop-Companion für die IDE „Gimbal“ (Java Swing/JavaFX, Windows und Linux): ein kleiner Roboter mit Terminal-Gesicht in zwei Gimbal-Ringen.

## Inhalt

| Ordner | Was | Wofür |
|---|---|---|
| `java/` | `GimbalCompanion.java` + 320 transparente PNGs (320×320, 20 Bilder/s) | Direkt in die IDE einbauen |
| `model/gimbal.glb` | 3D-Modell mit 6 Animationen | Blender, Unity, Godot, three.js |
| `web/src/bot.js` | Quelle: Geometrie, Material, Gesicht, Bewegungen (three.js) | Figur verändern |
| `web/vorschau.html` | Interaktive Vorschau | Im Browser öffnen |

## Zustände

| Java | Clip im GLB / Ordner | Dauer | Wann |
|---|---|---|---|
| `IDLE` | `idle` | 4 s | nichts los |
| `BUILD` | `build` | 2 s | Build oder Tests laufen |
| `OK` | `ok` | 2 s | Erfolg (geht nach 4 s auf `IDLE`) |
| `ERROR` | `error` | 2 s | Fehler oder Absturz (geht nach 4 s auf `IDLE`) |
| `ROLL` | `roll` | 2 s | rollt an eine zufällige Stelle |
| `SLEEP` | `sleep` | 4 s | 5 Minuten keine Aktivität |

Alle Clips laufen als nahtlose Schleife.

## Einbau in die IDE

1. `java/gimbal/companion/GimbalCompanion.java` in den Java-Quellordner kopieren.
2. `java/gimbal/companion/frames/` nach `src/main/resources/gimbal/companion/frames/` kopieren (Maven/Gradle).
3. Starten und mit Ereignissen verbinden:

```java
SwingUtilities.invokeLater(() -> {
    companion = new GimbalCompanion(160); // Größe in Pixeln
    companion.show();
});

companion.setState(GimbalCompanion.State.BUILD); // Build startet
companion.setState(GimbalCompanion.State.OK);    // Exit-Code 0
companion.setState(GimbalCompanion.State.ERROR); // Exit-Code != 0
companion.activity();                            // bei Tastendruck in Editor/Terminal
```

Ohne Build-System testen, im Ordner `java/`:

```
javac -encoding UTF-8 gimbal/companion/GimbalCompanion.java
java gimbal.companion.GimbalCompanion
```

Ziehen verschiebt ihn, Klick freut ihn, Rechtsklick öffnet das Menü.

## Hinweise

- Der Java-Code braucht nur das JDK, kein JavaFX. Er läuft auch neben JavaFX-Fenstern.
- JavaFX und Swing können GLB nicht von Haus aus laden. Für die IDE deshalb die PNGs verwenden.
- Transparenz braucht unter Linux einen Compositor. Ohne ihn ist der Hintergrund schwarz.
- Unter Wayland entscheidet der Desktop, ob „immer im Vordergrund“ und das Positionieren funktionieren.
- Im GLB wechselt das Gesicht, indem jeweils eines der Objekte `Gesicht0…n` auf Größe 1 und die anderen fast auf 0 skaliert werden. Die Farben von Antenne und LEDs sind im GLB nicht animiert, in den PNGs schon.

## Figur verändern

In `web/src/bot.js`: Farben oben in `makeBot()` (`shell` ist das Orange), Gesichter in `face()`, Bewegungen in `pose()`. Danach in `web/`: `npm install && npm run build`, dann `vorschau.html` öffnen. `src/export.js` erzeugt im Browser mit `exportGLB()` ein neues GLB (Base64).
Die PNGs entstehen, indem `makeStage()` pro Zustand alle 1/20 s ein Bild rendert (`update(state, t)`, `render()`, `canvas.toDataURL()`), mit `bot.root.rotation.y = -0.16`.
