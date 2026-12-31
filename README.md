# MysteryKiller (Static SMP)

An Among Us style event for Paper **1.21.4 or newer**. Java 21+ (Minecraft 26.x servers already use a newer Java).

> Status: the game rules (roles, win checks, vote counting) were tested. The full plugin has **not** been
> compiled against Paper or run on a server yet. Build it, then run the testing guide on a test server.

## 1. Build the .jar

### Option A: on GitHub (nothing to install)
1. Create a free GitHub account and a new repository.
2. Unzip this project. Upload everything inside the `MysteryKiller` folder to the repository.
3. Check that `.github/workflows/build.yml` was uploaded (hidden folders are easy to miss). If it is missing,
   choose **Add file > Create new file**, type that path as the name, and paste the file's contents.
4. Open the **Actions** tab, choose **Build**, then **Run workflow**.
5. When it shows a green tick, open the run and download **MysteryKiller-jar** under Artifacts.
6. Unzip it. Inside is `MysteryKiller-1.0.0.jar`.

### Option B: on your computer
1. Install JDK 21 or newer (adoptium.net) and Apache Maven (maven.apache.org).
2. Open a terminal in the `MysteryKiller` folder (the one with `pom.xml`).
3. Run `mvn package`.
4. The jar is `target/MysteryKiller-1.0.0.jar`.

If the build fails, copy the lines containing `ERROR` and send them to me.

## 2. Install
1. Back up your server.
2. Stop the server.
3. Put the jar in `plugins/` (Multiverse-Core is already there).
4. Start the server. This creates `plugins/MysteryKiller/config.yml`.
5. The console will list setup warnings. That is expected for now.

## 3. Set up the lobby and arena
1. Pick or create the two worlds, for example `mv create lobby normal` and `mv create arena normal`.
   An arena in its own world is safest.
2. Build the lobby, and the arena with: spawn area, meeting area, one emergency button, and your task blocks
   (levers, buttons or any solid block).
3. In the lobby, run `/event pos`. Click the line to copy it into `lobby.spawn`.
4. In the arena, stand at each spawn point and meeting spot, run `/event pos`, and copy each position into
   `arena.spawns` and `arena.meeting-spots`.
5. Look at the emergency button, run `/event pos`, and copy the **block** line into `arena.emergency-button`.
6. Do the same for each task under `tasks`. Delete any task you do not want.
7. Set `lobby.world` and `arena.world` to your world names.
8. Set `setup-complete: true`.
9. Run `/event reload`. Fix anything it lists until it says everything looks good.

Permissions: `mysterykiller.play` (everyone), `mysterykiller.admin` (OP), `mysterykiller.bypass` (nobody by
default; lets builders ignore protections).

## How it plays
- `/event join` is open during the 30 second countdown. You get server notices 5 minutes and 1 minute before
  scheduled events. The first scheduled event is one interval after server start or reload.
- The Mystery Killer right-clicks a crewmate with the **Mystery Mark**. A marker is left to report.
- Eliminated players become invisible ghosts who can finish tasks. Only ghosts see ghost chat.
- "Remaining" on the scoreboard updates at meetings, so it does not reveal secret eliminations.
- Chat is closed during play and opens for meetings.
- Vote with the menu. Reopen it with the Ballot item or `/event vote`.
- A round win scores one point for each player on the winning side; top scorers are named after round 3.

## 4. Testing guide
Use a test server with at least 4 accounts (`players.minimum` cannot go below 3). Give each account some
items, XP, a potion effect and a distinct location first, and note them.

| # | Do this | Expected |
|---|---|---|
| 1 | `/event start mystery killer`, join with all | Countdown, boss bar, teleport to lobby, empty inventory |
| 2 | `/event join` twice | "You have already joined" |
| 3 | Start with too few players | Cancelled, everything returned |
| 4 | Wait for the countdown | Arena teleport, one killer, scoreboard shows |
| 5 | Break, place, drop, open a chest, run `/spawn`, use a pearl | All blocked |
| 6 | Do each task type as a crewmate | Progress goes up; finishing all wins the round |
| 7 | Killer marks someone, then tries again at once | Ghost and marker; then cooldown message |
| 8 | Report the marker | Meeting, players frozen, vote menu after discussion |
| 9 | Vote a tie, then a majority | Nobody out; then player out and role revealed |
| 10 | Press the emergency button twice in a round | Second call refused |
| 11 | Play 3 rounds | Results, then original location, items, XP, health and mode |
| 12 | `/event leave` mid-round | Restored immediately |
| 13 | Disconnect mid-round, rejoin | Restored |
| 14 | `/event stop`, then restart the server during another event | Everyone restored |
| 15 | Kill the server process mid-event, restart, rejoin | Restored on join |
| 16 | Set `interval-minutes: 2`, `/event reload` | Starts by itself; no overlapping event |
| 17 | Outsider enters the arena world during an event | Blocked |

## Troubleshooting
- **Cannot start:** `/event reload` lists what is wrong.
- **Items not returned:** saved copies are in `plugins/MysteryKiller/saved-players/`. Do not delete them.
  Fix the cause shown in the console (often an unloaded world), then have the player rejoin the server.
- If another plugin manages per-world inventories (such as Multiverse-Inventories), put the lobby, arena and
  your survival world in the same inventory group, or test restores carefully.
