package kr.inuappcenterportal.inuportal.domain.member.enums;

import java.util.Locale;

public enum SignupSource {
    INTIP,
    SUGANG;

    public static SignupSource fromClientApp(String clientApp) {
        if (clientApp == null || clientApp.isBlank()) {
            return INTIP;
        }
        String normalized = clientApp.trim().toUpperCase(Locale.ROOT);
        if ("SUGANG".equals(normalized) || "MOCK_REGISTRATION".equals(normalized)) {
            return SUGANG;
        }
        return INTIP;
    }
}
