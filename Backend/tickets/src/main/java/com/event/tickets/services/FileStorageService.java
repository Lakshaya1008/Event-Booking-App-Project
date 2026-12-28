package com.event.tickets.services;

import java.io.InputStream;
import java.util.Optional;

/**
 * Private file storage. Callers check who may read or write a file, and its size and type.
 * Files do not roll back with the database: save the file first, then the row that holds its key.
 */
public interface FileStorageService {

    /** Stores the content and returns its key. The caller closes the stream. */
    String save(String folder, String extension, InputStream content);

    /** The caller closes the stream. Empty if there is no such file. */
    Optional<InputStream> open(String key);

    /** Does nothing if there is no such file. */
    void delete(String key);
}
