package com.example.briefdrop.service;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Stores uploads on the local filesystem under {@code briefdrop.upload.dir}.
 *
 * <p>New records store a bare file name (relative key). Legacy records may
 * contain an absolute path written by the previous implementation, so all
 * lookups transparently support both forms.</p>
 */
@Service
@ConditionalOnProperty(name = "briefdrop.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalStorageService implements StorageService {

    private static final Logger log = LoggerFactory.getLogger(LocalStorageService.class);

    private final Path uploadRoot;

    public LocalStorageService(@Value("${briefdrop.upload.dir:uploads}") String uploadDir) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
    }

    @PostConstruct
    public void init() throws IOException {
        Files.createDirectories(uploadRoot);
    }

    @Override
    public String store(MultipartFile file, String safeFilename) throws IOException {
        String filename = UUID.randomUUID() + "_" + safeFilename;
        Path dest = uploadRoot.resolve(filename).normalize();

        if (!dest.toAbsolutePath().normalize().startsWith(uploadRoot)) {
            throw new IOException("Invalid file path: " + filename);
        }

        Files.createDirectories(dest.getParent());
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
        }
        return filename;
    }

    @Override
    public String storeBytes(byte[] bytes, String safeFilename) throws IOException {
        String filename = UUID.randomUUID() + "_" + safeFilename;
        Path dest = uploadRoot.resolve(filename).normalize();

        if (!dest.toAbsolutePath().normalize().startsWith(uploadRoot)) {
            throw new IOException("Invalid file path: " + filename);
        }

        Files.createDirectories(dest.getParent());
        Files.write(dest, bytes == null ? new byte[0] : bytes);
        return filename;
    }

    @Override
    public Resource loadAsResource(String storageKey) throws IOException {
        Path path = resolve(storageKey);
        if (!Files.exists(path) || !Files.isReadable(path)) {
            throw new NoSuchFileException(storageKey);
        }
        return new FileSystemResource(path);
    }

    @Override
    public byte[] loadBytes(String storageKey) throws IOException {
        Path path = resolve(storageKey);
        if (!Files.exists(path) || !Files.isReadable(path)) {
            throw new NoSuchFileException(storageKey);
        }
        return Files.readAllBytes(path);
    }

    @Override
    public InputStream openStream(String storageKey) throws IOException {
        Path path = resolve(storageKey);
        if (!Files.exists(path) || !Files.isReadable(path)) {
            throw new NoSuchFileException(storageKey);
        }
        return Files.newInputStream(path);
    }

    @Override
    public boolean exists(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return false;
        }
        try {
            return Files.exists(resolve(storageKey));
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public void delete(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            Path stored = Paths.get(storageKey);
            // Legacy records may hold an absolute path; new ones are relative keys.
            Path target = stored.isAbsolute()
                ? stored.toAbsolutePath().normalize()
                : uploadRoot.resolve(storageKey).normalize();

            // Path traversal guard: never touch anything outside the upload root,
            // even when a legacy key is itself an absolute path.
            if (!target.startsWith(uploadRoot)) {
                log.warn("Refusing to delete file outside upload root: {}", storageKey);
                return;
            }

            if (Files.deleteIfExists(target)) {
                log.debug("Deleted upload file: {}", target);
            }
        } catch (Exception e) {
            // Missing or locked files must not fail the delete transaction.
            log.warn("Could not delete upload file {}: {}", storageKey, e.getMessage());
        }
    }

    /**
     * Resolve a stored key to a concrete file path, supporting both relative
     * file names (new format) and legacy absolute paths.
     */
    private Path resolve(String storageKey) throws IOException {        if (storageKey == null || storageKey.isBlank()) {
            throw new NoSuchFileException(String.valueOf(storageKey));
        }

        Path stored = Paths.get(storageKey);

        // Legacy records stored an absolute path (typically inside the upload dir).
        // Absolute paths must still resolve inside the upload root.
        if (stored.isAbsolute()) {
            Path absolute = stored.toAbsolutePath().normalize();
            if (!absolute.startsWith(uploadRoot)) {
                throw new IOException("Invalid storage key: " + storageKey);
            }
            return absolute;
        }

        // New records store a file name relative to the upload root.
        Path resolved = uploadRoot.resolve(storageKey).normalize();
        if (!resolved.startsWith(uploadRoot)) {
            throw new IOException("Invalid storage key: " + storageKey);
        }
        return resolved;
    }
}
