# Fokus Scanner (früher YouTube Scanner)

Android-App für Paul: Handy-Protokoll **und** App-Blocker mit Regeln, Bedingungen und Strafen.
Alles läuft lokal auf dem Handy, ohne Google-Dienste und ohne Bibliotheken.

## Blocker-Tab

**Regeln** – jede Regel hat: Ziele (Apps, nur YouTube Shorts, Webseiten in Chrome, oder „alle außer …“),
Wochentage, beliebig viele Zeitfenster (auch über Mitternacht) und eine Art:

| Art | Was passiert |
|---|---|
| Sperren | in den Zeitfenstern komplett gesperrt |
| Tageslimit | X Min pro Tag (alle Ziel-Apps zusammen) |
| Öffnungslimit | höchstens X-mal pro Tag öffnen |
| Zeitkonto | Zeit wird verdient: z. B. 1 Min Fahrrad = 1 Min YouTube, 1000 Schritte = 3 Min |
| Atempause | vor jedem Öffnen X Sek atmen + Absicht eintippen, dann X Min frei |

**Freischalt-Bedingungen** (alle oder eine davon): Fahrrad/Herzfrequenz (Bluetooth-Pulsgurt, Uhr mit
HF-Übertragung oder FTMS-Smart-Bike), Zeit in einer App (z. B. RemNote), Toggl-Zeit, Ort (gerade dort /
heute X Min dort), gewogen (Xiaomi-Waage), Gewohnheiten, Schritte, Todoist erledigt / Todoist-Filter leer,
Handy X Min weggelegt, Handy lädt, Atempause. Belohnung: frei bis Ende des Zeitraums oder X Minuten
(danach muss neu erfüllt werden – bereits genutzte Mengen werden verbraucht).

**Strikter Modus** – im Zeitraum nicht pausier-, änder- oder löschbar. Ausstiege pro Regel:
Ladekabel einstecken, Passwort (am besten von jemand anderem gesetzt), Notfall (begrenzt pro 30 Tage,
3 Min Wartezeit). Schutz: Deinstallieren, Bedienungshilfe-Aus, Beenden erzwingen und Geräteadmin-Aus
werden abgefangen; Uhrzeit-Verstellen wird erkannt.

**Strafen** – täglich zur Prüfzeit ausgewertet (gewählte Wochentage). Auslöser: Bedingung nicht erfüllt,
zu wenig abgenommen (3-Tages-Schnitt gegen vor X Tagen), zu viele Shorts, App-/Bildschirmzeit,
überfällige Todoist-Aufgaben, zu viele Versuche an der Sperre, strikter Modus gebrochen.
Folge: Sperre beliebiger Ziele für X Stunden (sofort oder ab dem nächsten Tag), optional strikt,
optional **Freikaufen** über Bedingungen (z. B. 60 Min Fahrrad).

**Außerdem**: Fokus-Sitzung per Knopf oder Schnelleinstellungs-Kachel, Gewohnheiten-Checkliste,
Verlauf + Streak, alle Blocker-Ereignisse im 7-Tage-Protokoll fürs Teilen.

## Einrichtung
1. App installieren (Release `YoutubeScanner.apk`), Nutzungszugriff + Bedienungshilfe „Fokus Scanner“ an.
2. Xiaomi: Akku „Keine Einschränkungen“, Autostart, „Pop-up-Fenster im Hintergrund“.
3. Einstellungen im Blocker-Tab: Geräteadministrator, Passwort, Pulsgurt/Bike koppeln, Orte, Todoist-/Toggl-Token.
