package com.xlythe.engine.theme;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Looper;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ThemeAssetsTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void aFileWithinTheLimitIsRead() throws IOException {
        byte[] data = {1, 2, 3, 4, 5};
        assertArrayEquals(data, ThemeAssets.read(context, file("small.bin", data), 5));
    }

    @Test
    public void aFileOverTheLimitOrMissingIsNotRead() throws IOException {
        assertNull(ThemeAssets.read(context, file("long.bin", new byte[6]), 5));
        assertNull(ThemeAssets.read(context,
                Uri.fromFile(new File(folder.getRoot(), "missing.bin")), 5));
    }

    @Test
    public void aLargeImageIsHalvedWhileItStillCoversTheSizeItIsDrawnAt() throws IOException {
        Uri uri = file("wallpaper.png", png(2000, 1000));
        Bitmap fitted = ThemeAssets.decodeBitmap(context, uri, 500, 250);
        assertNotNull(fitted);
        assertEquals(500, fitted.getWidth());
        assertEquals(250, fitted.getHeight());

        Bitmap square = ThemeAssets.decodeBitmap(context, uri, 400, 400);
        assertNotNull(square);
        assertEquals(1000, square.getWidth());
        assertEquals(500, square.getHeight());
    }

    @Test
    public void aSmallImageIsDecodedAsItIs() throws IOException {
        Bitmap bitmap = ThemeAssets.decodeBitmap(context, file("icon.png", png(100, 50)), 500, 250);
        assertNotNull(bitmap);
        assertEquals(100, bitmap.getWidth());
        assertEquals(50, bitmap.getHeight());
        assertEquals(Color.RED, bitmap.getPixel(10, 10));
    }

    @Test
    public void aNinePatchIsNeverDownsampled() throws IOException {
        Bitmap bitmap = ThemeAssets.decodeBitmap(
                context, file("bubble.9.png", withNinePatchChunk(png(400, 200))), 100, 50);
        assertNotNull(bitmap);
        assertEquals(400, bitmap.getWidth());
        assertEquals(200, bitmap.getHeight());
    }

    @Test
    public void whatIsNotAnImageOrIsTooLongIsNotDecoded() throws IOException {
        assertNull(ThemeAssets.decodeBitmap(context, file("catalog.json", "[]".getBytes()), 10, 10));
        assertNull(ThemeAssets.decodeBitmap(
                context, file("huge.png", new byte[16 * 1024 * 1024 + 1]), 10, 10));
    }

    @Test
    public void aLoadIsDecodedOffTheMainThreadAndDeliveredOnIt() throws Exception {
        Uri uri = file("cover.png", png(800, 800));
        AtomicReference<Bitmap> result = new AtomicReference<>();
        AtomicBoolean onMain = new AtomicBoolean();
        ThemeAssets.loadBitmap(context, uri, 200, 200, bitmap -> {
            onMain.set(Looper.myLooper() == Looper.getMainLooper());
            result.set(bitmap);
        });
        for (int i = 0; i < 500 && result.get() == null; i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull(result.get());
        assertTrue(onMain.get());
        assertEquals(200, result.get().getWidth());
    }

    @Test
    public void aLoadThatFailsDeliversNull() throws Exception {
        AtomicReference<Object> result = new AtomicReference<>();
        Object pending = new Object();
        result.set(pending);
        ThemeAssets.loadBitmap(context, Uri.fromFile(new File(folder.getRoot(), "gone.png")),
                10, 10, result::set);
        for (int i = 0; i < 500 && result.get() == pending; i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertNull(result.get());
    }

    private Uri file(String name, byte[] data) throws IOException {
        File file = new File(folder.getRoot(), name);
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(data);
        }
        return Uri.fromFile(file);
    }

    private static byte[] png(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        return output.toByteArray();
    }

    /** The PNG with a short npTc chunk after its header, as a compiled nine-patch carries. */
    private static byte[] withNinePatchChunk(byte[] png) {
        byte[] type = {'n', 'p', 'T', 'c'};
        byte[] data = {0, 0, 0, 0};
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(data);
        ByteBuffer chunk = ByteBuffer.allocate(12 + data.length);
        chunk.putInt(data.length).put(type).put(data).putInt((int) crc.getValue());
        // The 8-byte signature, then IHDR: length, type, 13 bytes and a CRC.
        int afterHeader = 8 + 4 + 4 + 13 + 4;
        ByteBuffer result = ByteBuffer.allocate(png.length + chunk.capacity());
        result.put(png, 0, afterHeader).put(chunk.array()).put(png, afterHeader,
                png.length - afterHeader);
        return result.array();
    }
}
