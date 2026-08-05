package com.cvinsight.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.UUID;

@Service
public class ResumeStorageService {

    private final Path root;

    public ResumeStorageService(
            @Value("${app.resume.storage-dir:uploads/resumes}") String storageDir
    ) throws IOException {
        this.root = Paths.get(storageDir).toAbsolutePath().normalize();
        Files.createDirectories(this.root);
    }

    public Path getRoot() {
        return root;
    }

    public String store(String candidateEmail, MultipartFile file) throws IOException {
        return store(candidateEmail, file.getOriginalFilename(), file.getBytes());
    }

    public String store(String candidateEmail, String originalFilename, byte[] bytes) throws IOException {
        Files.createDirectories(root);
        String original = originalFilename == null || originalFilename.isBlank() ? "resume.bin" : originalFilename;
        String safeOriginal = original.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (safeOriginal.isBlank()) safeOriginal = "resume.bin";
        String emailKey = candidateEmail == null
                ? "unknown"
                : candidateEmail.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
        String storedName = emailKey + "_" + UUID.randomUUID().toString().substring(0, 8) + "_" + safeOriginal;
        Path target = root.resolve(storedName).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Invalid storage path");
        }
        Files.copy(new ByteArrayInputStream(bytes), target, StandardCopyOption.REPLACE_EXISTING);
        return storedName;
    }

    public Path resolve(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            throw new IllegalArgumentException("No file stored for this resume");
        }
        Path path = root.resolve(storagePath).normalize();
        if (!path.startsWith(root) || !Files.exists(path)) {
            throw new IllegalArgumentException("Stored resume file not found");
        }
        return path;
    }

    public void deleteIfPresent(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) return;
        try {
            Path path = root.resolve(storagePath).normalize();
            if (path.startsWith(root)) {
                Files.deleteIfExists(path);
            }
        } catch (IOException ignored) {
            // best-effort cleanup
        }
    }

    public byte[] readBytes(String storagePath) throws IOException {
        return Files.readAllBytes(resolve(storagePath));
    }
}
