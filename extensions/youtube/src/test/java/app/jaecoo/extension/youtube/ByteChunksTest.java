package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ByteChunksTest {

    @Test
    public void walksTheRangeInChunks() {
        ByteChunks c = new ByteChunks(5, 25, 10);
        assertTrue(c.next());
        assertEquals(5, c.position());
        assertEquals(10, c.remaining());
        c.advance(4);
        assertEquals(6, c.remaining());
        c.advance(6);
        assertEquals(0, c.remaining());
        assertTrue(c.next());
        assertEquals(15, c.position());
        assertEquals(10, c.remaining());
        c.advance(10);
        assertFalse(c.next());
    }

    @Test
    public void lastChunkIsShort() {
        ByteChunks c = new ByteChunks(0, 12, 10);
        c.next();
        c.advance(10);
        assertTrue(c.next());
        assertEquals(2, c.remaining());
    }

    @Test
    public void emptyRangeHasNoChunk() {
        assertFalse(new ByteChunks(7, 7, 10).next());
    }
}
