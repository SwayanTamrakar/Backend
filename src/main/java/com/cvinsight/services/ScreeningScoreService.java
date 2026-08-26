package com.cvinsight.services;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ScreeningScoreService {

    private static final Logger log = LoggerFactory.getLogger(ScreeningScoreService.class);
    private static final Pattern SCORE_PATTERN = Pattern.compile("\"score\"\\s*:\\s*(\\d+)");
    private static final Pattern SUMMARY_PATTERN = Pattern.compile("\"summary\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
    private static final Pattern FLAGS_ARRAY_PATTERN = Pattern.compile("\"flags\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL);
    private static final Pattern FLAG_ITEM_PATTERN = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"");

    private final GeminiClient geminiClient;

    public record ScoreResult(int score, List<String> flags, String summary) {}

    public boolean isGeminiConfigured() {
        return geminiClient.isConfigured();
    }

    public ScoreResult score(String jobSkillsCsv, String jobDescriptionOrQualifications, String resumeText) {
        if (geminiClient.isConfigured()) {
            try {
                return scoreWithGemini(jobSkillsCsv, jobDescriptionOrQualifications, resumeText);
            } catch (Exception e) {
                log.warn("Gemini scoring failed, falling back to heuristic: {}", e.getMessage());
            }
        }
        return scoreHeuristic(jobSkillsCsv, jobDescriptionOrQualifications, resumeText);
    }

    /**
     * Prefers Gemini. On quota / rate-limit errors, falls back to heuristic scoring
     * so candidates and recruiters are not blocked mid-demo.
     */
    public ScoreResult scoreWithGeminiRequired(
            String jobSkillsCsv,
            String jobDescriptionOrQualifications,
            String resumeText
    ) {
        if (!geminiClient.isConfigured()) {
            throw new IllegalStateException("Gemini API key is not configured.");
        }
        try {
            return scoreWithGemini(jobSkillsCsv, jobDescriptionOrQualifications, resumeText);
        } catch (Exception ex) {
            String msg = ex.getMessage() == null ? "" : ex.getMessage();
            if (GeminiClient.isQuotaMessage(msg)) {
                log.warn("Gemini quota hit — using heuristic score: {}", msg);
                ScoreResult fallback = scoreHeuristic(jobSkillsCsv, jobDescriptionOrQualifications, resumeText);
                return new ScoreResult(
                        fallback.score(),
                        fallback.flags(),
                        fallback.summary()
                                + " (Temporary local score — Gemini free-tier quota was exceeded. Retry in about 30s.)"
                );
            }
            throw ex instanceof IllegalStateException ise
                    ? ise
                    : new IllegalStateException(msg.isBlank() ? "Gemini scoring failed." : msg, ex);
        }
    }

    private ScoreResult scoreWithGemini(
            String jobSkillsCsv,
            String jobDescriptionOrQualifications,
            String resumeText
    ) {
        String resume = truncate(resumeText, 12000);
        String skills = jobSkillsCsv == null ? "" : jobSkillsCsv;
        String jd = jobDescriptionOrQualifications == null ? "" : jobDescriptionOrQualifications;

        String prompt = """
                You are an expert technical recruiter AI for CV Insight.
                Analyze the actual resume content and compare it with the job requirements.
                Return ONLY valid JSON with this shape:
                {
                  "score": <integer 0-100 fit score>,
                  "flags": [<short authenticity or mismatch warning strings>],
                  "summary": "<1-2 sentence assessment>"
                }

                Rules:
                - Score 0-100 using: 40%% job skill/qualification match, 25%% relevant experience,
                  20%% evidence and measurable achievements, and 15%% resume clarity/completeness.
                - A polished resume with weak evidence must not receive a high score.
                - flags may be empty. Use short phrases like "Missing Java", "Unclear experience dates",
                  "Few measurable achievements", or "Skill vs tenure mismatch".
                - Do not invent employers or degrees not present in the resume.
                - If resume text is empty or unreadable, score low and flag that.
                - The summary must explain the resume quality and the main reason for its score.

                Required skills: %s

                Job description / qualifications:
                %s

                Resume text:
                %s
                """.formatted(skills, truncate(jd, 4000), resume);

        String raw = geminiClient.generateText(prompt);
        String json = extractJson(raw);

        int score = 0;
        Matcher scoreMatcher = SCORE_PATTERN.matcher(json);
        if (scoreMatcher.find()) {
            score = Integer.parseInt(scoreMatcher.group(1));
        }
        score = Math.max(0, Math.min(100, score));

        List<String> flags = new ArrayList<>();
        Matcher flagsMatcher = FLAGS_ARRAY_PATTERN.matcher(json);
        if (flagsMatcher.find()) {
            Matcher itemMatcher = FLAG_ITEM_PATTERN.matcher(flagsMatcher.group(1));
            while (itemMatcher.find()) {
                String value = unescape(itemMatcher.group(1)).trim();
                if (!value.isBlank()) flags.add(value);
            }
        }

        String summary = "AI screening complete.";
        Matcher summaryMatcher = SUMMARY_PATTERN.matcher(json);
        if (summaryMatcher.find()) {
            summary = unescape(summaryMatcher.group(1)).trim();
        }
        if (summary.isBlank()) {
            summary = "AI screening complete. Score " + score + ".";
        }
        if (!summary.toLowerCase(Locale.ROOT).contains("gemini")) {
            summary = summary + " (Gemini)";
        }

        return new ScoreResult(score, flags, summary);
    }

    private ScoreResult scoreHeuristic(String jobSkillsCsv, String jobDescriptionOrQualifications, String resumeText) {
        String text = resumeText == null ? "" : resumeText.toLowerCase(Locale.ROOT);
        List<String> skillTokens = tokenizeSkills(jobSkillsCsv);
        List<String> jdTokens = tokenizeWords(jobDescriptionOrQualifications);

        Set<String> keywords = new LinkedHashSet<>();
        keywords.addAll(skillTokens);
        keywords.addAll(jdTokens);

        List<String> flags = new ArrayList<>();
        if (text.trim().length() < 80) {
            flags.add("Resume text too short");
        }

        if (keywords.isEmpty()) {
            return new ScoreResult(text.isBlank() ? 0 : 40, flags, "No job keywords available for matching.");
        }

        int matched = 0;
        List<String> missing = new ArrayList<>();
        for (String keyword : keywords) {
            if (keyword.length() < 2) continue;
            if (text.contains(keyword)) {
                matched++;
            } else if (skillTokens.contains(keyword)) {
                missing.add(keyword);
            }
        }

        int total = (int) keywords.stream().filter(k -> k.length() >= 2).count();
        int score = total == 0 ? 0 : (int) Math.round((matched * 100.0) / total);
        score = Math.max(0, Math.min(100, score));

        if (!missing.isEmpty()) {
            flags.add("Missing skills: " + String.join(", ", missing.stream().limit(5).toList()));
        }
        if (score < 40) {
            flags.add("Low keyword match");
        }

        String summary = "Matched " + matched + " of " + total + " keywords (score " + score + "). Heuristic fallback.";
        return new ScoreResult(score, flags, summary);
    }

    private String extractJson(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNl = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstNl >= 0 && lastFence > firstNl) {
                trimmed = trimmed.substring(firstNl + 1, lastFence).trim();
            }
        }
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return trimmed.substring(start, end + 1);
        }
        return trimmed;
    }

    private String unescape(String value) {
        return value
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    private String truncate(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private List<String> tokenizeSkills(String skillsCsv) {
        if (skillsCsv == null || skillsCsv.isBlank()) return List.of();
        return Arrays.stream(skillsCsv.split("[,;|/]"))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .distinct()
                .collect(Collectors.toList());
    }

    private List<String> tokenizeWords(String text) {
        if (text == null || text.isBlank()) return List.of();
        Set<String> stop = Set.of(
                "a", "an", "the", "and", "or", "of", "to", "in", "for", "with", "on", "at",
                "by", "from", "as", "is", "are", "be", "this", "that", "our", "your", "we",
                "you", "will", "have", "has", "experience", "years", "year", "strong", "good"
        );
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^a-z0-9+#\\.]+"))
                .map(String::trim)
                .filter(s -> s.length() >= 3)
                .filter(s -> !stop.contains(s))
                .distinct()
                .limit(40)
                .collect(Collectors.toList());
    }
}
