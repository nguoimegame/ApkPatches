package app.jaecoo.extension.youtube;

import android.net.Uri;
import app.jaecoo.media3.common.C;
import app.jaecoo.media3.common.PlaybackException;
import app.jaecoo.media3.datasource.BaseDataSource;
import app.jaecoo.media3.datasource.DataSource;
import app.jaecoo.media3.datasource.DataSourceException;
import app.jaecoo.media3.datasource.DataSpec;
import app.jaecoo.media3.datasource.DefaultHttpDataSource;
import java.io.EOFException;
import java.io.IOException;

/**
 * Reads a YouTube stream straight from its url, in ranges of a few MB: one open-ended request is
 * slowed down by YouTube. Sends the user agent of the client the url was made for.
 */
final class StreamDataSource extends BaseDataSource {

    static final long CHUNK_BYTES = 4L * 1024 * 1024;
    private static final int TIMEOUT_MS = 20_000;

    private final DataSource http;
    private final long contentLength;

    private DataSpec spec;
    private ByteChunks chunks;
    private boolean httpOpen;
    private boolean started;

    private StreamDataSource(DataSource http, long contentLength) {
        super(/* isNetwork= */ true);
        this.http = http;
        this.contentLength = contentLength;
    }

    static DataSource.Factory factory(MorpheStreams.Source source, String userAgent) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(TIMEOUT_MS)
            .setReadTimeoutMs(TIMEOUT_MS)
            .setAllowCrossProtocolRedirects(true);
        if (userAgent != null && !userAgent.isEmpty()) {
            http.setUserAgent(userAgent);
        }
        return () -> new StreamDataSource(http.createDataSource(), source.contentLength);
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        spec = dataSpec;
        transferInitializing(dataSpec);
        long start = dataSpec.position;
        if (start > contentLength) {
            throw new DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE);
        }
        long end = dataSpec.length == C.LENGTH_UNSET
            ? contentLength
            : Math.min(contentLength, start + dataSpec.length);
        chunks = new ByteChunks(start, end, CHUNK_BYTES);
        // The first request goes out here, so a refused url fails in open like any other source.
        if (chunks.next()) {
            openChunk();
        }
        started = true;
        transferStarted(dataSpec);
        return end - start;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        if (chunks.remaining() == 0) {
            if (!chunks.next()) {
                return C.RESULT_END_OF_INPUT;
            }
            openChunk();
        }
        int read = http.read(buffer, offset, (int) Math.min(length, chunks.remaining()));
        if (read == C.RESULT_END_OF_INPUT) {
            throw new EOFException("stream ended early");
        }
        chunks.advance(read);
        bytesTransferred(read);
        return read;
    }

    @Override
    public Uri getUri() {
        return spec == null ? null : spec.uri;
    }

    @Override
    public void close() throws IOException {
        spec = null;
        try {
            closeChunk();
        } finally {
            if (started) {
                started = false;
                transferEnded();
            }
        }
    }

    private void openChunk() throws IOException {
        closeChunk();
        // Set first: a source whose open failed must be closed too.
        httpOpen = true;
        try {
            http.open(spec.buildUpon().setPosition(chunks.position()).setLength(chunks.remaining()).build());
        } catch (app.jaecoo.media3.datasource.HttpDataSource.InvalidResponseCodeException e) {
            android.util.Log.w(Embed.TAG, "chunk http " + e.responseCode + " pos=" + chunks.position()
                + " len=" + chunks.remaining() + " total=" + contentLength);
            throw e;
        }
    }

    private void closeChunk() throws IOException {
        if (httpOpen) {
            httpOpen = false;
            http.close();
        }
    }
}
