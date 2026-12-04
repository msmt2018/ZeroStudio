/*
 *  ZeroStudio IDE - JdwpPacketCodec 单元测试 (Phase F1)
 *
 *  覆盖:
 *    - encode / decode 一对往返 (round-trip)
 *    - 头字段 4 字节 length / 4 字节 id / 1 字节 flags /
 *      1 字节 commandSet / 1 字节 command
 *    - 长度计算正确 (length = HEADER_SIZE + data.length; includes the length field)
 *    - 空 data 也能正常编码/解码
 *    - 过大长度 (>= 16 MiB) 触发 IOException
 *    - 过短长度 (< 11) 触发 IOException
 *    - EOF 在 length 字段处触发 IOException
 *    - writeTo 写入 DataOutputStream 后通过 decode 还原
 *    - JdwpPacket.isReply / isError / errorCode 行为
 */

package com.zerostudio.debugger.jdwp;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.FilterInputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class JdwpPacketCodecTest {

    @Test
    public void encodeCommandHeaderIs11Bytes() {
        JdwpPacket p = new JdwpPacket.Builder()
                .id(0x01020304)
                .commandSet((byte) 0x40)
                .command((byte) 0x01)
                .data(new byte[]{1, 2, 3, 4, 5})
                .build();
        byte[] encoded = JdwpPacketCodec.encode(p);
        // 4 字节 length + 4 字节 id + 1 字节 flags + 1 字节 cs + 1 字节 cmd + 5 字节 data
        assertEquals(11 + 5, encoded.length);
        // JDWP length includes all 11 header bytes plus payload.
        int length = ((encoded[0] & 0xff) << 24) | ((encoded[1] & 0xff) << 16)
                | ((encoded[2] & 0xff) << 8) | (encoded[3] & 0xff);
        assertEquals(16, length);
    }

    @Test
    public void commandEncodingMatchesJDWPWireBytes() {
        JdwpPacket command = new JdwpPacket.Builder()
                .id(0x01020304)
                .commandSet((byte) 1)
                .command((byte) 1)
                .data(new byte[0])
                .build();
        assertArrayEquals(new byte[]{
                0, 0, 0, 11,       // total packet length, including this field
                1, 2, 3, 4,        // packet id
                0,                 // command flags
                1, 1               // VirtualMachine.Version
        }, JdwpPacketCodec.encode(command));
    }

    @Test
    public void decodeHandlesFragmentedInput() throws IOException {
        JdwpPacket command = new JdwpPacket.Builder()
                .id(77)
                .commandSet((byte) 1)
                .command((byte) 1)
                .data(new byte[]{9, 8, 7})
                .build();
        byte[] encoded = JdwpPacketCodec.encode(command);
        DataInputStream fragmented = new DataInputStream(new FilterInputStream(
                new ByteArrayInputStream(encoded)) {
            @Override
            public int read(byte[] bytes, int offset, int length) throws IOException {
                return super.read(bytes, offset, Math.min(length, 1));
            }
        });
        JdwpPacket decoded = JdwpPacketCodec.decode(fragmented);
        assertEquals(77, decoded.id);
        assertArrayEquals(new byte[]{9, 8, 7}, decoded.data);
    }

    @Test
    public void decodeConsumesExactlyOnePacketFromConcatenatedStream() throws IOException {
        JdwpPacket first = new JdwpPacket.Builder().id(1)
                .commandSet((byte) 1).command((byte) 1).build();
        JdwpPacket second = new JdwpPacket.Builder().id(2)
                .commandSet((byte) 1).command((byte) 2).build();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(JdwpPacketCodec.encode(first));
        bytes.write(JdwpPacketCodec.encode(second));
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(1, JdwpPacketCodec.decode(in).id);
        assertEquals(2, JdwpPacketCodec.decode(in).id);
    }

    @Test
    public void encodeDecodeRoundTrip() throws IOException {
        byte[] data = new byte[]{0x10, 0x20, 0x30, (byte) 0xff, 0x42};
        JdwpPacket p = new JdwpPacket.Builder()
                .id(0xdeadbeef)
                .commandSet((byte) 0x40)
                .command((byte) 0x09)
                .data(data)
                .build();
        byte[] encoded = JdwpPacketCodec.encode(p);
        JdwpPacket decoded = JdwpPacketCodec.decode(
                new DataInputStream(new ByteArrayInputStream(encoded)));
        assertEquals(p.id, decoded.id);
        assertEquals(p.flags, decoded.flags);
        assertEquals(p.commandSet, decoded.commandSet);
        assertEquals(p.command, decoded.command);
        assertArrayEquals(data, decoded.data);
    }

    @Test
    public void emptyDataRoundTrip() throws IOException {
        JdwpPacket p = new JdwpPacket.Builder()
                .id(1)
                .commandSet((byte) 1)
                .command((byte) 1)
                .data(new byte[0])
                .build();
        byte[] encoded = JdwpPacketCodec.encode(p);
        JdwpPacket decoded = JdwpPacketCodec.decode(
                new DataInputStream(new ByteArrayInputStream(encoded)));
        assertEquals(0, decoded.data.length);
        assertEquals(1, decoded.id);
    }

    @Test
    public void encodeReplyFlagBit() {
        JdwpPacket p = new JdwpPacket(42, JdwpPacket.FLAG_REPLY, (byte) 0, (byte) 0,
                new byte[0]);
        byte[] encoded = JdwpPacketCodec.encode(p);
        // flags 是第 5 个字节 (0-indexed: 4)
        assertEquals((byte) 0x80, encoded[8]);
        assertTrue(p.isReply());
        assertFalse(p.isError());
        assertEquals(0, p.errorCode());
    }

    @Test
    public void replyWithErrorCodeReportsError() {
        // 错误码 = 0x1234 (大端)
        JdwpPacket p = new JdwpPacket(7, JdwpPacket.FLAG_REPLY,
                (byte) 0x12, (byte) 0x34, new byte[0]);
        assertTrue(p.isReply());
        assertTrue(p.isError());
        assertEquals(0x1234, p.errorCode());
    }

    @Test
    public void replyErrorCodeIsHeaderAndPayloadStartsAfterIt() throws IOException {
        JdwpPacket reply = new JdwpPacket(9, JdwpPacket.FLAG_REPLY,
                (byte) 0x12, (byte) 0x34, new byte[]{0x55, 0x66});
        byte[] encoded = JdwpPacketCodec.encode(reply);
        assertEquals(13, encoded.length);
        assertEquals(13, ((encoded[0] & 0xff) << 24)
                | ((encoded[1] & 0xff) << 16)
                | ((encoded[2] & 0xff) << 8)
                | (encoded[3] & 0xff));

        JdwpPacket decoded = JdwpPacketCodec.decode(
                new DataInputStream(new ByteArrayInputStream(encoded)));
        assertTrue(decoded.isReply());
        assertTrue(decoded.isError());
        assertEquals(0x1234, decoded.errorCode());
        assertArrayEquals(new byte[]{0x55, 0x66}, decoded.data);
    }

    @Test
    public void commandPacketIsNotReply() {
        JdwpPacket p = new JdwpPacket.Builder()
                .id(1)
                .commandSet((byte) 0x40)
                .command((byte) 0x09)
                .data(new byte[0])
                .build();
        assertFalse(p.isReply());
        assertFalse(p.isError());
        assertEquals(0, p.errorCode());
    }

    @Test
    public void replyPayloadDoesNotAffectErrorCode() {
        JdwpPacket p = new JdwpPacket(1, JdwpPacket.FLAG_REPLY,
                (byte) 0, (byte) 0, new byte[]{0x00});
        // Error code is encoded in the two reply-header bytes, not the payload.
        assertFalse(p.isError());
        assertEquals(0, p.errorCode());
    }

    @Test
    public void decodeRejectsTooShortLength() {
        // JDWP packets have an 11-byte minimum total length.
        byte[] header = new byte[]{0, 0, 0, 10};
        try {
            JdwpPacketCodec.decode(new DataInputStream(new ByteArrayInputStream(header)));
            fail("Expected IOException for too-short length");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("Packet too short"));
        }
    }

    @Test
    public void decodeRejectsTooLongLength() {
        // length 字段为 16 * 1024 * 1024 + 1 = 16777217
        byte[] header = new byte[]{(byte) 0x01, 0x00, 0x00, 0x01};
        try {
            JdwpPacketCodec.decode(new DataInputStream(new ByteArrayInputStream(header)));
            fail("Expected IOException for too-long length");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("Packet too large"));
        }
    }

    @Test
    public void decodeThrowsOnEofAtLength() {
        byte[] empty = new byte[0];
        try {
            JdwpPacketCodec.decode(new DataInputStream(new ByteArrayInputStream(empty)));
            fail("Expected IOException for EOF at length");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("EOF"));
        }
    }

    @Test
    public void writeToOutputsEncodedBytes() throws IOException {
        JdwpPacket p = new JdwpPacket.Builder()
                .id(99)
                .commandSet((byte) 0x09)
                .command((byte) 0x02)
                .data(new byte[]{1, 2, 3})
                .build();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        JdwpPacketCodec.writeTo(dos, p);
        byte[] raw = baos.toByteArray();
        assertEquals(JdwpPacket.HEADER_SIZE + 3, raw.length);
        // decode again
        JdwpPacket decoded = JdwpPacketCodec.decode(
                new DataInputStream(new ByteArrayInputStream(raw)));
        assertEquals(99, decoded.id);
        assertEquals(0x09, decoded.commandSet & 0xff);
        assertEquals(0x02, decoded.command & 0xff);
        assertArrayEquals(new byte[]{1, 2, 3}, decoded.data);
    }

    @Test
    public void encodeDecodesBoundaryLength() throws IOException {
        // 测试 length 字段边界: 0x0000000B (11) 最小合法
        byte[] encoded = new byte[]{
                0, 0, 0, 11,          // length = 11
                0, 0, 0, 1,           // id = 1
                0,                    // flags = 0
                1,                    // commandSet
                2,                    // command
        };
        JdwpPacket p = JdwpPacketCodec.decode(
                new DataInputStream(new ByteArrayInputStream(encoded)));
        assertEquals(1, p.id);
        assertEquals(1, p.commandSet & 0xff);
        assertEquals(2, p.command & 0xff);
        assertEquals(0, p.data.length);
    }

    @Test
    public void toStringContainsAllRelevantFields() {
        JdwpPacket p = new JdwpPacket(0x10, JdwpPacket.FLAG_COMMAND,
                (byte) 0x40, (byte) 0x09, new byte[]{1, 2});
        String s = p.toString();
        // 至少包含 id + flags + cs + cmd + len + data
        assertTrue(s.contains("id=16"));
        assertTrue(s.contains("cs=64"));
        assertTrue(s.contains("cmd=9"));
        assertTrue(s.contains("len=2"));
    }
}
