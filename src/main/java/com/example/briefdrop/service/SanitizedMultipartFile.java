package com.example.briefdrop.service;

import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/**
 * Immutable {@link MultipartFile} view over sanitized bytes. Metadata such as
 * the original filename and content type are delegated to the original upload,
 * while the stored content is always the sanitized byte array.
 */
public class SanitizedMultipartFile implements MultipartFile {

    private final MultipartFile delegate;
    private final byte[] content;

    public SanitizedMultipartFile(MultipartFile delegate, byte[] content) {
        this.delegate = delegate;
        this.content = content == null ? new byte[0] : content.clone();
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public String getOriginalFilename() {
        return delegate.getOriginalFilename();
    }

    @Override
    public String getContentType() {
        return delegate.getContentType();
    }

    @Override
    public boolean isEmpty() {
        return content.length == 0;
    }

    @Override
    public long getSize() {
        return content.length;
    }

    @Override
    public byte[] getBytes() throws IOException {
        return content.clone();
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return new ByteArrayInputStream(content);
    }

    @Override
    public void transferTo(File dest) throws IOException, IllegalStateException {
        Files.write(dest.toPath(), content);
    }
}
