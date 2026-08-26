package com.cvinsight.controllers;

import com.cvinsight.dtos.ResumeAnalysisResponse;
import com.cvinsight.dtos.ResumeResponse;
import com.cvinsight.entities.Resume;
import com.cvinsight.entities.User;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.ResumeRepository;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.services.ResumeStorageService;
import com.cvinsight.services.ResumeTextExtractor;
import com.cvinsight.services.ScreeningScoreService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/candidate")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class CandidateResumeController {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ResumeRepository resumeRepository;
    private final UserRepository userRepository;
    private final ResumeStorageService storageService;
    private final ResumeTextExtractor textExtractor;
    private final ScreeningScoreService screeningScoreService;

    @GetMapping("/resumes")
    public ResponseEntity<List<ResumeResponse>> listResumes(Authentication authentication) {
        User user = ensureUser(authentication);
        List<ResumeResponse> list = resumeRepository
                .findAllByCandidateEmailIgnoreCaseOrderByPrimaryResumeDescUploadedAtDesc(user.getEmail())
                .stream()
                .map(this::toResponse)
                .toList();
        return ResponseEntity.ok(list);
    }

    /** Primary resume only — kept for older callers / hero readiness checks. */
    @GetMapping("/resume")
    public ResponseEntity<ResumeResponse> getPrimaryResume(Authentication authentication) {
        User user = ensureUser(authentication);
        return resolvePrimary(user.getEmail())
                .map(r -> ResponseEntity.ok(toResponse(r)))
                .orElseGet(() -> ResponseEntity.ok(
                        ResumeResponse.builder().fileName(null).hasFile(false).primaryResume(false).build()));
    }

    @PostMapping(value = "/resumes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResumeResponse> upload(
            Authentication authentication,
            @RequestParam("file") MultipartFile file
    ) {
        User user = ensureUser(authentication);
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Resume file is required");
        }

        String email = user.getEmail();

        String originalName = file.getOriginalFilename() == null ? "resume.pdf" : file.getOriginalFilename();

        try {
            byte[] bytes = file.getBytes();
            String extracted;
            try {
                extracted = textExtractor.extract(originalName, bytes);
            } catch (Exception ex) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Could not read resume text. Upload a text-based PDF, DOC, DOCX, or TXT file."
                );
            }

            // One resume per candidate: replace any existing files.
            List<Resume> existing = resumeRepository
                    .findAllByCandidateEmailIgnoreCaseOrderByPrimaryResumeDescUploadedAtDesc(email);
            for (Resume old : existing) {
                storageService.deleteIfPresent(old.getStoragePath());
                resumeRepository.delete(old);
            }

            String stored = storageService.store(email, originalName, bytes);

            Resume resume = Resume.builder()
                    .candidateEmail(email)
                    .candidateName(
                            user.getUsername() == null || user.getUsername().isBlank()
                                    ? email
                                    : user.getUsername())
                    .fileName(originalName)
                    .extractedText(extracted)
                    .storagePath(stored)
                    .primaryResume(true)
                    .uploadedAt(LocalDateTime.now())
                    .build();
            resume = resumeRepository.save(resume);

            log.info("Stored resume {} for {} at {}", resume.getId(), email, stored);
            return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(resume));
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Resume upload failed for {}: {}", email, ex.getMessage(), ex);
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not save resume: " + ex.getMessage()
            );
        }
    }

    /** Back-compat: old single-upload endpoint. */
    @PostMapping(value = "/resume", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResumeResponse> uploadLegacy(
            Authentication authentication,
            @RequestParam("file") MultipartFile file
    ) {
        return upload(authentication, file);
    }

    @PatchMapping("/resumes/{id}/primary")
    public ResponseEntity<List<ResumeResponse>> setPrimary(
            Authentication authentication,
            @PathVariable Long id
    ) {
        User user = ensureUser(authentication);
        Resume target = resumeRepository.findByIdAndCandidateEmailIgnoreCase(id, user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));
        target.setPrimaryResume(true);
        resumeRepository.save(target);
        return ResponseEntity.ok(List.of(toResponse(target)));
    }

    @DeleteMapping("/resumes/{id}")
    public ResponseEntity<Void> deleteResume(
            Authentication authentication,
            @PathVariable Long id
    ) {
        User user = ensureUser(authentication);
        Resume resume = resumeRepository.findByIdAndCandidateEmailIgnoreCase(id, user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));

        storageService.deleteIfPresent(resume.getStoragePath());
        resumeRepository.delete(resume);

        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/resume")
    public ResponseEntity<Void> deleteAllLegacy(Authentication authentication) {
        User user = ensureUser(authentication);
        List<Resume> all = resumeRepository
                .findAllByCandidateEmailIgnoreCaseOrderByPrimaryResumeDescUploadedAtDesc(user.getEmail());
        for (Resume resume : all) {
            storageService.deleteIfPresent(resume.getStoragePath());
            resumeRepository.delete(resume);
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/resumes/{id}/download")
    public ResponseEntity<byte[]> download(
            Authentication authentication,
            @PathVariable Long id
    ) throws Exception {
        User user = ensureUser(authentication);
        Resume resume = resumeRepository.findByIdAndCandidateEmailIgnoreCase(id, user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));
        return fileResponse(resume);
    }

    /**
     * Candidate self-check: AI reviews their uploaded resume (optional target role / JD).
     */
    @PostMapping("/resumes/{id}/analyze")
    public ResponseEntity<ResumeAnalysisResponse> analyzeOwnResume(
            Authentication authentication,
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body
    ) {
        User user = ensureUser(authentication);
        Resume resume = resumeRepository.findByIdAndCandidateEmailIgnoreCase(id, user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));

        if (resume.getStoragePath() == null || resume.getStoragePath().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Resume file is missing. Upload again.");
        }

        String targetRole = body == null ? "" : body.getOrDefault("targetRole", "");
        String jobDescription = body == null ? "" : body.getOrDefault("jobDescription", "");
        if (targetRole == null) targetRole = "";
        if (jobDescription == null) jobDescription = "";

        try {
            String text = resume.getExtractedText();
            if (text == null || text.isBlank() || text.startsWith("Stored file:")) {
                text = textExtractor.extract(
                        resume.getFileName(),
                        storageService.readBytes(resume.getStoragePath())
                );
                resume.setExtractedText(text);
                resumeRepository.save(resume);
            }

            String context = jobDescription.isBlank()
                    ? (targetRole.isBlank()
                        ? "General professional resume quality review for job applications."
                        : "Target role: " + targetRole)
                    : jobDescription;
            String skillsHint = targetRole.isBlank() ? null : targetRole;

            ScreeningScoreService.ScoreResult result = screeningScoreService.isGeminiConfigured()
                    ? screeningScoreService.scoreWithGeminiRequired(skillsHint, context, text)
                    : screeningScoreService.score(skillsHint, context, text);

            return ResponseEntity.ok(ResumeAnalysisResponse.builder()
                    .resumeId(resume.getId())
                    .jobId(null)
                    .fileName(resume.getFileName())
                    .candidateName(resume.getCandidateName())
                    .candidateEmail(resume.getCandidateEmail())
                    .score(result.score())
                    .flags(result.flags())
                    .aiSummary(result.summary())
                    .build());
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage());
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Candidate resume AI check failed for {}: {}", user.getEmail(), ex.getMessage(), ex);
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not analyze resume: " + ex.getMessage()
            );
        }
    }

    @GetMapping("/resume/download")
    public ResponseEntity<byte[]> downloadPrimary(Authentication authentication) throws Exception {
        User user = ensureUser(authentication);
        Resume resume = resolvePrimary(user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("No resume uploaded"));
        return fileResponse(resume);
    }

    private java.util.Optional<Resume> resolvePrimary(String email) {
        return resumeRepository.findFirstByCandidateEmailIgnoreCaseAndPrimaryResumeTrue(email)
                .or(() -> resumeRepository.findFirstByCandidateEmailIgnoreCaseOrderByUploadedAtDesc(email));
    }

    private ResponseEntity<byte[]> fileResponse(Resume resume) throws Exception {
        if (resume.getStoragePath() == null || resume.getStoragePath().isBlank()) {
            throw new ResourceNotFoundException("Resume file not found in storage");
        }
        byte[] bytes = storageService.readBytes(resume.getStoragePath());
        String fileName = resume.getFileName() == null ? "resume" : resume.getFileName();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(mediaTypeFor(fileName))
                .body(bytes);
    }

    private MediaType mediaTypeFor(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".pdf")) return MediaType.APPLICATION_PDF;
        if (lower.endsWith(".docx")) {
            return MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        }
        if (lower.endsWith(".doc")) return MediaType.parseMediaType("application/msword");
        return MediaType.APPLICATION_OCTET_STREAM;
    }

    private ResumeResponse toResponse(Resume r) {
        return ResumeResponse.builder()
                .id(r.getId())
                .fileName(r.getFileName())
                .candidateEmail(r.getCandidateEmail())
                .candidateName(r.getCandidateName())
                .uploadedAt(r.getUploadedAt() == null ? "" : r.getUploadedAt().format(FMT))
                .hasFile(r.getStoragePath() != null && !r.getStoragePath().isBlank())
                .primaryResume(r.isPrimaryResume())
                .build();
    }

    private User ensureUser(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Not authenticated");
        }
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
