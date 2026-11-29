package us.hebi.graalvm.jfx.bugfixes;

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import com.sun.javafx.iio.ImageLoader;
import org.graalvm.nativeimage.Platform;
import org.graalvm.nativeimage.Platforms;

import java.io.InputStream;

/**
 * ImageStorage falls back to an ImageIO based loader for formats without a built-in one, and gets its factory
 * with Class.forName("com.sun.javafx.iio.java2d.J2DImageLoaderFactory") (javafx.graphics
 * com/sun/javafx/iio/ImageStorage.java:641 in jfx 27). native-image folds the constant, so the image keeps the
 * whole ImageIO and AWT chain, 350 KiB and more of class metadata. The fallback is dead on devices anyway,
 * since there is no functional java.desktop at runtime.
 * <p>
 * The substitution makes the lookup return null, so the image has no such loader and an unsupported format ends
 * in ImageStorage's "No loader for image data". JVM runs are unchanged, substitutions only apply to native images.
 * TODO: delete if jfx ever gates the Class.forName behind a flag
 *
 * @author Florian Enner
 * @since 26 Oct 2026
 */
final class ImageIoFallback {

    @Platforms({Platform.ANDROID.class, Platform.IOS.class})
    @TargetClass(className = "com.sun.javafx.iio.ImageStorage")
    static final class Target_ImageStorage {

        @Substitute
        private ImageLoader tryCreateJ2DImageLoader(InputStream stream) {
            return null;
        }

    }

    private ImageIoFallback() {
    }

}
