package com.RobinNotBad.BiliClient.api;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Base64;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import static org.junit.Assert.*;

/** No real selection, external server, or permissions are needed. Exercise the public upload entrypoints. */
public class PickedImageDeviceTest {
    private static final Uri DOCUMENT = Uri.parse("content://image.fixture/document/pick");
    private File fixture, cache;
    private int opens, grant;
    private boolean revoked;
    private Context testContext;

    @Before public void setup() throws Exception {
        Assume.assumeTrue(Build.VERSION.SDK_INT >= 29); // ContentResolver.wrap for isolated in-process provider
        Context real = InstrumentationRegistry.getInstrumentation().getTargetContext();
        cache = File.createTempFile("snapshot-test-", ".dir", real.getCacheDir());
        assertTrue(cache.delete() && cache.mkdir());
        fixture = File.createTempFile("fixture-", ".bin", real.getCacheDir());
        grant = PackageManager.PERMISSION_GRANTED;
        ContentProvider provider = new ContentProvider() {
            @Override public boolean onCreate() { return true; }
            // Deliberately false; decisions must be based on the one opened byte stream.
            @Override public String getType(Uri uri) { return "image/jpeg"; }
            @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
                throw new AssertionError("Do not trust metadata for size/type");
            }
            @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
            @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
            @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
            @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
                if (revoked) throw new SecurityException("fixture");
                assertEquals("r", mode);
                assertEquals("one provider open per selection", 1, ++opens);
                return ParcelFileDescriptor.open(fixture, ParcelFileDescriptor.MODE_READ_ONLY);
            }
        };
        ProviderInfo info = new ProviderInfo();
        info.authority = DOCUMENT.getAuthority() + ";media";
        info.applicationInfo = real.getApplicationInfo();
        provider.attachInfo(real, info);
        final ContentResolver local = ContentResolver.wrap(provider);
        testContext = new ContextWrapper(real) {
            @Override public ContentResolver getContentResolver() { return local; }
            @Override public File getCacheDir() { return cache; }
            @Override public int checkUriPermission(Uri u, int p, int id, int flags) { return grant; }
        };
    }

    @After public void cleanup() {
        if (fixture != null) assertTrue(fixture.delete());
        if (cache != null) {
            assertArrayEquals("snapshots must not survive preparation", new String[0], cache.list());
            assertTrue(cache.delete());
        }
    }

    private void png(int width, int height) throws Exception {
        Bitmap src = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (FileOutputStream out = new FileOutputStream(fixture)) {
            assertTrue(src.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally { src.recycle(); }
    }

    @Test public void mediaStoreShapeWithOrdinaryAccessPreservesTransparentPng() throws Exception {
        png(4, 3);
        grant = PackageManager.PERMISSION_DENIED; // built-in picker has no per-row grant
        byte[] expected = new byte[(int) fixture.length()];
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(fixture))) {
            in.readFully(expected);
        }
        ImageApi.PreparedImage image = ImageApi.prepareImage(testContext, Uri.parse("content://media/external/images/media/7"));
        assertEquals(1, opens);
        assertEquals("image/png", image.mimeType);
        assertArrayEquals(expected, image.data);
    }

    @Test public void actualMediaStoreOwnedRowNeedsNoPerUriGrant() throws Exception {
        png(4, 4);
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ContentResolver resolver = app.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "picked-image-test-" + System.nanoTime() + ".png");
        values.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 1);
        Uri item = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        assertNotNull(item);
        try {
            byte[] expected = new byte[(int) fixture.length()];
            try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(fixture));
                 java.io.OutputStream out = resolver.openOutputStream(item)) {
                in.readFully(expected);
                assertNotNull(out); out.write(expected);
            }
            assertArrayEquals(expected, ImageApi.prepareImage(app, item).data);
        } finally {
            assertEquals(1, resolver.delete(item, null, null));
        }
    }

    @Test public void grantedDocumentGifPreservedExactlyDespiteFalseProviderMime() throws Exception {
        // Two differently colored frames, durations and a loop extension must survive intact.
        byte[] gif = Base64.decode("R0lGODlhAgACAIEAAAAAAAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQABgAAACwAAAAAAgACAAAIBgABCAQQEAAh+QQBBgABACwAAAAAAgACAIH/AAAAAAAAAAAAAAAIBgABCAQQEAA7", Base64.DEFAULT);
        try (FileOutputStream out = new FileOutputStream(fixture)) { out.write(gif); }
        ImageApi.PreparedImage image = ImageApi.prepareImage(testContext, DOCUMENT);
        assertEquals(1, opens);
        assertEquals("image/gif", image.mimeType);
        assertArrayEquals(gif, image.data);
    }

    @Test public void avatarSamplesAndConvertsEvenWhenInputPngIsSmallOnDisk() throws Exception {
        png(2049, 32);
        ImageApi.PreparedImage image = ImageApi.prepareAvatar(testContext, DOCUMENT);
        assertEquals(1, opens);
        assertEquals("image/jpeg", image.mimeType);
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image.data, 0, image.data.length, bounds);
        assertEquals("image/jpeg", bounds.outMimeType);
        assertTrue(bounds.outWidth <= 1024 && bounds.outWidth >= 512 && bounds.outHeight > 0);
    }

    @Test public void ungrantedBadOrFileUrisNeverOpenAndRevokedMediaStoreReadFails() {
        grant = PackageManager.PERMISSION_DENIED;
        for (Uri denied : Arrays.asList(DOCUMENT, Uri.fromFile(fixture),
                Uri.parse("content://media/external/downloads/3"), Uri.parse("content://media/external/images/media/no-id"))) {
            assertThrows(IOException.class, () -> ImageApi.prepareAvatar(testContext, denied));
        }
        assertEquals(0, opens);
        revoked = true;
        assertThrows(IOException.class, () -> ImageApi.prepareImage(testContext, Uri.parse("content://media/external/images/media/8")));
    }

    @Test public void interruptedPreparationDoesNotOpenProvider() {
        Thread.currentThread().interrupt();
        try {
            assertThrows(java.io.InterruptedIOException.class, () -> ImageApi.prepareImage(testContext, DOCUMENT));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, opens);
        } finally { Thread.interrupted(); }
    }

    @Test public void undecodableSelectionCleansSnapshot() throws Exception {
        try (FileOutputStream out = new FileOutputStream(fixture)) { out.write(new byte[] {1, 2, 3}); }
        assertThrows(IOException.class, () -> ImageApi.prepareAvatar(testContext, DOCUMENT));
    }
}
