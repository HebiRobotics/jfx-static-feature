package us.hebi.graalvm.jfx.bugfixes;

import com.sun.javafx.geom.BoxBounds;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Rectangle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A node is culled only if its 2D bounds cover no pixel of the clip, so edges that touch it still draw.
 *
 * @author Florian Enner
 * @since 15 Nov 2026
 */
public class ClipCullingTest {

    private final Rectangle clip = new Rectangle(0, 100, 400, 800);

    @Test
    public void boundsOutsideTheClipMiss() {
        assertTrue(ClipCulling.misses(new RectBounds(0, 900, 400, 944), clip), "below");
        assertTrue(ClipCulling.misses(new RectBounds(0, 56, 400, 100), clip), "above");
        assertTrue(ClipCulling.misses(new RectBounds(-50, 200, 0, 300), clip), "left");
        assertTrue(ClipCulling.misses(new RectBounds(400, 200, 450, 300), clip), "right");
    }

    @Test
    public void boundsThatReachIntoTheClipDraw() {
        assertFalse(ClipCulling.misses(new RectBounds(0, 899.5f, 400, 944), clip), "half a pixel");
        assertFalse(ClipCulling.misses(new RectBounds(0, 56, 400, 100.5f), clip));
        assertFalse(ClipCulling.misses(new RectBounds(-100, -100, 1000, 2000), clip), "covers the clip");
        assertFalse(ClipCulling.misses(new RectBounds(10, 200, 20, 210), clip), "inside");
    }

    @Test
    public void emptyAnd3dBoundsDraw() {
        assertFalse(ClipCulling.misses(new RectBounds(), clip));
        assertFalse(ClipCulling.misses(new BoxBounds(0, 900, 0, 400, 944, 10), clip));
    }

}
