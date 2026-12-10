package com.xlythe.engine.theme;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import androidx.annotation.AnyThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.pm.PackageInfoCompat;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Which other apps this app trusts, such as a theme provider app it reads from, by how they are
 * signed rather than by name alone: any app can take a package name whose owner isn't installed.
 * An app is trusted when it is signed with this app's own certificate, or with one pinned for its
 * package with {@link #addSigningCertificate}, or, while this app is debuggable, with one pinned
 * with {@link #addDebugSigningCertificate}.
 */
public final class PackageTrust {
    /** Each pinned certificate, as the package name, a slash, and its SHA-256 in lower-case hex. */
    private static final Set<String> sPins = Collections.synchronizedSet(new HashSet<String>());

    /**
     * Each certificate pinned for debuggable builds only, as in {@link #sPins}. Kept apart so a
     * development key never counts in a release build, even when a release build pins it.
     */
    private static final Set<String> sDebugPins =
            Collections.synchronizedSet(new HashSet<String>());

    private PackageTrust() {}

    /**
     * Trusts the app with this package name, in this process, when it is signed with this
     * certificate. Pin each certificate a provider is released with, before the first check, for
     * example in {@code Application.onCreate()}.
     *
     * @param packageName the package the certificate is trusted for, and no other
     * @param sha256 the SHA-256 fingerprint of the signing certificate, as 64 hex digits, with or
     *     without a colon between each pair, as {@code apksigner} and {@code keytool} print it
     * @throws IllegalArgumentException if the package name is empty or the fingerprint isn't one
     */
    @AnyThread
    public static void addSigningCertificate(@NonNull String packageName, @NonNull String sha256) {
        sPins.add(pin(packageName, sha256));
    }

    /**
     * Trusts the app with this package name, in this process, when it is signed with this
     * certificate and this app is debuggable. Pin a provider's development certificate here, so
     * a debug build of this app reads a debug build of the provider and a release build never
     * does.
     *
     * @param packageName the package the certificate is trusted for, and no other
     * @param sha256 the SHA-256 fingerprint of the signing certificate, written as for
     *     {@link #addSigningCertificate}
     * @throws IllegalArgumentException if the package name is empty or the fingerprint isn't one
     */
    @AnyThread
    public static void addDebugSigningCertificate(
            @NonNull String packageName, @NonNull String sha256) {
        sDebugPins.add(pin(packageName, sha256));
    }

    /**
     * Whether the app with this package name is installed and trusted: signed with this app's own
     * certificates, or with one certificate pinned for it, counting a debug pin only while this
     * app is debuggable. An app signed with more than one certificate is trusted only when they
     * are this app's own. It asks the package manager each time, so an app replaced by another
     * of the same name and a different certificate is no longer trusted.
     *
     * <p>From Android 11, the package must be visible to this app, through a {@code <queries>}
     * element in its manifest, or it reads as not installed.</p>
     */
    @AnyThread
    public static boolean isTrusted(@NonNull Context context, @NonNull String packageName) {
        Set<Signature> own = signers(context, context.getPackageName());
        Set<Signature> theirs = signers(context, packageName);
        if (own == null || theirs == null) {
            return false;
        }
        if (own.equals(theirs)) {
            return true;
        }
        if (theirs.size() != 1) {
            return false;
        }
        String pin = packageName + "/" + sha256(theirs.iterator().next().toByteArray());
        return sPins.contains(pin) || (sDebugPins.contains(pin) && isDebuggable(context));
    }

    /** The package name and fingerprint as a pin is kept, once both are checked. */
    @NonNull
    private static String pin(@NonNull String packageName, @NonNull String sha256) {
        if (packageName.isEmpty()) {
            throw new IllegalArgumentException("A package name is required");
        }
        if (!sha256.matches("(?i)[0-9a-f]{64}|([0-9a-f]{2}:){31}[0-9a-f]{2}")) {
            throw new IllegalArgumentException("Expected a SHA-256 certificate fingerprint");
        }
        return packageName + "/" + sha256.replace(":", "").toLowerCase(Locale.ROOT);
    }

    /** Whether this app is built debuggable, as a debug build is and a release build isn't. */
    private static boolean isDebuggable(@NonNull Context context) {
        return (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    /** The certificates the package is signed with now, or null if it can't be read. */
    @Nullable
    private static Set<Signature> signers(@NonNull Context context, @NonNull String packageName) {
        PackageManager manager = context.getPackageManager();
        Signature[] signatures;
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = manager.getPackageInfo(
                        packageName, PackageManager.GET_SIGNING_CERTIFICATES);
                // After a key rotation, these are the current signers, not the lineage.
                signatures = info.signingInfo == null
                        ? null : info.signingInfo.getApkContentsSigners();
            } else {
                // Before Android 9 there is no rotation, and only PackageInfo.signatures.
                signatures = PackageInfoCompat.getSignatures(manager, packageName)
                        .toArray(new Signature[0]);
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            // A package removed or replaced while it's read is no more trusted than a missing one.
            return null;
        }
        if (signatures == null || signatures.length == 0
                || Arrays.asList(signatures).contains(null)) {
            return null;
        }
        return new HashSet<>(Arrays.asList(signatures));
    }

    /** The SHA-256 of the certificate, in lower-case hex. */
    @NonNull
    private static String sha256(@NonNull byte[] certificate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b & 0xff) >>> 4, 16));
                hex.append(Character.forDigit(b & 0xf, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // Every Android release provides SHA-256.
            throw new AssertionError(e);
        }
    }
}
