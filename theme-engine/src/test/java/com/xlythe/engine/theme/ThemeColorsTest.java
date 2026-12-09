package com.xlythe.engine.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Color;

import androidx.core.graphics.ColorUtils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ThemeColorsTest {
    private static final int FALLBACK = 0xff202020;

    @Test
    public void wellFormedColoursParse() {
        assertEquals(0xffff0000, ThemeColors.parseColor("#ff0000", FALLBACK));
        assertEquals(0x80ff0000, ThemeColors.parseColor("#80ff0000", FALLBACK));
        assertEquals(Color.RED, ThemeColors.parseColor("red", FALLBACK));
    }

    @Test
    public void malformedColoursFallBack() {
        assertEquals(FALLBACK, ThemeColors.parseColor(null, FALLBACK));
        assertEquals(FALLBACK, ThemeColors.parseColor("", FALLBACK));
        assertEquals(FALLBACK, ThemeColors.parseColor("#12", FALLBACK));
        assertEquals(FALLBACK, ThemeColors.parseColor("ff0000", FALLBACK));
        assertEquals(FALLBACK, ThemeColors.parseColor("#gg0000", FALLBACK));
        assertEquals(FALLBACK, ThemeColors.parseColor("reddish", FALLBACK));
    }

    @Test
    public void aReadableColourIsKept() {
        assertEquals(Color.BLACK, ThemeColors.readableOn(Color.WHITE, Color.BLACK,
                ThemeColors.TEXT_CONTRAST));
        int navy = 0xff1a237e;
        assertEquals(navy, ThemeColors.readableOn(Color.WHITE, navy, ThemeColors.TEXT_CONTRAST));
    }

    @Test
    public void anUnreadableColourKeepsItsHueAndChangesOnlyAsMuchAsItNeeds() {
        int paleYellow = 0xfffff59d;
        int readable = ThemeColors.readableOn(Color.WHITE, paleYellow, ThemeColors.TEXT_CONTRAST);
        double contrast = ColorUtils.calculateContrast(readable, Color.WHITE);
        assertTrue("contrast " + contrast, contrast >= ThemeColors.TEXT_CONTRAST);
        assertTrue("contrast " + contrast, contrast < ThemeColors.TEXT_CONTRAST + 0.1);
        float[] before = new float[3];
        float[] after = new float[3];
        ColorUtils.colorToHSL(paleYellow, before);
        ColorUtils.colorToHSL(readable, after);
        assertEquals(before[0], after[0], 2f);
        assertTrue(after[2] < before[2]);
    }

    @Test
    public void aColourOnADarkBackgroundLightens() {
        int brown = 0xff4e342e;
        int nearBlack = 0xff121212;
        int readable = ThemeColors.readableOn(nearBlack, brown, ThemeColors.TEXT_CONTRAST);
        assertTrue(ColorUtils.calculateContrast(readable, nearBlack) >= ThemeColors.TEXT_CONTRAST);
        float[] before = new float[3];
        float[] after = new float[3];
        ColorUtils.colorToHSL(brown, before);
        ColorUtils.colorToHSL(readable, after);
        assertTrue(after[2] > before[2]);
    }

    @Test
    public void aContrastNoLightnessReachesFallsBackToBlackOrWhite() {
        int grey = 0xff777777;
        assertEquals(Color.BLACK, ThemeColors.readableOn(Color.WHITE, grey, 21));
        assertEquals(Color.WHITE, ThemeColors.readableOn(Color.BLACK, grey, 21));
        int midGrey = 0xff808080;
        int best = ThemeColors.readableOn(midGrey, midGrey, 7);
        assertTrue(best == Color.BLACK || best == Color.WHITE);
    }

    @Test
    public void theBackgroundIsTakenAsOpaqueAndATranslucentColourAsDrawnOnIt() {
        // White at 10% on white is unreadable, though white on black would be.
        int faint = 0x1affffff;
        int readable = ThemeColors.readableOn(0x00ffffff, faint, ThemeColors.ICON_CONTRAST);
        assertEquals(0xff, Color.alpha(readable));
        assertTrue(ColorUtils.calculateContrast(readable, Color.WHITE) >= ThemeColors.ICON_CONTRAST);
    }
}
