// Contract between JaecooApp and the patched YouTube, see docs/youtube-embed-contract.md.
// Both repositories hold an identical copy of this file; change both together.
package app.jaecoo.youtube;

import android.os.Bundle;
import android.os.IBinder;
import app.jaecoo.youtube.IYouTubeEmbedCallback;

// Served by the patched YouTube: a video list and a player for a JLauncher card, and a larger
// player for the panel, drawn by YouTube and shown inside JaecooApp through SurfaceControlViewHost.
// One player is shared by both surfaces; only JaecooApp (com.example.jaecooapp) may call.
interface IYouTubeEmbed {
    int apiVersion(); // 8

    // surface: 0 = card, 1 = panel. Returns a Bundle holding the SurfacePackage under
    // "surface_package" (empty Bundle when the caller is refused).
    Bundle attach(
        int surface,
        IBinder hostToken,
        int displayId,
        int width,
        int height,
        in Bundle hostConfig,
        IYouTubeEmbedCallback callback
    );

    void relayout(int surface, int width, int height, in Bundle hostConfig);

    void detach(int surface);

    // true: the video moves to the panel and the card shows the list; false: back to the card.
    void setPanelOpen(boolean open);

    // Stops playback; the card shows the list.
    void stop();

    // Pauses playback (JLauncher covered or hidden).
    void pause();

    // true: keeps audio playing even when no surface is attached.
    void setAudioOnly(boolean enabled);

    // Toggles play/pause (used by the floating mini bubble).
    void togglePlayPause();

    // Shows the search results of [query] in the video list of whichever surface is drawn (from version 6; the host
    // draws the search field, because the keyboard works in the host's window and not in the embedded one). An empty
    // query goes back to the home and subscriptions tabs.
    void search(String query);

    // From version 8. The host's search field has the focus and holds [query]: what YouTube's own search box offers for
    // it drops down over the video list (the account's search history while it is empty). null: the field lost the
    // focus, the dropdown goes away. YouTube also hides it on a search and when the list goes away.
    void showSearchSuggestions(String query);
}
