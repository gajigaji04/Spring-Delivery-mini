package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.DemoDataProperties;
import com.sparta.springdeliverymini.dto.DemoAccountResponse;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

// 배포 데모의 체험하기 로그인. 고객과 사장님은 공개 비밀번호로 일반 로그인을 하고, 관리자는 비밀번호를 공개하지 않으려고 여기서 바로 토큰을 발급한다.
// 데모가 꺼져 있으면 목록은 비어 있고 관리자 체험은 404다
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class DemoLoginService {

    private final DemoDataProperties properties;
    private final UserRepository userRepository;
    private final AuthTokenService authTokenService;

    public List<DemoAccountResponse> getAccounts() {
        if (!properties.enabled()) {
            return List.of();
        }
        return List.of(
                new DemoAccountResponse(Role.CUSTOMER, properties.customerUsername(), properties.password()),
                new DemoAccountResponse(Role.OWNER, properties.ownerUsername(), properties.password()),
                new DemoAccountResponse(Role.ADMIN, properties.adminUsername(), null));
    }

    // Refresh Token을 저장하므로 쓰기 트랜잭션이다
    @Transactional
    public IssuedTokens loginAsDemoAdmin() {
        if (!properties.enabled()) {
            throw unavailable();
        }
        // 같은 아이디의 회원이 관리자가 아니면 토큰을 주지 않는다
        User admin = userRepository.findByUsername(properties.adminUsername())
                .filter(user -> user.getRole() == Role.ADMIN)
                .orElseThrow(this::unavailable);
        log.info("데모 관리자 체험 로그인 userId={}", admin.getId());
        return authTokenService.issue(admin);
    }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.DEMO_LOGIN_UNAVAILABLE, "체험 로그인을 사용할 수 없습니다.");
    }
}
