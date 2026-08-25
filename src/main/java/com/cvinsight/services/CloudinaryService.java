package com.cvinsight.services;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class CloudinaryService {

    private final Cloudinary cloudinary;

    @Value("${cloudinary.folder:cv-insight/avatars}")
    private String folder;

    public boolean isConfigured() {
        return isReal(cloudinary.config.cloudName)
                && isReal(cloudinary.config.apiKey)
                && isReal(cloudinary.config.apiSecret);
    }

    public UploadResult uploadAvatar(String imageDataUri, String userKey) {
        requireConfigured();
        try {
            Map<?, ?> result = cloudinary.uploader().upload(
                    imageDataUri,
                    ObjectUtils.asMap(
                            "folder", folder,
                            "public_id", "user_" + sanitize(userKey),
                            "overwrite", true,
                            "invalidate", true,
                            "resource_type", "image",
                            "transformation", ObjectUtils.asMap(
                                    "width", 400,
                                    "height", 400,
                                    "crop", "fill",
                                    "gravity", "face",
                                    "quality", "auto",
                                    "fetch_format", "auto"
                            )
                    )
            );
            String url = stringVal(result.get("secure_url"));
            String publicId = stringVal(result.get("public_id"));
            if (url == null || publicId == null) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY,
                        "Cloudinary upload returned an incomplete response"
                );
            }
            return new UploadResult(url, publicId);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Could not upload profile photo: " + ex.getMessage()
            );
        }
    }

    public void deleteByPublicId(String publicId) {
        if (publicId == null || publicId.isBlank() || !isConfigured()) {
            return;
        }
        try {
            cloudinary.uploader().destroy(publicId, ObjectUtils.asMap("invalidate", true));
        } catch (Exception ignored) {
            // Best-effort cleanup — DB fields are cleared regardless.
        }
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Cloudinary is not configured. Add cloudinary.cloud-name, cloudinary.api-key, and cloudinary.api-secret to application-local.properties."
            );
        }
    }

    private boolean isReal(String value) {
        return value != null
                && !value.isBlank()
                && !value.startsWith("${")
                && !value.contains("YOUR_")
                && !value.contains("placeholder");
    }

    private String sanitize(String value) {
        return value == null ? "unknown" : value.replaceAll("[^a-zA-Z0-9_-]", "_");
    }

    private String stringVal(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    public record UploadResult(String secureUrl, String publicId) {}
}
