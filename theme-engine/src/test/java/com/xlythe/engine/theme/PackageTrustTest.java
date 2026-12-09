package com.xlythe.engine.theme;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.security.MessageDigest;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PackageTrustTest {
    private static final Signature OWN = new Signature(new byte[] {1, 2, 3, 4});
    private static final Signature PROVIDER = new Signature(new byte[] {5, 6, 7, 8});
    private static final Signature STRANGER = new Signature(new byte[] {9, 10, 11, 12});

    private final Context context = RuntimeEnvironment.getApplication();

    @Before
    public void signThisApp() {
        PackageInfo own = shadowOf(context.getPackageManager())
                .getInternalMutablePackageInfo(context.getPackageName());
        own.signingInfo = signingInfo(OWN);
        own.signatures = new Signature[] {OWN};
    }

    @Test
    public void anAppSignedLikeThisOneIsTrusted() {
        install("theme.same", OWN);
        assertTrue(PackageTrust.isTrusted(context, "theme.same"));
    }

    @Test
    public void anAppSignedWithItsPinnedCertificateIsTrusted() {
        install("theme.pinned", PROVIDER);
        assertFalse(PackageTrust.isTrusted(context, "theme.pinned"));
        PackageTrust.addSigningCertificate("theme.pinned", colons(sha256(PROVIDER)));
        assertTrue(PackageTrust.isTrusted(context, "theme.pinned"));
    }

    @Test
    public void aPinHoldsOnlyForItsOwnPackage() {
        PackageTrust.addSigningCertificate("theme.real", sha256(PROVIDER).toUpperCase());
        install("theme.other", PROVIDER);
        assertFalse(PackageTrust.isTrusted(context, "theme.other"));
    }

    @Test
    public void anAppTakingATrustedNameIsNotTrusted() {
        PackageTrust.addSigningCertificate("theme.squatted", sha256(PROVIDER));
        install("theme.squatted", STRANGER);
        assertFalse(PackageTrust.isTrusted(context, "theme.squatted"));
    }

    @Test
    public void aMissingAppIsNotTrusted() {
        PackageTrust.addSigningCertificate("theme.missing", sha256(PROVIDER));
        assertFalse(PackageTrust.isTrusted(context, "theme.missing"));
    }

    @Test
    public void anAppWithSeveralSignersIsTrustedOnlyWhenTheyAreThisAppsOwn() {
        PackageTrust.addSigningCertificate("theme.several", sha256(PROVIDER));
        install("theme.several", PROVIDER, STRANGER);
        assertFalse(PackageTrust.isTrusted(context, "theme.several"));
    }

    @Test
    public void anUnsignedAppIsNotTrusted() {
        install("theme.unsigned");
        assertFalse(PackageTrust.isTrusted(context, "theme.unsigned"));
    }

    @Test
    public void malformedPinsAreRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> PackageTrust.addSigningCertificate("theme.bad", "ab:cd"));
        assertThrows(IllegalArgumentException.class,
                () -> PackageTrust.addSigningCertificate("theme.bad", sha256(PROVIDER) + "0"));
        assertThrows(IllegalArgumentException.class,
                () -> PackageTrust.addSigningCertificate("", sha256(PROVIDER)));
    }

    private void install(String packageName, Signature... signers) {
        PackageInfo info = new PackageInfo();
        info.packageName = packageName;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = packageName;
        if (signers.length > 0) {
            info.signingInfo = signingInfo(signers);
            info.signatures = signers;
        }
        PackageManager manager = context.getPackageManager();
        shadowOf(manager).installPackage(info);
    }

    private static SigningInfo signingInfo(Signature... signers) {
        SigningInfo info = new SigningInfo();
        shadowOf(info).setSignatures(signers);
        return info;
    }

    private static String sha256(Signature signature) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String colons(String hex) {
        StringBuilder pairs = new StringBuilder();
        for (int i = 0; i < hex.length(); i += 2) {
            if (i > 0) {
                pairs.append(':');
            }
            pairs.append(hex, i, i + 2);
        }
        return pairs.toString().toUpperCase();
    }
}
