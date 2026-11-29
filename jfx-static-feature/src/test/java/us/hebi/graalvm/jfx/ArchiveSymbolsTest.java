package us.hebi.graalvm.jfx;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * @author Florian Enner
 * @since 28 Nov 2026
 */
class ArchiveSymbolsTest {

    private static final Path LIBS = Path.of("../jfx-static-libs/target/classes/us/hebi/graalvm/jfx/libs");

    @Test
    void everyJavaFxArchiveExportsJniEntryPoints() throws IOException {
        assumeTrue(Files.isDirectory(LIBS), "jfx-static-libs is not built");
        List<Path> archives;
        try (Stream<Path> files = Files.walk(LIBS)) {
            archives = files.filter(file -> file.toString().endsWith(".a") || file.toString().endsWith(".lib"))
                    .filter(file -> !file.getFileName().toString().startsWith("libfreetype"))
                    .filter(file -> !file.endsWith(Path.of("android-aarch64", "libjavafx_font.a"))) // empty
                    .toList();
        }
        assertFalse(archives.isEmpty());
        for (Path archive : archives) {
            List<String> symbols = ArchiveSymbols.read(archive);
            assertTrue(symbols.stream().anyMatch(symbol -> symbol.matches("_?Java_com_sun_.*")), archive::toString);
        }
    }

    @Test
    void readsGnuTable() throws IOException {
        ByteBuffer table = ByteBuffer.allocate(4 + 2 * 4 + 18);
        table.putInt(2).putInt(0).putInt(0).put(cStrings("Java_a", "Java_bc"));
        assertEquals(List.of("Java_a", "Java_bc"), read(member("/", table)));
    }

    @Test
    void readsGnu64Table() throws IOException {
        ByteBuffer table = ByteBuffer.allocate(8 + 2 * 8 + 18);
        table.putLong(2).putLong(0).putLong(0).put(cStrings("Java_a", "Java_bc"));
        assertEquals(List.of("Java_a", "Java_bc"), read(member("/SYM64/", table)));
    }

    @Test
    void readsBsdTable() throws IOException {
        assertEquals(List.of("_Java_bc", "_Java_a"), read(member("__.SYMDEF SORTED", bsdTable(false))));
    }

    @Test
    void readsBsdLongNameTable() throws IOException {
        assertEquals(List.of("_Java_bc", "_Java_a"), read(longNameMember("__.SYMDEF SORTED", bsdTable(false))));
    }

    @Test
    void readsBsd64Table() throws IOException {
        assertEquals(List.of("_Java_bc", "_Java_a"), read(longNameMember("__.SYMDEF_64 SORTED", bsdTable(true))));
    }

    // A BSD 4.4 member whose name is padded with NULs and precedes the content
    private static byte[] longNameMember(String name, ByteBuffer table) {
        byte[] paddedName = Arrays.copyOf(name.getBytes(StandardCharsets.US_ASCII), 24);
        ByteBuffer content = ByteBuffer.allocate(paddedName.length + table.position()).put(paddedName).put(table.flip());
        return member("#1/" + paddedName.length, content);
    }

    // Two ranlib entries pointing into the string table in reverse order
    private static ByteBuffer bsdTable(boolean is64) {
        int wordSize = is64 ? 8 : 4;
        byte[] strings = cStrings("_Java_a", "_Java_bc");
        ByteBuffer table = ByteBuffer.allocate(6 * wordSize + strings.length).order(ByteOrder.LITTLE_ENDIAN);
        for (long word : new long[]{4L * wordSize, 8, 0, 0, 0, strings.length}) {
            if (is64) {
                table.putLong(word);
            } else {
                table.putInt(Math.toIntExact(word));
            }
        }
        return table.put(strings);
    }

    private static byte[] cStrings(String... names) {
        return (String.join("\0", names) + "\0").getBytes(StandardCharsets.US_ASCII);
    }

    // An archive whose only member is the given symbol table
    private static byte[] member(String name, ByteBuffer content) {
        byte[] bytes = new byte[content.flip().remaining()];
        content.get(bytes);
        String header = "%-16s%-12s%-6s%-6s%-8s%-10d`\n".formatted(name, 0, 0, 0, 644, bytes.length);
        ByteBuffer archive = ByteBuffer.allocate(8 + 60 + bytes.length);
        archive.put("!<arch>\n".getBytes(StandardCharsets.US_ASCII)).put(header.getBytes(StandardCharsets.US_ASCII)).put(bytes);
        return archive.array();
    }

    private static List<String> read(byte[] archive) throws IOException {
        Path file = Files.createTempFile("symbols", ".a");
        try {
            Files.write(file, archive);
            return ArchiveSymbols.read(file);
        } finally {
            Files.delete(file);
        }
    }

    @Test
    void rejectsFilesThatAreNoArchive() throws IOException {
        Path file = Files.createTempFile("not-an-archive", ".a");
        try {
            Files.writeString(file, "plain text, not an ar archive");
            assertThrows(IllegalArgumentException.class, () -> ArchiveSymbols.read(file));
        } finally {
            Files.delete(file);
        }
    }

}
