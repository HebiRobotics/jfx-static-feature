/*
 * Copyright (c) 2011, 2024, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 *
 * Modified by HEBI Robotics, 2026: renderBackgroundRectanglesDirectly() copied into a substitution that draws fills
 * with radii paired per edge as bands.
 */
package us.hebi.graalvm.jfx.bugfixes;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.PlatformUtil;
import com.sun.javafx.application.PlatformImpl;
import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.logging.PulseLogger;
import com.sun.javafx.sg.prism.NGNode;
import com.sun.prism.Graphics;
import com.sun.prism.paint.Color;
import com.sun.prism.paint.Paint;
import javafx.geometry.Insets;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.CornerRadii;

import java.util.List;

import static com.sun.javafx.logging.PulseLogger.PULSE_LOGGING_ENABLED;

/**
 * A background fill whose corners are not all equal is rasterized as a path on every frame. The fill loop in
 * NGRegion.renderBackgroundRectanglesDirectly() (javafx.graphics com/sun/javafx/sg/prism/NGRegion.java:1082 in
 * jfx 27) has fast paths only for uniform radii and otherwise fills createPath() (:1135), which on ES2 means Marlin
 * on the CPU plus a mask texture upload of the fill's size (JDK-8090743, open). The first and last rows of a list
 * group (26 26 0 0 / 0 0 26 26 on iOS, 16 16 4 4 / 4 4 16 16 on Android) took that path and halved the frame
 * rate of the sampler's overview on the iPhone.
 * <p>
 * The fix draws opaque color fills with circular radii that pair up per edge as overlapping bands. Both top corners R
 * and both bottom corners r (Android's M3 segmented rows) become a top round rect of height 2R, a bottom round rect
 * of height 2r and a plain rect in between that covers their inner rounded corners. Both left corners L and both
 * right corners r (M3 slider tracks) become the same bands from left to right. Where a band would reach past the other
 * one's corners (a slider track shorter than 2L + r near the slider's end) and both radii are above 0, each band is
 * clipped to its side of the seam where the corners meet, at the nearest device pixel edge. It also skips
 * fully transparent color fills, the TODO at :1097. Everything else keeps the path. This only fixes native images, JVM runs keep the bug.
 * TODO: delete once fixed upstream or in the jfx fork
 *
 * @author Florian Enner
 * @since 24 Oct 2026
 */
final class RegionEdgeRadii {

    @TargetClass(className = "com.sun.javafx.sg.prism.NGRegion")
    static final class Target_NGRegion {

        @Alias
        private Background background;

        @Alias
        static native Paint getPlatformPaint(javafx.scene.paint.Paint paint);

        @Alias
        private native CornerRadii getNormalizedFillRadii(int index);

        @Alias
        private native Path2D createPath(float width, float height, float t, float l, float bo, float ro,
                CornerRadii radii);

        @Substitute
        private void renderBackgroundRectanglesDirectly(Graphics g, float width, float height) {
            final List<BackgroundFill> fills = background.getFills();
            for (int i = 0, max = fills.size(); i < max; i++) {
                final BackgroundFill fill = fills.get(i);
                final Insets insets = fill.getInsets();
                final float t = (float) insets.getTop(),
                        l = (float) insets.getLeft(),
                        b = (float) insets.getBottom(),
                        r = (float) insets.getRight();
                float w = width - l - r;
                float h = height - t - b;
                if (w > 0 && h > 0) {
                    final Paint paint = getPlatformPaint(fill.getFill());
                    if (isTransparent(paint)) {
                        continue;
                    }
                    g.setPaint(paint);
                    final CornerRadii radii = getNormalizedFillRadii(i);
                    if (radii.isUniform() &&
                            !(!PlatformImpl.isCaspian() && !(EMBEDDED || PlatformUtil.isIOS()) && radii.getTopLeftHorizontalRadius() > 0 && radii.getTopLeftHorizontalRadius() <= 4)) {
                        float tlhr = (float) radii.getTopLeftHorizontalRadius();
                        float tlvr = (float) radii.getTopLeftVerticalRadius();
                        if (tlhr == 0 && tlvr == 0) {
                            g.fillRect(l, t, w, h);
                        } else {
                            float arcWidth = tlhr + tlhr;
                            float arcHeight = tlvr + tlvr;
                            if (arcWidth > w) arcWidth = w;
                            if (arcHeight > h) arcHeight = h;
                            g.fillRoundRect(l, t, w, h, arcWidth, arcHeight);
                        }
                    } else if (!fillEdgeRadii(g, paint, l, t, w, h, radii)) {
                        if (PULSE_LOGGING_ENABLED) {
                            PulseLogger.incrementCounter("NGRegion renderBackgrounds slow path");
                            PulseLogger.addMessage("Slow background path for " + ((NGNode) (Object) this).getName());
                        }
                        g.fill(createPath(width, height, t, l, b, r, radii));
                    }
                }
            }
        }

    }

    static boolean isTransparent(Paint paint) {
        return paint.getType() == Paint.Type.COLOR && ((Color) paint).getAlpha() == 0;
    }

