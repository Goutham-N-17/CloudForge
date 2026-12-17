package com.cloudforge.broker.log;

import com.cloudforge.broker.config.BrokerLimits;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32C;

/**
 * Version 1 of the record frame, big-endian:
 *
 * <pre>
 * int32  frame length    bytes after this field
 * int32  checksum        CRC32C of the bytes after this field
 * int8   version         1
 * int8   attributes      0
 * int64  offset
 * int64  timestamp       broker time in milliseconds
 * int16  event ID length -1 when absent, else 1 to 128, then ASCII bytes
 * int32  key length      -1 when absent, else 0 to 4096, then the bytes
 * int32  value length    0 to 16 MiB, then the bytes
 * </pre>
 *
 * <p>36 bytes are fixed. The limits of the format are the largest
 * values the configuration allows, so a frame written under higher
 * configured limits stays readable after they are lowered.
 */
public final class RecordFrame {

    public static final byte VERSION = 1;

    /** Bytes of a frame without event ID, key and value. */
    public static final int OVERHEAD = BrokerLimits.FRAME_OVERHEAD_BYTES;

    /** Size of the length field. */
    public static final int LENGTH_BYTES = 4;

    /** Smallest frame length: no event ID, no key, an empty value. */
    public static final int MIN_LENGTH = OVERHEAD - LENGTH_BYTES;

    /** Largest frame length the format allows. */
    public static final int MAX_LENGTH = MIN_LENGTH + BrokerLimits.MAX_EVENT_ID_LENGTH
            + BrokerLimits.MAX_KEY_LIMIT + BrokerLimits.MAX_VALUE_LIMIT;

    private RecordFrame() {
    }

    /** Bytes of the frame of a record, including the length field. */
    public static int size(RecordInput record) {
        return OVERHEAD + record.payloadBytes();
    }

    /** Appends the frame of a record to the buffer. */
    public static void encode(ByteBuffer out, long offset, long timestamp, RecordInput record) {

        int start = out.position();
        int length = size(record) - LENGTH_BYTES;

        out.putInt(length);
        out.putInt(0);
        int checked = out.position();

        out.put(VERSION);
        out.put((byte) 0);
        out.putLong(offset);
        out.putLong(timestamp);

        if (record.eventId().isPresent()) {
            byte[] eventId = record.eventId().get().getBytes(StandardCharsets.US_ASCII);
            out.putShort((short) eventId.length);
            out.put(eventId);
        } else {
            out.putShort((short) -1);
        }

        byte[] key = record.rawKey();

        if (key != null) {
            out.putInt(key.length);
            out.put(key);
        } else {
            out.putInt(-1);
        }

        byte[] value = record.rawValue();
        out.putInt(value.length);
        out.put(value);

        CRC32C crc = new CRC32C();
        crc.update(out.duplicate().position(checked).limit(out.position()));
        out.putInt(start + LENGTH_BYTES, (int) crc.getValue());
    }

    /**
     * Decodes the bytes after the length field of one frame. The
     * buffer must hold exactly frame length bytes.
     *
     * @param expectedOffset the offset the frame must carry
     */
    public static Record decode(ByteBuffer frame, long expectedOffset) throws FrameException {

        int length = frame.remaining();

        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            throw new FrameException("The frame length is impossible");
        }

        int start = frame.position();
        int checksum = frame.getInt();

        CRC32C crc = new CRC32C();
        crc.update(frame.duplicate());

        if ((int) crc.getValue() != checksum) {
            throw new FrameException("The frame checksum does not match");
        }

        byte version = frame.get();

        if (version != VERSION) {
            throw new FrameException("The frame version is not supported");
        }

        if (frame.get() != 0) {
            throw new FrameException("The frame attributes are not supported");
        }

        long offset = frame.getLong();

        if (offset != expectedOffset) {
            throw new FrameException("The frame offset is unexpected");
        }

        long timestamp = frame.getLong();

        String eventId = null;
        short eventIdLength = frame.getShort();

        if (eventIdLength != -1) {
            if (eventIdLength < 1 || eventIdLength > BrokerLimits.MAX_EVENT_ID_LENGTH
                    || eventIdLength > frame.remaining()) {
                throw new FrameException("The frame lengths are inconsistent");
            }
            byte[] bytes = new byte[eventIdLength];
            frame.get(bytes);
            eventId = new String(bytes, StandardCharsets.US_ASCII);
            if (!RecordInput.isValidEventId(eventId)) {
                throw new FrameException("The frame lengths are inconsistent");
            }
        }

        byte[] key = null;
        int keyLength = requireLength(frame, 4);

        if (keyLength != -1) {
            if (keyLength < 0 || keyLength > BrokerLimits.MAX_KEY_LIMIT || keyLength > frame.remaining()) {
                throw new FrameException("The frame lengths are inconsistent");
            }
            key = new byte[keyLength];
            frame.get(key);
        }

        int valueLength = requireLength(frame, 4);

        if (valueLength < 0 || valueLength != frame.remaining()) {
            throw new FrameException("The frame lengths are inconsistent");
        }

        byte[] value = new byte[valueLength];
        frame.get(value);

        if (frame.position() - start != length) {
            throw new FrameException("The frame lengths are inconsistent");
        }

        return new Record(offset, timestamp, eventId, key, value);
    }

    private static int requireLength(ByteBuffer frame, int bytes) throws FrameException {
        if (frame.remaining() < bytes) {
            throw new FrameException("The frame lengths are inconsistent");
        }
        return frame.getInt();
    }
}
