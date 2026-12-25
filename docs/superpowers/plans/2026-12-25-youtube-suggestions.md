# YouTube suggestions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** A "Gợi ý" tab with YouTube's suggestions for the playing video, and next/end of video going to the first of them.

**Architecture:** `Feed.related` asks InnerTube `next` (MWEB, anonymous) and keeps the last answer in memory. The service loads it whenever the video changes and hands the ids to `PlayQueue`; `BrowsePane` shows the same answer as a tab.

**Tech Stack:** Java extension (`extensions/youtube`), JUnit 4.

**Spec:** docs/superpowers/specs/2026-12-25-youtube-suggestions-design.md

## Global Constraints

- Only `extensions/youtube`, the YouTube `revision.txt` (14 → 15) and docs change; no AIDL or `apiVersion` change.
- No account token on the suggestions request; no video id or title in logs; nothing may crash YouTube.

## Review Focus

- Two videos that suggest each other: next must not loop between them (Task 1).
- Next pressed twice before the new suggestions arrive (Task 1).
- Suggestions arriving late, for a video that is no longer playing (Task 1).
- 403 from the suggestions request must not show "Sign in" (Task 2).
- Playback stops or fails while the tab is open: back to Home, no stale list (Task 3, emulator).

### Task 1: Queue

**Files:** `PlayQueue.java`, `Playback.java`; test `PlayQueueTest.java`

**Interfaces:** Produces `PlayQueue.suggest(String forId, List<String> ids)`, `Playback.suggest(String forId, List<String> ids)`.

- [ ] Tests: `nextIsTheFirstSuggestion`, `previousIsTheVideoPlayedBefore`, `nextAfterPreviousGoesBackForward`, `playedVideosAreNotSuggestedAgain`, `twoQuickNextsUseTheOldSuggestions`, `lateSuggestionsOfAnotherVideoAreIgnored`, `withoutSuggestionsTheTappedListGoesOn`, `badInputLeavesItEmpty`, `clearForgetsEverything`
- [ ] Run `./gradlew :extensions:youtube:testDebugUnitTest --tests '*PlayQueueTest'`: fails to compile
- [ ] Implement; run again: PASS; commit

### Task 2: Feed.related

**Files:** `Feed.java`; test `FeedRelatedTest.java`, fixture `related.json`

**Interfaces:** Produces `FeedPage related(String videoId, boolean force) throws FeedError`, `FeedPage cachedRelated(String videoId)` (null when it is not the last one read). `continuation` is always null.

- [ ] Tests: MWEB body and no `Authorization` header; playing video and live videos left out; second call answers from memory, `force` asks again; 403 is `ERROR_NETWORK`; no token asked for
- [ ] Fail, implement, PASS, commit

### Task 3: Tab and wiring

**Files:** `BrowsePane.java`, `CardUi.java`, `PanelUi.java`, `YouTubeEmbedService.java`, `revision.txt`, `../JaecooApp/docs/youtube-embed-contract.md` (queue paragraph)

**Interfaces:** Consumes Tasks 1 and 2. Produces `BrowsePane.showRelated()`, `BrowsePane.Listener.onSuggestions(String videoId, List<String> ids)`.

- [ ] Tab first in the header, visible only with a video; tabs scroll sideways so the host's buttons always fit
- [ ] List button of card and panel calls `showRelated()`; `setPlaying` reloads the open tab, or returns to Home when the video is gone
- [ ] Service loads suggestions when `onState` brings a new video id
- [ ] `./gradlew check` passes; emulator run of the spec's "Kiểm chứng"; commit
