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
}
