package app.jaecoo.extension.waze;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Plain HTTP download to a file; the target only appears once it is complete. No Android. */
final class VoicePackHttp {

    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;

    private VoicePackHttp() {
    }

    static long download(URL url, File target) throws IOException {
        File folder = target.getParentFile();
        if (folder != null && !folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) {
            throw new IOException("cannot create " + folder);
        }
        File part = File.createTempFile("voice", ".part", folder);
        HttpURLConnection http = (HttpURLConnection) url.openConnection();
        try {
            http.setConnectTimeout(CONNECT_TIMEOUT_MS);
            http.setReadTimeout(READ_TIMEOUT_MS);
            http.setRequestProperty("Accept-Encoding", "identity");
            int status = http.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + status);
            }
            long expected = http.getContentLength();
            long size = copy(http, part);
            if (expected >= 0 && size != expected) {
                throw new IOException("got " + size + " of " + expected + " bytes");
            }
            if (target.exists() && !target.delete()) {
                throw new IOException("cannot replace " + target);
            }
            if (!part.renameTo(target)) {
                throw new IOException("cannot write " + target);
            }
            return size;
        } finally {
            http.disconnect();
            part.delete();
        }
    }

    private static long copy(HttpURLConnection http, File file) throws IOException {
        long size = 0;
        try (InputStream in = http.getInputStream(); OutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[16 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                size += n;
            }
        }
        return size;
    }
}