    // The bands overlap, so only opaque colors: translucent fills would double up, gradients would map per band
    static boolean fillEdgeRadii(Graphics g, Paint paint, float x, float y, float w, float h, CornerRadii radii) {
        if (paint.getType() != Paint.Type.COLOR || !paint.isOpaque()) {
            return false;
        }
        return fillTopBottomRadii(g, x, y, w, h, radii) || fillLeftRightRadii(g, x, y, w, h, radii);
    }

    static boolean fillTopBottomRadii(Graphics g, float x, float y, float w, float h, CornerRadii radii) {
        final double top = radii.getTopLeftHorizontalRadius();
        final double bottom = radii.getBottomLeftHorizontalRadius();
        final boolean narrow = 2 * top + bottom > h || top + 2 * bottom > h;
        if (!hasCircularCorners(radii, top, top, bottom, bottom) || 2 * Math.max(top, bottom) > w || top + bottom > h
                || narrow && (Math.min(top, bottom) == 0 || !isAxisAligned(g.getTransformNoClone()))) {
            return false;
        }
        final float t = (float) top, b = (float) bottom;
        if (t > 0) {
            fillBand(g, narrow, x, y, w, 2 * t, x - w, y - h, x + 2 * w, y + h - b);
        }
        if (b > 0) {
            fillBand(g, narrow, x, y + h - 2 * b, w, 2 * b, x - w, y + t, x + 2 * w, y + 2 * h);
        }
        g.fillRect(x, y + t, w, h - t - b);
        return true;
    }

    static boolean fillLeftRightRadii(Graphics g, float x, float y, float w, float h, CornerRadii radii) {
        final double left = radii.getTopLeftHorizontalRadius();
        final double right = radii.getTopRightHorizontalRadius();
        final boolean narrow = 2 * left + right > w || left + 2 * right > w;
        if (!hasCircularCorners(radii, left, right, right, left) || 2 * Math.max(left, right) > h || left + right > w
                || narrow && (Math.min(left, right) == 0 || !isAxisAligned(g.getTransformNoClone()))) {
            return false;
        }
        final float l = (float) left, r = (float) right;
        if (l > 0) {
            fillBand(g, narrow, x, y, 2 * l, h, x - w, y - h, x + w - r, y + 2 * h);
        }
        if (r > 0) {
            fillBand(g, narrow, x + w - 2 * r, y, 2 * r, h, x + l, y - h, x + 2 * w, y + 2 * h);
        }
        g.fillRect(x + l, y, w - l - r, h);
        return true;
    }

    // a band rounded along its short side, clipped to the logical box x0 y0 x1 y1 if asked
    static void fillBand(Graphics g, boolean clipped, float x, float y, float w, float h, float x0, float y0, float x1,
            float y1) {
        final float arc = Math.min(w, h);
        if (!clipped) {
            g.fillRoundRect(x, y, w, h, arc, arc);
            return;
        }
        final Rectangle saved = g.getClipRectNoClone();
        final Rectangle clip = deviceClip(g.getTransformNoClone(), saved, x0, y0, x1, y1);
        if (!clip.isEmpty()) {
            g.setClipRect(clip);
            g.fillRoundRect(x, y, w, h, arc, arc);
            g.setClipRect(saved);
        }
    }

    static boolean isAxisAligned(BaseTransform tx) {
        return tx.is2D() && tx.getMxy() == 0 && tx.getMyx() == 0;
    }

    // the logical box in device pixels, its edges at the nearest pixel edge, within the current clip
    static Rectangle deviceClip(BaseTransform tx, Rectangle current, float x0, float y0, float x1, float y1) {
        final double ax = tx.getMxx() * x0 + tx.getMxt(), bx = tx.getMxx() * x1 + tx.getMxt();
        final double ay = tx.getMyy() * y0 + tx.getMyt(), by = tx.getMyy() * y1 + tx.getMyt();
        final int left = (int) Math.round(Math.min(ax, bx)), top = (int) Math.round(Math.min(ay, by));
        final Rectangle clip = new Rectangle(left, top,
                (int) Math.round(Math.max(ax, bx)) - left, (int) Math.round(Math.max(ay, by)) - top);
        if (current != null) {
            clip.intersectWith(current);
        }
        return clip;
    }

    static boolean hasCircularCorners(CornerRadii radii, double topLeft, double topRight, double bottomRight,
            double bottomLeft) {
        return radii.getTopLeftHorizontalRadius() == topLeft && radii.getTopLeftVerticalRadius() == topLeft
                && radii.getTopRightHorizontalRadius() == topRight && radii.getTopRightVerticalRadius() == topRight
                && radii.getBottomRightHorizontalRadius() == bottomRight
                && radii.getBottomRightVerticalRadius() == bottomRight
                && radii.getBottomLeftHorizontalRadius() == bottomLeft
                && radii.getBottomLeftVerticalRadius() == bottomLeft;
    }

    // PlatformUtil.isEmbedded() in jfx 27, GlassPlatform.isEmbedded() since 8365309 (jfx 28), both read this property
    static final boolean EMBEDDED = Boolean.getBoolean("com.sun.javafx.isEmbedded");

    private RegionEdgeRadii() {
    }

}
