package app.jaecoo.extension.youtube;

/** Walks the bytes [start, end) of a stream in requests of at most a fixed size. */
final class ByteChunks {

    private final long end;
    private final long size;
    private long position;
    private long chunkEnd;

    ByteChunks(long start, long end, long size) {
        this.position = start;
        this.chunkEnd = start;
        this.end = end;
        this.size = size;
    }

    /** Moves to the next chunk once the current one is read; false at the end of the range. */
    boolean next() {
        if (position >= end) {
            return false;
        }
        chunkEnd = Math.min(end, position + size);
        return true;
    }

    /** Offset in the stream of the next byte to read. */
    long position() {
        return position;
    }

    /** Bytes left in the current chunk. */
    long remaining() {
        return chunkEnd - position;
    }

    void advance(long count) {
        position += count;
    }
}
