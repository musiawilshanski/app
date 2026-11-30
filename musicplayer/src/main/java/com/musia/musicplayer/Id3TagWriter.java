package com.musia.musicplayer;

import java.io.*;
import java.nio.charset.Charset;

/**
 * Writes common ID3v2.3 text frames to an MP3 file.
 * Text is encoded as UTF-16 with a BOM so Hebrew characters are preserved.
 */
public final class Id3TagWriter {
    private static final Charset UTF16 = Charset.forName("UTF-16LE");
    private Id3TagWriter() {}

    public static boolean write(String path, String[] values) {
        if (path == null || values == null || values.length < 8) return false;
        if (!path.toLowerCase(java.util.Locale.US).endsWith(".mp3")) return false;
        File source = new File(path);
        if (!source.isFile() || !source.canWrite()) return false;
        File parent = source.getParentFile();
        File temp = new File(parent, source.getName() + ".tagtmp");
        File backup = new File(parent, source.getName() + ".tagbak");
        try {
            long length = source.length();
            RandomAccessFile in = new RandomAccessFile(source, "r");
            long audioStart = 0;
            if (length >= 10) {
                byte[] header = new byte[10];
                in.readFully(header);
                if (header[0] == 'I' && header[1] == 'D' && header[2] == '3') {
                    int tagSize = syncSafe(header[6], header[7], header[8], header[9]);
                    audioStart = 10L + tagSize;
                    if (audioStart > length) throw new IOException("Invalid ID3 header");
                }
            }
            long audioEnd = length;
            if (audioEnd - audioStart >= 128) {
                in.seek(audioEnd - 128);
                if (in.read() == 'T' && in.read() == 'A' && in.read() == 'G') audioEnd -= 128;
            }

            ByteArrayOutputStream frames = new ByteArrayOutputStream();
            addTextFrame(frames, "TIT2", values[0]);
            addTextFrame(frames, "TPE1", values[1]);
            addTextFrame(frames, "TALB", values[2]);
            addTextFrame(frames, "TCON", values[3]);
            addTextFrame(frames, "TYER", values[4]);
            addCommentFrame(frames, values[5]);
            addTextFrame(frames, "TPE2", values[6]);
            addTextFrame(frames, "TRCK", values[7]);

            byte[] frameBytes = frames.toByteArray();
            if (frameBytes.length > 0x0FFFFFFF) throw new IOException("Tag too large");
            FileOutputStream out = new FileOutputStream(temp);
            out.write(new byte[]{'I','D','3',3,0,0,
                (byte)((frameBytes.length >> 21) & 0x7f),
                (byte)((frameBytes.length >> 14) & 0x7f),
                (byte)((frameBytes.length >> 7) & 0x7f),
                (byte)(frameBytes.length & 0x7f)});
            out.write(frameBytes);
            in.seek(audioStart);
            byte[] buffer = new byte[8192];
            long remaining = Math.max(0, audioEnd - audioStart);
            while (remaining > 0) {
                int count = in.read(buffer, 0, (int)Math.min(buffer.length, remaining));
                if (count < 0) throw new EOFException();
                out.write(buffer, 0, count);
                remaining -= count;
            }
            in.close();
            out.flush();
            out.getFD().sync();
            out.close();

            if (backup.exists() && !backup.delete()) throw new IOException("Cannot clear backup");
            if (!source.renameTo(backup)) throw new IOException("Cannot stage original file");
            if (!temp.renameTo(source)) {
                backup.renameTo(source);
                throw new IOException("Cannot replace original file");
            }
            backup.delete();
            return true;
        } catch (Exception e) {
            if (temp.exists()) temp.delete();
            if (backup.exists() && !source.exists()) backup.renameTo(source);
            return false;
        }
    }

    private static int syncSafe(byte a, byte b, byte c, byte d) {
        return ((a & 0x7f) << 21) | ((b & 0x7f) << 14) | ((c & 0x7f) << 7) | (d & 0x7f);
    }

    private static void addTextFrame(ByteArrayOutputStream out, String id, String value) throws IOException {
        if (value == null || value.length() == 0) return;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(1);
        data.write(0xff);
        data.write(0xfe);
        data.write(value.getBytes(UTF16));
        writeFrame(out, id, data.toByteArray());
    }

    private static void addCommentFrame(ByteArrayOutputStream out, String value) throws IOException {
        if (value == null || value.length() == 0) return;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(1);
        data.write('e'); data.write('n'); data.write('g');
        data.write(0xff); data.write(0xfe);
        data.write(0); data.write(0);
        data.write(0xff); data.write(0xfe);
        data.write(value.getBytes(UTF16));
        writeFrame(out, "COMM", data.toByteArray());
    }

    private static void writeFrame(ByteArrayOutputStream out, String id, byte[] data) throws IOException {
        out.write(id.getBytes("US-ASCII"));
        int n = data.length;
        out.write(new byte[]{(byte)(n >> 24), (byte)(n >> 16), (byte)(n >> 8), (byte)n, 0, 0});
        out.write(data);
    }
}
