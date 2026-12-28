package com.event.tickets.services.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Local file storage")
class LocalFileStorageServiceTest {

    private static final String UNKNOWN = "covers/00000000-0000-0000-0000-000000000000.png";

    @TempDir
    Path temp;
    private Path root;
    private LocalFileStorageService storage;

    @BeforeEach
    void setUp() throws IOException {
        root = temp.resolve("files");
        storage = new LocalFileStorageService(root);
    }

    @Test
    @DisplayName("a saved file can be read after a restart, and is gone after delete")
    void roundTrip() throws IOException {
        String key = storage.save("covers", "png", content("picture"));

        assertThat(key).matches("covers/[0-9a-f-]{36}\\.png");
        try (InputStream in = new LocalFileStorageService(root).open(key).orElseThrow()) {
            assertThat(in).hasContent("picture");
        }

        storage.delete(key);
        assertThat(storage.open(key)).isEmpty();
    }

    @Test
    @DisplayName("a file that does not exist is empty, and deleting it is fine")
    void missingFile() {
        assertThat(storage.open(UNKNOWN)).isEmpty();
        storage.delete(UNKNOWN);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "secret.txt", "../secret.txt", "..\\secret.txt", "covers/../../secret.txt", "/etc/passwd",
            "C:\\Windows\\win.ini", "../00000000-0000-0000-0000-000000000000.png",
            "covers/00000000-0000-0000-0000-000000000000.png\n",
            "covers\\00000000-0000-0000-0000-000000000000.png"})
    @DisplayName("a key that storage did not make is refused")
    void badKeys(String key) throws IOException {
        Path outside = Files.writeString(temp.resolve("secret.txt"), "secret");

        assertThatThrownBy(() -> storage.open(key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.delete(key)).isInstanceOf(IllegalArgumentException.class);
        assertThat(outside).hasContent("secret");
    }

    @ParameterizedTest
    @CsvSource({"..,png", "a/b,png", "a\\b,png", "Covers,png", "'',png", "covers,../png", "covers,p/ng", "covers,''"})
    @DisplayName("a bad folder or extension is refused and nothing is written")
    void badFolderOrExtension(String folder, String extension) throws IOException {
        assertThatThrownBy(() -> storage.save(folder, extension, content("x")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(filesUnder(temp)).isZero();
    }

    @Test
    @DisplayName("an upload that breaks halfway leaves no file behind")
    void brokenStream() throws IOException {
        InputStream broken = new SequenceInputStream(content("first half"), new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("connection lost");
            }
        });

        assertThatThrownBy(() -> storage.save("covers", "png", broken)).isInstanceOf(UncheckedIOException.class);
        assertThat(filesUnder(temp)).isZero();
    }

    @Test
    @DisplayName("the app does not start when the storage folder cannot be used")
    void unusableFolder() throws IOException {
        Path file = Files.writeString(temp.resolve("not-a-folder"), "");

        assertThatThrownBy(() -> new LocalFileStorageService(file)).isInstanceOf(IOException.class);
    }

    private static InputStream content(String text) {
        return new ByteArrayInputStream(text.getBytes());
    }

    private static long filesUnder(Path folder) throws IOException {
        try (Stream<Path> paths = Files.walk(folder)) {
            return paths.filter(Files::isRegularFile).count();
        }
    }
}
