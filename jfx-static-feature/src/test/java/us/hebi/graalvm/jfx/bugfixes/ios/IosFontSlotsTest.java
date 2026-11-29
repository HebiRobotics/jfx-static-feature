package us.hebi.graalvm.jfx.bugfixes.ios;

import com.sun.javafx.font.CompositeFontResource;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A fallback font made from a run's CTFont keeps its slot by name, per composite font.
 *
 * @author Florian Enner
 * @since 25 Oct 2026
 */
public class IosFontSlotsTest {

    @Test
    public void keepsTheSlotByNamePerComposite() {
        CompositeFontResource system = composite();
        CompositeFontResource other = composite();
        assertEquals(-1, IosFontSlots.FallbackSlots.get(system, EMOJI), "none yet");

        IosFontSlots.FallbackSlots.put(system, EMOJI, 3);
        IosFontSlots.FallbackSlots.put(system, PINGFANG, 4);
        assertEquals(3, IosFontSlots.FallbackSlots.get(system, EMOJI));
        assertEquals(4, IosFontSlots.FallbackSlots.get(system, PINGFANG));
        assertEquals(-1, IosFontSlots.FallbackSlots.get(other, EMOJI), "another composite");
    }

    private static CompositeFontResource composite() {
        return (CompositeFontResource) Proxy.newProxyInstance(CompositeFontResource.class.getClassLoader(),
                new Class<?>[]{CompositeFontResource.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    private static final String EMOJI = ".Apple Color Emoji UI";
    private static final String PINGFANG = ".PingFang UI Text SC Regular Text";

}
