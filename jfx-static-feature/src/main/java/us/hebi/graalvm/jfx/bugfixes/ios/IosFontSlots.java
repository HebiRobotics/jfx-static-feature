/*
 * Copyright (c) 2013, 2025, Oracle and/or its affiliates. All rights reserved.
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
 * Modified by HEBI Robotics, 2026: layout() and getFontSlot() of CTGlyphLayout and createFontFile() of CTFactory copied
 * into substitutions that keep the line's own font in its slot and give fallback fonts made from a run's CTFont a slot
 * of their own.
 */
package us.hebi.graalvm.jfx.bugfixes.ios;

import com.oracle.svm.core.annotate.Alias;
import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.font.CompositeFontResource;
import com.sun.javafx.font.CompositeStrike;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.FontStrike;
import com.sun.javafx.font.PGFont;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.text.TextRun;
import org.graalvm.nativeimage.Platform;
import org.graalvm.nativeimage.Platforms;
import org.graalvm.nativeimage.c.function.CFunction;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bold System text on iOS is drawn with the semibold face. CTGlyphLayout.getFontSlot() (javafx.graphics
 * com/sun/javafx/font/coretext/CTGlyphLayout.java:73 in jfx 27) matches each run's font to the line's font by
 * display name, and CoreText names the weighted members from IosFontWeights differently ("System Font Bold"), so
 * the lookup by name (FallbackResource.java:221) lands on the emphasized System font, SF Semibold on iOS.
 * <p>
 * <p>
 * CJK and bold Thai draw as Latin letters, and emoji sequences as large black letters. CoreText falls back to fonts
 * named by an instance of a variable font (".PingFang UI Text SC Regular Text", ".ThonburiUI Regular Bold"), which
 * PrismFontFactory.findFontIndex() (PrismFontFactory.java:273-296) finds in no face of the font's file, so
 * CTFactory.createFontFile() (coretext/CTFactory.java:56) returns null and the run's glyph ids stay in slot 0, drawn
 * with SF. ".Apple Color Emoji UI" is found by name instead, as a font without the run's CTFont, which
 * CTFontFile.getFontRef() (coretext/CTFontFile.java:265-268) replaces with the system UI font as for any "." name.
 * <p>
 * This keeps the base slot for runs whose font is the line's own font, without a lookup by name. A fallback font whose
 * name starts with "." is made from the run's CTFont, with face 0 when no face has its name, and its slot is kept by
 * name per composite font. Not reported upstream yet. This only fixes native images, JVM runs keep the bugs.
 * TODO: delete once jfx compares the run's font itself and keeps fallback fonts by their CTFont upstream, or the first
 * part once IosFontWeights goes
 *
 * @author Florian Enner
 * @since 23 Oct 2026
 */
final class IosFontSlots {

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.coretext.CTGlyphLayout")
    static final class Target_CTGlyphLayout {

        @Alias
        Target_CTGlyphLayout() {
        }

        @Alias
        private native long createCTLine(long fontRef, char[] chars, boolean rtl, int start, int length);

        @Substitute
        private int getFontSlot(long runRef, CompositeFontResource fr, String name, int slot) {
            long runAttrs = Target_OS.CTRunGetAttributes(runRef);
            if (runAttrs == 0) return -1;
            long actualFont = Target_OS.CFDictionaryGetValue(runAttrs, Target_OS.kCTFontAttributeName());
            if (actualFont == 0) return -1;
            String fontName = Target_OS.CTFontCopyAttributeDisplayName(actualFont);
            if (fontName == null) return -1;
            if (!fontName.equalsIgnoreCase(name)) {
                if (fr == null) return -1;
                if (fontName.endsWith(" Regular Regular")) {
                    fontName = fontName.replaceFirst(" Regular Regular", " Regular");
                }
                slot = FallbackSlots.get(fr, fontName);
                if (slot == -1 && !fontName.startsWith(".")) {
                    slot = fr.getSlotForFont(fontName);
                }
                if (slot == -1) {
                    try {
                        Target_CTFactory factory = (Target_CTFactory) (Object) PrismFontFactory.getFontFactory();
                        long newRef = Target_OS.CTFontCreateCopyWithAttributes(actualFont, 0, null, 0);
                        Target_OS.CFRetain(newRef);
                        Target_CTFontFile newFont = factory.createFontFile(fontName, newRef);
                        if (newFont != null) {
                            slot = fr.addSlotFont((FontResource) (Object) newFont);
                            FallbackSlots.put(fr, fontName, slot);
                        }
                    } catch (Exception e) {
                        // as upstream, the run stays in slot 0
                    }
                }
            }
            return slot;
        }

