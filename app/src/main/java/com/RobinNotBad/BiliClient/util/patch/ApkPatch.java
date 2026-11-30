package com.RobinNotBad.BiliClient.util.patch;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * APK 增量补丁应用器（APKDP1 格式的读取端）。
 *
 * <p>补丁由 CI 侧 {@code .github/scripts/make_delta_patch.py} 产出，与「基座版本的同名 APK」差分：
 * 未变化的 zip 条目直接按偏移从旧包搬原始压缩字节（COPY），变化的条目解压比对后重新压缩（REBUILD），
 * 签名块 + 中央目录 + EOCD 原样接在尾部。因此**不需要私钥重签**，但要求旧包与基座逐字节一致，
 * 补丁头里记着基座整包的 SHA-256，对不上就当场拒绝。
 *
 * <p>只用 {@code java.util.zip}（Inflater / Deflater）与 {@code java.security.MessageDigest}，
 * 没有第三方依赖，JVM 与 Android（含 API 19 的 Dalvik）都能跑：
 * 设备自带的 zlib 与打包机的 zlib 版本不同也能字节级重现，见 {@code docs/architecture-map.md} 的增量更新坑点。
 *
 * <p>内存：一次只装一个条目的明文（实测最大约 2 MB），不看整包大小。
 */
public final class ApkPatch {

    /** 应用一次补丁的统计（只用于日志，失败时无意义）。 */
    public static final class Stats {
        public int copySegments;
        public int rebuildSegments;
        public int rawSegments;
        public long bytesWritten;
        public long elapsedMs;
    }

    private ApkPatch() {
    }

