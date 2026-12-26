// Contract between JaecooApp and the patched TikTok Lite, see docs/tiktok-embed-contract.md.
// Both repositories hold an identical copy of this file; change both together.
package app.jaecoo.tiktok;

import android.os.Bundle;
import android.os.IBinder;
import app.jaecoo.tiktok.ITikTokEmbedCallback;

// Served by the patched TikTok Lite: its "For You" videos on a JLauncher card and on the panel, drawn by TikTok's
// process and shown inside JaecooApp through SurfaceControlViewHost. One player is shared by both surfaces; only
// JaecooApp (com.example.jaecooapp) may call.
interface ITikTokEmbed {
    int apiVersion(); // 1

    // surface: 0 = card, 1 = panel. Returns a Bundle holding the SurfacePackage under
    // "surface_package" (empty Bundle when the caller is refused).
    Bundle attach(
        int surface,
        IBinder hostToken,
        int displayId,
        int width,
        int height,
        in Bundle hostConfig,
        ITikTokEmbedCallback callback
    );

    void relayout(int surface, int width, int height, in Bundle hostConfig);

    void detach(int surface);

    // true: the video moves to the panel; false: back to the card.
    void setPanelOpen(boolean open);

    // Pauses the video (JLauncher covered or hidden). It stays loaded.
    void pause();

    // Stops the video: the surface shows its cover and waits for a tap.
    void stop();
}
