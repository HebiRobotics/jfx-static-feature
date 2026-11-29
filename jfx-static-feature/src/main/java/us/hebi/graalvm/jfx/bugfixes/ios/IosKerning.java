package us.hebi.graalvm.jfx.bugfixes.ios;

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.font.FontResource;
import org.graalvm.nativeimage.Platform;
import org.graalvm.nativeimage.Platforms;

/**
 * Text on iOS is not kerned. PrismFont.getFeatures() (javafx.graphics com/sun/javafx/font/PrismFont.java:63 in
 * jfx 27) returns a field that nothing ever sets, so GlyphLayout.breakRuns() (text/GlyphLayout.java:180) lays out
 * Latin text as simple runs from per glyph advances, and only complex scripts reach CTGlyphLayout, whose CTLine
 * kerns by default.
 * <p>
 * This requests kerning for every font on iOS, so all text goes through CTLine and gives up the simple layout cache.
 * Not reported upstream yet. This only fixes native images, JVM runs keep the bug.
 * TODO: delete once jfx requests kerning by default upstream
 *
 * @author Florian Enner
 * @since 23 Oct 2026
 */
final class IosKerning {

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.PrismFont")
    static final class Target_PrismFont {

        @Substitute
        public int getFeatures() {
            return FontResource.KERN;
        }

    }

    private IosKerning() {
    }

}
