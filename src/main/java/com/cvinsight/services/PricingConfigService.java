package com.cvinsight.services;

import com.cvinsight.entities.AppSettings;
import com.cvinsight.respositories.AppSettingsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PricingConfigService {

    public static final int DEFAULT_PRO_MONTHLY = 3499;
    public static final int DEFAULT_PRO_YEARLY = 34990;
    public static final int DEFAULT_ENTERPRISE_MONTHLY = 9999;
    public static final int DEFAULT_ENTERPRISE_YEARLY = 99990;

    private final AppSettingsRepository settingsRepository;

    public AppSettings loadSettings() {
        return settingsRepository.findAll().stream().findFirst()
                .orElseGet(() -> settingsRepository.save(AppSettings.builder().build()));
    }

    public int amountForPlan(String plan) {
        AppSettings s = loadSettings();
        return switch (plan) {
            case "pro" -> positiveOrDefault(s.getProMonthlyPrice(), DEFAULT_PRO_MONTHLY);
            case "pro-year" -> positiveOrDefault(s.getProYearlyPrice(), DEFAULT_PRO_YEARLY);
            case "enterprise" -> positiveOrDefault(s.getEnterpriseMonthlyPrice(), DEFAULT_ENTERPRISE_MONTHLY);
            case "enterprise-year" -> positiveOrDefault(s.getEnterpriseYearlyPrice(), DEFAULT_ENTERPRISE_YEARLY);
            default -> throw new IllegalArgumentException("Unknown plan: " + plan);
        };
    }

    public Map<String, Integer> planAmounts() {
        Map<String, Integer> amounts = new LinkedHashMap<>();
        amounts.put("pro", amountForPlan("pro"));
        amounts.put("pro-year", amountForPlan("pro-year"));
        amounts.put("enterprise", amountForPlan("enterprise"));
        amounts.put("enterprise-year", amountForPlan("enterprise-year"));
        return amounts;
    }

    public Map<String, Object> publicPlansPayload() {
        AppSettings s = loadSettings();
        Map<String, Object> pro = new LinkedHashMap<>();
        pro.put("id", "pro");
        pro.put("name", "Pro");
        pro.put("monthlyPrice", positiveOrDefault(s.getProMonthlyPrice(), DEFAULT_PRO_MONTHLY));
        pro.put("yearlyPrice", positiveOrDefault(s.getProYearlyPrice(), DEFAULT_PRO_YEARLY));

        Map<String, Object> enterprise = new LinkedHashMap<>();
        enterprise.put("id", "enterprise");
        enterprise.put("name", "Enterprise");
        enterprise.put("monthlyPrice", positiveOrDefault(s.getEnterpriseMonthlyPrice(), DEFAULT_ENTERPRISE_MONTHLY));
        enterprise.put("yearlyPrice", positiveOrDefault(s.getEnterpriseYearlyPrice(), DEFAULT_ENTERPRISE_YEARLY));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("currency", "NPR");
        body.put("pro", pro);
        body.put("enterprise", enterprise);
        return body;
    }

    private int positiveOrDefault(Integer value, int fallback) {
        if (value == null || value <= 0) return fallback;
        return value;
    }
}
