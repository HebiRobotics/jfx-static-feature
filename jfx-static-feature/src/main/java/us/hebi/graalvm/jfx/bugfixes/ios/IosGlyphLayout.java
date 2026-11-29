package us.hebi.graalvm.jfx.bugfixes.ios;

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.text.GlyphLayout;
import org.graalvm.nativeimage.Platform;
import org.graalvm.nativeimage.Platforms;

/**
 * Emoji sequences on iOS draw as their parts, a skin tone as a thumb and a brown square, a family as three people,
 * and a flag or a keycap as a stripe of masks through the run around them. CTFactory.createGlyphLayout() (javafx.graphics
 * com/sun/javafx/font/coretext/CTFactory.java:75 in jfx 27) returns CTGlyphLayout, which keeps GlyphLayout.breakRuns()
 * (see EmojiSequenceLayout), so CoreText never sees a sequence. Regional indicators and a keycap's digit are no color
 * glyphs of the System font, so they stay in the text's complex run, which Prism draws all as masks when its first glyph
 * is no color glyph (prism/impl/ps/BaseShaderGraphics.java:1985).
 * <p>
 * This lays text out through IosShapedLayout, each emoji sequence a run of its own. Not reported upstream yet. This
 * only fixes native images, JVM runs keep the bug.
 * TODO: delete once jfx keeps an emoji grapheme in one run upstream
 *
 * @author Florian Enner
 * @since 25 Oct 2026
 */
final class IosGlyphLayout {

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.coretext.CTFactory")
    static final class Target_CTFactory {

        @Substitute
        public GlyphLayout createGlyphLayout() {
            return new IosShapedLayout((GlyphLayout) (Object) new IosFontSlots.Target_CTGlyphLayout());
        }

    }

    private IosGlyphLayout() {
    }

}
