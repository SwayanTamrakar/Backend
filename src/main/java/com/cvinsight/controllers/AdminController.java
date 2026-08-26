package com.cvinsight.controllers;

import com.cvinsight.dtos.SessionResponse;
import com.cvinsight.dtos.admin.*;
import com.cvinsight.entities.*;
import com.cvinsight.entities.enums.AuthProvider;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.*;
import com.cvinsight.security.PasswordPolicy;
import com.cvinsight.services.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.apache.coyote.BadRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/admin")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class AdminController {

    private final UserRepository userRepository;
    private final AdminActivityRepository activityRepository;
    private final AppSettingsRepository settingsRepository;
    private final ApplicationRepository applicationRepository;
    private final JobRepository jobRepository;
    private final ResumeRepository resumeRepository;
    private final PasswordEncoder passwordEncoder;
    private final SessionService sessionService;

    @GetMapping("/users")
    public ResponseEntity<List<AdminUserResponse>> listUsers() {
        return ResponseEntity.ok(userRepository.findAll().stream()
                .map(this::toAdminUser)
                .collect(Collectors.toList()));
    }

    @GetMapping("/sessions")
    public ResponseEntity<List<SessionResponse>> listSessions(
            @RequestParam(defaultValue = "false") boolean activeOnly,
            HttpServletRequest request
    ) {
        String token = bearer(request);
        return ResponseEntity.ok(activeOnly
                ? sessionService.listActive(token)
                : sessionService.listAll(token));
    }

    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> revokeSession(
            Authentication authentication,
            @PathVariable Long id
    ) {
        sessionService.revoke(id, authentication.getName(), true);
        logActivity(actorName(authentication), "Revoked session", "Session #" + id);
        return ResponseEntity.noContent().build();
    }

    private String bearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }

    @PostMapping("/users")
    public ResponseEntity<AdminUserResponse> createUser(
            Authentication authentication,
            @RequestBody CreateAdminUserRequest request
    ) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is required");
        }
        if (request.getName() == null || request.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name is required");
        }

        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);
        if (userRepository.findByEmail(email).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A user with this email already exists.");
        }

        boolean generatedPassword = request.getPassword() == null || request.getPassword().isBlank();
        String rawPassword = generatedPassword ? "ChangeMe123!" : request.getPassword().trim();
        try {
            PasswordPolicy.validate(rawPassword);
        } catch (BadRequestException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        }

        Role role = Role.from(request.getRole());
        User user = User.builder()
                .username(request.getName().trim())
                .email(email)
                .password(passwordEncoder.encode(rawPassword))
                .role(role)
                .status("Active")
                .authProvider(AuthProvider.LOCAL)
                .build();
        user = userRepository.saveAndFlush(user);

        try {
            logActivity(actorName(authentication), "Created user account",
                    user.getUsername() + " · " + role.getLabel() + " · " + email);
        } catch (Exception ignored) {
            // User is already persisted; activity log must not roll back the account.
        }

        AdminUserResponse response = toAdminUser(user);
        if (generatedPassword) {
            response.setTemporaryPassword(rawPassword);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PatchMapping("/users/{id}")
    public ResponseEntity<AdminUserResponse> updateUser(
            Authentication authentication,
            @PathVariable Long id,
            @RequestBody UpdateAdminUserRequest request
    ) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (request.getName() != null && !request.getName().isBlank()) {
            user.setUsername(request.getName().trim());
        }
        if (request.getRole() != null && !request.getRole().isBlank()) {
            user.setRole(Role.from(request.getRole()));
        }
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            user.setStatus(request.getStatus().trim());
        }
        user = userRepository.save(user);

        logActivity(actorName(authentication), "Updated user access",
                user.getUsername() + " · " + user.getRole().getLabel() + " · " + user.getStatus());

        return ResponseEntity.ok(toAdminUser(user));
    }

    @GetMapping("/companies/pending")
    public ResponseEntity<List<AdminUserResponse>> listPendingCompanies() {
        return ResponseEntity.ok(userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.RECRUITER)
                .filter(u -> "Pending".equalsIgnoreCase(u.getStatus() == null ? "" : u.getStatus()))
                .sorted(Comparator.comparing(User::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toAdminUser)
                .collect(Collectors.toList()));
    }

    @GetMapping("/companies")
    public ResponseEntity<List<AdminUserResponse>> listCompanies() {
        return ResponseEntity.ok(userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.RECRUITER)
                .sorted(Comparator.comparing(User::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toAdminUser)
                .collect(Collectors.toList()));
    }

    @PostMapping("/companies/{id}/approve")
    public ResponseEntity<AdminUserResponse> approveCompany(
            Authentication authentication,
            @PathVariable Long id
    ) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Company account not found"));
        if (user.getRole() != Role.RECRUITER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only recruiter/company accounts can be approved.");
        }
        user.setStatus("Active");
        user.setCompanyRejectionReason(null);
        user = userRepository.save(user);
        logActivity(actorName(authentication), "Approved company",
                (user.getCompanyName() == null ? user.getUsername() : user.getCompanyName())
                        + " · " + user.getEmail());
        return ResponseEntity.ok(toAdminUser(user));
    }

    @PostMapping("/companies/{id}/reject")
    public ResponseEntity<AdminUserResponse> rejectCompany(
            Authentication authentication,
            @PathVariable Long id,
            @RequestBody(required = false) RejectCompanyRequest request
    ) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Company account not found"));
        if (user.getRole() != Role.RECRUITER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only recruiter/company accounts can be rejected.");
        }
        String reason = request == null || request.getReason() == null || request.getReason().isBlank()
                ? "Company details could not be verified."
                : request.getReason().trim();
        user.setStatus("Rejected");
        user.setCompanyRejectionReason(reason);
        user = userRepository.save(user);
        logActivity(actorName(authentication), "Rejected company",
                (user.getCompanyName() == null ? user.getUsername() : user.getCompanyName())
                        + " · " + user.getEmail() + " · " + reason);
        return ResponseEntity.ok(toAdminUser(user));
    }

    @DeleteMapping("/users/{id}")
    public ResponseEntity<Void> deleteUser(Authentication authentication, @PathVariable Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        userRepository.delete(user);
        logActivity(actorName(authentication), "Removed user account",
                user.getUsername() + " · " + user.getEmail());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/activity")
    public ResponseEntity<List<AdminActivityResponse>> activity() {
        return ResponseEntity.ok(activityRepository.findTop50ByOrderByCreatedAtDesc().stream()
                .map(a -> AdminActivityResponse.builder()
                        .id(a.getId())
                        .time(relativeTime(a.getCreatedAt()))
                        .actor(a.getActor())
                        .action(a.getAction())
                        .detail(a.getDetail())
                        .build())
                .collect(Collectors.toList()));
    }

    @GetMapping("/system")
    public ResponseEntity<List<Map<String, String>>> system() {
        long resumes = resumeRepository.count();
        long openJobs = jobRepository.findByStatusIgnoreCase("Open").size();
        long apps = applicationRepository.count();

        List<Map<String, String>> items = List.of(
                item("Resume storage", "Healthy", resumes + " resumes indexed"),
                item("Screening queue", openJobs == 0 ? "Idle" : "Active",
                        openJobs + " open jobs · " + apps + " applications"),
                item("Database backups", "Up to date", "JPA persistence · auto schema update"),
                item("API connectivity", "Online", "Spring Boot · localhost:8080")
        );
        return ResponseEntity.ok(items);
    }

    @GetMapping("/analytics")
    public ResponseEntity<Map<String, Object>> analytics() {
        long screened = applicationRepository.count();
        long recruiters = userRepository.findAll().stream()
                .filter(u -> u.getRole() == Role.RECRUITER)
                .count();
        double avgScore = applicationRepository.findAll().stream()
                .mapToInt(Application::getScore)
                .average()
                .orElse(0);
        long flags = applicationRepository.findAll().stream()
                .filter(a -> a.getFlagsCsv() != null && !a.getFlagsCsv().isBlank())
                .count();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("stats", List.of(
                Map.of("label", "Resumes screened", "value", String.valueOf(screened), "change", "Live data"),
                Map.of("label", "Active recruiters", "value", String.valueOf(recruiters), "change", "Live data"),
                Map.of("label", "Avg. fit score", "value", String.valueOf(Math.round(avgScore)), "change", "Live data"),
                Map.of("label", "Flags raised", "value", String.valueOf(flags), "change", "Live data")
        ));
        body.put("reports", List.of(
                Map.of("key", "weekly-screening", "name", "Weekly screening summary", "period", "Last 7 days"),
                Map.of("key", "recruiter-activity", "name", "Recruiter activity report", "period", "This month"),
                Map.of("key", "authenticity-flags", "name", "Authenticity flag trends", "period", "Last 30 days")
        ));
        return ResponseEntity.ok(body);
    }

    @GetMapping("/analytics/reports/{key}/download")
    public ResponseEntity<byte[]> downloadReport(@PathVariable String key) {
        String report = switch (key) {
            case "weekly-screening" -> buildWeeklyScreeningReport();
            case "recruiter-activity" -> buildRecruiterActivityReport();
            case "authenticity-flags" -> buildAuthenticityFlagReport();
            default -> throw new ResourceNotFoundException("Report not found");
        };
        String fileName = key + ".csv";
        return ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\"")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv"))
                .body(report.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    @GetMapping("/oversight")
    public ResponseEntity<Map<String, Object>> oversight() {
        Map<Long, Job> jobsById = jobRepository.findAll().stream()
                .filter(j -> j.getId() != null)
                .collect(Collectors.toMap(Job::getId, j -> j, (a, b) -> a));

        List<Application> flagged = applicationRepository.findAll().stream()
                .filter(a -> a.getFlagsCsv() != null && !a.getFlagsCsv().isBlank())
                .sorted(Comparator.comparing(Application::getId).reversed())
                .limit(20)
                .toList();

        List<Map<String, Object>> checks = new ArrayList<>();
        for (Application app : flagged) {
            List<String> flags = Arrays.stream(app.getFlagsCsv().split("\\|"))
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .toList();
            String firstFlag = flags.isEmpty() ? "Review required" : flags.get(0);
            Job job = app.getJobId() == null ? null : jobsById.get(app.getJobId());

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", app.getId());
            row.put("applicationId", app.getId());
            row.put("candidate", app.getCandidateName() == null || app.getCandidateName().isBlank()
                    ? (app.getCandidateEmail() == null ? "Unknown" : app.getCandidateEmail())
                    : app.getCandidateName());
            row.put("candidateEmail", app.getCandidateEmail() == null ? "" : app.getCandidateEmail());
            row.put("resumeName", app.getResumeName() == null ? "" : app.getResumeName());
            row.put("score", app.getScore());
            row.put("applicationStatus", app.getStatus() == null ? "Applied" : app.getStatus());
            row.put("jobTitle", job == null || job.getTitle() == null ? "Unknown role" : job.getTitle());
            row.put("company", job == null || job.getCompany() == null ? "" : job.getCompany());
            row.put("location", job == null || job.getLocation() == null ? "" : job.getLocation());
            row.put("check", "Resume authenticity");
            row.put("result", firstFlag);
            row.put("flags", flags);
            row.put("aiSummary", app.getAiSummary() == null ? "" : app.getAiSummary());
            row.put("appliedAt", app.getAppliedAt() == null ? "" : app.getAppliedAt().toString());
            row.put("status", "Review");
            checks.add(row);
        }
        if (checks.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("id", 0);
            empty.put("applicationId", 0);
            empty.put("candidate", "—");
            empty.put("candidateEmail", "");
            empty.put("resumeName", "");
            empty.put("score", 0);
            empty.put("applicationStatus", "—");
            empty.put("jobTitle", "—");
            empty.put("company", "");
            empty.put("location", "");
            empty.put("check", "System scan");
            empty.put("result", "No flagged applications");
            empty.put("flags", List.of());
            empty.put("aiSummary", "");
            empty.put("appliedAt", "");
            empty.put("status", "Clear");
            checks.add(empty);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("performance", List.of(
                Map.of("label", "Avg. verification time", "value", "1.8s"),
                Map.of("label", "Flagged applications", "value", String.valueOf(flagged.size())),
                Map.of("label", "Checks completed today", "value", String.valueOf(applicationRepository.count()))
        ));
        body.put("checks", checks);
        return ResponseEntity.ok(body);
    }

    @GetMapping("/settings")
    public ResponseEntity<AdminSettingsResponse> getSettings() {
        return ResponseEntity.ok(toSettings(loadSettings()));
    }

    @PutMapping("/settings")
    public ResponseEntity<AdminSettingsResponse> updateSettings(
            Authentication authentication,
            @RequestBody AdminSettingsRequest request
    ) {
        AppSettings settings = loadSettings();
        if (request.getAllowSelfRegister() != null) {
            settings.setAllowSelfRegister(request.getAllowSelfRegister());
        }
        if (request.getRequireEmailVerify() != null) {
            settings.setRequireEmailVerify(request.getRequireEmailVerify());
        }
        if (request.getDefaultRole() != null && !request.getDefaultRole().isBlank()) {
            settings.setDefaultRole(Role.from(request.getDefaultRole()).getLabel());
        }
        if (request.getMaxUploadsPerDay() != null) {
            settings.setMaxUploadsPerDay(Math.max(1, request.getMaxUploadsPerDay()));
        }
        if (request.getProMonthlyPrice() != null) {
            settings.setProMonthlyPrice(Math.max(1, request.getProMonthlyPrice()));
        }
        if (request.getProYearlyPrice() != null) {
            settings.setProYearlyPrice(Math.max(1, request.getProYearlyPrice()));
        }
        if (request.getEnterpriseMonthlyPrice() != null) {
            settings.setEnterpriseMonthlyPrice(Math.max(1, request.getEnterpriseMonthlyPrice()));
        }
        if (request.getEnterpriseYearlyPrice() != null) {
            settings.setEnterpriseYearlyPrice(Math.max(1, request.getEnterpriseYearlyPrice()));
        }
        settings = settingsRepository.save(settings);

        logActivity(actorName(authentication), "Updated system access settings",
                "Default role " + settings.getDefaultRole()
                        + " · Pro NPR " + settings.getProMonthlyPrice() + "/mo · "
                        + settings.getProYearlyPrice() + "/yr"
                        + " · Enterprise NPR " + settings.getEnterpriseMonthlyPrice() + "/mo · "
                        + settings.getEnterpriseYearlyPrice() + "/yr");

        return ResponseEntity.ok(toSettings(settings));
    }

    private String buildWeeklyScreeningReport() {
        StringBuilder sb = new StringBuilder("applicationId,candidate,email,resume,score,status,appliedAt\n");
        applicationRepository.findAll().stream()
                .sorted(Comparator.comparing(Application::getId).reversed())
                .limit(200)
                .forEach(app -> sb.append(csv(
                        String.valueOf(app.getId()),
                        app.getCandidateName(),
                        app.getCandidateEmail(),
                        app.getResumeName(),
                        String.valueOf(app.getScore()),
                        app.getStatus(),
                        app.getAppliedAt() == null ? "" : app.getAppliedAt().toString()
                )).append('\n'));
        return sb.toString();
    }

    private String buildRecruiterActivityReport() {
        StringBuilder sb = new StringBuilder("recruiter,email,jobsPosted\n");
        Map<String, Long> counts = jobRepository.findAll().stream()
                .collect(Collectors.groupingBy(
                        j -> j.getPostedByEmail() == null ? "unknown" : j.getPostedByEmail().toLowerCase(),
                        Collectors.counting()
                ));
        counts.forEach((email, count) -> {
            String name = userRepository.findByEmail(email).map(User::getUsername).orElse(email);
            sb.append(csv(name, email, String.valueOf(count))).append('\n');
        });
        return sb.toString();
    }

    private String buildAuthenticityFlagReport() {
        StringBuilder sb = new StringBuilder("applicationId,candidate,email,score,flags\n");
        applicationRepository.findAll().stream()
                .filter(a -> a.getFlagsCsv() != null && !a.getFlagsCsv().isBlank())
                .sorted(Comparator.comparing(Application::getId).reversed())
                .forEach(app -> sb.append(csv(
                        String.valueOf(app.getId()),
                        app.getCandidateName(),
                        app.getCandidateEmail(),
                        String.valueOf(app.getScore()),
                        app.getFlagsCsv()
                )).append('\n'));
        return sb.toString();
    }

    private String csv(String... values) {
        return Arrays.stream(values)
                .map(v -> {
                    String value = v == null ? "" : v.replace("\"", "\"\"");
                    return "\"" + value + "\"";
                })
                .collect(Collectors.joining(","));
    }

    private AppSettings loadSettings() {
        return settingsRepository.findAll().stream().findFirst()
                .orElseGet(() -> settingsRepository.save(AppSettings.builder().build()));
    }

    private AdminSettingsResponse toSettings(AppSettings s) {
        return AdminSettingsResponse.builder()
                .allowSelfRegister(s.isAllowSelfRegister())
                .requireEmailVerify(s.isRequireEmailVerify())
                .defaultRole(s.getDefaultRole())
                .maxUploadsPerDay(s.getMaxUploadsPerDay())
                .proMonthlyPrice(s.getProMonthlyPrice() == null || s.getProMonthlyPrice() <= 0
                        ? 3499 : s.getProMonthlyPrice())
                .proYearlyPrice(s.getProYearlyPrice() == null || s.getProYearlyPrice() <= 0
                        ? 34990 : s.getProYearlyPrice())
                .enterpriseMonthlyPrice(s.getEnterpriseMonthlyPrice() == null || s.getEnterpriseMonthlyPrice() <= 0
                        ? 9999 : s.getEnterpriseMonthlyPrice())
                .enterpriseYearlyPrice(s.getEnterpriseYearlyPrice() == null || s.getEnterpriseYearlyPrice() <= 0
                        ? 99990 : s.getEnterpriseYearlyPrice())
                .build();
    }

    private AdminUserResponse toAdminUser(User user) {
        return AdminUserResponse.builder()
                .id(user.getId())
                .name(user.getUsername())
                .email(user.getEmail())
                .role(user.getRole() == null ? Role.CANDIDATE.getLabel() : user.getRole().getLabel())
                .status(user.getStatus() == null ? "Active" : user.getStatus())
                .companyName(user.getCompanyName())
                .companyWebsite(user.getCompanyWebsite())
                .companyRegistrationNumber(user.getCompanyRegistrationNumber())
                .companyRejectionReason(user.getCompanyRejectionReason())
                .build();
    }

    private void logActivity(String actor, String action, String detail) {
        activityRepository.save(AdminActivity.builder()
                .actor(actor)
                .action(action)
                .detail(detail)
                .build());
    }

    private String actorName(Authentication authentication) {
        if (authentication == null) return "Admin";
        return userRepository.findByEmail(authentication.getName())
                .map(User::getUsername)
                .orElse("Admin");
    }

    private Map<String, String> item(String label, String value, String detail) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("label", label);
        map.put("value", value);
        map.put("detail", detail);
        return map;
    }

    private String relativeTime(LocalDateTime time) {
        if (time == null) return "Just now";
        Duration d = Duration.between(time, LocalDateTime.now());
        long minutes = Math.max(0, d.toMinutes());
        if (minutes < 1) return "Just now";
        if (minutes < 60) return minutes + " min ago";
        long hours = d.toHours();
        if (hours < 24) return hours + " hr ago";
        long days = d.toDays();
        return days + " day" + (days == 1 ? "" : "s") + " ago";
    }
}
