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
 * Modified by HEBI Robotics, 2026: renderNodeToCache() copied into a substitution that culls a group's children against
 * the cache image.
 */
package us.hebi.graalvm.jfx.bugfixes;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.geom.DirtyRegionContainer;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.Affine3D;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.geom.transform.GeneralTransform3D;
import com.sun.javafx.sg.prism.NGGroup;
import com.sun.javafx.sg.prism.NGNode;
import com.sun.prism.Graphics;
import com.sun.scenario.effect.ImageData;
import com.sun.scenario.effect.impl.prism.PrDrawable;
import us.hebi.graalvm.jfx.diagnostics.RenderHooks;

/**
 * A full (re)build of a node cache draws every descendant, also those outside the cache image. The build in
 * CacheFilter.render() (javafx.graphics com/sun/javafx/sg/prism/CacheFilter.java:586 in jfx 27) passes no dirty
 * rect to renderNodeToCache() (:659), which pre-culls only for one. A cached ScrollPane viewport thus drew the
 * whole page on every change inside, e.g., each step of a caret blink or a press ripple.
 * <p>
 * The fix culls a full build against the whole cache image. It marks the cached node's children, not the node:
 * the cache image always contains the node, and NGGroup.markCullRegions() (NGGroup.java:358) skips the children
 * of a contained node, because NGNode.doRender() (NGNode.java:1996) turns culling off below it. The cache calls
 * renderContent() without doRender(), so the children read stale bits from the scene's last pre-cull, or none
 * at all on a new page. Marking the node also used its own transform twice (NGGroup.java:375), which culled
 * upstream's scroll-cache dirty strips in the wrong place. This only fixes native images, JVM runs keep the bug.
 * RenderHooks gets the cache rebuilds here, so it needs its own substitution once this bugfix is deleted.
 * TODO: delete once fixed upstream (jfx 28+ candidate)
 *
 * @author Florian Enner
 * @since 18 Oct 2026
 */
final class CacheFilterCulling {

    @TargetClass(className = "com.sun.javafx.sg.prism.CacheFilter")
    static final class Target_CacheFilter {

        @Alias
        private static DirtyRegionContainer TEMP_CONTAINER;

        @Alias
        private static Affine3D TEMP_CACHEFILTER_TRANSFORM;

        @Alias
        private static RectBounds TEMP_BOUNDS;

        @Alias
        private NGNode node;

        @Substitute
        void renderNodeToCache(ImageData cacheData, Rectangle cacheBounds, BaseTransform xform, Rectangle dirtyBounds) {
            final PrDrawable image = (PrDrawable) cacheData.getUntransformedImage();

            if (image != null) {
                if (RenderHooks.isEnabled()) {
                    Rectangle drawn = dirtyBounds == null ? cacheBounds : dirtyBounds;
                    RenderHooks.cacheRebuild(node, dirtyBounds == null, drawn.width, drawn.height);
                }
                Graphics g = image.createGraphics();
                TEMP_CACHEFILTER_TRANSFORM.setToIdentity();
                TEMP_CACHEFILTER_TRANSFORM.translate(-cacheBounds.x, -cacheBounds.y);
                if (xform != null) {
                    TEMP_CACHEFILTER_TRANSFORM.concatenate(xform);
                }
                if (dirtyBounds == null) {
                    dirtyBounds = new Rectangle(0, 0, cacheBounds.width, cacheBounds.height);
                }
                if (node instanceof NGGroup group) {
                    TEMP_CONTAINER.deriveWithNewRegion((RectBounds) TEMP_BOUNDS.deriveWithNewBounds(dirtyBounds));
                    cullChildren(group, TEMP_CONTAINER, TEMP_CACHEFILTER_TRANSFORM);
                    g.setHasPreCullingBits(true);
                    g.setClipRectIndex(0);
                }
                g.setClipRect(dirtyBounds);
                g.transform(TEMP_CACHEFILTER_TRANSFORM);
                Target_NGNode target = (Target_NGNode) (Object) node;
                boolean outer = ClipCulling.cacheBuild;
                ClipCulling.cacheBuild = true;
                try {
                    if (node.getClipNode() != null) {
                        target.renderClip(g);
                    } else if (node.getEffectFilter() != null) {
                        target.renderEffect(g);
                    } else {
                        target.renderContent(g);
                    }
                } finally {
                    ClipCulling.cacheBuild = outer;
                }
            }
        }

    }

    @TargetClass(className = "com.sun.javafx.sg.prism.NGNode")
    static final class Target_NGNode {

        @Alias
        native void markCullRegions(DirtyRegionContainer drc, int cullingRegionsBitsOfParent, BaseTransform tx,
                GeneralTransform3D pvTx);

        @Alias
        native void renderClip(Graphics g);

        @Alias
        native void renderEffect(Graphics g);

        @Alias
        native void renderContent(Graphics g);

    }

    // Marks each child as a root in the cache image's space, the one the cache draws the children in
    static void cullChildren(NGGroup group, DirtyRegionContainer drc, BaseTransform cacheXform) {
        for (NGNode child : group.getChildren()) {
            ((Target_NGNode) (Object) child).markCullRegions(drc, -1, cacheXform, new GeneralTransform3D());
        }
    }

    private CacheFilterCulling() {
    }

}
