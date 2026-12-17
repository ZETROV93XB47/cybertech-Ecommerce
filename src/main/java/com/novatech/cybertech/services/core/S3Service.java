package com.novatech.cybertech.services.core;

import org.springframework.web.multipart.MultipartFile;

public interface S3Service {
    String uploadFile(MultipartFile file, String folder);
    void deleteFile(String fileUrl);

    /**
     * Stores {@code content} under {@code key} in {@code bucket}, creating the bucket (private, no
     * policy) on first use. Used for documents that must not be public, unlike product images.
     */
    void putObject(String bucket, String key, byte[] content, String contentType);

    /** Bytes of the object {@code key} of {@code bucket}. */
    byte[] getObject(String bucket, String key);
}