    /**
     * 用补丁把旧包重组为新包。
     *
     * @param oldApk    基座旧包（设备上就是已安装包的 APK 文件）
     * @param patchFile 补丁文件
     * @param outApk    输出路径；已存在会先删除
     * @return 统计信息
     * @throws IOException 补丁损坏、旧包不匹配、写出失败，或重组结果与补丁头记录的新包 SHA-256 不一致
     */
    public static Stats apply(File oldApk, File patchFile, File outApk) throws IOException {
        long started = System.currentTimeMillis();
        Stats stats = new Stats();
        RandomAccessFile oldRaf = new RandomAccessFile(oldApk, "r");
        LEIn patch = null;
        BufferedOutputStream out = null;
        try {
            patch = new LEIn(new BufferedInputStream(new FileInputStream(patchFile), 1 << 16));

            byte[] magic = patch.bytes(6);
            if (!"APKDP1".equals(new String(magic, "US-ASCII"))) {
                throw new IOException("不是增量补丁（magic 不符）");
            }
            int ver = patch.u32();
            if (ver != 1) {
                throw new IOException("补丁版本不支持：" + ver);
            }

            long oldSize = patch.u64();
            byte[] oldSha = patch.bytes(32);
            long newSize = patch.u64();
            byte[] newSha = patch.bytes(32);
            int segCount = patch.u32();

            if (oldApk.length() != oldSize || !sha256Hex(oldApk).equals(hex(oldSha))) {
                // 基座不是这一版（例如用户是从商店/其它渠道装的、或被系统重签过），补丁用不上
                throw new IOException("当前安装包与补丁基座不一致");
            }

            if (outApk.exists() && !outApk.delete()) {
                throw new IOException("无法覆盖输出文件：" + outApk.getAbsolutePath());
            }
            out = new BufferedOutputStream(new FileOutputStream(outApk), 1 << 16);

            byte[] copyBuf = new byte[1 << 16];
            for (int si = 0; si < segCount; si++) {
                int kind = patch.u8();
                if (kind == 0) {
                    long off = patch.u64();
                    long len = patch.u64();
                    oldRaf.seek(off);
                    long left = len;
                    while (left > 0) {
                        int want = (int) Math.min(copyBuf.length, left);
                        int n = oldRaf.read(copyBuf, 0, want);
                        if (n < 0) {
                            throw new IOException("旧包在偏移 " + off + " 处提前结束");
                        }
                        out.write(copyBuf, 0, n);
                        left -= n;
                    }
                    stats.bytesWritten += len;
                    stats.copySegments++;
                } else if (kind == 2) {
                    int rawLen = patch.u32();
                    int defLen = patch.u32();
                    patch.u32();
                    byte[] data = inflate(patch.bytes(defLen), rawLen);
                    out.write(data);
                    stats.bytesWritten += rawLen;
                    stats.rawSegments++;
                } else if (kind == 1) {
                    int headerLen = patch.u16();
                    byte[] header = patch.bytes(headerLen);
                    int method = patch.u8();
                    int level = patch.u8();
                    int hasOld = patch.u8();
                    int oldMethod = 0;
                    long oldDataOff = 0;
                    long oldCompLen = 0;
                    long oldUncompLen = 0;
                    if (hasOld == 1) {
                        oldMethod = patch.u8();
                        oldDataOff = patch.u64();
                        oldCompLen = patch.u64();
                        oldUncompLen = patch.u64();
                    }
                    long newUncompLen = patch.u64();
                    int opsRawLen = patch.u32();
                    int opsDefLen = patch.u32();
                    byte[] ops = inflate(patch.bytes(opsDefLen), opsRawLen);

                    byte[] oldContent = null;
                    if (hasOld == 1) {
                        byte[] comp = new byte[(int) oldCompLen];
                        oldRaf.seek(oldDataOff);
                        oldRaf.readFully(comp);
                        oldContent = oldMethod == 0 ? comp : inflate(comp, (int) oldUncompLen);
                    }

                    byte[] newContent = new byte[(int) newUncompLen];
                    int wp = 0;
                    int rp = 0;
                    while (rp < ops.length) {
                        int op = ops[rp++] & 0xFF;
                        if (op == 0) {
                            long srcOff = readU64(ops, rp);
                            rp += 8;
                            int len = readU32(ops, rp);
                            rp += 4;
                            if (oldContent == null) {
                                throw new IOException("补丁要求从旧条目取数据，但该条目没有旧内容");
                            }
                            System.arraycopy(oldContent, (int) srcOff, newContent, wp, len);
                            wp += len;
                        } else if (op == 1) {
                            int len = readU32(ops, rp);
                            rp += 4;
                            System.arraycopy(ops, rp, newContent, wp, len);
                            rp += len;
                            wp += len;
                        } else {
                            throw new IOException("未知的差分操作码 " + op);
                        }
                    }
                    if (wp != newContent.length) {
                        throw new IOException("差分产出长度不符：得到 " + wp + "，应为 " + newContent.length);
                    }

                    byte[] comp = method == 0 ? newContent : deflate(newContent, level);
                    out.write(header);
                    out.write(comp);
                    stats.bytesWritten += headerLen + comp.length;
                    stats.rebuildSegments++;
                } else {
                    throw new IOException("未知的补丁段类型 " + kind);
                }
            }

            // 尾部：签名块 + 中央目录 + EOCD，原样照抄
            int tailLen = patch.u32();
            int tailDefLen = patch.u32();
            byte[] tail = inflate(patch.bytes(tailDefLen), tailLen);
            out.write(tail);
            stats.bytesWritten += tailLen;

            out.flush();
            out.close();
            out = null;
            oldRaf.close();

            if (outApk.length() != newSize) {
                throw new IOException("重组产物大小不符：" + outApk.length() + "，应为 " + newSize);
            }
            String actual = sha256Hex(outApk);
            if (!actual.equals(hex(newSha))) {
                throw new IOException("重组产物校验失败（SHA-256 不一致）");
            }
            stats.elapsedMs = System.currentTimeMillis() - started;
            return stats;
        } catch (IOException e) {
            // 半成品绝不能留在磁盘上：调用方按「没有产出」处理
            if (outApk.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outApk.delete();
            }
            throw e;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            if (patch != null) {
                try {
                    patch.close();
                } catch (IOException ignored) {
                }
            }
            try {
                oldRaf.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** 文件的 SHA-256（小写十六进制）。 */
    public static String sha256Hex(File f) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IOException("找不到 SHA-256 实现：" + e.getMessage());
        }
        InputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        } finally {
            in.close();
        }
        return hex(md.digest());
    }

