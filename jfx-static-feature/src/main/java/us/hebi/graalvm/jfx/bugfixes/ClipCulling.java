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
 * Modified by HEBI Robotics, 2026: render() copied into a substitution that skips a node outside the clip.
 */
package us.hebi.graalvm.jfx.bugfixes;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.geom.BaseBounds;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.logging.PulseLogger;
import com.sun.javafx.sg.prism.NGNode;
import com.sun.javafx.sg.prism.NGPerspectiveCamera;
import com.sun.prism.Graphics;
import com.sun.prism.impl.BaseGraphics;
import us.hebi.graalvm.jfx.diagnostics.RenderHooks;

import static com.sun.javafx.logging.PulseLogger.PULSE_LOGGING_ENABLED;

/**
 * A fully dirty frame draws every node, also those far outside the clip. Prism culls a child only by the pre-cull
 * bits of the dirty regions (javafx.graphics com/sun/javafx/sg/prism/NGNode.java:1380-1410 in jfx 27), and only
 * under a parent that a dirty region cuts: NGNode.doRender() (:1983-2003) turns culling off below a parent that a
 * region contains, and ViewPainter.paintImpl() (com/sun/javafx/tk/quantum/ViewPainter.java:258-263, :326-329) has
 * no regions at all for a full repaint. NGNode.render() (:1944) then draws each node. A scrolling full-screen
 * viewport on iOS thus drew all rows of the page on every frame, 3.7 ms of paint for 600 rows on the iPhone, 1.2 ms
 * with the fix.
 * <p>
 * The fix skips a node whose complete bounds in device space miss the graphics' clip rect. It keeps upstream's
 * drawing where the test could be wrong: no clip, empty or 3D bounds, a transform that is not 2D, a perspective
 * camera (whose projection the transform leaves out, see ViewPainter.adjustPerspective()) and graphics other than
 * the shader pipelines. Cache builds skip the test, CacheFilterCulling already culls their children against the
 * cache image. This only fixes native images, JVM runs keep the bug. RenderHooks gets its node stack here,
 * since native-image allows one substitution of render(), so it needs its own once this bugfix is deleted.
 * TODO: delete once fixed upstream
 *
 * @author Florian Enner
 * @since 15 Nov 2026
 */
final class ClipCulling {

    // render thread only
    private static final RectBounds TEMP_BOUNDS = new RectBounds();
    static boolean cacheBuild;

    @TargetClass(className = "com.sun.javafx.sg.prism.NGNode")
    static final class Target_NGNode {

        @Alias
        private boolean visible;

        @Alias
        private float opacity;

        @Alias
        protected native void doRender(Graphics g);

        @Substitute
        public void render(Graphics g) {
            if (PULSE_LOGGING_ENABLED) {
                PulseLogger.incrementCounter("Nodes visited during render");
            }

            // If it isn't visible, then punt
            if (!visible || opacity == 0f) return;

            if (outsideClip((NGNode) (Object) this, g)) {
                return;
            }

            // We know that we are going to render this node, so we call the
            // doRender method, which subclasses implement to do the actual
            // rendering work.
            if (RenderHooks.isEnabled()) {
                RenderHooks.enter((NGNode) (Object) this);
                try {
                    doRender(g);
                } finally {
                    RenderHooks.exit();
                }
            } else {
                doRender(g);
            }
        }

    }

    static boolean outsideClip(NGNode node, Graphics g) {
        Rectangle clip = g.getClipRectNoClone();
        if (clip == null || cacheBuild || !(g instanceof BaseGraphics graphics)
                || graphics.getCameraNoClone() instanceof NGPerspectiveCamera) {
            return false;
        }
        BaseTransform tx = g.getTransformNoClone();
        return tx.is2D() && misses(node.getCompleteBounds(TEMP_BOUNDS, tx), clip);
    }

    /** True if 2D bounds in device space cover no pixel of the clip */
    static boolean misses(BaseBounds bounds, Rectangle clip) {
        if (bounds.getBoundsType() != BaseBounds.BoundsType.RECTANGLE || bounds.isEmpty()) {
            return false;
        }
        return bounds.getMaxX() <= clip.x || bounds.getMinX() >= clip.x + clip.width
                || bounds.getMaxY() <= clip.y || bounds.getMinY() >= clip.y + clip.height;
    }

    private ClipCulling() {
    }

}
