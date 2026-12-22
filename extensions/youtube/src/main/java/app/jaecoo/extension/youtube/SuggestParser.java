package app.jaecoo.extension.youtube;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The search terms in a reply of YouTube's suggest server to the client "youtube-android-pb": a protobuf message whose
 * field 2 repeats once per suggestion, with the term in field 1 (HTML, the completed part in {@code <b>}).
 * A broken reply gives the terms read so far, never an exception.
 */
final class SuggestParser {

    private static final int FIELD_SUGGESTION = 2;
    private static final int FIELD_TERM = 1;
    private static final int WIRE_VARINT = 0;
    private static final int WIRE_FIXED64 = 1;
    private static final int WIRE_BYTES = 2;
    private static final int WIRE_FIXED32 = 5;

    private SuggestParser() {}

    static List<String> parse(byte[] reply, int max) {
        Set<String> terms = new LinkedHashSet<>();
        Reader r = new Reader(reply, 0, reply.length);
        while (terms.size() < max && r.next()) {
            if (r.field != FIELD_SUGGESTION || r.wire != WIRE_BYTES) {
                continue;
            }
            Reader item = new Reader(reply, r.start, r.end);
            while (item.next()) {
                if (item.field == FIELD_TERM && item.wire == WIRE_BYTES) {
                    String term = plain(new String(reply, item.start, item.end - item.start, StandardCharsets.UTF_8));
                    if (!term.isEmpty()) {
                        terms.add(term);
                    }
                    break;
                }
            }
        }
        return new ArrayList<>(terms);
    }

    private static String plain(String html) {
        return html.replace("<b>", "").replace("</b>", "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&amp;", "&").trim();
    }

    /** Walks the fields of one message; stops at the first thing that does not fit. */
    private static final class Reader {
        private final byte[] data;
        private final int limit;
        private int pos;
        private boolean broken;
        int field;
        int wire;
        /** The content of a WIRE_BYTES field. */
        int start;
        int end;

        Reader(byte[] data, int from, int limit) {
            this.data = data;
            this.pos = from;
            this.limit = limit;
        }

        boolean next() {
            if (broken || pos >= limit) {
                return false;
            }
            long tag = varint();
            field = (int) (tag >>> 3);
            wire = (int) (tag & 7);
            long size;
            switch (wire) {
                case WIRE_VARINT:
                    varint();
                    size = 0;
                    break;
                case WIRE_FIXED64:
                    size = 8;
                    break;
                case WIRE_BYTES:
                    size = varint();
                    break;
                case WIRE_FIXED32:
                    size = 4;
                    break;
                default:
                    broken = true;
                    size = 0;
                    break;
            }
            if (broken || size < 0 || size > limit - pos) {
                broken = true;
                return false;
            }
            start = pos;
            pos += (int) size;
            end = pos;
            return true;
        }

        private long varint() {
            long value = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (pos >= limit) {
                    break;
                }
                byte b = data[pos++];
                value |= (long) (b & 0x7F) << shift;
                if (b >= 0) {
                    return value;
                }
            }
            broken = true;
            return 0;
        }
    }
}
