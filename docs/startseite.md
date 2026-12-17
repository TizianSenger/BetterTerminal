# Startseite

![Wetter, Uhr, Projekte und letzte Dateien](bilder/startseite.png)

Die Startseite (`Ctrl+Shift+H`) besteht aus Widgets, die du frei anordnest. Ab Werk stehen oben Wetter und Uhr, darunter das, woran du zuletzt gearbeitet hast:

- **Projects:** jedes Projekt mit Branch, offenen Änderungen und dem letzten Besuch. Ein Klick wechselt in seinen [Space](erste-schritte.md#spaces) oder öffnet dort ein Terminal. Projekte mit farbigem Rand sind gerade offen. Unten im Widget: ein neues Terminal je Shell und **Open folder …**.
- **Recent files:** die zuletzt geöffneten Dateien.

Ein Ordner gilt als Projekt, wenn er ein Git-Repository ist oder eine Projektdatei wie `pom.xml` oder `package.json` enthält.

## Anordnen

![Startseite beim Anordnen](bilder/startseite-anordnen.png)

1. Oben rechts auf **Customize** klicken.
2. Widgets mit der Maus ziehen. Ein Umriss zeigt, wo das Widget landet; was im Weg ist, macht Platz. Die Ecke unten rechts ändert die Größe, `×` entfernt es.
3. **Widgets** zeigt alle verfügbaren zum An- und Abwählen. **Restore default** stellt die Anordnung ab Werk wieder her.
4. **Done** klicken.

Mit der Tastatur: Widget anwählen, Pfeiltasten verschieben, mit `Shift` ändern sie die Größe.

Jedes Widget behält seinen Platz, Lücken sind erlaubt. Ist das Fenster zu schmal für deine Anordnung, bricht Gimbal sie nur für die Anzeige um. Wird es wieder breit, steht alles wie vorher. Verschiebst du im schmalen Fenster etwas, gilt danach die schmale Anordnung.

## Widgets

| Widget | Zeigt |
|---|---|
| Projekte | woran du zuletzt gearbeitet hast |
| Wetter | aktuelle Lage |
| Wetter, Stunden | Temperatur und Regen bis morgen |
| Wetter, Woche | die nächsten sieben Tage |
| Uhr, Kalender | Uhrzeit, Datum, Kalenderwoche, Monat |
| Terminals | öffnet eine Shell |
| Ordner, Dateien | zuletzt und häufig benutzt |
| Repositories | Branch und offene Änderungen deiner Projekte |
| System | CPU, Arbeitsspeicher, Festplatte |
| Notizen | ein Zettel, speichert von selbst |
| Aufgaben | Liste zum Abhaken |

## Wetter

Den Ort wählst du im Widget oder unter **Settings → Weather**. Entfernst du das Widget, steht das Wetter klein oben rechts. Dort stellst du auch °C oder °F ein und entfernst den Ort wieder. Ohne Ort fragt Gimbal kein Wetter ab.

Die Daten kommen von [Open-Meteo](https://open-meteo.com) (CC BY 4.0) und sind für nicht kommerzielle Nutzung frei.
