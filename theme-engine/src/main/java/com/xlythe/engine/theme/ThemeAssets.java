package com.xlythe.engine.theme;

import static com.xlythe.engine.theme.Theme.TAG;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.Px;
import androidx.annotation.WorkerThread;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Reads files another app serves, such as the assets a theme provider app shares through its
 * {@link FileProvider}, within limits, and decodes images no larger than they are drawn. Reading
 * through a provider and decoding take tens of milliseconds, so they belong off the main thread:
 * {@link #loadBitmap} decodes on threads of its own, and {@link #read} runs on the caller's.
 */
public final class ThemeAssets {
    /** The most bytes an image may take, encoded. A larger one isn't read. */
    private static final int MAX_IMAGE_BYTES = 16 * 1024 * 1024;

    /** The most pixels an image is decoded to, about 64 MB at 4 bytes each. */
    private static final long MAX_PIXELS = 4096L * 4096L;

    /** The chunk type a compiled nine-patch PNG keeps its stretch and padding areas in. */
    private static final byte[] NINE_PATCH_CHUNK = {'n', 'p', 'T', 'c'};

    /** Runs {@link #loadBitmap}'s decodes, two at a time, on threads that end when idle. */
    private static final Executor sExecutor = createExecutor();

    /** Delivers {@link #loadBitmap}'s results on the main thread. */
    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());

    private ThemeAssets() {}

    /** Hears the result of {@link #loadBitmap}. */
    public interface Callback {
        /**
         * The image, decoded, or null if it couldn't be. Check that it is still wanted: a view
         * reused for another item, as in a list, may have asked again since.
         */
        @MainThread
        void onLoaded(@Nullable Bitmap bitmap);
    }

    /**
     * Reads the whole file at the uri, if it is no longer than the limit.
     *
     * @return the file's bytes, or null if it is missing, can't be read, this app may not read
     *     it, or it is longer than {@code maxBytes}
     */
    @WorkerThread
    @Nullable
    public static byte[] read(@NonNull Context context, @NonNull Uri uri, int maxBytes) {
        InputStream input = null;
        try {
            input = context.getContentResolver().openInputStream(uri);
            if (input == null) {
                return null;
            }
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = input.read(buffer)) != -1; ) {
                if (data.size() + read > maxBytes) {
                    Log.w(TAG, uri + " is longer than " + maxBytes + " bytes");
                    return null;
                }
                data.write(buffer, 0, read);
            }
            return data.toByteArray();
        } catch (IOException | RuntimeException e) {
            // A provider refuses with a SecurityException, and one that is gone with others.
            Log.w(TAG, "Unable to read " + uri, e);
            return null;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (IOException e) {
                    Log.w(TAG, "Unable to close " + uri, e);
                }
            }
        }
    }

    /**
     * Decodes the image at the uri on the caller's thread, sized and limited as
     * {@link #loadBitmap} describes.
     *
     * @return the image, or null if it can't be read, isn't an image this device decodes, or is
     *     over the limits
     */
    @WorkerThread
    @Nullable
    static Bitmap decodeBitmap(
            @NonNull Context context, @NonNull Uri uri, @Px int width, @Px int height) {
        byte[] data = read(context, uri, MAX_IMAGE_BYTES);
        if (data == null) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            Log.w(TAG, uri + " isn't an image");
            return null;
        }
        int sample = 1;
        if (!contains(data, NINE_PATCH_CHUNK)) {
            while (options.outWidth / (sample * 2) >= Math.max(1, width)
                    && options.outHeight / (sample * 2) >= Math.max(1, height)) {
                sample *= 2;
            }
        }
        long pixels = (long) (options.outWidth / sample) * (options.outHeight / sample);
        if (pixels > MAX_PIXELS) {
            Log.w(TAG, uri + " is too large to decode at " + width + "x" + height);
            return null;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        try {
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (OutOfMemoryError e) {
            // Within the limits above, this is a heap already close to full, not the image.
            Log.w(TAG, "Out of memory decoding " + uri, e);
            return null;
        }
    }

    /**
     * Decodes the image at the uri off the main thread, for drawing at the given size, and
     * delivers it on the main thread. One larger than that in both directions is halved while it
     * still covers it, so a picture drawn to fill a screen keeps enough pixels to crop, at a
     * quarter of the memory or less. A smaller one is decoded as it is. A compiled nine-patch is
     * always decoded at full size, so its stretch areas still fit.
     *
     * <p>Files over 16 MB aren't read, and an image that would still decode to more than 4096 ×
     * 4096 pixels isn't decoded: the callback hears null.</p>
     *
     * @param width the width it is drawn at, in pixels
     * @param height the height it is drawn at, in pixels
     */
    @MainThread
    public static void loadBitmap(@NonNull Context context, @NonNull final Uri uri,
            @Px final int width, @Px final int height, @NonNull final Callback callback) {
        // The application's context, so a decode in flight doesn't keep an Activity.
        final Context application = context.getApplicationContext();
        sExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = decodeBitmap(application, uri, width, height);
                sMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onLoaded(bitmap);
                    }
                });
            }
        });
    }

    /** Whether the bytes contain the sequence anywhere. */
    private static boolean contains(@NonNull byte[] data, @NonNull byte[] sequence) {
        outer:
        for (int i = 0; i + sequence.length <= data.length; i++) {
            for (int j = 0; j < sequence.length; j++) {
                if (data[i + j] != sequence[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    /** Two background threads, which end after a few idle seconds. */
    @NonNull
    private static Executor createExecutor() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 2, 5, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(), new ThreadFactory() {
                    @Override
                    public Thread newThread(@NonNull Runnable runnable) {
                        Thread thread = new Thread(runnable, "ThemeAssets");
                        thread.setDaemon(true);
                        return thread;
                    }
                });
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
