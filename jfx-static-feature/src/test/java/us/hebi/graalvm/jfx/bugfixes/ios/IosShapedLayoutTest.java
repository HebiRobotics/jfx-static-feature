package us.hebi.graalvm.jfx.bugfixes.ios;

import com.sun.javafx.font.CharToGlyphMapper;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.PGFont;
import com.sun.javafx.scene.text.TextLayout;
import com.sun.javafx.text.PrismTextLayout;
import com.sun.javafx.text.TextRun;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An emoji sequence is a complex run of its own for CoreText, also where the System font has color glyphs for some of
 * its parts and none for regional indicators.
 *
 * @author Florian Enner
 * @since 25 Oct 2026
 */
public class IosShapedLayoutTest {

    @Test
    public void emojiSequencesAreRunsOfTheirOwn() {
        String family = "👨‍👩‍👧";
        assertEquals(List.of("0 2", "2 8 complex", "10 2"), runsOf("a " + family + " b"));
        assertEquals(List.of("0 1", "1 3 complex", "4 1"), runsOf("x1️⃣y"), "a keycap");
        assertEquals(List.of("0 4 complex"), runsOf("🇩🇪"), "a flag");
        assertEquals(List.of("0 4 complex", "4 1"), runsOf("👍🏽!"), "a skin tone");
    }

    private List<String> runsOf(String text) {
        List<TextRun> runs = new ArrayList<>();
        PrismTextLayout collected = new PrismTextLayout(0) {
            @Override
            public PGFont getFont() {
                return font;
            }

            @Override
            public void addTextRun(TextRun run) {
                runs.add(run);
            }
        };
        int flags = layout.breakRuns(collected, text.toCharArray(), 0);
        List<String> described = new ArrayList<>();
        for (TextRun run : runs) {
            described.add(run.getStart() + " " + run.getLength() + (run.isComplex() ? " complex" : ""));
        }
        assertEquals(described.stream().anyMatch(run -> run.endsWith("complex")),
                (flags & TextLayout.FLAGS_HAS_COMPLEX) != 0, "complex flag");
        return described;
    }

    // Glyph ids are code points
    private static final class Mapper extends CharToGlyphMapper {

        @Override
        public int getGlyphCode(int charCode) {
            return charCode;
        }

    }

    // Emoji and skin tones are color glyphs, regional indicators are not
    private static boolean isColorGlyph(int glyph) {
        return glyph >= 0x1F300;
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == float.class) return 0f;
        if (type == int.class) return 0;
        return null;
    }

    private final CharToGlyphMapper mapper = new Mapper();
    private final FontResource system = proxy(FontResource.class, (proxy, method, args) -> switch (method.getName()) {
        case "getGlyphMapper" -> mapper;
        case "isColorGlyph" -> isColorGlyph((int) args[0]);
        default -> defaultValue(method.getReturnType());
    });
    private final PGFont font = proxy(PGFont.class, (proxy, method, args) ->
            method.getName().equals("getFontResource") ? system : defaultValue(method.getReturnType()));
    private final IosShapedLayout layout = new IosShapedLayout(null);

}