    /** 原始 deflate 数据解压到定长明文（raw，不含 zlib 头）。 */
    static byte[] inflate(byte[] def, int rawLen) throws IOException {
        Inflater inf = new Inflater(true);
        try {
            inf.setInput(def);
            byte[] out = new byte[rawLen];
            int off = 0;
            while (off < rawLen) {
                int n;
                try {
                    n = inf.inflate(out, off, rawLen - off);
                } catch (DataFormatException e) {
                    throw new IOException("补丁数据损坏：" + e.getMessage());
                }
                if (n == 0) {
                    if (inf.finished() || inf.needsInput() || inf.needsDictionary()) {
                        throw new IOException("解压中断于 " + off + "/" + rawLen);
                    }
                }
                off += n;
            }
            return out;
        } finally {
            inf.end();
        }
    }

    /** 原始 deflate 压缩（raw，不含 zlib 头）；级别必须与打包时一致才能字节级重现。 */
    static byte[] deflate(byte[] data, int level) {
        Deflater d = new Deflater(level, true);
        try {
            d.setInput(data);
            d.finish();
            byte[] buf = new byte[Math.max(64, data.length + 64)];
            int off = 0;
            while (!d.finished()) {
                if (off == buf.length) {
                    buf = Arrays.copyOf(buf, buf.length * 2);
                }
                int n = d.deflate(buf, off, buf.length - off);
                off += n;
                if (n == 0 && !d.finished()) {
                    break;
                }
            }
            return Arrays.copyOf(buf, off);
        } finally {
            d.end();
        }
    }

    static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 0xF, 16));
            sb.append(Character.forDigit(x & 0xF, 16));
        }
        return sb.toString();
    }

    static int readU32(byte[] b, int p) {
        return (b[p] & 0xFF) | ((b[p + 1] & 0xFF) << 8) | ((b[p + 2] & 0xFF) << 16) | ((b[p + 3] & 0xFF) << 24);
    }

    static long readU64(byte[] b, int p) {
        long lo = readU32(b, p) & 0xFFFFFFFFL;
        long hi = readU32(b, p + 4) & 0xFFFFFFFFL;
        return lo | (hi << 32);
    }

    /** 小端读取器（补丁全部字段都是小端）。 */
    static final class LEIn {
        private final InputStream in;

        LEIn(InputStream in) {
            this.in = in;
        }

        int u8() throws IOException {
            int v = in.read();
            if (v < 0) {
                throw new EOFException("补丁提前结束");
            }
            return v;
        }

        int u16() throws IOException {
            int a = u8();
            int b = u8();
            return a | (b << 8);
        }

        int u32() throws IOException {
            int a = u8();
            int b = u8();
            int c = u8();
            int d = u8();
            return a | (b << 8) | (c << 16) | (d << 24);
        }

        long u64() throws IOException {
            long lo = u32() & 0xFFFFFFFFL;
            long hi = u32() & 0xFFFFFFFFL;
            return lo | (hi << 32);
        }

        byte[] bytes(int n) throws IOException {
            byte[] b = new byte[n];
            int off = 0;
            while (off < n) {
                int r = in.read(b, off, n - off);
                if (r < 0) {
                    throw new EOFException("补丁提前结束：需要 " + n + " 字节，只读到 " + off);
                }
                off += r;
            }
            return b;
        }

        void close() throws IOException {
            in.close();
        }
    }
}
