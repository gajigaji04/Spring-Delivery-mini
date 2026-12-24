package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.MailProperties;
import com.sparta.springdeliverymini.config.PasswordResetProperties;
import com.sparta.springdeliverymini.entity.PasswordResetToken;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.mail.EmailMessage;
import com.sparta.springdeliverymini.mail.PasswordResetMailer;
import com.sparta.springdeliverymini.repository.PasswordResetTokenRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

// 이메일로 받은 1회용 링크로 비밀번호를 재설정한다.
//
// - 가입 여부를 알 수 없도록 항상 202로 응답하고, 메일은 커밋된 뒤 다른 스레드에서 보낸다.
// - 새 링크를 발급하면 이전 링크는 무효다. DB에는 토큰의 해시만 저장한다.
// - 재설정하면 그 회원의 모든 로그인을 끊는다.
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private static final int TOKEN_BYTES = 32;
    private static final Pattern TOKEN_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final AuthTokenService authTokenService;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetMailer mailer;
    private final MailProperties mailProperties;
    private final PasswordResetProperties properties;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public void requestReset(String rawEmail) {
        // 가입 여부와 관계없이 같은 응답이라 정보가 새지 않는다
        if (!mailProperties.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.PASSWORD_RESET_UNAVAILABLE,
                    "지금은 비밀번호 찾기를 사용할 수 없습니다.");
        }
        String email = User.normalizeEmail(rawEmail);
        Optional<User> found = email == null ? Optional.empty() : userRepository.findByEmailForUpdate(email);
        if (found.isEmpty()) {
            return;
        }
        User user = found.get();
        // 본인 주소인지 확인되지 않은 이메일로는 보내지 않는다. 응답은 없는 주소와 같다
        if (!user.isEmailVerified()) {
            log.info("인증되지 않은 이메일 — 비밀번호 재설정 메일 건너뜀 userId={}", user.getId());
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);

        // 회원 행을 잠근 상태라 동시 요청이 함께 통과하지 않는다
        if (passwordResetTokenRepository.existsByUserIdAndCreatedAtAfter(user.getId(),
                now.minus(properties.resendCooldown()))) {
            log.info("비밀번호 재설정 재요청 간격 안 — 발송 건너뜀 userId={}", user.getId());
            return;
        }

        passwordResetTokenRepository.invalidateActive(user.getId(), now);
        String raw = newRawToken();
        passwordResetTokenRepository.save(
                PasswordResetToken.issue(user.getId(), AuthTokenService.hash(raw), now, properties.ttl()));

        mailer.sendAfterCommit(user.getId(), new EmailMessage(user.getEmail(), "[Spring Delivery] 비밀번호 재설정 안내",
                """
                %s 님, 비밀번호 재설정을 요청하셨습니다.

                아래 링크에서 새 비밀번호를 설정해 주세요. 링크는 %d분 동안 한 번만 쓸 수 있습니다.
                %s

                요청하지 않으셨다면 이 메일을 무시하세요. 비밀번호는 바뀌지 않습니다.
                """.formatted(user.getUsername(), properties.ttl().toMinutes(), properties.linkFor(raw))));
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        LocalDateTime now = LocalDateTime.now(clock);
        // 없는 토큰, 만료, 이미 사용한 토큰을 구분해서 알려 주지 않는다
        PasswordResetToken token = Optional.ofNullable(rawToken)
                .filter(raw -> TOKEN_FORMAT.matcher(raw).matches())
                .flatMap(raw -> passwordResetTokenRepository.findByTokenHashForUpdate(AuthTokenService.hash(raw)))
                .filter(t -> t.isUsable(now))
                .orElseThrow(PasswordResetService::invalidToken);
        User user = userRepository.findById(token.getUserId()).orElseThrow(PasswordResetService::invalidToken);

        token.use(now);
        user.changePassword(passwordEncoder.encode(newPassword));
        // 비밀번호가 새었을 수 있으므로 다른 링크와 모든 로그인을 끊는다
        passwordResetTokenRepository.invalidateActive(user.getId(), now);
        int revoked = authTokenService.revokeOtherSessions(user.getId(), null);
        log.info("비밀번호 재설정 완료 userId={}, 폐기한 로그인 토큰={}", user.getId(), revoked);
    }

    private static ApiException invalidToken() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.PASSWORD_RESET_TOKEN_INVALID,
                "링크가 만료되었거나 이미 사용되었습니다. 비밀번호 찾기를 다시 요청해주세요.");
    }

    private String newRawToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
