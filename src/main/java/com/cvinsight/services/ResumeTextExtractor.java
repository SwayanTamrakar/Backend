package com.cvinsight.services;

import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;

@Service
public class ResumeTextExtractor {

    private static final int MAX_TEXT_LENGTH = 50_000;
    private final Tika tika = new Tika();

    public String extract(MultipartFile file) throws IOException {
        return extract(file.getOriginalFilename(), file.getBytes());
    }

    public String extract(String fileName, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) {
            throw new IOException("Resume file is empty");
        }

        try (ByteArrayInputStream input = new ByteArrayInputStream(bytes)) {
            String text = tika.parseToString(input).replace("\u0000", "").trim();
            if (text.isBlank()) {
                throw new IOException("No readable text found in " + safeName(fileName));
            }
            return text.length() <= MAX_TEXT_LENGTH
                    ? text
                    : text.substring(0, MAX_TEXT_LENGTH);
        } catch (TikaException e) {
            throw new IOException("Could not read text from " + safeName(fileName), e);
        }
    }

    private String safeName(String fileName) {
        return fileName == null || fileName.isBlank() ? "resume" : fileName;
    }
}
