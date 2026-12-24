package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.exception.ErrorCode;
import com.sparta.springdeliverymini.maintenance.DemoDataSeeder;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

// 방문자가 바꾼 데모 데이터를 처음 상태로 되돌린다. 데모가 꺼져 있으면 시더가 없어 404다.
// 무거운 작업이라 1분에 한 번만 받는다. 간격은 서버 메모리에 두므로 재시작하면 초기화된다.
// 정산 집계가 매장마다 따로 커밋해야 해서 트랜잭션은 여기서 열지 않는다
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoDataResetService {

    static final Duration MIN_INTERVAL = Duration.ofMinutes(1);

    private final ObjectProvider<DemoDataSeeder> seeder; // 데모가 켜져 있을 때만 있다
    private final UserRepository userRepository;
    private final Clock clock;
    private final AtomicReference<LocalDateTime> lastResetAt = new AtomicReference<>();

    public LocalDateTime reset(String username) {
        User admin = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (admin.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 데모 데이터를 초기화할 수 있습니다.");
        }
        DemoDataSeeder demoDataSeeder = seeder.getIfAvailable();
        if (demoDataSeeder == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.DEMO_DATA_DISABLED, "데모 데이터가 꺼진 배포입니다.");
        }

        // 두 요청이 동시에 와도 하나만 통과하게 한다
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime previous = lastResetAt.get();
        if ((previous != null && previous.plus(MIN_INTERVAL).isAfter(now)) || !lastResetAt.compareAndSet(previous, now)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, ErrorCode.DEMO_RESET_TOO_FREQUENT,
                    "방금 초기화했습니다. 1분 뒤에 다시 시도해 주세요.");
        }

        demoDataSeeder.reset();
        log.info("데모 데이터 초기화 actorId={}", admin.getId());
        return now;
    }
}
