package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.EmailVerificationProperties;
import com.sparta.springdeliverymini.config.MailProperties;
import com.sparta.springdeliverymini.entity.EmailVerificationToken;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.mail.EmailMessage;
import com.sparta.springdeliverymini.mail.PasswordResetMailer;
import com.sparta.springdeliverymini.repository.EmailVerificationTokenRepository;
import com.sparta.springdeliverymini.repository.PasswordResetTokenRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

// 이메일은 인증 링크를 연 뒤에야 users.email로 저장한다. 오타나 남의 주소가 비밀번호 재설정에 쓰이지 않게 하기 위해서다.
//
// - 인증 전까지 지금 주소를 유지하므로 변경 중에도 비밀번호를 찾을 수 있다.
// - 대기 중인 주소는 UNIQUE를 차지하지 않아 남의 주소를 선점할 수 없다.
// - 새 링크를 발급하면 이전 링크는 무효다.
// - 메일을 다른 기기에서 열 수 있어 로그인 없이 인증한다. 1회용 토큰이 권한이고 DB에는 해시만 저장한다.
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    private static final String PURPOSE = "이메일 인증";
    private static final int TOKEN_BYTES = 32;
    private static final Pattern TOKEN_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private final UserRepository userRepository;
    private final EmailVerificationTokenRepository tokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordResetMailer mailer;
    private final MailProperties mailProperties;
    private final EmailVerificationProperties properties;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    // 가입은 메일과 관계없이 성공해야 하므로 발송이 꺼져 있으면 건너뛴다
    public void requestForNewUser(User user, String email) {
        if (!mailProperties.enabled()) {
            log.info("메일 발송이 꺼져 있어 가입 이메일 인증 메일을 보내지 않음 userId={}", user.getId());
            return;
        }
        issue(user, email, LocalDateTime.now(clock));
    }

    // UserService.changeEmail이 회원 행을 잠근 상태라 재요청 간격 검사를 동시에 통과할 수 없다
    public void request(User user, String email) {
        if (!mailProperties.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE,
                    "지금은 이메일을 등록·변경할 수 없습니다.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (tokenRepository.existsByUserIdAndCreatedAtAfter(user.getId(), now.minus(properties.resendCooldown()))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.EMAIL_VERIFICATION_TOO_FREQUENT,
                    "인증 메일을 방금 보냈습니다. 잠시 후 다시 요청해주세요.");
        }
        issue(user, email, now);
    }

    // 인증된 지금 주소를 다시 입력한 경우
    public void cancelPending(Long userId) {
        tokenRepository.invalidateActive(userId, LocalDateTime.now(clock));
    }

    public String pendingEmail(Long userId) {
        return tokenRepository
                .findFirstByUserIdAndUsedAtIsNullAndExpiresAtAfterOrderByCreatedAtDesc(userId, LocalDateTime.now(clock))
                .map(EmailVerificationToken::getEmail)
                .orElse(null);
    }

    @Transactional
    public void confirm(String rawToken) {
        LocalDateTime now = LocalDateTime.now(clock);
        // 없는 토큰, 만료, 이미 사용한 토큰을 구분해서 알려 주지 않는다
        EmailVerificationToken token = Optional.ofNullable(rawToken)
                .filter(raw -> TOKEN_FORMAT.matcher(raw).matches())
                .flatMap(raw -> tokenRepository.findByTokenHashForUpdate(AuthTokenService.hash(raw)))
                .filter(t -> t.isUsable(now))
                .orElseThrow(EmailVerificationService::invalidToken);
        User user = userRepository.findById(token.getUserId()).orElseThrow(EmailVerificationService::invalidToken);

        String email = token.getEmail();
        boolean changed = !email.equals(user.getEmail());
        // 기다리는 동안 다른 회원이 같은 주소를 먼저 인증했다
        if (changed && userRepository.existsByEmail(email)) {
            throw emailAlreadyUsed();
        }
        token.use(now);
        user.verifyEmail(email, now);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw emailAlreadyUsed();
        }
        // 이 UPDATE의 자동 flush에서 제약 위반이 나지 않도록 flush한 뒤에 부른다
        tokenRepository.invalidateActive(user.getId(), now);
        if (changed) {
            // 이전 메일함이 유출돼 주소를 바꿨을 수 있다
            passwordResetTokenRepository.invalidateActive(user.getId(), now);
        }
        log.info("이메일 인증 완료 userId={}, 주소 변경={}", user.getId(), changed);
    }

    private void issue(User user, String email, LocalDateTime now) {
        tokenRepository.invalidateActive(user.getId(), now);
        String raw = newRawToken();
        tokenRepository.save(EmailVerificationToken.issue(user.getId(), email, AuthTokenService.hash(raw), now,
                properties.ttl()));

        mailer.sendAfterCommit(PURPOSE, user.getId(), new EmailMessage(email, "[Spring Delivery] 이메일 주소 인증",
                """
                %s 님, 이 주소를 Spring Delivery 계정 이메일로 등록하려면 아래 링크를 열어 인증해 주세요.
                인증을 마쳐야 이 주소로 비밀번호를 찾을 수 있습니다. 링크는 %s 동안 한 번만 쓸 수 있습니다.
                %s

                요청하지 않으셨다면 이 메일을 무시하세요. 이 주소는 등록되지 않습니다.
                """.formatted(user.getUsername(), describe(properties.ttl()), properties.linkFor(raw))));
    }

    // 메일 본문에 넣을 유효 시간. 예: 24시간, 30분
    static String describe(Duration ttl) {
        return ttl.toMinutes() % 60 == 0 ? ttl.toHours() + "시간" : ttl.toMinutes() + "분";
    }

    private static ApiException invalidToken() {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.EMAIL_VERIFICATION_TOKEN_INVALID,
                "인증 링크가 만료되었거나 이미 사용되었습니다. 내 정보에서 인증 메일을 다시 요청해주세요.");
    }

    private static ApiException emailAlreadyUsed() {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.EMAIL_ALREADY_USED, "이미 사용 중인 이메일입니다.");
    }

    private String newRawToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
