package com.example.carwithin;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.*;

public class CfmotoCaptureTest {
    @Test public void oldFiveInchPacketKeeps386Lines() throws Exception {
        CfmotoCapture config = CfmotoCapture.read(new byte[]{0x20, 3, (byte) 0x82, 1});
        assertEquals(800, config.width());
        assertEquals(386, config.height());
        assertEquals(25, config.fps());
        assertArrayEquals(new byte[]{2, 0, 0, 0, 0x20, 3, (byte) 0x82, 1, 0}, config.response());
    }

    @Test public void oddHeightRoundsUpAndExtensionIsEchoed() throws Exception {
        byte[] payload = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 1024).putShort((short) 515).putInt(30).putInt(7).array();
        payload[29] = 1;
        CfmotoCapture config = CfmotoCapture.read(payload);
        assertEquals(516, config.height());
        assertArrayEquals(new byte[]{7, 0, 0, 0, 0, 4, 4, 2, 1}, config.response());
    }

    @Test public void fiveInchBitrateUsesNegotiatedFps() throws Exception {
        byte[] payload = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 800).putShort((short) 386).putInt(30).array();
        StreamProfile preset = StreamProfile.cfmoto(800, 386, 25, 2_500_000);
        StreamProfile negotiated = CfmotoCapture.read(payload).profile(preset);
        assertEquals(30, negotiated.fps());
        assertEquals(3_000_000, negotiated.bitrate());
        assertEquals(preset, StreamProfile.decode(preset.encode()));
    }

    @Test(expected = IOException.class) public void rejectsOutOfRangeCaptureSize() throws Exception {
        CfmotoCapture.read(new byte[]{(byte) 255, (byte) 255, 0, 2});
    }

    @Test public void preservesControlIdentifierOnlyInCompatibleMode() throws Exception {
        byte[] packet = TailingProtocol.message(0x70000010, 42, null);
        assertEquals(42, TailingProtocol.read(new ByteArrayInputStream(packet), true).identifier());
        assertThrows(IOException.class, () -> TailingProtocol.read(new ByteArrayInputStream(packet)));
    }
}
