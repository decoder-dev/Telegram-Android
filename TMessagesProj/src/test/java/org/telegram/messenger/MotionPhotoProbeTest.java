package org.telegram.messenger;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MotionPhotoProbeTest {

    @Test
    public void jpegMagic() {
        assertTrue(MotionPhotoProbe.looksLikeJpeg(new byte[]{(byte) 0xFF, (byte) 0xD8, 0}));
        assertFalse(MotionPhotoProbe.looksLikeJpeg(new byte[]{(byte) 0x89, 0x50}));
        assertFalse(MotionPhotoProbe.looksLikeJpeg(new byte[]{(byte) 0xFF}));
    }

    @Test
    public void readsXmpFromTheApp1Segment() throws Exception {
        byte[] jpeg = jpegWithXmp("<x:xmpmeta>MotionPhoto</x:xmpmeta>");

        String xmp = MotionPhotoProbe.readJpegXmp(new ByteArrayInputStream(jpeg), MotionPhotoProbe.BOUNDED_SCAN_BYTES);

        assertEquals("<x:xmpmeta>MotionPhoto</x:xmpmeta>", xmp);
    }

    @Test
    public void stopsWhenThePacketIsPastTheBudget() throws Exception {
        byte[] jpeg = jpegWithXmp("<x:xmpmeta>MotionPhoto</x:xmpmeta>");

        assertNull(MotionPhotoProbe.readJpegXmp(new ByteArrayInputStream(jpeg), 8));
    }

    @Test
    public void nonJpegIsNotScannedAsXmp() throws Exception {
        byte[] other = new byte[]{0, 1, 2, 3, 4, 5, 6, 7};

        assertNull(MotionPhotoProbe.readJpegXmp(new ByteArrayInputStream(other), 64));
    }

    private static byte[] jpegWithXmp(String xml) {
        byte[] xmpHeader = "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.US_ASCII);
        byte[] xmlBytes = xml.getBytes(StandardCharsets.UTF_8);
        int payload = xmpHeader.length + xmlBytes.length;
        int segmentLength = payload + 2;
        byte[] out = new byte[2 + 2 + 2 + payload + 2];
        int i = 0;
        out[i++] = (byte) 0xFF;
        out[i++] = (byte) 0xD8;
        out[i++] = (byte) 0xFF;
        out[i++] = (byte) 0xE1;
        out[i++] = (byte) ((segmentLength >> 8) & 0xFF);
        out[i++] = (byte) (segmentLength & 0xFF);
        System.arraycopy(xmpHeader, 0, out, i, xmpHeader.length);
        i += xmpHeader.length;
        System.arraycopy(xmlBytes, 0, out, i, xmlBytes.length);
        i += xmlBytes.length;
        out[i++] = (byte) 0xFF;
        out[i] = (byte) 0xD9;
        return out;
    }
}
