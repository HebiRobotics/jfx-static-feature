package us.hebi.graalvm.jfx.diagnostics;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.sg.prism.NGNode;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Prism's slow paths as SlowPathHooks and the Prism bugfixes see them: software masks, offscreen images, node
 * effect offscreens and cache rebuilds, each charged to the node that enter() named last. The methods do nothing,
 * except in images built with -Dstaticfx.renderCallback=&lt;class&gt;, where they forward to the same static methods
 * of that class, and that class's isEnabled() returns true as well.
 *
 * @author Florian Enner
 * @since 29 Nov 2026
 */
public final class RenderHooks {

    private static final String CALLBACK_PROPERTY = "staticfx.renderCallback";

    /** True only in images built with -Dstaticfx.renderCallback=&lt;class&gt; */
    public static boolean isEnabled() {
        return false;
    }

    public static void enter(NGNode node) {
    }

    public static void exit() {
    }

    public static void mask(boolean stroke, boolean dashed, int w, int h) {
    }

    public static void offscreen(int w, int h) {
    }

    public static void nodeOffscreen(int w, int h) {
    }

    public static void cacheRebuild(NGNode node, boolean full, int w, int h) {
    }

    static final class Enabled implements BooleanSupplier {

        @Override
        public boolean getAsBoolean() {
            return !System.getProperty(CALLBACK_PROPERTY, "").isEmpty();
        }

    }

    // Asked before onlyWith, so it names this class when there is no callback
    static final class CallbackClass implements Function<TargetClass, String> {

        @Override
        public String apply(TargetClass target) {
            String name = System.getProperty(CALLBACK_PROPERTY, "");
            return name.isEmpty() ? RenderHooks.class.getName() : name;
        }

    }

    @TargetClass(value = RenderHooks.class, onlyWith = Enabled.class)
    static final class Target_RenderHooks {

        @Substitute
        public static boolean isEnabled() {
            return true;
        }

        @Substitute
        public static void enter(NGNode node) {
            Target_RenderCallback.enter(node);
        }

        @Substitute
        public static void exit() {
            Target_RenderCallback.exit();
        }

        @Substitute
        public static void mask(boolean stroke, boolean dashed, int w, int h) {
            Target_RenderCallback.mask(stroke, dashed, w, h);
        }

        @Substitute
        public static void offscreen(int w, int h) {
            Target_RenderCallback.offscreen(w, h);
        }

        @Substitute
        public static void nodeOffscreen(int w, int h) {
            Target_RenderCallback.nodeOffscreen(w, h);
        }

        @Substitute
        public static void cacheRebuild(NGNode node, boolean full, int w, int h) {
            Target_RenderCallback.cacheRebuild(node, full, w, h);
        }

    }

    @TargetClass(classNameProvider = CallbackClass.class, onlyWith = Enabled.class)
    static final class Target_RenderCallback {

        @Substitute
        public static boolean isEnabled() {
            return true;
        }

        @Alias
        public static native void enter(NGNode node);

        @Alias
        public static native void exit();

        @Alias
        public static native void mask(boolean stroke, boolean dashed, int w, int h);

        @Alias
        public static native void offscreen(int w, int h);

        @Alias
        public static native void nodeOffscreen(int w, int h);

        @Alias
        public static native void cacheRebuild(NGNode node, boolean full, int w, int h);

    }

    private RenderHooks() {
    }

}
