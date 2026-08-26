package com.cvinsight.controllers;

import com.cvinsight.dtos.ApplicationResponse;
import com.cvinsight.dtos.UpdateApplicationStatusRequest;
import com.cvinsight.entities.Application;
import com.cvinsight.entities.Job;
import com.cvinsight.entities.Notification;
import com.cvinsight.entities.Resume;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.ApplicationRepository;
import com.cvinsight.respositories.JobRepository;
import com.cvinsight.respositories.NotificationRepository;
import com.cvinsight.respositories.ResumeRepository;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.services.ScreeningScoreService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class ApplicationController {

    private final ApplicationRepository applicationRepository;
    private final JobRepository jobRepository;
    private final UserRepository userRepository;
    private final ResumeRepository resumeRepository;
    private final NotificationRepository notificationRepository;
    private final ScreeningScoreService screeningScoreService;

    @GetMapping("/applications")
    public ResponseEntity<List<ApplicationResponse>> listApplications(
            Authentication authentication,
            @RequestParam(required = false) Long jobId
    ) {
        User user = currentUser(authentication);
        List<Application> apps;
        if (user.getRole() == Role.CANDIDATE) {
            apps = applicationRepository.findByCandidateEmailIgnoreCase(user.getEmail());
        } else if (jobId != null) {
            apps = applicationRepository.findByJobId(jobId);
        } else {
            apps = applicationRepository.findAll();
        }
        apps = apps.stream()
                .sorted(Comparator.comparing(Application::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        return ResponseEntity.ok(apps.stream().map(this::toResponse).collect(Collectors.toList()));
    }

    @PatchMapping("/applications/{id}")
    public ResponseEntity<ApplicationResponse> updateStatus(
            Authentication authentication,
            @PathVariable Long id,
            @RequestBody UpdateApplicationStatusRequest request
    ) {
        User user = currentUser(authentication);
        if (user.getRole() == Role.CANDIDATE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Candidates cannot update application status");
        }
        Application app = applicationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found"));
        if (request.getStatus() == null || request.getStatus().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status is required");
        }
        app.setStatus(request.getStatus().trim());
        app = applicationRepository.save(app);

        notify(app.getCandidateEmail(),
                "Application status updated",
                "Your application status is now: " + app.getStatus() + ".");

        return ResponseEntity.ok(toResponse(app));
    }

    @PostMapping("/applications/analyze")
    public ResponseEntity<List<ApplicationResponse>> analyzeResumes(Authentication authentication) {
        User user = currentUser(authentication);
        if (user.getRole() == Role.CANDIDATE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only recruiters can analyze rankings");
        }

        if (!screeningScoreService.isGeminiConfigured()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Gemini API key is not configured. Set gemini_api_key or add gemini.api.key in application-local.properties, then restart the backend."
            );
        }

        List<Application> applications = applicationRepository.findAll().stream()
                .filter(app -> canManage(user, app))
                .map(this::analyze)
                .sorted(Comparator.comparingInt(Application::getScore).reversed())
                .toList();

        return ResponseEntity.ok(applications.stream().map(this::toResponse).toList());
    }

    @PostMapping("/jobs/{jobId}/apply")
    public ResponseEntity<ApplicationResponse> apply(
            Authentication authentication,
            @PathVariable Long jobId,
            @RequestParam(required = false) Long resumeId
    ) {
        User user = currentUser(authentication);
        if (user.getRole() != Role.CANDIDATE && user.getRole() != Role.ADMIN && user.getRole() != Role.RECRUITER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only candidates can apply");
        }

        Job job = jobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));
        if (!"Open".equalsIgnoreCase(job.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This job is closed");
        }

        // Allow re-apply only when the previous attempt was rejected.
        List<Application> existingForJob = applicationRepository.findByCandidateEmailIgnoreCase(user.getEmail()).stream()
                .filter(a -> jobId.equals(a.getJobId()))
                .toList();

        Application appToUpdate = null;
        if (!existingForJob.isEmpty()) {
            appToUpdate = existingForJob.stream()
                    .max(Comparator.comparing(Application::getId))
                    .orElse(existingForJob.get(0));

            if (!"Rejected".equalsIgnoreCase(appToUpdate.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "You already applied to this job.");
            }
        }

        Resume resume = resolveResumeForApply(user.getEmail(), resumeId);
        String resumeName = resume.getFileName();
        String resumeText = resume.getExtractedText();
        if (resumeText == null || resumeText.isBlank() || resumeText.startsWith("Stored file:")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Re-upload your resume so it can be analyzed before applying."
            );
        }

        ScreeningScoreService.ScoreResult scoreResult = geminiScore(
                job.getSkillsCsv(),
                job.getQualifications(),
                resumeText
        );

        int score = scoreResult.score();
        boolean shortlistEligible = score >= 40;
        String status = shortlistEligible ? "Shortlisted" : "Under Review";
        List<String> flags = shortlistEligible
                ? List.of()
                : withSuspiciousFlag(scoreResult.flags(), score);
        String summary = scoreResult.summary();
        if (!shortlistEligible && (summary == null || summary.isBlank())) {
            summary = "Match score " + score + "% is below 40%. Routed to suspicious resume review.";
        } else if (!shortlistEligible) {
            summary = summary + " Routed to suspicious resume review (score below 40%).";
        } else if (summary == null || summary.isBlank()) {
            summary = "Match score " + score + "%. Automatically shortlisted.";
        } else {
            summary = summary + " Automatically shortlisted (score 40% or higher).";
        }

        if (appToUpdate != null) {
            appToUpdate.setResumeName(resumeName);
            appToUpdate.setScore(score);
            appToUpdate.setStatus(status);
            appToUpdate.setFlagsCsv(String.join("|", flags));
            appToUpdate.setAiSummary(summary);
            appToUpdate.setResumeText(resumeText == null ? "" : resumeText);
            appToUpdate.setAppliedAt(LocalDate.now());
            appToUpdate.setCandidateName(user.getUsername() == null ? user.getEmail() : user.getUsername());

            appToUpdate = applicationRepository.save(appToUpdate);
            notify(user.getEmail(),
                    shortlistEligible ? "Application shortlisted" : "Application needs review",
                    shortlistEligible
                            ? "Your application for " + job.getTitle() + " scored " + score
                            + "% and was shortlisted."
                            : "Your application for " + job.getTitle() + " scored " + score
                            + "% and was sent for suspicious resume review.");

            return ResponseEntity.status(HttpStatus.OK).body(toResponse(appToUpdate));
        }

        Application app = Application.builder()
                .jobId(job.getId())
                .candidateName(user.getUsername() == null ? user.getEmail() : user.getUsername())
                .candidateEmail(user.getEmail())
                .resumeName(resumeName)
                .score(score)
                .status(status)
                .flagsCsv(String.join("|", flags))
                .aiSummary(summary)
                .resumeText(resumeText == null ? "" : resumeText)
                .appliedAt(LocalDate.now())
                .build();
        app = applicationRepository.save(app);

        notify(user.getEmail(),
                shortlistEligible ? "Application shortlisted" : "Application needs review",
                shortlistEligible
                        ? "Your application for " + job.getTitle() + " scored " + score
                        + "% and was shortlisted."
                        : "Your application for " + job.getTitle() + " scored " + score
                        + "% and was sent for suspicious resume review.");

        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(app));
    }

    private List<String> withSuspiciousFlag(List<String> aiFlags, int score) {
        List<String> flags = new java.util.ArrayList<>();
        flags.add("Suspicious resume — match score below 40% (" + score + "%)");
        if (aiFlags != null) {
            for (String flag : aiFlags) {
                if (flag != null && !flag.isBlank() && flags.stream().noneMatch(f -> f.equalsIgnoreCase(flag))) {
                    flags.add(flag.trim());
                }
            }
        }
        return flags;
    }

    private ApplicationResponse toResponse(Application app) {
        return ApplicationResponse.builder()
                .id(app.getId())
                .jobId(app.getJobId())
                .candidateName(app.getCandidateName())
                .candidateEmail(app.getCandidateEmail())
                .resumeName(app.getResumeName())
                .score(app.getScore())
                .status(app.getStatus())
                .flags(csvToFlags(app.getFlagsCsv()))
                .aiSummary(app.getAiSummary())
                .appliedAt(app.getAppliedAt() == null ? LocalDate.now().toString() : app.getAppliedAt().toString())
                .build();
    }

    private Application analyze(Application app) {
        Job job = app.getJobId() == null ? null : jobRepository.findById(app.getJobId()).orElse(null);
        Resume resume = resumeRepository
                .findFirstByCandidateEmailIgnoreCaseAndPrimaryResumeTrue(app.getCandidateEmail())
                .or(() -> resumeRepository.findFirstByCandidateEmailIgnoreCaseOrderByUploadedAtDesc(app.getCandidateEmail()))
                .orElse(null);
        String resumeText = resume == null ? app.getResumeText() : resume.getExtractedText();

        ScreeningScoreService.ScoreResult result = geminiScore(
                job == null ? null : job.getSkillsCsv(),
                job == null ? "" : job.getQualifications(),
                resumeText
        );

        app.setResumeName(resume != null ? resume.getFileName() : app.getResumeName());
        app.setResumeText(resumeText == null ? "" : resumeText);
        app.setScore(result.score());
        app.setFlagsCsv(String.join("|", result.flags()));
        app.setAiSummary(result.summary());
        return applicationRepository.save(app);
    }

    private Resume resolveResumeForApply(String email, Long resumeId) {
        if (resumeId != null) {
            return resumeRepository.findByIdAndCandidateEmailIgnoreCase(resumeId, email)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Selected resume was not found."
                    ));
        }
        return resumeRepository.findFirstByCandidateEmailIgnoreCaseAndPrimaryResumeTrue(email)
                .or(() -> resumeRepository.findFirstByCandidateEmailIgnoreCaseOrderByUploadedAtDesc(email))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Upload a readable resume before applying."
                ));
    }

    private ScreeningScoreService.ScoreResult geminiScore(
            String skills,
            String qualifications,
            String resumeText
    ) {
        try {
            return screeningScoreService.scoreWithGeminiRequired(skills, qualifications, resumeText);
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Gemini could not analyze the resume. Check the API key and try again.",
                    ex
            );
        }
    }

    private boolean canManage(User user, Application app) {
        if (user.getRole() == Role.ADMIN) return true;
        if (app.getJobId() == null) return false;
        return jobRepository.findById(app.getJobId())
                .map(job -> user.getEmail().equalsIgnoreCase(job.getPostedByEmail()))
                .orElse(false);
    }

    private List<String> csvToFlags(String flagsCsv) {
        if (flagsCsv == null || flagsCsv.isBlank()) return List.of();
        return Arrays.stream(flagsCsv.split("\\|"))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toList());
    }

    private void notify(String email, String title, String body) {
        notificationRepository.save(Notification.builder()
                .recipientEmail(email)
                .title(title)
                .body(body)
                .readFlag(false)
                .build());
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
