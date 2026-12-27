# Zombies – CrafterTeam

Runden-Überleben im Team (1–4 Spieler) für **Paper 26.3**, im Stil der bekannten Zombies-Modi –
aber mit **eigenen Gegnern, eigenen Namen, eigenen Waffen-Modellen und eigenen Gegner-Skins**.
Gekoppelt an das [LobbySystem](https://github.com/conlog06/lobbysystem-claude) und das
[BungeeSystem](https://github.com/conlog06/bungeesystem-crafterteam).

## Schnellstart

1. `Zombies-x.y.z.jar` in `plugins/` legen, Server starten.
2. In einer leeren (Void-)Welt: `/zsetup generate stadt totenstadt` – baut eine spielfertige Demo-Map
   (4 Räume, 4 Türen, 8 Fenster mit Spawn-Nischen, alle Shops, Stromschalter, Team-Maschine, Glückskiste).
3. `/zsetup reload` → `/zombies join`.

Zum Testen: `/zombies start` (Countdown verkürzen), `/zombies gold 10000`.

## Map „Einkaufszentrum“ (fertig eingerichtet)

Großes Einkaufszentrum mit **10 Räumen, 15 Türen und 43 Fenstern** (Original-Bau: NecroAestasia, 2017 als
Download veröffentlicht). Alles ist vorkonfiguriert – Räume, Türpreise, Fenster mit Spawn-Punkten, 27 Shops:

| Raum | Inhalt |
|---|---|
| Eingangshalle (Start) | Leder-Rüstung, Pistolen-Munition, Schnellbelebung |
| Lobby | Schrotflinte, Gold-Helm & Brustpanzer |
| Atrium | Team-Maschine, Schnellfeuer, Eisen-Hose & Stiefel |
| Cafeteria | Sturmgewehr, Eisen-Helm & Brustpanzer, Zähigkeit |
| Boutiquen | Präzisionsgewehr, Gold-Hose & Stiefel |
| Lounge | Tempo |
| Tiefgarage | **Stromschalter**, Raketenwerfer, Diamant-Oberteil, Extrawaffe |
| Überflutete Zone | Wasserwerfer, Flammenmunition |
| Plaza | Frostkanone, Diamant-Unterteil, Frostmunition |
| Dachterrasse | **Ultimate-Maschine**, Blitzschleuder |

Verbesserungen gegenüber dem Original: Türen sind jetzt wirklich geschlossen (die offenen Durchgänge in den
Türrahmen werden zugemacht und verschwinden beim Kauf komplett), die Bau-Hilfsschilder sind durch schwebende
Anzeigen ersetzt, Shops stehen auf eigenen Sockeln.

**Einrichten (Paper 26.x):**
1. Den Ordner aus der ZIP (der mit `level.dat` und `region/`) **direkt in den Server-Ordner** legen – neben `world/`,
   *nicht* nach `world/dimensions/…` und *nicht* mit `/mv import`. Name egal: `Zombies` oder `Zombies_Map_NecroAestasia`.
2. `/zsetup import einkaufszentrum` – der Ordner wird in `Zombies` umbenannt, von Paper automatisch in das neue
   Format migriert (landet dann unter `world/dimensions/minecraft/zombies`) und die Map wird eingerichtet.
   Liegt der Ordner schon versehentlich unter `world/dimensions/minecraft/`, holt der Befehl ihn selbst zurück.

Anderer Ordnername: `import.world-folder` in der config.yml oder `/zsetup import einkaufszentrum <ordner>`.

## Map „Sackgasse“ (Dead End, fertig eingerichtet)

Stadt-Map mit **8 Räumen, 8 Türen und 31 Fenstern**, 33 Shops (Schilder an der Wand werden zu Itemrahmen-Shops):

| Raum | Inhalt |
|---|---|
| Gasse (Start) | Pistole, Schnellbelebung |
| Büro | Sturmgewehr, Wasserwerfer, Leder-Oberteil, Frost- & Flammenmunition, Glückskiste |
| Kraftwerk | **Stromschalter**, Giftpfeil-Rohr, Gold-Unterteil |
| Wohnungen | Präzisionsgewehr, Frostkanone, Schnellfeuer, Eisen-Unterteil, Glückskiste |
| Hotel | Raketenwerfer, Flammenwerfer |
| Hotelsuiten | **Ultimate-Maschine**, Eisen- & Diamant-Oberteil, Zähigkeit |
| Innenhof | **Team-Maschine**, Schrotflinte, Goldgräber, Extrawaffe, Leder-Unterteil, Glückskiste |
| Galerie | Blitzschleuder, Gold-Oberteil, Diamant-Unterteil, Tempo, Glückskiste |

**Einrichten:** Den Ordner `Zombies Dead End World` aus der ZIP in den Server-Ordner legen (neben `world/`) und den
Server starten – er wird automatisch in `Sackgasse` umbenannt, konvertiert und eingerichtet
(oder von Hand: `/zsetup import sackgasse`). Mit zwei Maps laufen zwei Partien parallel.

## Spielablauf

- Eine Partie startet erst ab **2 Spielern** (`game.min-players`; Admins können mit `/zombies start` trotzdem starten).
- Start mit **Kampfmesser** & **Pistole**. Gold gibt es pro Treffer (Kopfschuss ×1,5) und fürs Reparieren von Fenstern.
- **Rechtsklick** schießt, **Linksklick** lädt nach. Ducken am Fenster repariert, Ducken neben Mitspielern am Boden belebt.
- Türen öffnen Räume (und damit neue Fenster), der **Stromschalter** aktiviert Perks & die Ultimate-Maschine.
- **Perks** (max. 3, gehen beim Tod verloren): Schnellbelebung, Schnellfeuer, Extrawaffe, Tempo, Frostmunition, Flammenmunition, Zähigkeit.
- **Team-Maschine**: Munitionsnachschub, Volle Wiederbelebung, Drachenzorn.
- **Power-Ups**: Sofort-Tod, Volle Munition, Doppeltes Gold, Zimmermann, Goldregen.
- 30 Runden je Thema mit Bossen in Runde 10/20/30. `game.endless: true` = Endlos-Modus.
- Schwierigkeit (Normal / Schwer / Hölle) wählt der erste Spieler in der Wartezeit.

## Neu in 2.1.2 (Bugfixes & Performance)

- Fallen, Molotow, AFK-Erkennung und die Säule des Versorgungsabwurfs funktionieren jetzt unabhängig vom Startzeitpunkt des Servers.
- Geheimnis-Artefakte erscheinen wirklich (wurden beim Start sofort wieder entfernt) und liegen nie mehr in Wänden.
- Gegner und Bosse mit über 1.024 Leben spawnen korrekt; Schaden und Anzeige rechnen den Rest mit.
- Hängengebliebene Gegner kommen nach 15 s durch ein anderes Fenster neu, Power-ups von draußen landen drinnen.
- Statistiken gehen beim Herunterfahren während einer laufenden Partie nicht mehr verloren.
- Schneller: Karte, Schadenszahlen, Wegsuche, Namensschilder, Statistik-Webseite; mehrere Partien rechnen versetzt.

## Neu in 2.1

- **Schutzengel** (Power-up ab Runde 4): Beim nächsten Fallen steht man sofort wieder auf.
- **Nahkampf-Upgrades** an der Team-Maschine: Kampfmesser → Machete (1.000) → Kettensäge (2.500).
- **Granaten**: Q wirft eine Splittergranate, Shift+Q Molotow (Flammenfeld) oder Köder (lockt Gegner an, explodiert).
  Jeder startet mit 2 Splittergranaten, Nachschub an der Team-Maschine.
- **Geheimnis**: 3 versteckte Artefakte pro Partie – alle gefunden: Strahlenkanone + 1.000 Gold für alle + Erfolg.
- **Elite-Gegner**: selten, leuchtend, 4× Leben, +200 Gold.
- **Themen-Abstimmung**: alle stimmen in „Partie einstellen“ ab, beim Start gewinnt die Mehrheit.
- **Schnellchat**: Shift+F – „Hilfe!“, „Brauche Munition!“, „Tür öffnen?“ … mit Symbol über dem Kopf.
- **Highlights** in der Auswertung: längste Kill-Serie, Kopfschuss-König, knappste Rettung, Boss-Kill.
- **Saison-Pass** (`/saison`): 30 Stufen pro Monat, Coins & exklusive Kosmetik (Saison-Krone, -Funken, -Neon).
- **Mehr Kosmetik**: Fall-Effekte, Leichen-Hüte und **Waffen-Skins** (Gold, Neon, Tarn – eigene 3D-Modelle).
- **Statistik-Webseite**: `http://<server>:8165/` mit Bestenliste, Map-Rekorden & Wochen-Challenge, JSON unter `/api/stats`.
- **Map-Editor**: `/zsetup editor` – Werkzeuge in der Hotbar für Räume, Fenster, Türen, Shops, Spawn.
- **Mehrere Partien pro Map**: `instances: {einkaufszentrum: 2}` kopiert die Welt und startet eine zweite Partie.
- **Admin-Werkzeuge**: `/zb admin god|skip|round <n>|spawn <gegner> [n]|power|debug`.

## Neu in 2.0

- **Veredler** (Maschine, braucht Strom, 2.500 Gold): gibt der gehaltenen Waffe ein Element – 🔥 Feuer, ❄ Frost,
  ⚡ Blitz (springt auf 2 Gegner über) oder ☠ Gift. Nochmal veredeln = anderes Element.
- **Fallen**: Elektro- und Feuerfallen (1.000 Gold) – 20 s lang Schaden an allen Gegnern im Umkreis von 5 Blöcken,
  danach 60 s Abklingzeit. Einkaufszentrum: Atrium, Tiefgarage, Plaza · Sackgasse: Gasse, Innenhof, Wohnungen.
- **Wunderwaffe „Strahlenkanone“**: 4 % Chance in der Glückskiste (ab Runde 5) – durchschlägt jeden Gegner in der Linie.
- **Endlos-Modus**: Nach Runde 30 geht es weiter – der Sieg zählt sofort, die Bestenliste zählt die beste Runde.
- **Erfolge** (`/erfolge`, 22 Stück) & **Tagesaufgaben** (`/aufgaben`, 3 pro Tag) mit Coins & XP.
- **Wochen-Challenge** (`/woche`): jede Woche eine andere Regel (Doppelte Horde, Glaskanone, Hetzjagd, Nur Pistole,
  Finsternis, Sparfuchs) – aktivierbar über „Partie einstellen“, +50 % Coins, eigene Wochen-Bestenliste.
- **Prestige** (`/prestige` ab Level 50): Level zurück auf 1, ★ im Tab, 2.500 Coins.
- **Ansager**: Sprüche + eigene Sounds (Ressourcenpaket) bei Rundenstart, Boss, Strom, Glückskiste, letzten Gegnern, Sonderrunde, Sieg & Niederlage.
- **Boss-Intro**: Blitz, Titel mit Boss-Namen, kurze Dunkelheit, Boss steht 2,5 s still und leuchtet.
- **Neues Thema „Eiszeit“**: Eisleichen, Schneehunde, Frostschützen, Eisbären, Frostbrecher (Frost-Nova) und die Bosse
  Frostbestie, Gletscherriese & der Eiskönig – auswählbar über „Partie einstellen“ auf jeder Map.

## Neu in 1.9

- **Zombies-Level**: XP für Kills, Kopfschüsse, Wiederbelebungen, Runden, Sieg & MVP. Level im Tab (✦12), in `/stats`
  und in der Auswertung mit Fortschrittsbalken. Level-Aufstieg gibt LobbySystem-Coins.
- **Versorgungsabwurf** (ab Runde 3, 30 %): Eine Kiste fällt mit Lichtsäule in einen offenen Raum – wer zuerst hinläuft,
  öffnet sie: Gold für alle, volle Munition, Doppeltes Gold oder Sofort-Tod. Verschwindet nach 40 s.
- **Map-Rekorde**: schnellste Teamzeit bis Runde 10/20/30 pro Map, Ansage bei neuem Rekord, `/rekorde`.
- **Anti-AFK**: Warnung nach 60 s, nach 90 s ohne Bewegung Zuschauer bis zur nächsten Runde.
- `/teilen` (Gold teilen) wieder entfernt.

## Neu in 1.8

- **Am Boden liegen**: Wer am Boden ist, liegt flach und kriecht langsam (statt zu stehen).
- **Tot = Zuschauer mit Teleport**: Am Todesort bleibt eine **Leiche mit deinem Skin** liegen, die Kamera springt zu
  einem Mitspieler. Klickbare Knöpfe `[Name]` (teleportieren) und `[👁]` (aus seiner Sicht zuschauen), `/folgen <spieler>`.
  Wer zu weit wegfliegt, landet wieder beim Team. Gilt auch für Zuschauer.
- **Performance**: Gegner-KI sucht ihr Ziel nur noch alle 4 Ticks (versetzt), Fähigkeiten alle 2 Ticks, Config-Werte und
  Spawn-Punkte werden pro Runde zwischengespeichert, Rang-Abgleich seltener.

## Neu in 1.7.2

- **Bosse passen sich komplett an die Spielerzahl an** (`boss-scaling`): Leben, Nahkampf-Schaden, Fähigkeiten-Schaden
  (Laser, Blitz, Feuerbälle, Erdbeben, Explosionen), Anzahl beschworener Gegner und Abklingzeit der Fähigkeiten.
  2 Spieler: 50 % Leben, 65 % Schaden, 60 % Fähigkeiten-Schaden, halb so viele Diener, Fähigkeiten 35 % seltener.

## Neu in 1.7.1

- **Kräuterhexe raus** – ersetzt durch den **Gruftwächter** (Zombie-Dorfbewohner mit Schaufel). Die mobs.yml auf dem
  Server wird automatisch aktualisiert (alte Datei: `mobs-alt-0.yml`).
- **Leichterer Einstieg** (`easy-start`): Runde 1 mit 65 % Gegnern & Leben, 55 % Schaden, langsameren Spawns und
  +100 Startgold – bis Runde 7 steigt es gleichmäßig auf normal. Bosse bleiben unverändert.

## Neu in 1.7

- **Auswertung nach der Partie**: Kills, Schaden, Kopfschüsse, Wiederbelebungen pro Spieler (Maus drüber = Details wie
  beste Kill-Serie, Gold verdient/ausgegeben), **★ MVP** und **🏆 neue Rekorde** (beste Runde, meiste Kills).
- **Kopfschüsse** lohnen sich: 1,5× Schaden, Kopfschuss-Kill gibt +10 Gold, eigener Sound, Partikel & „✦ KOPFSCHUSS“.
- **Kosmetik für LobbySystem-Coins** (`/kosmetik` oder Stern in der Wartelobby): 7 Kill-Effekte und 6 Schuss-Spuren,
  2× klicken zum Kaufen, Klick zum Aus-/Abwählen. `zombies.cosmetics.all` = alles gratis.
- **Sonderrunden** (ab Runde 4, 25 %): Goldrausch, Nebelrunde, Köter-Runde, Riesenrunde, Hetzjagd.
- **Solo-Übung** (`/solo` oder Zielscheibe in der Wartelobby): allein spielen, eigene Solo-Statistik in `/stats`, keine Coins.
- **Kurzbefehle**: `/stats`, `/maps`, `/leave`, `/spectate`, `/solo`, `/kosmetik`, `/rang`, `/join` – ohne `/zb`.

## Neu in 1.6

- **Pro Map eigene Tab-Liste**: Wer in einer Partie ist, sieht im Tab (und in der Welt) nur Mitspieler und Zuschauer
  seiner Map. Join-/Leave-Meldungen und – bei eigenem Chat-Format – auch der Chat bleiben pro Map (`tablist.per-game`, `chat.per-game`).
- LobbySystem 2.12: Navigator-Eintrag „Zombies“ öffnet eine **Map-Auswahl** wie bei MissileWars.

## Neu in 1.5

- **Neue Map „Sackgasse“** (Dead End) – komplett eingerichtet, wird beim Start automatisch importiert.
- **Wandernde Glückskiste**: Alle Doppeltruhen der Maps sind jetzt Glückskisten (Einkaufszentrum: 10, Sackgasse: 4).
  Immer nur eine ist aktiv (Deckel offen, Partikel, auf der Karte pink). Nach 3–6 Öffnungen zieht sie um –
  alle sehen, in welchen Raum. Leere Kisten verraten, wo die Glückskiste gerade steht.
- **Map-Auswahl**: Kompass in der Wartelobby und `/zombies maps` – zeigt alle Partien mit Spielern, Status und Runde.
  Volle oder laufende Partien: Warnung + **Zuschauen** (Zuschauermodus, Zahlentasten springen zu Spielern,
  `[Verlassen]` im Chat). Wählt man in der LobbySystem-Lobbyauswahl eine volle/laufende Partie, schaut man zu.
- **Fenster**: Gegner klettern durch offene Fenster, auch wenn sie dafür zu groß sind (keine hängenden Gegner mehr).
- Ränge werden auch erkannt, wenn sie in LuckPerms nur für die Lobby vergeben wurden; `/zombies rang [spieler]`.

## Neu in 1.4

- **Ränge wie im LobbySystem**: gleiche Rang-Liste & Permissions (`lobbysystem.rank.<key>`), Badge mit Netzwerk-Pack,
  sonst Text-Prefix – in Tab, Nametag, Seitenleiste & Chat. Kein Leerzeichen mehr vor Namen ohne Rang.
- **Farbcodes überall**: `&c&l`, `&#ff8800` oder MiniMessage in config.yml, mobs.yml, Map-/Raumnamen und im Chat
  (Permission `zombies.chat.color`). Eigener Chat greift, wenn das BungeeSystem `Zombies*` in `ignored-servers` hat.
- **Keine Partie frei → zurück zur Lobby** (Spielmodus-Server).
- **Wiedereinstieg**: Verbindung verloren? 3 Minuten Zeit – Gold, Waffen, Perks & Rüstung bleiben.
- **F = Markieren**: Gegner leuchten 5 s für alle, Orte bekommen einen Marker.
- **Kill-Serien** mit Bonus-Gold, **Bestenliste** als Hologramm in der Wartelobby.
- **Performance**: kein „Named entity died“-Log mehr pro Zombie, Karte rechnet Stockwerke nicht mehr ständig neu.
- `/zombies gold [spieler] [menge]` repariert.

## Neu in 1.3

- **Itemrahmen-Shops**: Die Rahmen des Erbauers (Rüstungen & Waffen in den Schaufenstern) sind jetzt echte Shops –
  Rahmen oder Wand dahinter anklicken. Rahmen zeigen die passende Rüstung/Waffe, Schild direkt darüber.
- **Aufzüge**: 3 Aufzüge im Einkaufszentrum (Eingang ⇄ Boutiquen, Tiefgarage ⇄ Lounge, Flutzone ⇄ Plaza). Tür oder
  Rufknopf anklicken, wer davor steht, fährt mit. Ziel-Etage muss geöffnet sein. Eigene Maps: `/zsetup elevator`.
- **Türschilder** stehen jetzt beidseitig *vor* der Tür statt in der Wand.
- **2 Spieler**: weniger Gegner & Leben (`scaling` in der config), ab 3 Spielern normal.
- **Lebendige Welt**: ferne Geräusche, Asche & Tropfen, Sirene zum Rundenstart, Gewitter bei Bossen,
  Lichtflackern ohne Strom, Herzschlag bei wenig Leben, Blutspritzer, die letzten Gegner leuchten.
- **Performance**: Pfadsuche gedrosselt, Seitenleiste/Tab/Ränge senden nur Änderungen, weniger Schadenszahlen.
- Die Map aktualisiert sich beim Serverstart automatisch auf die neue Vorlage – kein neuer Import nötig.

## Karte & Ränge

- **Karte** (Hotbar-Platz 5, auch schon in der Wartelobby): Grundriss des Stockwerks, auf dem du stehst,
  Türen (rot zu / grün offen), Fenster, Shops und alle Mitspieler (Am-Boden = rot, Boss = ✕).
- **Ränge wie im LobbySystem**: LuckPerms-Hauptgruppe → gleiche Rang-Badges (aus dem Netzwerk-Pack), ohne Pack der
  LuckPerms-Präfix. In Tab-Liste & über dem Kopf, sortiert nach Gewicht, Clantag dahinter.
- `/zsetup show` zeigt 30 s lang alle Gegner-Spawns (rot), Innenpunkte (grün), Shops und Türen – zum Prüfen einer Map.

**Wichtig:** Map-Welten laufen auf Schwierigkeit `HARD` (`game.world-difficulty`). Auf *Friedlich* verschwinden
Monster sofort und machen keinen Schaden.

## Waffen-Gefühl

- **Ducken = Zielen**: Zoom und deutlich weniger Streuung (Präzisionsgewehr mit starkem Zoom).
- **Schadenszahlen** schweben über getroffenen Gegnern (Kopfschuss ✦, Kill ☠) – nur der Schütze sieht sie.
- Mündungsfeuer je Waffe (Funken, Schnee, Blitze, Wasser).
- Kugeln fliegen durch Glas, Gitter, Laub, Teppich und unsichtbare Barrieren.

## Themen & Gegner (`mobs.yml`)

| Totenstadt | Blutvilla |
|---|---|
| Streuner, Grunzer, Räudiger Köter, Knallkopf, Muskelprotz, Glutläufer, Lavaklumpen, Flammenturm, Knochenschütze, Tiefseewächter, Schattenwandler | Moderleiche, Schleimling, Glibber, Kräuterhexe, Wolfsmensch, Dörrleiche, Knochenritter, Phantomleiche, Zischer, Gewitterzischer, Schattenjünger |
| **Bosse:** Der Zünder · Höllenfürst · Die Nachtmahr | **Bosse:** Schleimkönig · Der Verdorrte · Der Namenlose |

Alles in `plugins/Zombies/mobs.yml` anpassbar: Namen, Leben, Schaden, Tempo, Größe, Fähigkeiten und die Wellen je Runde.

## Eigene Texturen

Das Plugin bringt ein eigenes Ressourcenpaket mit (`src/main/resources/pack/ZombiesPack.zip`) und hostet es selbst
(`resourcepack.self-host.public-host` + Port eintragen) – oder per `resourcepack.url`. Es wird **zusätzlich** zum
Netzwerk-Pack geladen und ersetzt nichts.

- **Waffen**: 12 echte **3D-Modelle** (aus Quadern gebaut, leuchtende Teile) + grün leuchtende „Ultimativ“-Varianten,
  Vorschau: `tools/weapons_preview.png`.
- **Gegner-Skins**: Jeder menschenähnliche Gegner trägt unsichtbare Träger-Items mit eigenem *Equipment-Asset* –
  dadurch bekommt jeder Typ einen kompletten eigenen Körper-Skin (Kopf, Körper, Arme, Beine). Wölfe bekommen einen eigenen Panzer-Skin.
- Neu erzeugen: `python3 tools/generate_pack.py` (Pillow nötig). Eigene Skins: PNG unter
  `resourcepack/assets/zombies/textures/entity/equipment/humanoid/<name>.png` (64×32, Rüstungs-Layout) ersetzen
  und in `mobs.yml` per `texture: <name>` zuweisen.

## Kopplung an LobbySystem & BungeeSystem

`config.yml → lobbysystem.enabled: true` + dieselbe MySQL-Datenbank wie das LobbySystem:

- **Lobby-Auswahl**: Jede Map/Partie erscheint als eigene Lobby (Tabelle `ls_game_lobbies`, Spiel `zombies`).
  Im LobbySystem den Navigator-Eintrag auf Lobby-Auswahl stellen – in `plugins/LobbySystem/…` beim Zombies-Eintrag
  `connect-best:Zombies` durch `lobbies:zombies:Zombies` ersetzen (so wie bei MissileWars).
- **Direkt-Beitritt**: Wer in der Lobby eine Partie wählt, landet beim Join auf dem Zombies-Server direkt darin (`ls_game_joins`).
- **Coins**: Belohnung am Ende (`rewards.*`) geht ins gemeinsame Lobby-Guthaben (`ls_players.coins`).
- **Statistiken**: `ls_game_stats` (Siege, Kills, Tode, Partien, beste Runde als *Level*) → Bestenlisten & Profil im LobbySystem.
- **Server-Status**: Heartbeat in `ls_servers` (Spieler, WAITING/INGAME) für Navigator & Freunde-Status.
- **BungeeSystem** (Kanal `crafterteam:bungee`): echter Servername vom Proxy, Clantag in der Tab-Liste, Onlinezeit in `/zombies stats`.
  Partys: Party-Mitglieder werden derselben Partie zugeteilt; Ban/Mute/Report/Freunde/Chat laufen über den Proxy.

Spielmodus-Server: `server-mode.enabled: true` (Auto-Join) und `bungee.enabled: true` + `bungee.lobby-server`.

## Eigene Maps einrichten

```
/zsetup create villa blutvilla      Map in der aktuellen Welt anlegen
/zsetup setspawn                    Spawn
/zsetup room flur Langer Flur       Räume (Startraum: start)
/zsetup wand                        Auswahl-Stab (Links = Pos1, Rechts = Pos2)
/zsetup door start flur 750         markierte Blöcke = Tür
/zsetup window flur                 markierte Blöcke = Barrikade, DRAUSSEN stehen (= Spawn)
/zsetup shop weapon schrotflinte 400   Shop auf den angeschauten Block
/zsetup shop armor iron_upper 800
/zsetup shop perk tempo 500
/zsetup shop power | ultimate | team | lucky
/zsetup info                        Übersicht & Prüfung
/zsetup reload
```

Türen und Barrikaden werden beim Einrichten gespeichert und nach jeder Partie automatisch wiederhergestellt.

## Befehle & Rechte

| Befehl | Recht |
|---|---|
| `/zombies join [map]`, `leave`, `list`, `stats [spieler]` | – |
| `/zombies start` | `zombies.start` |
| `/zombies stop [map]`, `gold [n]`, `/zsetup …` | `zombies.admin` |
| Schwierigkeit wählen ohne erster Spieler zu sein | `zombies.difficulty` |
| Mehr Coins | `zombies.vip` |

## Bauen

`mvn package` → `target/Zombies-<version>.jar` (Java 21+, Paper-API 26.3). Jeder Push auf `main` erstellt automatisch ein Release.
