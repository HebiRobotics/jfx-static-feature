/*
 * Copyright (c) 2013, 2024, Oracle and/or its affiliates. All rights reserved.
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
 * Modified by HEBI Robotics, 2026: renderContent() copied into a substitution that gives the RTT graphics the pixel
 * scale of its transform.
 */
package us.hebi.graalvm.jfx.bugfixes;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.sg.prism.NGCamera;
import com.sun.javafx.sg.prism.NGLightBase;
import com.sun.javafx.sg.prism.NGNode;
import com.sun.prism.CompositeMode;
import com.sun.prism.Graphics;
import com.sun.prism.RTTexture;
import com.sun.prism.RenderTarget;
import com.sun.prism.ResourceFactory;
import com.sun.prism.Texture;

/**
 * A SubScene drawn into an offscreen image on a HiDPI screen lights its 3D content from the wrong place. An opacity
 * below 1 (a page fading in), an effect or a cache renders the node into an image whose graphics carries the device
 * scaled transform but pixel scale factors of 1 (javafx.graphics com/sun/javafx/sg/prism/NGNode.java:2318-2323 in
 * jfx 27). NGSubScene.renderContent() (com/sun/javafx/sg/prism/NGSubScene.java:184-185) sizes its RTT by the scale
 * of that transform, ~3 on the S20, but copies the pixel scale factors of 1 (:220). ES2Context.renderMeshView()
 * (com/sun/prism/es2/ES2Context.java:495-505, MTLContext the same) removes the pixel scale from the world matrix only
 * when it is not 1, so the shader sees the vertices scaled ~3x against unscaled lights and camera. The RTT is reused
 * until the SubScene is dirtied again, so the wrong frame stays after the fade.
 * <p>
 * The fix gives the RTT graphics the pixel scale of the transform it is sized and scaled by, so the world matrix is
 * always in SubScene coordinates like the lights. On screen without a node scale both are the screen's pixel scale,
 * so nothing changes there; under a node scale the lights now follow the scaled content as well. The projection is
 * the same for any pixel scale, since renderMeshView() only moves it from the world matrix into the projection. This
 * only fixes native images, JVM runs keep the bug.
 * TODO: delete once fixed upstream
 *
 * @author Florian Enner
 * @since 18 Nov 2026
 */
final class SubScenePixelScale {

    static final double THRESHOLD = 1.0 / 256.0;

    @TargetClass(className = "com.sun.javafx.sg.prism.NGSubScene")
    static final class Target_NGSubScene {

        @Alias
        private float slWidth, slHeight;

        @Alias
        private double lastScaledW, lastScaledH;

        @Alias
        private RTTexture rtt;

        @Alias
        private RTTexture resolveRTT;

        @Alias
        private NGNode root;

        @Alias
        private boolean renderSG;

        @Alias
        private boolean depthBuffer;

        @Alias
        private boolean msaa;

        @Alias
        private NGCamera camera;

        @Alias
        private NGLightBase[] lights;

        @Alias
        private boolean isOpaque;

        @Alias
        private native void invalidateRTT();

        @Alias
        private native void applyBackgroundFillPaint(Graphics g);

        @Alias
        private static native double hypot(double x, double y, double z);

        @Alias
        private static native boolean isDirectBlitTransform(BaseTransform tx, double sx, double sy);

