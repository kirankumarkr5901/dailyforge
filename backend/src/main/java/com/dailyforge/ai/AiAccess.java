package com.dailyforge.ai;

import com.dailyforge.identity.repo.UserRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Whether one person may use the AI features: on the server's AI_ALLOWED_EMAILS, or no list set. */
@Component
public class AiAccess {

    private final AiAccessProperties props;
    private final UserRepository users;

    public AiAccess(AiAccessProperties props, UserRepository users) {
        this.props = props;
        this.users = users;
    }

    /** Named on the server's list (not just "everyone, because no list is set"). */
    public boolean invited(UUID userId) {
        return !props.allowedEmails().isEmpty() && allows(userId);
    }

    public boolean allows(UUID userId) {
        if (props.allowedEmails().isEmpty()) {
            return true;
        }
        return userId != null && users.findById(userId).map(u -> props.allows(u.getEmail())).orElse(false);
    }
}
