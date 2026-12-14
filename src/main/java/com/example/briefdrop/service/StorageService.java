package com.example.briefdrop.service;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * Abstraction over the underlying blob/file storage backend.
 *
 * <p>Implementations return a storage key which is persisted on
 * {@code UploadedFile.filePath}. For the local backend this key is a file
 * name relative to the configured upload directory; for the R2 backend it is
 * the object key inside the bucket.</p>
 */
public interface StorageService {

    /**
     * Persist the given upload and return the storage key to save in the DB.
     */
    String store(MultipartFile file, String safeFilename) throws IOException;

    /**
     * Resolve a storage key to a downloadable resource.
     */
    Resource loadAsResource(String storageKey) throws IOException;

    /**
     * Read the raw bytes for the given storage key.
     */
    byte[] loadBytes(String storageKey) throws IOException;

    /**
     * Open a streaming input for the given storage key. Callers are responsible
     * for closing the returned stream.
     */
    InputStream openStream(String storageKey) throws IOException;

    /**
     * Whether an object/file exists for the given storage key.
     */
    boolean exists(String storageKey);

    /**
     * Remove the stored object for the given key. Implementations must be
     * tolerant of missing objects and must never throw.
     */
    void delete(String storageKey);
}
