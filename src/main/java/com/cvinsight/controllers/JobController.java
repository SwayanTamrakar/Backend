package com.cvinsight.controllers;

import com.cvinsight.dtos.CreateJobRequest;
import com.cvinsight.dtos.JobResponse;
import com.cvinsight.dtos.UpdateJobStatusRequest;
import com.cvinsight.entities.Job;
import com.cvinsight.entities.User;
import com.cvinsight.entities.enums.Role;
import com.cvinsight.exceptions.ResourceNotFoundException;
import com.cvinsight.respositories.ApplicationRepository;
import com.cvinsight.respositories.JobRepository;
import com.cvinsight.respositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/jobs")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
public class JobController {

    private final JobRepository jobRepository;
    private final UserRepository userRepository;
    private final ApplicationRepository applicationRepository;

    @GetMapping
    public ResponseEntity<List<JobResponse>> listJobs(Authentication authentication) {
        User user = currentUser(authentication);
        List<Job> jobs;
        if (user.getRole() == Role.ADMIN) {
            jobs = jobRepository.findAll();
        } else if (user.getRole() == Role.RECRUITER) {
            jobs = jobRepository.findByPostedByEmailIgnoreCase(user.getEmail());
        } else {
            jobs = jobRepository.findByStatusIgnoreCase("Open");
        }
        jobs = jobs.stream()
                .sorted(Comparator.comparing(Job::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        return ResponseEntity.ok(jobs.stream().map(this::toResponse).collect(Collectors.toList()));
    }

    @PostMapping
    public ResponseEntity<JobResponse> createJob(
            Authentication authentication,
            @RequestBody CreateJobRequest request
    ) {
        User user = currentUser(authentication);
        if (user.getRole() != Role.RECRUITER && user.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only recruiters can post jobs");
        }
        requireApprovedCompany(user);

        if (request.getTitle() == null || request.getTitle().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Title is required");
        }

        String company = nullToEmpty(request.getCompany());
        if (company.isBlank()) {
            company = nullToEmpty(user.getCompanyName());
        }
        if (company.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Company name is required");
        }
        if (request.getLocation() == null || request.getLocation().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Location is required");
        }

        Job job = Job.builder()
                .title(request.getTitle().trim())
                .company(company)
                .location(nullToEmpty(request.getLocation()))
                .employmentType(nullToEmpty(request.getEmploymentType()))
                .experience(nullToEmpty(request.getExperience()))
                .skillsCsv(skillsToCsv(request.getSkills()))
                .qualifications(nullToEmpty(request.getQualifications()))
                .status("Open")
                .postedBy(user.getUsername() == null ? user.getEmail() : user.getUsername())
                .postedByEmail(user.getEmail())
                .createdAt(LocalDate.now())
                .build();

        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(jobRepository.save(job)));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<JobResponse> updateStatus(
            Authentication authentication,
            @PathVariable Long id,
            @RequestBody UpdateJobStatusRequest request
    ) {
        User user = currentUser(authentication);
        Job job = jobRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));

        if (user.getRole() == Role.RECRUITER
                && (job.getPostedByEmail() == null
                || !job.getPostedByEmail().equalsIgnoreCase(user.getEmail()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your job posting");
        }
        requireApprovedCompany(user);

        String status = request.getStatus() == null ? "" : request.getStatus().trim();
        if (!status.equalsIgnoreCase("Open") && !status.equalsIgnoreCase("Closed")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status must be Open or Closed");
        }
        job.setStatus(status.equalsIgnoreCase("Open") ? "Open" : "Closed");
        return ResponseEntity.ok(toResponse(jobRepository.save(job)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteJob(
            Authentication authentication,
            @PathVariable Long id
    ) {
        User user = currentUser(authentication);
        Job job = jobRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Job not found"));

        if (user.getRole() == Role.RECRUITER
                && (job.getPostedByEmail() == null
                || !job.getPostedByEmail().equalsIgnoreCase(user.getEmail()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your job posting");
        }
        requireApprovedCompany(user);

        applicationRepository.findByJobId(id).forEach(applicationRepository::delete);
        jobRepository.delete(job);
        return ResponseEntity.noContent().build();
    }

    private JobResponse toResponse(Job job) {
        return JobResponse.builder()
                .id(job.getId())
                .title(job.getTitle())
                .company(job.getCompany())
                .location(job.getLocation())
                .employmentType(job.getEmploymentType())
                .experience(job.getExperience())
                .skills(csvToList(job.getSkillsCsv()))
                .qualifications(job.getQualifications())
                .status(job.getStatus())
                .postedBy(job.getPostedBy())
                .createdAt(job.getCreatedAt() == null ? LocalDate.now().toString() : job.getCreatedAt().toString())
                .build();
    }

    private String skillsToCsv(Object skills) {
        if (skills == null) return "";
        if (skills instanceof Collection<?> collection) {
            return collection.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .collect(Collectors.joining(", "));
        }
        return skills.toString().trim();
    }

    private List<String> csvToList(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return Arrays.stream(csv.split("[,;|]"))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toList());
    }

    private void requireApprovedCompany(User user) {
        if (user.getRole() != Role.RECRUITER) {
            return;
        }
        String status = user.getStatus() == null ? "Active" : user.getStatus();
        if ("Active".equalsIgnoreCase(status)) {
            return;
        }
        if ("Pending".equalsIgnoreCase(status)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Your company registration is pending admin verification. You cannot post or manage jobs until approved."
            );
        }
        if ("Rejected".equalsIgnoreCase(status)) {
            String reason = user.getCompanyRejectionReason();
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    reason == null || reason.isBlank()
                            ? "Your company registration was rejected. Contact the admin for details."
                            : "Your company registration was rejected: " + reason
            );
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Your recruiter account cannot post jobs while status is " + status + "."
        );
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private User currentUser(Authentication authentication) {
        return userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
