package com.cvinsight.controllers;

import com.cvinsight.dtos.ApplicationResponse;
import com.cvinsight.entities.Application;
import com.cvinsight.entities.User;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.ApplicationRepository;
import com.cvinsight.respositories.UserRepository;
import com.cvinsight.services.ResumeTextExtractor;
import com.cvinsight.services.ScreeningScoreService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class ScreeningController {

    private final ApplicationRepository applicationRepository;
    private final UserRepository userRepository;
    private final ScreeningScoreService screeningScoreService;
    private final ResumeTextExtractor textExtractor;

    @PostMapping(value = "/screening/run", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<List<ApplicationResponse>> run(
            Authentication authentication,
            @RequestParam("jobDescription") String jobDescription,
            @RequestParam("files") MultipartFile[] files
    ) throws Exception {
        User user = currentUser(authentication);
        List<ApplicationResponse> results = new ArrayList<>();

        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) continue;
            String fileName = file.getOriginalFilename() == null ? "resume.txt" : file.getOriginalFilename();
            String text = textExtractor.extract(fileName, file.getBytes());

            ScreeningScoreService.ScoreResult score = screeningScoreService.score(
                    null,
                    jobDescription,
                    text
            );

            String candidateName = fileName.replaceAll("\\.[^.]+$", "").replace('_', ' ').replace('-', ' ');
            Application app = Application.builder()
                    .jobId(null)
                    .candidateName(candidateName)
                    .candidateEmail(user.getEmail())
                    .resumeName(fileName)
                    .score(score.score())
                    .status("Under Review")
                    .flagsCsv(String.join("|", score.flags()))
                    .aiSummary(score.summary())
                    .resumeText(text)
                    .appliedAt(LocalDate.now())
                    .build();
            app = applicationRepository.save(app);
            results.add(toResponse(app));
        }

        results.sort(Comparator.comparingInt(ApplicationResponse::getScore).reversed());
        return ResponseEntity.ok(results);
    }

    @GetMapping("/screening/results")
    public ResponseEntity<List<ApplicationResponse>> results() {
        return ResponseEntity.ok(
                applicationRepository.findAllByOrderByScoreDesc().stream()
                        .map(this::toResponse)
                        .collect(Collectors.toList())
        );
    }

    @GetMapping("/verification/{applicationId}")
    public ResponseEntity<Map<String, Object>> verification(
            @PathVariable Long applicationId,
            @RequestParam(value = "refresh", required = false, defaultValue = "false") boolean refresh
    ) {
        Application app = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Application not found"));

        List<String> flags = flags(app.getFlagsCsv());
        String summary = app.getAiSummary();

        // Never block navigation with Gemini — only re-score when the client asks for refresh.
        if (refresh && app.getResumeText() != null && !app.getResumeText().isBlank()) {
            ScreeningScoreService.ScoreResult refreshed = screeningScoreService.score(
                    null,
                    "",
                    app.getResumeText()
            );
            flags = refreshed.flags().isEmpty() ? flags : refreshed.flags();
            summary = refreshed.summary().isBlank()
                    ? "Verification complete for " + app.getCandidateName()
                    : refreshed.summary();
            app.setFlagsCsv(String.join("|", flags));
            app.setAiSummary(summary);
            if (refreshed.score() > 0) {
                app.setScore(refreshed.score());
            }
            applicationRepository.save(app);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("applicationId", app.getId());
        body.put("candidateName", app.getCandidateName());
        body.put("candidateEmail", app.getCandidateEmail());
        body.put("resumeName", app.getResumeName());
        body.put("score", app.getScore());
        body.put("status", app.getStatus());
        body.put("flags", flags);
        body.put("summary", summary == null || summary.isBlank()
                ? "No AI summary stored yet. Use Re-run verification to analyze this resume."
                : summary);
        return ResponseEntity.ok(body);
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
                .flags(flags(app.getFlagsCsv()))
                .aiSummary(app.getAiSummary())
                .appliedAt(app.getAppliedAt() == null ? LocalDate.now().toString() : app.getAppliedAt().toString())
                .build();
    }

    private List<String> flags(String flagsCsv) {
        if (flagsCsv == null || flagsCsv.isBlank()) return List.of();
        return Arrays.stream(flagsCsv.split("\\|"))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toList());
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
