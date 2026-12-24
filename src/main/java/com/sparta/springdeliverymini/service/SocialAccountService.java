package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.SocialAccountsResponse;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.SocialAccount;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.repository.SocialAccountRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import com.sparta.springdeliverymini.social.SocialClientRegistrations;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.util.Optional;

// 소셜 로그인과 계정 연결, 해제. 연결된 회원이 없으면 CUSTOMER로 가입시킨다.
// 이메일이 같다고 자동으로 연결하지 않고, 로그인한 회원이 직접 시작한 경우만 연결한다.
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialAccountService {

    // 아이디는 {공급자}_ 뒤에 무작위 10자를 붙인다. users.username은 최대 20자
    private static final String USERNAME_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int USERNAME_RANDOM_LENGTH = 10;
    private static final int MAX_PREFIX_LENGTH = 9;
    // 동시에 처음 로그인하거나 아이디가 겹쳤을 때
    private static final int MAX_ATTEMPTS = 3;

    private final SocialAccountRepository socialAccountRepository;
    private final UserRepository userRepository;
    private final AuthTokenService authTokenService;
    private final SocialClientRegistrations registrations;
    private final TransactionTemplate transactionTemplate;
    private final DemoAdminScope demoAdminScope;
    private final SecureRandom random = new SecureRandom();

    // 같은 소셜 계정으로 동시에 처음 로그인하면 한쪽은 UNIQUE 위반으로 롤백된다.
    // 새 트랜잭션에서 다시 조회하면 먼저 가입된 회원으로 로그인되도록 트랜잭션을 직접 나눈다
    public IssuedTokens login(String provider, String providerUserId) {
        DataIntegrityViolationException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return transactionTemplate.execute(status -> loginOrSignUp(provider, providerUserId));
            } catch (DataIntegrityViolationException e) {
                // 다른 요청이 먼저 가입했거나 자동 생성한 아이디가 겹쳤다
                log.info("소셜 첫 로그인 충돌 — 재시도 provider={}, attempt={}", provider, attempt);
                last = e;
            }
        }
        throw last;
    }

    private IssuedTokens loginOrSignUp(String provider, String providerUserId) {
        Optional<SocialAccount> linked = socialAccountRepository.findByProviderAndProviderUserId(provider, providerUserId);
        User user;
        if (linked.isPresent()) {
            user = userRepository.findById(linked.get().getUserId())
                    .orElseThrow(() -> new IllegalStateException("연결된 회원이 없습니다. userId=" + linked.get().getUserId()));
        } else {
            user = userRepository.saveAndFlush(User.socialCustomer(newUsername(provider)));
            socialAccountRepository.saveAndFlush(new SocialAccount(user.getId(), provider, providerUserId));
            log.info("소셜 첫 로그인 — CUSTOMER 가입 userId={}, provider={}", user.getId(), provider);
        }
        return authTokenService.issue(user);
    }

    // 공급자 화면에 다녀오기 전에 막을 수 있는 경우를 먼저 거른다
    @Transactional(readOnly = true)
    public Long startLink(String username, String provider) {
        requireEnabled(provider);
        User user = findUser(username);
        requireLinkable(user);
        if (socialAccountRepository.findByUserIdAndProvider(user.getId(), provider).isPresent()) {
            throw providerAlreadyLinked();
        }
        return user.getId();
    }

    // 이미 이 회원에 연결된 계정이면 그대로 성공한다
    @Transactional
    public void link(Long userId, String provider, String providerUserId) {
        requireEnabled(provider);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        requireLinkable(user);

        Optional<SocialAccount> existing = socialAccountRepository.findByProviderAndProviderUserId(provider, providerUserId);
        if (existing.isPresent()) {
            if (existing.get().getUserId().equals(userId)) {
                return;
            }
            // 그 소셜 계정을 쓰는 다른 회원이 있다. 회원을 합치지는 않는다
            throw alreadyLinked();
        }
        if (socialAccountRepository.findByUserIdAndProvider(userId, provider).isPresent()) {
            throw providerAlreadyLinked();
        }
        try {
            socialAccountRepository.saveAndFlush(new SocialAccount(userId, provider, providerUserId));
        } catch (DataIntegrityViolationException e) {
            // 조회와 저장 사이에 다른 곳에서 연결됐다
            throw alreadyLinked();
        }
        log.info("소셜 계정 연결 userId={}, provider={}", userId, provider);
    }

    @Transactional(readOnly = true)
    public SocialAccountsResponse getMine(String username) {
        User user = findUser(username);
        return new SocialAccountsResponse(user.hasPassword(),
                socialAccountRepository.findAllByUserIdOrderByIdAsc(user.getId()).stream()
                        .map(SocialAccountsResponse.Item::from)
                        .toList());
    }

    // 비밀번호가 없는 회원의 마지막 소셜 계정은 해제할 수 없다.
    // 두 계정을 동시에 해제해도 하나는 남도록 회원 행을 잠근다
    @Transactional
    public void unlink(String username, String provider) {
        User user = userRepository.findByUsernameForUpdate(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        SocialAccount account = socialAccountRepository.findByUserIdAndProvider(user.getId(), provider)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "연결되지 않은 소셜 계정입니다."));
        if (!user.hasPassword() && socialAccountRepository.countByUserId(user.getId()) <= 1) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.SOCIAL_LAST_LOGIN_METHOD,
                    "비밀번호가 없는 계정은 마지막 소셜 계정을 해제할 수 없습니다.");
        }
        socialAccountRepository.delete(account);
        log.info("소셜 계정 연결 해제 userId={}, provider={}", user.getId(), provider);
    }

    private void requireEnabled(String provider) {
        if (registrations.provider(provider).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.SOCIAL_PROVIDER_NOT_SUPPORTED,
                    "지원하지 않는 소셜 로그인입니다.");
        }
    }

    // 정산 지급과 환불 권한이 소셜 계정 보안에 의존하지 않게 한다
    private void requireLinkable(User user) {
        if (user.getRole() == Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.SOCIAL_LINK_FORBIDDEN,
                    "관리자 계정은 소셜 계정을 연결할 수 없습니다.");
        }
        // 한 방문자가 데모 계정에 자기 소셜 계정을 연결하면 그 계정을 차지하게 된다
        demoAdminScope.rejectPublicDemoAccount(user,
                "공개 데모 계정에는 소셜 계정을 연결할 수 없습니다. 방문자 모두가 함께 쓰는 계정이라 한 사람의 소셜 계정이 붙으면 데모가 깨집니다.");
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
    }

    private static ApiException alreadyLinked() {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.SOCIAL_ACCOUNT_ALREADY_LINKED,
                "이미 다른 회원에 연결된 소셜 계정입니다.");
    }

    private static ApiException providerAlreadyLinked() {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.SOCIAL_PROVIDER_ALREADY_LINKED,
                "이미 같은 공급자의 소셜 계정이 연결되어 있습니다. 해제 후 다시 연결해주세요.");
    }

    // 그래도 겹치면 login이 다시 시도한다
    String newUsername(String provider) {
        String prefix = provider.length() > MAX_PREFIX_LENGTH ? provider.substring(0, MAX_PREFIX_LENGTH) : provider;
        String candidate;
        do {
            StringBuilder sb = new StringBuilder(prefix).append('_');
            for (int i = 0; i < USERNAME_RANDOM_LENGTH; i++) {
                sb.append(USERNAME_CHARS.charAt(random.nextInt(USERNAME_CHARS.length())));
            }
            candidate = sb.toString();
        } while (userRepository.existsByUsername(candidate));
        return candidate;
    }
}
