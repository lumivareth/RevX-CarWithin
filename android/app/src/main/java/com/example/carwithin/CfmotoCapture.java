package com.example.carwithin;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** PXC capture configuration from the upstream v1.0.6 CFMOTO implementation. */
record CfmotoCapture(int width, int height, int fps, int encoder, byte extension) {
    static CfmotoCapture read(byte[] payload) throws IOException {
        if (payload.length < 4) throw new IOException("春风媒体配置缺少完整尺寸");
        ByteBuffer input = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        int width = Short.toUnsignedInt(input.getShort());
        int height = Short.toUnsignedInt(input.getShort());
        if (width < 240 || width > 1920 || height < 240 || height > 1080) {
            throw new IOException("春风仪表媒体尺寸超出范围：" + width + "×" + height);
        }
        int fps = input.remaining() >= 4 ? input.getInt() : 0;
        int encoder = input.remaining() >= 4 ? input.getInt() : 2;
        if (fps < 1 || fps > 60) fps = width == 800 && height == 386 ? 25 : 30;
        return new CfmotoCapture(width & ~1, (height + 1) & ~1, fps, encoder == 0 ? 2 : encoder,
                payload.length >= 30 ? payload[29] : 0);
    }

    byte[] response() {
        return ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN).putInt(encoder)
                .putShort((short) width).putShort((short) height).put(extension).array();
    }

    StreamProfile profile(StreamProfile preset) {
        int encodeFps = preset.width() == 800 ? Math.max(5, Math.min(30, fps)) : preset.fps();
        int bitrate = preset.width() == 800 ? 2_500_000 * encodeFps / 25 : preset.bitrate();
        return new StreamProfile(width, height, encodeFps, bitrate, preset.rotation(), preset.scale(),
                preset.codec(), preset.jpegQuality(), preset.transport());
    }
}
