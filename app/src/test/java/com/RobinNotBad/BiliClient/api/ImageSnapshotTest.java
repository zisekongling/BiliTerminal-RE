package com.RobinNotBad.BiliClient.api;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.Arrays;
import static org.junit.Assert.*;

public final class ImageSnapshotTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File dir() { return temp.getRoot(); }
    private void clean() { assertArrayEquals(new String[0], dir().list()); }

    @Test public void exactLimitPreservesBytesAfterPrivateCopy() throws Exception {
        byte[] original = new byte[8193];
        Arrays.fill(original, (byte) 21);
        try (ImageSnapshot selected = new ImageSnapshot(dir())) {
            selected.copy(new ByteArrayInputStream(original), original.length);
            original[0] = 0;
            byte[] bytes = selected.bytes(original.length);
            assertEquals(original.length, bytes.length);
            assertEquals(21, bytes[0]);
        }
        clean();
    }

    @Test public void unknownLengthStopsAtFirstExcessByte() throws Exception {
        final int[] read = {0};
        InputStream infinite = new InputStream() {
            @Override public int read() { throw new AssertionError("expected bounded chunks"); }
            @Override public int read(byte[] b, int off, int len) { read[0] += len; return len; }
        };
        try (ImageSnapshot selected = new ImageSnapshot(dir())) {
            assertThrows(IOException.class, () -> selected.copy(infinite, 8193));
            assertTrue(selected.file.length() <= 8193);
        }
        assertEquals(8194, read[0]);
        clean();
    }

    @Test public void productionLimitOnRealFileIsTwentyFiveMiBNotHeapSize() throws Exception {
        final int expected = 25 * 1024 * 1024;
        final int[] beforeEof = {expected + 2}; // synthesize chunks without allocating the image
        InputStream finite = new InputStream() {
            @Override public int read() { throw new AssertionError(); }
            @Override public int read(byte[] b, int off, int len) {
                int n = Math.min(beforeEof[0], len);
                beforeEof[0] -= n;
                return n == 0 ? -1 : n;
            }
        };
        try (ImageSnapshot selected = new ImageSnapshot(dir())) {
            assertThrows(IOException.class, () -> selected.copy(finite, ImageSnapshot.MAX_BYTES));
            assertEquals(expected, selected.file.length());
            assertEquals(1, beforeEof[0]);
        }
        clean();
    }

    @Test public void shorterAndLongerReportedLengthsAreNotConsulted() throws Exception {
        for (final int claimed : new int[] {0, 2, Integer.MAX_VALUE}) {
            InputStream source = new ByteArrayInputStream(new byte[] {1, 2, 3, 4}) {
                @Override public int available() { return claimed; }
            };
            try (ImageSnapshot selected = new ImageSnapshot(dir())) {
                selected.copy(source, 4);
                assertArrayEquals(new byte[] {1, 2, 3, 4}, selected.bytes(4));
            }
        }
        clean();
    }

    @Test public void readFailureRemovesPartialFile() throws Exception {
        InputStream broken = new InputStream() {
            boolean started;
            @Override public int read() { throw new AssertionError(); }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (started) throw new IOException("fixture");
                started = true; b[off] = 1; return 1;
            }
        };
        try (ImageSnapshot selected = new ImageSnapshot(dir())) {
            assertThrows(IOException.class, () -> selected.copy(broken, 40));
        }
        clean();
    }

    @Test public void interruptDuringReadIsKeptAndRemovesPartialFile() throws Exception {
        InputStream source = new ByteArrayInputStream(new byte[] {1,2}) {
            @Override public int read(byte[] b, int off, int len) {
                Thread.currentThread().interrupt();
                return super.read(b, off, len);
            }
        };
        try (ImageSnapshot selected = new ImageSnapshot(dir())) {
            assertThrows(InterruptedIOException.class, () -> selected.copy(source, 10));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally { Thread.interrupted(); }
        clean();
    }

    @Test public void emptyMissingAndStalledSourcesFailClosed() throws Exception {
        try (ImageSnapshot selected = new ImageSnapshot(dir())) {
            assertThrows(IOException.class, () -> selected.copy(null, 10));
            assertThrows(IOException.class, () -> selected.copy(new ByteArrayInputStream(new byte[0]), 10));
            assertThrows(IOException.class, () -> selected.copy(new InputStream() {
                @Override public int read() { throw new AssertionError(); }
                @Override public int read(byte[] b, int off, int len) { return 0; }
            }, 10));
        }
        clean();
    }

    @Test public void finalPayloadLimitCheckedBeforeAllocation() throws Exception {
        try (ImageSnapshot selected = new ImageSnapshot(dir())) {
            selected.copy(new ByteArrayInputStream(new byte[] {1,2}), 2);
            assertThrows(IOException.class, () -> selected.bytes(1));
        }
        clean();
    }

    @Test public void sampledDecodeUsesCeilingAndCorrectAxis() throws Exception {
        assertEquals(1, ImageSnapshot.sampleSize(1024, 123, 1024));
        assertEquals(2, ImageSnapshot.sampleSize(1025, 123, 1024));
        assertEquals(4, ImageSnapshot.sampleSize(1, 2049, 1024));
        assertEquals(4, ImageSnapshot.sampleSize(8000, 6000, 2048));
    }

    @Test public void invalidHugePixelsAndMalformedHeadersNeverReachFullDecode() {
        assertThrows(IOException.class, () -> ImageSnapshot.sampleSize(-1, 1, 1024));
        assertThrows(IOException.class, () -> ImageSnapshot.sampleSize(1, 0, 1024));
        assertThrows(IOException.class, () -> ImageSnapshot.sampleSize(1, Integer.MAX_VALUE, 1024));
        assertThrows(IOException.class, () -> ImageSnapshot.sampleSize(40000, 40000, 1024));
    }
}
