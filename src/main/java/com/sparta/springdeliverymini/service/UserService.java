package com.sparta.springdeliverymini.service;

import lombok.RequiredArgsConstructor;
import com.sparta.springdeliverymini.config.DemoDataProperties;
import com.sparta.springdeliverymini.dto.EmailChangeRequest;
import com.sparta.springdeliverymini.dto.LoginRequest;
import com.sparta.springdeliverymini.dto.MyInfoResponse;
import com.sparta.springdeliverymini.dto.PasswordChangeRequest;
import com.sparta.springdeliverymini.dto.SignupRequest;
import com.sparta.springdeliverymini.dto.UserResponse;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.repository.PasswordResetTokenRepository;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final StoreRepository storeRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthTokenService authTokenService;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final DemoDataProperties demoDataProperties;
    private final EmailVerificationService emailVerificationService;
    private final Clock clock;

    @Transactional
    public UserResponse signup(SignupRequest request) {
        // ADMIN은 DB에서만 지정하고, OWNER는 가입한 뒤 신청해서 승인받는다
        if (request.role() != null && request.role() != Role.CUSTOMER) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "회원가입은 고객(CUSTOMER)만 가능합니다. 사장님은 가입 후 사장님 전환을 신청해주세요.");
        }

        if (userRepository.existsByUsername(request.username())) {
            throw new ApiException(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다.");
        }
        // 재설정 링크가 어느 회원 것인지 정해지도록 한 주소는 한 회원만 쓴다. 인증 대기 중인 주소는 막지 않는다
        String email = User.normalizeEmail(request.email());
        if (email != null && userRepository.existsByEmail(email)) {
            throw emailAlreadyUsed();
        }

        // 이메일은 인증 링크를 열어야 저장된다
        String encodedPassword = passwordEncoder.encode(request.password());

        User user = new User(request.username(), encodedPassword, Role.CUSTOMER);

        // 동시에 가입하면 위 검사를 둘 다 통과할 수 있어, 바로 INSERT해서 UNIQUE 위반을 409로 바꾼다
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // 이메일이 겹친 경우도 드물게 있지만 아이디 기준으로 안내한다
            throw new ApiException(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다.");
        }

        if (email != null) {
            emailVerificationService.requestForNewUser(user, email);
        }

        return UserResponse.from(user);
    }

    // 토큰의 역할은 발급 시점 값이라 DB에서 다시 읽는다
    public MyInfoResponse getMyInfo(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));

        // 매장 선택 화면에 쓸 매장 id. 다른 역할은 빈 배열
        List<Long> storeIds = user.getRole() == Role.OWNER
                ? storeRepository.findIdsByOwnerId(user.getId())
                : List.of();

        return MyInfoResponse.of(user, storeIds, demoDataProperties.isPublicDemoAccount(user.getUsername()),
                emailVerificationService.pendingEmail(user.getId()));
    }

    @Transactional
    public IssuedTokens login(LoginRequest request) {
        // 가입된 아이디인지 알 수 없도록 아이디가 틀려도 비밀번호가 틀려도 같은 메시지를 준다
        User user = userRepository.findByUsername(request.username())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다."));

        // 비밀번호가 없는 소셜 회원도 같은 401
        if (!user.hasPassword() || !passwordEncoder.matches(request.password(), user.getPassword())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다.");
        }

        // 로그인마다 Refresh Token 계열을 새로 만들어 기기별 로그아웃이 서로 영향을 주지 않는다
        return authTokenService.issue(user);
    }

    // Access Token만 훔친 사람이 계정을 가져가지 못하도록 현재 비밀번호를 확인한다. 소셜 회원의 첫 설정은 예외.
    // 성공하면 지금 기기를 뺀 모든 로그인과 재설정 링크를 무효화한다
    @Transactional
    public void changePassword(String username, PasswordChangeRequest request, String currentRefreshToken) {
        User user = findForUpdate(username);
        rejectPublicDemoAccount(user);
        verifyCurrentPassword(user, request.currentPassword());

        LocalDateTime now = LocalDateTime.now(clock);
        user.changePassword(passwordEncoder.encode(request.newPassword()));
        passwordResetTokenRepository.invalidateActive(user.getId(), now);
        authTokenService.revokeOtherSessions(user.getId(), currentRefreshToken);
    }

    // 새 주소로 인증 메일만 보내고, 링크를 열기 전까지 지금 주소를 유지한다.
    // 인증된 지금 주소를 다시 입력하면 진행 중인 변경을 취소한다
    @Transactional
    public MyInfoResponse changeEmail(String username, EmailChangeRequest request) {
        User user = findForUpdate(username);
        rejectPublicDemoAccount(user);
        verifyCurrentPassword(user, request.currentPassword());

        String email = User.normalizeEmail(request.email());
        boolean sameAsCurrent = Objects.equals(email, user.getEmail());
        if (sameAsCurrent && user.isEmailVerified()) {
            emailVerificationService.cancelPending(user.getId());
        } else {
            // 인증할 때 한 번 더 확인하고, 마지막에는 DB UNIQUE가 막는다
            if (!sameAsCurrent && userRepository.existsByEmail(email)) {
                throw emailAlreadyUsed();
            }
            emailVerificationService.request(user, email);
        }
        return getMyInfo(username);
    }

    private User findForUpdate(String username) {
        return userRepository.findByUsernameForUpdate(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
    }

    // 여러 방문자가 함께 쓰는 계정이라 바꾸면 데모가 깨진다
    private void rejectPublicDemoAccount(User user) {
        if (demoDataProperties.isPublicDemoAccount(user.getUsername())) {
            throw new ApiException(HttpStatus.FORBIDDEN, ErrorCode.DEMO_ACCOUNT_PROTECTED,
                    "공개 데모 계정은 비밀번호·이메일을 바꿀 수 없습니다.");
        }
    }

    private void verifyCurrentPassword(User user, String currentPassword) {
        if (!user.hasPassword()) {
            return;
        }
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_CURRENT_PASSWORD,
                    "현재 비밀번호가 올바르지 않습니다.");
        }
    }

    private static ApiException emailAlreadyUsed() {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.EMAIL_ALREADY_USED, "이미 사용 중인 이메일입니다.");
    }
}
