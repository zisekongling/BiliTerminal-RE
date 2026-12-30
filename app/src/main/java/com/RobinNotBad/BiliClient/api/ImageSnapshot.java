package com.RobinNotBad.BiliClient.api;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;

/** A single private temp file, owned by one preparation and removed even when it is cancelled. */
final class ImageSnapshot implements Closeable {
    static final int MAX_BYTES = 25 * 1024 * 1024;
    final File file;

    ImageSnapshot(File privateCache) throws IOException {
        if (privateCache == null) throw new IOException("图片缓存不可用");
        file = File.createTempFile("picked-image-", ".tmp", privateCache);
    }

    // Only bytes returned by the opened resource count; provider SIZE metadata is not a limit.
    // Caller owns the input. Read at most one extra byte to distinguish exact limit from overflow.
    void copy(InputStream input, int limit) throws IOException {
        if (input == null) throw new IOException("无法读取图片");
        int total = 0;
        byte[] buf = new byte[8192];
        try (FileOutputStream out = new FileOutputStream(file)) {
            while (true) {
                checkInterrupted();
                int n = input.read(buf, 0, (int) Math.min(buf.length, 1L + limit - total));
                checkInterrupted();
                if (n == -1) break;
                if (n <= 0) throw new IOException("读取图片失败");
                if (n > limit - total) throw new IOException("图片过大（超过25MB）");
                out.write(buf, 0, n);
                total += n;
            }
        }
        if (total == 0) throw new IOException("图片为空");
    }

    // Existing upload API expects a byte[]. Allocate exactly once, and only for the FINAL payload.
    byte[] bytes(int limit) throws IOException {
        checkInterrupted();
        long size = file.length();
        if (size <= 0 || size > limit) throw new IOException("图片数据大小无效");
        byte[] data = new byte[(int) size];
        try (FileInputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < data.length) {
                checkInterrupted();
                int n = input.read(data, offset, Math.min(8192, data.length - offset));
                if (n <= 0) throw new IOException("图片数据不完整");
                offset += n;
            }
        }
        checkInterrupted();
        return data;
    }

    static int sampleSize(int width, int height, int maxEdge) throws IOException {
        // Bound original dimensions too: some platform codecs allocate scratch rows before sampling.
        if (width <= 0 || height <= 0 || maxEdge <= 0) throw new IOException("无法解码图片");
        if (Math.max(width, height) > 65535 || (long) width * height > 128L * 1024 * 1024)
            throw new IOException("图片分辨率过大");
        int sample = 1;
        while ((long) maxEdge * sample < Math.max(width, height)) sample *= 2;
        return sample;
    }

    static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("图片处理已中断");
    }

    @Override public void close() throws IOException {
        if (!file.delete() && file.exists()) throw new IOException("无法清理临时图片");
    }
}
