package com.cvinsight.controllers;

import com.cvinsight.dtos.ResumeAnalysisResponse;
import com.cvinsight.dtos.ResumeResponse;
import com.cvinsight.entities.Application;
import com.cvinsight.entities.Job;
import com.cvinsight.entities.Resume;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.ApplicationRepository;
import com.cvinsight.respositories.JobRepository;
import com.cvinsight.respositories.ResumeRepository;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.services.ResumeStorageService;
import com.cvinsight.services.ResumeTextExtractor;
import com.cvinsight.services.ScreeningScoreService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/resumes")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class RecruiterResumeController {

    private final ResumeRepository resumeRepository;
    private final ResumeStorageService storageService;
    private final ResumeTextExtractor textExtractor;
    private final ScreeningScoreService screeningScoreService;
    private final JobRepository jobRepository;
    private final UserRepository userRepository;
    private final ApplicationRepository applicationRepository;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @GetMapping
    public ResponseEntity<List<ResumeResponse>> listAll() {
        List<ResumeResponse> list = resumeRepository.findAll().stream()
                .sorted(Comparator.comparing(Resume::getUploadedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toResponse)
                .collect(Collectors.toList());
        return ResponseEntity.ok(list);
    }

    @PostMapping("/analyze")
    public ResponseEntity<List<ResumeAnalysisResponse>> analyzeAll(
            Authentication authentication,
            @RequestParam(required = false) Long jobId
    ) {
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        Job job = jobId == null ? null : jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));

        if (job != null
                && user.getRole() == Role.RECRUITER
                && !user.getEmail().equalsIgnoreCase(job.getPostedByEmail())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your job posting");
        }

        if (!screeningScoreService.isGeminiConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Gemini API key is not configured. Set gemini_api_key or add gemini.api.key in application-local.properties, then restart the backend."
            );
        }

        List<Application> jobApplications = job == null
                ? List.of()
                : applicationRepository.findByJobId(job.getId());

        List<ResumeAnalysisResponse> results = resumeRepository.findAll().stream()
                .filter(resume -> resume.getStoragePath() != null && !resume.getStoragePath().isBlank())
                .filter(resume -> job == null || jobApplications.stream().anyMatch(application ->
                        application.getCandidateEmail().equalsIgnoreCase(resume.getCandidateEmail())
                                && (application.getResumeName() == null
                                || application.getResumeName().isBlank()
                                || application.getResumeName().equals(resume.getFileName()))
                ))
                .map(resume -> analyze(resume, job))
                .sorted(Comparator.comparingInt(ResumeAnalysisResponse::getScore).reversed())
                .toList();
        return ResponseEntity.ok(results);
    }

    @GetMapping("/{id:\\d+}")
    public ResponseEntity<ResumeResponse> getOne(@PathVariable Long id) {
        Resume resume = resumeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));
        return ResponseEntity.ok(toResponse(resume));
    }

    @GetMapping("/{id:\\d+}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long id) throws Exception {
        Resume resume = resumeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));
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

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        Resume resume = resumeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Resume not found"));

        boolean wasPrimary = resume.isPrimaryResume();
        String candidateEmail = resume.getCandidateEmail();

        storageService.deleteIfPresent(resume.getStoragePath());
        resumeRepository.delete(resume);

        if (wasPrimary && candidateEmail != null && !candidateEmail.isBlank()) {
            resumeRepository.findFirstByCandidateEmailIgnoreCaseOrderByUploadedAtDesc(candidateEmail)
                    .ifPresent(next -> {
                        next.setPrimaryResume(true);
                        resumeRepository.save(next);
                    });
        }

        return ResponseEntity.noContent().build();
    }

    private ResumeResponse toResponse(Resume r) {
        return ResumeResponse.builder()
                .id(r.getId())
                .fileName(r.getFileName())
                .candidateEmail(r.getCandidateEmail())
                .candidateName(r.getCandidateName() == null || r.getCandidateName().isBlank()
                        ? r.getCandidateEmail()
                        : r.getCandidateName())
                .uploadedAt(r.getUploadedAt() == null ? "" : r.getUploadedAt().format(FMT))
                .hasFile(r.getStoragePath() != null && !r.getStoragePath().isBlank())
                .primaryResume(r.isPrimaryResume())
                .build();
    }

    private ResumeAnalysisResponse analyze(Resume resume, Job job) {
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

            ScreeningScoreService.ScoreResult result =
                    screeningScoreService.scoreWithGeminiRequired(
                            job == null ? null : job.getSkillsCsv(),
                            job == null ? "" : job.getQualifications(),
                            text
                    );

            return ResumeAnalysisResponse.builder()
                    .resumeId(resume.getId())
                    .jobId(job == null ? null : job.getId())
                    .fileName(resume.getFileName())
                    .candidateName(resume.getCandidateName())
                    .candidateEmail(resume.getCandidateEmail())
                    .score(result.score())
                    .flags(result.flags())
                    .aiSummary(result.summary())
                    .build();
        } catch (Exception ex) {
            return ResumeAnalysisResponse.builder()
                    .resumeId(resume.getId())
                    .jobId(job == null ? null : job.getId())
                    .fileName(resume.getFileName())
                    .candidateName(resume.getCandidateName())
                    .candidateEmail(resume.getCandidateEmail())
                    .score(0)
                    .flags(List.of("Analysis failed"))
                    .aiSummary("Could not analyze this resume: " + ex.getMessage())
                    .build();
        }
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
}
