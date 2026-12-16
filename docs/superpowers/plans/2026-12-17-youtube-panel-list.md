# YouTube panel list Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (the user approved the design and asked to go ahead; execute natively).

**Goal:** Video grid on the YouTube panel, and a card that keeps playing while its list is browsed.

**Architecture:** The list (tabs, paging, sign-in, errors) moves out of `CardUi` into `BrowsePane`, used as rows by the card and as a grid by the panel. Pure state (`VideoRoute`, `PanelControls`) decides what shows; all of it is unit tested.

**Tech Stack:** Java, Android views, relocated ExoPlayer, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-17-youtube-panel-list-design.md`

## Global Constraints

- Only `extensions/youtube` and `patches/src/main/resources/app/jaecoo/patches/youtube/revision.txt` (7 → 8). No AIDL or `apiVersion` change.
- Nothing may crash YouTube.
- One player, one queue; moving between card, panel and grid never reloads the video.
- Pause rules for a covered JLauncher or a card off screen stay.
- Stream fetching is untouched.

## Review Focus

1. Card scrolled away while its list is shown over a playing video: keeps the usual pause rule (only an attached card keeps the sound).
2. Video fails while the panel plays: the grid shows again with the error message.
3. The 500 ms panel tick must not reload or reset the grid's scroll.
4. Card and panel loading lists at once: one loader thread, no cache file race.
5. Day theme: the panel grid stays white on black.

---

### Task 1: State

**Files:** Modify `VideoRoute.java`, `PanelControls.java`; Test `VideoRouteTest.java`, `PanelControlsTest.java`.

**Produces:** `void VideoRoute.browse(boolean)`, `boolean VideoRoute.cardNowPlaying()`, `static int PanelControls.gridColumns(int widthPx, int minCellPx)` (at least 2).

- [ ] Tests: browsing with the card attached → `target()==-1`, `cardShowsList()`, `cardNowPlaying()`, `!shouldPause()`; card then detached → `shouldPause()`; `playing(false)` and `panelOpen(..)` clear browsing; `gridColumns(400,240)==2`, `gridColumns(1000,240)==4`.
- [ ] Run `./gradlew :extensions:youtube:testDebugUnitTest` → FAIL; implement; → PASS.

### Task 2: Shared list

**Files:** Create `BrowsePane.java`; Modify `CardUi.java`, `YouTubeEmbedService.java`, `Glyph.java` (`LIST`).

**Produces:** `BrowsePane(Context, UiTheme, Feed, ThumbLoader, ExecutorService loader, boolean grid, Listener)` with `Listener { onPlay(List<String>, int); onSignIn(); onLongPress(); }`; `View view()`, `LinearLayout header()`, `void open()`, `void setPlaying(String videoId)`, `void showError(int)`, `void setTheme(UiTheme)`, `void release()`.

- [ ] Move tabs, loading, paging and messages from `CardUi` into `BrowsePane`; duration as a badge on the thumbnail; the playing video marked with the accent.
- [ ] Service owns the single loader executor and passes it to both surfaces.

### Task 3: Panel grid

**Files:** Modify `PanelUi.java`, `YouTubeEmbedService.java`, `UiTheme.java` (`onBlack()`).

- [ ] Grid shown when `!playback.hasVideo() || browsing`; header: tabs, refresh, back-to-video (only with a video), split, collapse, close; "Danh sách" button in the controls; `PanelUi.Actions` gains `onPlay`, `onSignIn`; `showError(int)`.

### Task 4: Card

**Files:** Modify `CardUi.java`, `YouTubeEmbedService.java`.

- [ ] Back → `route.browse(true)` (no stop); mini bar (title, play/pause, close = stop) at the bottom of the list; tap it → `route.browse(false)`.
- [ ] Player buttons hide with `PanelControls.visible`; a tap shows them first, the next toggles; 2 dp progress line; tick 500 ms only while the player or mini bar shows.

### Task 5: Release marker and checks

- [ ] `revision.txt` → 8; `./gradlew check`; `./gradlew buildAndroid`; emulator run per the spec.
