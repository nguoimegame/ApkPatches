package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class SuggestParserTest {

    static byte[] reply(String... terms) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (String term : terms) {
            byte[] text = term.getBytes(StandardCharsets.UTF_8);
            out.write(0x12);
            out.write(text.length + 2);
            out.write(0x0A);
            out.write(text.length);
            out.write(text, 0, text.length);
        }
        return out.toByteArray();
    }

    @Test
    public void readsTheTermsOfARealReplyWithoutMarkup() throws Exception {
        InputStream in = getClass().getClassLoader().getResourceAsStream("suggest.pb");
        List<String> terms = SuggestParser.parse(in.readAllBytes(), 20);
        assertEquals(10, terms.size());
        assertEquals("song doa day karaoke", terms.get(0));
        assertEquals("sơn tùng m-tp", terms.get(2));
    }

    @Test
    public void keepsTheOrderDropsRepeatsAndStopsAtTheMaximum() {
        assertEquals(Arrays.asList("b", "a"), SuggestParser.parse(reply("b", "a", "b", "", "c"), 2));
        assertEquals(Collections.singletonList("rock & roll"), SuggestParser.parse(reply("rock &amp; roll"), 5));
    }

    @Test
    public void aBrokenReplyKeepsWhatWasReadAndNeverThrows() {
        byte[] whole = reply("one", "two");
        for (int n = 0; n <= whole.length; n++) {
            assertTrue(SuggestParser.parse(Arrays.copyOf(whole, n), 5).size() <= 2);
        }
        assertEquals(Collections.singletonList("one"), SuggestParser.parse(Arrays.copyOf(whole, whole.length - 1), 5));
        assertTrue(SuggestParser.parse("<html>error</html>".getBytes(StandardCharsets.UTF_8), 5).isEmpty());
    }
}
