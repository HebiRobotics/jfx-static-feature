package us.hebi.graalvm.jfx.example;

import java.util.List;

import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

/**
 * Initializes the macOS accessibility peer, which macOS creates as soon as an accessibility client or a focus
 * change asks a window for it. Its natives look up {@code toString} on nested enums, a method that only
 * {@code java.lang.Enum} declares.
 *
 * @author Florian Enner
 * @since 12 Nov 2026
 */
class Accessibility implements Scenario {

    private static final int WIDTH = 200, HEIGHT = 120;
    private static final Color BACKGROUND = Color.WHITE;

    private Throwable failure;

    @Override
    public String name() {
        return "accessible";
    }

    @Override
    public String skipReason() {
        if ("Mac".equals(System.getProperty("glass.platform"))) {
            return null;
        }
        return "the accessibility peer only exists on glass.platform=Mac";
    }

    @Override
    public WritableImage render() {
        Scene scene = new Scene(new StackPane(new Label("Accessible")), WIDTH, HEIGHT, BACKGROUND);
        Stage window = new Stage();
        window.setScene(scene);
        window.show();
        try {
            Class.forName("com.sun.glass.ui.mac.MacAccessible", true, Accessibility.class.getClassLoader());
        } catch (Throwable throwable) {
            failure = throwable;
        }
        WritableImage image = scene.snapshot(null);
        window.close();
        return image;
    }

    @Override
    public void check(WritableImage image, List<String> problems) {
        Pixels.checkSize(problems, image, WIDTH, HEIGHT);
        if (failure != null) {
            problems.add("MacAccessible failed to initialize: " + failure);
        }
    }

}
