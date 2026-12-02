package com.dailyforge.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.domain.User;
import com.dailyforge.identity.repo.UserRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Invite-only AI: listed emails (any case) may use it; everyone else is refused clearly.
 * No Spring context, so it can't disturb the shared test database.
 */
class AiAccessTest {

    private static User user(String email) {
        return User.withPassword(email, "Test", "hash");
    }

    @Test
    void onlyListedPeopleMayUseTheAi() {
        UUID owner = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        UserRepository users = mock(UserRepository.class);
        when(users.findById(owner)).thenReturn(Optional.of(user("owner@example.com")));
        when(users.findById(stranger)).thenReturn(Optional.of(user("stranger@example.com")));
        var access = new AiAccess(new AiAccessProperties(List.of(" Owner@Example.com ", "friend@example.com")), users);

        var gemini = new GeminiClient(new GeminiProperties("k", null, null), JsonMapper.builder().build());
        gemini.setAccess(access);

        assertThat(gemini.allowedFor(owner)).isTrue();
        assertThat(gemini.allowedFor(stranger)).isFalse();
        gemini.countUse(owner, "test", 5, "tries");
        assertThatThrownBy(() -> gemini.countUse(stranger, "test", 5, "tries"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("invite-only");
    }

    @Test
    void noListMeansEveryone() {
        assertThat(new AiAccessProperties(null).allows("anyone@example.com")).isTrue();
        assertThat(new AiAccessProperties(List.of(" A@x.com")).allows("a@X.com")).isTrue();
        assertThat(new AiAccessProperties(List.of("a@x.com")).allows("b@x.com")).isFalse();
        // With no list, nobody's account is even looked up.
        var access = new AiAccess(new AiAccessProperties(List.of()), mock(UserRepository.class));
        assertThat(access.allows(UUID.randomUUID())).isTrue();
    }
}
