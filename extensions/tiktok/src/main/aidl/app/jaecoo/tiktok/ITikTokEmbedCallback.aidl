// Contract between JaecooApp and the patched TikTok Lite, see docs/tiktok-embed-contract.md.
// Both repositories hold an identical copy of this file; change both together.
package app.jaecoo.tiktok;

oneway interface ITikTokEmbedCallback {
    // state: 0 idle (cover, waiting for a tap), 1 loading, 2 playing, 3 paused, 4 error.
    void onState(int state);

    // code: 1 terms not accepted, 2 network, 3 videos do not play, 4 unsupported TikTok build.
    void onError(int code);

    // Long press inside the card: JaecooApp enters card edit mode.
    void onLongPress();

    // "Open TikTok" tapped (terms not accepted yet): JaecooApp starts TikTok's own screen, where the driver
    // accepts them (a service in the background may not start activities itself).
    void onOpenAppRequested();

    // The card's expand button: JaecooApp opens the panel.
    void onExpandRequested();

    // The panel's collapse button: JaecooApp closes the panel, the video goes on in the card.
    void onCollapseRequested();

    // The panel's close button: JaecooApp stops the video and closes the panel.
    void onCloseRequested();

    // The split button of the card or panel: JaecooApp shows the video beside the map in JLauncher's split screen.
    void onSplitRequested();

    // Since apiVersion 2, only while hostConfig has "row_drag" = true: a sideways swipe on the card, which JaecooApp's
    // card row follows (the touch never reaches JaecooApp's window). phase: 0 start (value 0), 1 move (value: pixels
    // since the start, right is positive), 2 end (value: speed in pixels per second, 0 when cancelled).
    void onRowDrag(int phase, int value);
}
