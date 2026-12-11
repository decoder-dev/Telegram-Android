package org.telegram.messenger;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Reads the XMP packet from the start of a JPEG without {@code ExifInterface}.
 * ExifInterface follows the file until it finds the packet, so a multi-megabyte photo
 * (or a non-JPEG handed to it) can take seconds and allocate the whole file.
 * Motion-photo XMP lives in an APP1 segment near the start; anything past
 * {@link #BOUNDED_SCAN_BYTES} is not worth reading on the gallery queue.
 */
public final class MotionPhotoProbe {

    public static final int BOUNDED_SCAN_BYTES = 512 * 1024;
    /** Small enough that a full ExifInterface pass stays cheap. Larger JPEGs use the bounded scan. */
    public static final long FULL_EXIF_MAX_BYTES = 4L * 1024 * 1024;

    private static final byte[] XMP_HEADER = "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.US_ASCII);

    private MotionPhotoProbe() {}

    public static boolean looksLikeJpeg(File file) {
        if (file == null) {
            return false;
        }
        try (InputStream in = new FileInputStream(file)) {
            byte[] header = new byte[2];
            return in.read(header) == 2 && looksLikeJpeg(header);
        } catch (IOException e) {
            return false;
        }
    }

    public static boolean looksLikeJpeg(byte[] header) {
        return header != null && header.length >= 2 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8;
    }

    public static String readJpegXmp(File file, int maxBytes) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return readJpegXmp(in, maxBytes);
        }
    }

    /**
     * @return the XMP XML from the first APP1 segment inside {@code maxBytes}, or null
     */
    public static String readJpegXmp(InputStream in, int maxBytes) throws IOException {
        if (maxBytes < 4) {
            return null;
        }
        byte[] header = new byte[2];
        if (readFully(in, header, 0, 2, maxBytes) != 2 || !looksLikeJpeg(header)) {
            return null;
        }
        int used = 2;
        byte[] marker = new byte[2];
        byte[] lengthBytes = new byte[2];
        while (used + 4 <= maxBytes) {
            if (readFully(in, marker, 0, 2, maxBytes - used) != 2) {
                return null;
            }
            used += 2;
            int mark = marker[0] & 0xFF;
            int type = marker[1] & 0xFF;
            if (mark != 0xFF) {
                return null;
            }
            // Markers without a length: padding, restart, start/end of image.
            if (type == 0xD8 || type == 0xD9 || type == 0x01 || (type >= 0xD0 && type <= 0xD7)) {
                continue;
            }
            if (readFully(in, lengthBytes, 0, 2, maxBytes - used) != 2) {
                return null;
            }
            used += 2;
            int segmentLength = ((lengthBytes[0] & 0xFF) << 8) | (lengthBytes[1] & 0xFF);
            if (segmentLength < 2) {
                return null;
            }
            int payload = segmentLength - 2;
            if (used + payload > maxBytes) {
                return null;
            }
            byte[] data = new byte[payload];
            if (readFully(in, data, 0, payload, maxBytes - used) != payload) {
                return null;
            }
            used += payload;
            if (type == 0xE1) {
                String xmp = xmpFromApp1(data);
                if (xmp != null) {
                    return xmp;
                }
            }
            // SOS: the entropy-coded image follows. XMP is never after it.
            if (type == 0xDA) {
                return null;
            }
        }
        return null;
    }

    private static String xmpFromApp1(byte[] data) {
        if (data.length <= XMP_HEADER.length) {
            return null;
        }
        for (int i = 0; i < XMP_HEADER.length; i++) {
            if (data[i] != XMP_HEADER[i]) {
                return null;
            }
        }
        return new String(data, XMP_HEADER.length, data.length - XMP_HEADER.length, StandardCharsets.UTF_8);
    }

    /** Reads exactly {@code length} bytes, but never more than {@code budget} from the stream. */
    private static int readFully(InputStream in, byte[] dest, int offset, int length, int budget) throws IOException {
        int allowed = Math.min(length, Math.max(0, budget));
        int read = 0;
        while (read < allowed) {
            int n = in.read(dest, offset + read, allowed - read);
            if (n < 0) {
                break;
            }
            read += n;
        }
        return read;
    }
}
