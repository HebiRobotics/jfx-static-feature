package us.hebi.graalvm.jfx.bugfixes.ios;

import com.sun.javafx.font.FontStrike;
import com.sun.javafx.font.PGFont;
import com.sun.javafx.text.GlyphLayout;
import com.sun.javafx.text.GlyphLayoutManager;
import com.sun.javafx.text.TextRun;

/**
 * The complex runs of iOS's text, laid out by CoreText's CTGlyphLayout with the fixes of IosFontSlots. An emoji sequence
 * (a family, a skin tone, a flag, a keycap) becomes a complex run of its own (EmojiSequenceLayout), which CoreText makes
 * one color glyph of, so Prism, which draws a run in color when its first glyph is a color glyph, draws it in color.
 *
 * @author Florian Enner
 * @since 25 Oct 2026
 */
final class IosShapedLayout extends EmojiSequenceLayout {

    IosShapedLayout(GlyphLayout coreText) {
        this.coreText = coreText;
    }

    @Override
    public void layout(TextRun run, PGFont font, FontStrike strike, char[] text) {
        coreText.layout(run, font, strike, text);
    }

    @Override
    public void dispose() {
        GlyphLayoutManager.dispose(this);
    }

    private final GlyphLayout coreText;

}
