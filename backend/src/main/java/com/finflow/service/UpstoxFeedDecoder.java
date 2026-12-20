package com.finflow.service;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/** Reads the LTPC subset of Upstox's MarketDataFeed.proto. */
final class UpstoxFeedDecoder {
    private UpstoxFeedDecoder() {}

    static Map<String, MarketQuotes.Quote> decode(byte[] message) {
        var quotes = new HashMap<String, MarketQuotes.Quote>();
        ByteBuffer feed = ByteBuffer.wrap(message);
        for (int tag; feed.hasRemaining();) {
            tag = tag(feed);
            if (tag != 18) {
                skip(feed, tag);
                continue;
            }
            ByteBuffer entry = bytes(feed);
            String key = "";
            MarketQuotes.Quote quote = null;
            while (entry.hasRemaining()) {
                int field = tag(entry);
                if (field == 10) {
                    key = StandardCharsets.UTF_8.decode(bytes(entry)).toString();
                } else if (field == 18) {
                    quote = holding(bytes(entry));
                } else {
                    skip(entry, field);
                }
            }
            if (quote != null && key.matches(MarketQuotes.KEY_PATTERN)) quotes.put(key, quote);
        }
        return quotes;
    }

    private static MarketQuotes.Quote holding(ByteBuffer feed) {
        while (feed.hasRemaining()) {
            int field = tag(feed);
            if (field == 10) {
                ByteBuffer ltpc = bytes(feed).order(ByteOrder.LITTLE_ENDIAN);
                double price = 0;
                BigDecimal previousClose = null;
                long time = 0;
                while (ltpc.hasRemaining()) {
                    int tag = tag(ltpc);
                    switch (tag) {
                        case 9 -> price = ltpc.getDouble();
                        case 16 -> time = varint(ltpc);
                        case 33 -> {
                            double close=ltpc.getDouble();
                            if(Double.isFinite(close))previousClose=MarketQuotes.validPreviousClose(BigDecimal.valueOf(close));
                        }
                        default -> skip(ltpc, tag);
                    }
                }
                if (Double.isFinite(price) && price > 0 && price < 1e17 && time > 0) {
                    return new MarketQuotes.Quote(BigDecimal.valueOf(price), Instant.ofEpochMilli(time),previousClose);
                }
                return null;
            }
            skip(feed, field);
        }
        return null;
    }

    private static int tag(ByteBuffer buffer) {
        return Math.toIntExact(varint(buffer));
    }

    private static long varint(ByteBuffer buffer) {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int next = Byte.toUnsignedInt(buffer.get());
            value |= (long) (next & 127) << shift;
            if ((next & 128) == 0) return value;
        }
        throw new IllegalArgumentException("Invalid protobuf varint");
    }

    private static ByteBuffer bytes(ByteBuffer source) {
        int length = Math.toIntExact(varint(source));
        ByteBuffer field = source.slice(source.position(), length);
        source.position(source.position() + length);
        return field;
    }

    private static void skip(ByteBuffer source, int tag) {
        switch (tag & 7) {
            case 0 -> varint(source);
            case 1 -> source.position(source.position() + 8);
            case 2 -> bytes(source);
            case 5 -> source.position(source.position() + 4);
            default -> throw new IllegalArgumentException("Unsupported protobuf field");
        }
    }
}