        @Substitute
        public void layout(TextRun run, PGFont font, FontStrike strike, char[] text) {
            int baseSlot = 0;
            CompositeFontResource composite = null;
            if (strike instanceof CompositeStrike) {
                composite = (CompositeFontResource) strike.getFontResource();
                baseSlot = ((Target_GlyphLayout) (Object) this).getInitialSlot(composite);
                strike = ((CompositeStrike) strike).getStrikeSlot(baseSlot);
            }
            float size = strike.getSize();
            String fontName = strike.getFontResource().getFullName();
            long fontRef = ((IosGlyphBounds.Target_CTFontStrike) (Object) strike).getFontRef();
            if (fontRef == 0) return;
            boolean rtl = (run.getLevel() & 1) != 0;
            long lineRef = createCTLine(fontRef, text, rtl, run.getStart(), run.getLength());
            if (lineRef == 0) return;
            long runs = Target_OS.CTLineGetGlyphRuns(lineRef);
            if (runs != 0) {
                int glyphCount = (int) Target_OS.CTLineGetGlyphCount(lineRef);
                int[] glyphs = new int[glyphCount];
                float[] positions = new float[glyphCount * 2 + 2];
                int[] indices = new int[glyphCount];
                long runCount = Target_OS.CFArrayGetCount(runs);
                int glyphStart = 0, posStart = 0, indicesStart = 0;
                for (int i = 0; i < runCount; i++) {
                    long runRef = Target_OS.CFArrayGetValueAtIndex(runs, i);
                    if (runRef == 0) continue;
                    int slot = CoreFoundation.hasFont(runRef, fontRef)
                            ? baseSlot : getFontSlot(runRef, composite, fontName, baseSlot);
                    if (slot != -1) {
                        glyphStart += Target_OS.CTRunGetGlyphs(runRef, slot << 24, glyphStart, glyphs);
                    } else {
                        glyphStart += Target_OS.CTRunGetGlyphs(runRef, 0, glyphStart, glyphs);
                    }
                    if (size > 0) {
                        posStart += Target_OS.CTRunGetPositions(runRef, posStart, positions);
                    }
                    indicesStart += Target_OS.CTRunGetStringIndices(runRef, indicesStart, indices);
                }
                if (size > 0) {
                    positions[posStart] = (float) Target_OS.CTLineGetTypographicBounds(lineRef);
                }
                run.shape(glyphCount, glyphs, positions, indices);
            }
            Target_OS.CFRelease(lineRef);
        }

    }

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.coretext.CTFactory")
    static final class Target_CTFactory {

        @Substitute
        Target_CTFontFile createFontFile(String name, long fontRef) throws Exception {
            String filename = Target_OS.CTFontCopyURLAttribute(fontRef);
            int fIndex = ((PrismFontFactory) (Object) this).findFontIndex(name, filename);
            Target_CTFontFile font = new Target_CTFontFile(name, filename, Math.max(fIndex, 0), fontRef);
            if (fIndex == -1) {
                ((Target_PrismFontFile) (Object) font).fullName = name;
            }
            // storeInMap (PrismFontFactory.java:400), whose alias IosFonts in jfx-static-feature already holds
            ((Target_PrismFontFactory) (Object) this).fontResourceMap.put(name.toLowerCase(), (FontResource) (Object) font);
            return font;
        }

    }

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.PrismFontFactory")
    static final class Target_PrismFontFactory {

        @Alias
        HashMap<String, FontResource> fontResourceMap;

    }

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.coretext.CTFontFile")
    static final class Target_CTFontFile {

        @Alias
        Target_CTFontFile(String name, String filename, int fIndex, long fontRef) {
        }

    }

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.PrismFontFile")
    static final class Target_PrismFontFile {

        @Alias
        protected String fullName;

    }

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.text.GlyphLayout")
    static final class Target_GlyphLayout {

        @Alias
        protected native int getInitialSlot(FontResource fr);

    }

    @Platforms(Platform.IOS.class)
    @TargetClass(className = "com.sun.javafx.font.coretext.OS")
    static final class Target_OS {

        @Alias
        static native long kCTFontAttributeName();

        @Alias
        static native long CFArrayGetCount(long theArray);

        @Alias
        static native long CFArrayGetValueAtIndex(long theArray, long idx);

        @Alias
        static native long CFDictionaryGetValue(long theDict, long key);

        @Alias
        static native void CFRelease(long cf);

        @Alias
        static native void CFRetain(long cf);

        @Alias
        static native String CTFontCopyAttributeDisplayName(long font);

        @Alias
        static native String CTFontCopyURLAttribute(long font);

        @Alias
        static native long CTFontCreateCopyWithAttributes(long font, double size,
                IosGlyphBounds.Target_CGAffineTransform matrix, long attributes);

        @Alias
        static native long CTLineGetGlyphRuns(long line);

        @Alias
        static native long CTLineGetGlyphCount(long line);

        @Alias
        static native double CTLineGetTypographicBounds(long line);

        @Alias
        static native long CTRunGetAttributes(long run);

        @Alias
        static native int CTRunGetGlyphs(long run, int slotMask, int start, int[] buffer);

        @Alias
        static native int CTRunGetStringIndices(long run, int start, int[] buffer);

        @Alias
        static native int CTRunGetPositions(long run, int start, float[] buffer);

    }

    @Platforms(Platform.IOS.class)
    private static final class CoreFoundation {

        // Unannotated methods are not allowed in a substitution class, so this lives here
        static boolean hasFont(long runRef, long fontRef) {
            long runAttrs = Target_OS.CTRunGetAttributes(runRef);
            if (runAttrs == 0) return false;
            long actualFont = Target_OS.CFDictionaryGetValue(runAttrs, Target_OS.kCTFontAttributeName());
            return actualFont != 0 && equal(actualFont, fontRef) != 0;
        }

        @CFunction("CFEqual")
        private static native byte equal(long cf1, long cf2);

        private CoreFoundation() {
        }

    }

    // The slots of the fallback fonts made from a run's CTFont, by name per composite font, as looking a "." name up
    // again finds the font without its CTFont
    static final class FallbackSlots {

        static int get(CompositeFontResource composite, String name) {
            Map<String, Integer> byName = slots.get(composite);
            Integer slot = byName == null ? null : byName.get(name);
            return slot == null ? -1 : slot;
        }

        static void put(CompositeFontResource composite, String name, int slot) {
            slots.computeIfAbsent(composite, key -> new ConcurrentHashMap<>()).put(name, slot);
        }

        private static final Map<CompositeFontResource, Map<String, Integer>> slots =
                Collections.synchronizedMap(new WeakHashMap<>());

        private FallbackSlots() {
        }

    }

    private IosFontSlots() {
    }

}
