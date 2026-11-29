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
 * Modified by HEBI Robotics, 2026: renderAsShape() copied into a substitution that caches a shape under a uniform scale
 * too.
 */
package us.hebi.graalvm.jfx.bugfixes;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.Shape;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.logging.PulseLogger;
import com.sun.prism.Graphics;
import com.sun.prism.PrinterGraphics;
import com.sun.prism.RTTexture;
import javafx.geometry.Insets;
import javafx.scene.layout.Background;
import javafx.scene.layout.Border;
import javafx.scene.layout.BorderStroke;

import java.util.List;

import static com.sun.javafx.logging.PulseLogger.PULSE_LOGGING_ENABLED;

/**
 * A region with an -fx-shape (a check box's tick, a radio's dot, a spinner's or combo box's arrow) keeps its fill in
 * NGRegion's shared image cache only while the graphics transform is a translation: NGRegion.renderAsShape()
 * (javafx.graphics com/sun/javafx/sg/prism/NGRegion.java:617 in jfx 27) skips the cache for any scale so that a scaled
 * region would not look stretched (JDK-8125450). The render scale of a phone's window (3x on the iPhone 14 Pro) is
 * such a scale, so every shaped region is filled by Marlin plus a mask upload on every frame it is drawn, also while
 * a scroll pane's viewport cache is rebuilt during a fling; JVM runs at scale 1 never show it.
 * <p>
 * The fix caches under a uniform scale without rotation as well, at the scale's resolution, so the cached image maps
 * 1:1 to device pixels. Scales off a 1/8 step (a scale transition) keep the direct fill, so an animation does not
 * churn the cache. Everything else is unchanged. This only fixes native images, JVM runs keep the bug.
 * TODO: delete once fixed upstream or in the jfx fork
 *
 * @author Florian Enner
 * @since 24 Oct 2026
 */
final class RegionShapeScale {

    @TargetClass(className = "com.sun.javafx.sg.prism.NGRegion")
    static final class Target_NGRegion {

        @Alias
        private static Rectangle TEMP_RECT;

        @Alias
        private Background background;

        @Alias
        private Border border;

        @Alias
        private Shape shape;

        @Alias
        private int cacheMode;

        @Alias
        private native Shape resizeShape(float topOffset, float rightOffset, float bottomOffset, float leftOffset);

        @Alias
        private native Target_RegionImageCache getImageCache(Graphics g);

        @Alias
        private native void renderBackgroundShape(Graphics g);

        @Alias
        private native void setBorderStyle(Graphics g, BorderStroke sb, double length, boolean forceCentered);

        @Substitute
        private void renderAsShape(Graphics g) {
            if (!background.isEmpty()) {
                final Insets outsets = background.getOutsets();
                final Shape outsetShape = resizeShape((float) -outsets.getTop(), (float) -outsets.getRight(),
                        (float) -outsets.getBottom(), (float) -outsets.getLeft());
                final RectBounds outsetShapeBounds = outsetShape.getBounds();
                final float scale = cacheScale(g.getTransformNoClone());
                final int textureWidth = Math.round(outsetShapeBounds.getWidth() * scale),
                        textureHeight = Math.round(outsetShapeBounds.getHeight() * scale);

                final int padding = 1;
                RTTexture cached = null;
                Rectangle rect = null;
                if (cacheMode != 0 && scale > 0 && !(g instanceof PrinterGraphics)) {
                    final Target_RegionImageCache imageCache = getImageCache(g);
                    if (imageCache.isImageCachable(textureWidth, textureHeight)) {
                        final Integer key = cacheKey(textureWidth, textureHeight, background, shape, scale);
                        rect = TEMP_RECT;
                        rect.setBounds(0, 0, textureWidth + padding, textureHeight + padding);
                        boolean render = imageCache.getImageLocation(key, rect, background, shape, g);
                        if (!rect.isEmpty()) {
                            cached = imageCache.getBackingStore();
                        }
                        if (cached != null && render) {
                            Graphics cachedGraphics = cached.createGraphics();
                            cachedGraphics.translate(rect.x - outsetShapeBounds.getMinX() * scale,
                                    rect.y - outsetShapeBounds.getMinY() * scale);
                            cachedGraphics.scale(scale, scale);
                            renderBackgroundShape(cachedGraphics);
                            if (PULSE_LOGGING_ENABLED) {
                                PulseLogger.incrementCounter("Rendering region shape image to cache");
                            }
                        }
                    }
                }

                if (cached != null) {
                    final float srcX1 = rect.x;
                    final float srcY1 = rect.y;
                    g.drawTexture(cached, outsetShapeBounds.getMinX(), outsetShapeBounds.getMinY(),
                            outsetShapeBounds.getMaxX(), outsetShapeBounds.getMaxY(),
                            srcX1, srcY1, srcX1 + textureWidth, srcY1 + textureHeight);
                    if (PULSE_LOGGING_ENABLED) {
                        PulseLogger.incrementCounter("Cached region shape image used");
                    }
                } else {
                    renderBackgroundShape(g);
                }
            }

            if (!border.isEmpty()) {
                final List<BorderStroke> strokes = border.getStrokes();
                for (int i = 0, max = strokes.size(); i < max; i++) {
                    final BorderStroke stroke = strokes.get(i);
                    setBorderStyle(g, stroke, -1, false);
                    final Insets insets = stroke.getInsets();
                    g.draw(resizeShape((float) insets.getTop(), (float) insets.getRight(),
                            (float) insets.getBottom(), (float) insets.getLeft()));
                }
            }
        }

    }

    @TargetClass(className = "com.sun.javafx.sg.prism.RegionImageCache")
    static final class Target_RegionImageCache {

        @Alias
        native boolean isImageCachable(int w, int h);

        @Alias
        native RTTexture getBackingStore();

        @Alias
        native boolean getImageLocation(Integer key, Rectangle rect, Background background, Shape shape, Graphics g);

    }

    // 1 for a translation, the scale for a uniform one in 1/8 steps without rotation, else 0 for no cache
    static float cacheScale(BaseTransform tx) {
        if (tx.isTranslateOrIdentity()) {
            return 1;
        }
        double scale = tx.getMxx();
        if (!tx.is2D() || tx.getMxy() != 0 || tx.getMyx() != 0 || tx.getMyy() != scale || scale <= 0
                || Math.rint(scale * 8) != scale * 8) {
            return 0;
        }
        return (float) scale;
    }

    // NGRegion.getCacheKey() (:476) plus the scale, not memoized since its cacheKey keeps the first scale's key. The scale
    // goes in last, so entries that differ only in scale, which CachedImage.equals() cannot tell apart, never share a key
    static Integer cacheKey(int w, int h, Background background, Shape shape, float scale) {
        int key = 31 * w;
        key = key * 37 + h;
        key = key * 47 + background.hashCode();
        if (shape != null) {
            key = key * 73 + shape.hashCode();
        }
        return key * 97 + Float.floatToIntBits(scale);
    }

    private RegionShapeScale() {
    }

}
