/*
 * Copyright (c) 2009, 2022, Oracle and/or its affiliates. All rights reserved.
 * Copyright (c) 2008, 2026, Oracle and/or its affiliates. All rights reserved.
 * Copyright (c) 2008, 2025, Oracle and/or its affiliates. All rights reserved.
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
 * Modified by HEBI Robotics, 2026: rasterizeShape() of ShapeUtil and getCompatibleImage() of Renderer and Effect copied
 * into substitutions that report each call.
 */
package us.hebi.graalvm.jfx.diagnostics;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Shape;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.BasicStroke;
import com.sun.prism.impl.shape.MaskData;
import com.sun.prism.impl.shape.ShapeRasterizer;
import com.sun.scenario.effect.FilterContext;
import com.sun.scenario.effect.Filterable;
import com.sun.scenario.effect.impl.ImagePool;
import com.sun.scenario.effect.impl.PoolFilterable;
import com.sun.scenario.effect.impl.Renderer;

/**
 * Feeds {@link RenderHooks} in images built with -Dstaticfx.renderCallback. The bodies are copies of
 * javafx.graphics in jfx 27 with one RenderHooks call each:
 * <ul>
 * <li>ShapeUtil.rasterizeShape() (com/sun/prism/impl/shape/ShapeUtil.java:46) reports software masks</li>
 * <li>Renderer.getCompatibleImage() (com/sun/scenario/effect/impl/Renderer.java:145) reports every offscreen</li>
 * <li>Effect.getCompatibleImage() (com/sun/scenario/effect/Effect.java:478) reports node effect offscreens</li>
 * </ul>
 * Cache rebuilds are reported in CacheFilterCulling, which already substitutes CacheFilter.renderNodeToCache(), and the
 * node stack is kept in ClipCulling, which already substitutes NGNode.render().
 *
 * @author Florian Enner
 * @since 14 Nov 2026
 */
final class SlowPathHooks {

    @TargetClass(className = "com.sun.prism.impl.shape.ShapeUtil", onlyWith = RenderHooks.Enabled.class)
    static final class Target_ShapeUtil {

        @Alias
        private static ShapeRasterizer shapeRasterizer;

        @Substitute
        public static MaskData rasterizeShape(Shape shape, BasicStroke stroke, RectBounds xformBounds,
                BaseTransform xform, boolean close, boolean antialiasedShape) {
            MaskData md = shapeRasterizer.getMaskData(shape, stroke, xformBounds, xform, close, antialiasedShape);
            RenderHooks.mask(stroke != null, stroke != null && stroke.getDashArray() != null,
                    md.getWidth(), md.getHeight());
            return md;
        }

    }

    @TargetClass(className = "com.sun.scenario.effect.impl.Renderer", onlyWith = RenderHooks.Enabled.class)
    static final class Target_Renderer {

        @Alias
        private ImagePool imagePool;

        @Substitute
        public PoolFilterable getCompatibleImage(int w, int h) {
            RenderHooks.offscreen(w, h);
            return imagePool.checkOut((Renderer) (Object) this, w, h);
        }

    }

    @TargetClass(className = "com.sun.scenario.effect.Effect", onlyWith = RenderHooks.Enabled.class)
    static final class Target_Effect {

        @Substitute
        public static Filterable getCompatibleImage(FilterContext fctx, int w, int h) {
            RenderHooks.nodeOffscreen(w, h);
            return Renderer.getRenderer(fctx).getCompatibleImage(w, h);
        }

    }

    private SlowPathHooks() {
    }

}
