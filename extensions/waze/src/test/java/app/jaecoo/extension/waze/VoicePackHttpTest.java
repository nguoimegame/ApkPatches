package app.jaecoo.extension.waze;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class VoicePackHttpTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    /** Serves one raw HTTP response on localhost. */
    private static URL serveOnce(String head, byte[] body) throws IOException {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            try (ServerSocket s = server; Socket c = s.accept()) {
                byte[] in = new byte[4096];
                c.getInputStream().read(in);
                OutputStream out = c.getOutputStream();
                out.write((head + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(body);
                out.flush();
            } catch (IOException ignored) {
            }
        });
        t.setDaemon(true);
        t.start();
        return new URL("http://127.0.0.1:" + server.getLocalPort() + "/voice.zip");
    }

    @Test
    public void savesTheFileAndCreatesItsFolder() throws Exception {
        byte[] body = new byte[100_000];
        body[99_999] = 7;
        File target = new File(folder.getRoot(), "marketplace_zips/voice.zip");
        VoicePackHttp.download(serveOnce("HTTP/1.1 200 OK\r\nContent-Length: 100000", body), target);
        assertArrayEquals(body, Files.readAllBytes(target.toPath()));
        assertEquals(1, target.getParentFile().list().length);
    }

    @Test
    public void replacesAnOlderFile() throws Exception {
        File target = folder.newFile("voice.zip");
        Files.write(target.toPath(), new byte[] {1, 2, 3});
        VoicePackHttp.download(serveOnce("HTTP/1.1 200 OK\r\nContent-Length: 1", new byte[] {9}), target);
        assertArrayEquals(new byte[] {9}, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void httpErrorLeavesNoFile() throws Exception {
        File target = new File(folder.getRoot(), "voice.zip");
        URL url = serveOnce("HTTP/1.1 404 Not Found\r\nContent-Length: 2", new byte[] {1, 2});
        assertThrows(IOException.class, () -> VoicePackHttp.download(url, target));
        assertEquals(0, folder.getRoot().list().length);
    }

    @Test
    public void cutConnectionLeavesNoFile() throws Exception {
        File target = new File(folder.getRoot(), "voice.zip");
        URL url = serveOnce("HTTP/1.1 200 OK\r\nContent-Length: 50", new byte[] {1, 2});
        assertThrows(IOException.class, () -> VoicePackHttp.download(url, target));
        assertFalse(target.exists());
        assertEquals(0, folder.getRoot().list().length);
    }
}
