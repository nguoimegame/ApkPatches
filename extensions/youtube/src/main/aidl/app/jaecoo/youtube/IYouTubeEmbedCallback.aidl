// Contract between JaecooApp and the patched YouTube, see docs/youtube-embed-contract.md.
// Both repositories hold an identical copy of this file; change both together.
package app.jaecoo.youtube;

oneway interface IYouTubeEmbedCallback {
    // state: 0 idle, 1 loading, 2 playing, 3 paused, 4 error. videoId/title may be null.
    void onState(int state, String videoId, String title);

    // code: 1 not signed in, 2 network, 3 video unavailable, 4 unsupported YouTube build.
    void onError(int code);

    // Long press inside the card: JaecooApp enters card edit mode.
    void onLongPress();

    // "Sign in" tapped in the card: JaecooApp starts YouTube's AccountPickActivity (a service in the
    // background may not start activities itself).
    void onSignInRequested();

    // Since apiVersion 2: YouTube draws the expand, collapse and close buttons itself (JaecooApp's own buttons would
    // sit under YouTube's surface). The card's expand button: JaecooApp opens the panel.
    void onExpandRequested();

    // The panel's collapse button: JaecooApp closes the panel, the video goes on in the card.
    void onCollapseRequested();

    // The panel's close button: JaecooApp stops the video and closes the panel.
    void onCloseRequested();

    // Since apiVersion 4: the card or panel's split button: JaecooApp opens Maps + YouTube split screen.
    void onSplitRequested();

    // Since apiVersion 7: the "search" host button in a list header was tapped: JaecooApp shows or hides its search field.
    void onSearchRequested();

    // Since apiVersion 7: a list was replaced by the player: JaecooApp hides its search field.
    void onSearchDismissed();

    // Since apiVersion 8: a search suggestion was tapped and YouTube is already searching for it: JaecooApp
    // puts it in its search field and hides the keyboard.
    void onSearchPicked(String query);

    // Since apiVersion 9, only while hostConfig has "row_drag" = true: a sideways swipe on the card, which JaecooApp's
    // card row follows (the touch never reaches JaecooApp's window). phase: 0 start (value 0), 1 move (value: pixels
    // since the start, right is positive), 2 end (value: speed in pixels per second, 0 when cancelled).
    void onRowDrag(int phase, int value);
}
