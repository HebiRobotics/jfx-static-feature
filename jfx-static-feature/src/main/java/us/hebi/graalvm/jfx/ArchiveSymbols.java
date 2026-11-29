package us.hebi.graalvm.jfx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the defined global symbols from the symbol table of a static archive: the GNU and
 * Windows first linker member ("/" and "/SYM64/") and the BSD "__.SYMDEF" of macOS and iOS,
 * or from a bare 64-bit ELF object named like an archive.
 *
 * @author Florian Enner
 * @since 28 Nov 2026
 */
final class ArchiveSymbols {

    private static final byte[] MAGIC = "!<arch>\n".getBytes(StandardCharsets.US_ASCII);
    private static final int HEADER_SIZE = 60;

    private static final int ELF_MAGIC = 0x7F454C46;
    private static final int SHT_SYMTAB = 2;
    private static final int STB_GLOBAL = 1;
    private static final int STB_WEAK = 2;

    static List<String> read(Path archive) {
        try {
            return read(ByteBuffer.wrap(Files.readAllBytes(archive)), archive);
        } catch (IOException ioe) {
            throw new UncheckedIOException("Could not read " + archive, ioe);
        }
    }

    private static List<String> read(ByteBuffer data, Path archive) {
        // The Linux javafx_iio is one relocatable object named like an archive
        if (data.remaining() >= 4 && data.getInt(0) == ELF_MAGIC) {
            return elfSymbols(data.order(ByteOrder.LITTLE_ENDIAN), archive);
        }
        for (byte b : MAGIC) {
            if (data.remaining() == 0 || data.get() != b) {
                throw new IllegalArgumentException(archive + " is not an ar archive");
            }
        }

        // An archive without members, like javafx_font on Android
        if (!data.hasRemaining()) {
            return List.of();
        }

        // The symbol table is the first member in all formats
        String name = ascii(data, data.position(), 16).strip();
        int size = Integer.parseInt(ascii(data, data.position() + 48, 10).strip());
        int start = data.position() + HEADER_SIZE;
        if (name.equals("/")) {
            return gnuTable(data.slice(start, size), 4);
        } else if (name.equals("/SYM64/")) {
            return gnuTable(data.slice(start, size), 8);
        } else if (name.startsWith("#1/")) {
            int nameLength = Integer.parseInt(name.substring(3));
            String longName = ascii(data, start, nameLength).replace("\0", "");
            if (longName.startsWith("__.SYMDEF")) {
                return bsdTable(data.slice(start + nameLength, size - nameLength), longName.startsWith("__.SYMDEF_64"));
            }
        } else if (name.startsWith("__.SYMDEF")) {
            return bsdTable(data.slice(start, size), name.startsWith("__.SYMDEF_64"));
        }
        throw new IllegalArgumentException(archive + " has no symbol table, run ranlib on it");
    }

    // Big-endian count and member offsets, then the null-terminated names
    private static List<String> gnuTable(ByteBuffer table, int wordSize) {
        long count = wordSize == 8 ? table.getLong() : Integer.toUnsignedLong(table.getInt());
        table.position(Math.toIntExact(wordSize * (count + 1)));
        List<String> symbols = new ArrayList<>(Math.toIntExact(count));
        for (long i = 0; i < count; i++) {
            symbols.add(cString(table));
        }
        return symbols;
    }

    // Little-endian ranlib entries of (name offset, member offset), then the string table
    private static List<String> bsdTable(ByteBuffer table, boolean is64) {
        table.order(ByteOrder.LITTLE_ENDIAN);
        int wordSize = is64 ? 8 : 4;
        int entriesSize = Math.toIntExact(is64 ? table.getLong() : table.getInt());
        ByteBuffer entries = table.slice(table.position(), entriesSize).order(ByteOrder.LITTLE_ENDIAN);
        table.position(table.position() + entriesSize);
        int stringsSize = Math.toIntExact(is64 ? table.getLong() : table.getInt());
        ByteBuffer strings = table.slice(table.position(), stringsSize);
        List<String> symbols = new ArrayList<>(entriesSize / (2 * wordSize));
        while (entries.hasRemaining()) {
            int offset = Math.toIntExact(is64 ? entries.getLong() : entries.getInt());
            entries.position(entries.position() + wordSize);
            symbols.add(cString(strings.position(offset)));
        }
        return symbols;
    }

    // Defined global and weak symbols of a 64-bit little-endian ELF object
    private static List<String> elfSymbols(ByteBuffer elf, Path file) {
        if (elf.get(4) != 2 || elf.get(5) != 1) {
            throw new IllegalArgumentException(file + " is not a 64-bit little-endian ELF object");
        }
        int sectionHeaders = Math.toIntExact(elf.getLong(0x28));
        int sectionHeaderSize = elf.getShort(0x3A) & 0xFFFF;
        int sectionCount = elf.getShort(0x3C) & 0xFFFF;
        List<String> symbols = new ArrayList<>();
        for (int i = 0; i < sectionCount; i++) {
            int header = sectionHeaders + i * sectionHeaderSize;
            if (elf.getInt(header + 4) != SHT_SYMTAB) {
                continue;
            }
            int table = Math.toIntExact(elf.getLong(header + 0x18));
            int tableSize = Math.toIntExact(elf.getLong(header + 0x20));
            int entrySize = Math.toIntExact(elf.getLong(header + 0x38));
            int stringsHeader = sectionHeaders + elf.getInt(header + 0x28) * sectionHeaderSize;
            int strings = Math.toIntExact(elf.getLong(stringsHeader + 0x18));
            for (int entry = table; entry < table + tableSize; entry += entrySize) {
                int binding = (elf.get(entry + 4) & 0xFF) >> 4;
                boolean defined = elf.getShort(entry + 6) != 0;
                if (defined && (binding == STB_GLOBAL || binding == STB_WEAK)) {
                    symbols.add(cString(elf.position(strings + elf.getInt(entry))));
                }
            }
        }
        return symbols;
    }

    private static String cString(ByteBuffer buffer) {
        int start = buffer.position();
        while (buffer.get() != 0) {
            // scan to the terminator
        }
        return ascii(buffer, start, buffer.position() - start - 1);
    }

    private static String ascii(ByteBuffer buffer, int offset, int length) {
        byte[] bytes = new byte[length];
        buffer.get(offset, bytes);
        return new String(bytes, StandardCharsets.US_ASCII);
    }

    private ArchiveSymbols() {
    }

}
