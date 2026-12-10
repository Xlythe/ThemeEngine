package com.xlythe.engine.theme;

import android.graphics.Color;

import androidx.annotation.AnyThread;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

/**
 * Colours from a theme that may be malformed, or unreadable on its own backgrounds: one written
 * as text in a file another app ships, or one a theme pairs with a background.
 */
public final class ThemeColors {
    /** The contrast text needs against its background: WCAG's AA level for normal text. */
    public static final double TEXT_CONTRAST = 4.5;

    /** The contrast an icon or large text needs against its background: WCAG's AA level. */
    public static final double ICON_CONTRAST = 3;

    /** How many halvings the search for a readable lightness takes. */
    private static final int SEARCH_STEPS = 16;

    private ThemeColors() {}

    /**
     * Parses a colour as {@link Color#parseColor} does, {@code #RRGGBB}, {@code #AARRGGBB} or a
     * name such as {@code red}, without throwing.
     *
     * @return the colour, or the fallback if there is none or it isn't one
     */
    @AnyThread
    @ColorInt
    public static int parseColor(@Nullable String color, @ColorInt int fallback) {
        if (color == null || color.isEmpty()) {
            return fallback;
        }
        try {
            return Color.parseColor(color);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    /**
     * The colour, if it is readable on the background, or else the nearest that is: the same hue
     * and saturation, made only as much darker or lighter as it needs to be. If no lightness of
     * it is readable enough, it is whichever of black and white contrasts more.
     *
     * <p>The background is taken as opaque. A translucent colour is judged as drawn over the
     * background, and one that has to change comes back opaque.</p>
     *
     * @param background what the colour is drawn on
     * @param color the theme's colour for what is drawn
     * @param contrast the least contrast ratio it needs, such as {@link #TEXT_CONTRAST} or
     *     {@link #ICON_CONTRAST}
     */
    @AnyThread
    @ColorInt
    public static int readableOn(@ColorInt int background, @ColorInt int color, double contrast) {
        int opaqueBackground = ColorUtils.setAlphaComponent(background, 255);
        int drawn = ColorUtils.compositeColors(color, opaqueBackground);
        if (ColorUtils.calculateContrast(drawn, opaqueBackground) >= contrast) {
            return color;
        }
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(ColorUtils.setAlphaComponent(color, 255), hsl);
        Float darker = lightnessToward(hsl, 0f, opaqueBackground, contrast);
        Float lighter = lightnessToward(hsl, 1f, opaqueBackground, contrast);
        if (darker == null && lighter == null) {
            return ColorUtils.calculateContrast(Color.BLACK, opaqueBackground)
                    >= ColorUtils.calculateContrast(Color.WHITE, opaqueBackground)
                    ? Color.BLACK : Color.WHITE;
        }
        float lightness;
        if (darker == null) {
            lightness = lighter;
        } else if (lighter == null) {
            lightness = darker;
        } else {
            lightness = hsl[2] - darker <= lighter - hsl[2] ? darker : lighter;
        }
        return withLightness(hsl, lightness);
    }

    /**
     * The lightness nearest the colour's own, between it and the end given, at which the colour
     * meets the contrast, or null if even the end doesn't.
     */
    @Nullable
    private static Float lightnessToward(
            @NonNull float[] hsl, float end, @ColorInt int background, double contrast) {
        if (ColorUtils.calculateContrast(withLightness(hsl, end), background) < contrast) {
            return null;
        }
        // Toward the end, contrast falls until the colour passes the background's luminance, and
        // only grows after, so the readable lightnesses on this side run unbroken to the end.
        float near = hsl[2];
        float far = end;
        for (int i = 0; i < SEARCH_STEPS; i++) {
            float middle = (near + far) / 2;
            if (ColorUtils.calculateContrast(withLightness(hsl, middle), background) >= contrast) {
                far = middle;
            } else {
                near = middle;
            }
        }
        return far;
    }

    /** The opaque colour with the hue and saturation given and this lightness. */
    @ColorInt
    private static int withLightness(@NonNull float[] hsl, float lightness) {
        return ColorUtils.HSLToColor(new float[] {hsl[0], hsl[1], lightness});
    }
}
