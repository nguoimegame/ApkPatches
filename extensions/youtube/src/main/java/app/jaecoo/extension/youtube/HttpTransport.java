package app.jaecoo.extension.youtube;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

/** {@link Feed.Transport} over HttpURLConnection, with a size cap so a huge reply cannot fill memory. */
final class HttpTransport implements Feed.Transport {

    private static final int CONNECT_MS = 10_000;
    private static final int READ_MS = 30_000;
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    @Override
    public Feed.Response send(String url, byte[] body, Map<String, String> headers) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(CONNECT_MS);
            c.setReadTimeout(READ_MS);
            c.setRequestMethod(body == null ? "GET" : "POST");
            c.setInstanceFollowRedirects(false);
            for (Map.Entry<String, String> h : headers.entrySet()) {
                c.setRequestProperty(h.getKey(), h.getValue());
            }
            if (body != null) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body);
                }
            }
            int code = c.getResponseCode();
            if (code != 200) {
                return new Feed.Response(code, "");
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[16 * 1024];
                int n;
                while ((n = in.read(chunk)) != -1) {
                    if (buffer.size() + n > MAX_BYTES) {
                        throw new IOException("reply too large");
                    }
                    buffer.write(chunk, 0, n);
                }
                return new Feed.Response(code, buffer.toByteArray());
            }
        } finally {
            c.disconnect();
        }
    }
}