        @Substitute
        protected void renderContent(Graphics g) {
            if (slWidth <= 0.0 || slHeight <= 0.0) { return; }
            BaseTransform txform = g.getTransformNoClone();
            double scaleX = hypot(txform.getMxx(), txform.getMyx(), txform.getMzx());
            double scaleY = hypot(txform.getMxy(), txform.getMyy(), txform.getMzy());
            double scaledW = slWidth * scaleX;
            double scaledH = slHeight * scaleY;
            int rtWidth = (int) Math.ceil(scaledW - THRESHOLD);
            int rtHeight = (int) Math.ceil(scaledH - THRESHOLD);
            if (Math.max(Math.abs(scaledW - lastScaledW), Math.abs(scaledH - lastScaledH)) > THRESHOLD) {
                if (rtt != null &&
                    (rtWidth != rtt.getContentWidth() ||
                     rtHeight != rtt.getContentHeight()))
                {
                    invalidateRTT();
                }
                renderSG = true;
                lastScaledW = scaledW;
                lastScaledH = scaledH;
            }
            if (rtt != null) {
                rtt.lock();
                if (rtt.isSurfaceLost()) {
                    renderSG = true;
                    rtt = null;
                }
            }

            if (renderSG || !root.isClean()) {
                if (rtt == null) {
                    ResourceFactory factory = g.getResourceFactory();
                    rtt = factory.createRTTexture(rtWidth, rtHeight,
                                                  Texture.WrapMode.CLAMP_TO_ZERO,
                                                  msaa);
                }
                Graphics rttGraphics = rtt.createGraphics();
                rttGraphics.setPixelScaleFactors((float) scaleX, (float) scaleY);
                rttGraphics.scale((float) scaleX, (float) scaleY);
                rttGraphics.setLights(lights);

                rttGraphics.setDepthBuffer(depthBuffer);
                if (camera != null) {
                    rttGraphics.setCamera(camera);
                }
                applyBackgroundFillPaint(rttGraphics);

                root.render(rttGraphics);
                renderSG = false;
            }
            if (msaa) {
                int x0 = rtt.getContentX();
                int y0 = rtt.getContentY();
                int x1 = x0 + rtWidth;
                int y1 = y0 + rtHeight;
                if ((isOpaque || g.getCompositeMode() == CompositeMode.SRC) &&
                        isDirectBlitTransform(txform, scaleX, scaleY) &&
                        !g.isDepthTest())
                {
                    // Round translation to closest pixel
                    int tx = (int)(txform.getMxt() + 0.5);
                    int ty = (int)(txform.getMyt() + 0.5);
                    // Blit SubScene directly to scene surface

                    // Intersect src and dst boundaries.
                    // On D3D if blit is called outside boundary it will draw
                    // nothing. Using intersect prevents that from occurring.
                    RenderTarget target = g.getRenderTarget();
                    int dstX0 = target.getContentX() + tx;
                    int dstY0 = target.getContentY() + ty;
                    int dstX1 = dstX0 + rtWidth;
                    int dstY1 = dstY0 + rtHeight;
                    int dstW = target.getContentWidth();
                    int dstH = target.getContentHeight();
                    int dX = dstX1 > dstW ? dstW - dstX1 : 0;
                    int dY = dstY1 > dstH ? dstH - dstY1 : 0;
                    g.blit(rtt, null, x0, y0, x1 + dX, y1 + dY,
                                dstX0, dstY0, dstX1 + dX, dstY1 + dY);
                } else {
                    if (resolveRTT != null &&
                            (resolveRTT.getContentWidth() < rtWidth ||
                            (resolveRTT.getContentHeight() < rtHeight)))
                    {
                        // If msaa rtt is larger than resolve buffer, then dispose
                        resolveRTT.dispose();
                        resolveRTT = null;
                    }
                    if (resolveRTT != null) {
                        resolveRTT.lock();
                        if (resolveRTT.isSurfaceLost()) {
                            resolveRTT = null;
                        }
                    }
                    if (resolveRTT == null) {
                        resolveRTT = g.getResourceFactory().createRTTexture(rtWidth, rtHeight,
                                Texture.WrapMode.CLAMP_TO_ZERO, false);
                    }
                    // We could potentially reuse g, but any transform in g would
                    // affect the blit...
                    resolveRTT.createGraphics().blit(rtt, resolveRTT, x0, y0, x1, y1,
                                                     x0, y0, x1, y1);
                    g.drawTexture(resolveRTT, 0, 0, (float) (rtWidth / scaleX), (float) (rtHeight / scaleY),
                                  0, 0, rtWidth, rtHeight);
                    resolveRTT.unlock();
                }
            } else {
                g.drawTexture(rtt, 0, 0, (float) (rtWidth / scaleX), (float) (rtHeight / scaleY),
                              0, 0, rtWidth, rtHeight);
            }
            rtt.unlock();
        }

    }

    private SubScenePixelScale() {
    }

}
