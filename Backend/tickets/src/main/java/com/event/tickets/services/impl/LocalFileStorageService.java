package com.event.tickets.services.impl;

import com.event.tickets.services.FileStorageService;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** Keeps files in one private folder on this server. */
@Service
public final class LocalFileStorageService implements FileStorageService {

    // The only shape a key can have, so a key can never point outside the storage folder.
    private static final Pattern KEY = Pattern.compile(
            "[a-z0-9-]{1,50}/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.[a-z0-9]{1,10}");

    private final Path root;

    public LocalFileStorageService(@Value("${app.storage.dir}") Path root) throws IOException {
        this.root = Files.createDirectories(root.toAbsolutePath());
        if (!Files.isWritable(this.root)) {
            throw new IOException("The file storage folder is not writable: " + this.root);
        }
    }

    @Override
    public String save(String folder, String extension, InputStream content) {
        String key = folder + "/" + UUID.randomUUID() + "." + extension;
        Path target = resolve(key);
        try {
            Path temp = Files.createTempFile(root, "save-", ".tmp");
            try {
                Files.copy(content, temp, StandardCopyOption.REPLACE_EXISTING);
                Files.createDirectories(root.resolve(folder));
                // Moved only when complete, so a failed save never leaves half a file under a key.
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save a file", e);
        }
        return key;
    }

    @Override
    public Optional<InputStream> open(String key) {
        try {
            return Optional.of(Files.newInputStream(resolve(key)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not open a stored file", e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete a stored file", e);
        }
    }

    private Path resolve(String key) {
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Not a valid file key");
        }
        return root.resolve(key);
    }
}
