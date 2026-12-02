package com.dailyforge.ai;

import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who may use the AI features (owner request: the owner and chosen friends). The emails
 * come from the server's AI_ALLOWED_EMAILS, comma-separated, never from the code. Unset
 * or empty means everyone, as before.
 */
@ConfigurationProperties(prefix = "dailyforge.ai")
public record AiAccessProperties(List<String> allowedEmails) {

    public AiAccessProperties {
        allowedEmails = allowedEmails == null
                ? List.of()
                : allowedEmails.stream()
                        .filter(e -> e != null && !e.isBlank())
                        .map(e -> e.trim().toLowerCase(Locale.ROOT))
                        .distinct()
                        .toList();
    }

    /** Everyone when no list is set; otherwise only the listed emails. */
    public boolean allows(String email) {
        return allowedEmails.isEmpty()
                || (email != null && allowedEmails.contains(email.trim().toLowerCase(Locale.ROOT)));
    }
}
