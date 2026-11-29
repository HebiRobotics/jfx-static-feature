package us.hebi.graalvm.jfx.bugfixes;

import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.Affine2D;
import com.sun.javafx.geom.transform.BaseTransform;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A narrow band's clip lies on the device pixel edges nearest to its seam, also mirrored, and within the current clip.
 *
 * @author Florian Enner
 * @since 22 Nov 2026
 */
public class RegionEdgeRadiiTest {

    @Test
    public void clipEdgesRoundToTheNearestDevicePixel() {
        var tx = new Affine2D(2.625, 0, 0, 2.625, 10, 20);
        // 8 dp at 2.625x is 21 device px, 7.2 dp 18.9, 7.1 dp 18.6375
        assertEquals(new Rectangle(10, 20, 21, 42), RegionEdgeRadii.deviceClip(tx, null, 0, 0, 8, 16));
        assertEquals(new Rectangle(10, 20, 19, 42), RegionEdgeRadii.deviceClip(tx, null, 0, 0, 7.2f, 16));
        assertEquals(new Rectangle(29, 20, 2, 42), RegionEdgeRadii.deviceClip(tx, null, 7.1f, 0, 8, 16));
    }

    @Test
    public void mirroredClipKeepsItsSide() {
        var tx = new Affine2D(-1, 0, 0, 1, 100, 0);
        assertEquals(new Rectangle(90, 0, 10, 16), RegionEdgeRadii.deviceClip(tx, null, 0, 0, 10, 16));
    }

    @Test
    public void clipStaysWithinTheCurrentOne() {
        var clip = RegionEdgeRadii.deviceClip(BaseTransform.IDENTITY_TRANSFORM, new Rectangle(0, 8, 100, 100), 0, 0, 10, 16);
        assertEquals(new Rectangle(0, 8, 10, 8), clip);
    }

    @Test
    public void rotatedTransformsKeepThePath() {
        assertTrue(RegionEdgeRadii.isAxisAligned(new Affine2D(-2, 0, 0, 2, 5, 5)));
        assertFalse(RegionEdgeRadii.isAxisAligned(new Affine2D(0, 1, -1, 0, 0, 0)));
    }

}
