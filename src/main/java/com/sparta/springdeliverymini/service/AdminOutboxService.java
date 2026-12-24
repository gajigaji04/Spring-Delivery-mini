package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.OutboxEventResponse;
import com.sparta.springdeliverymini.dto.OutboxRepublishResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.OutboxEvent;
import com.sparta.springdeliverymini.entity.OutboxEventStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.OutboxEventRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

// FAILED 이벤트는 자동으로 다시 나가지 않으므로, 원인을 해결한 뒤 관리자가 재발행한다.
// 여기서 직접 보내지 않고 PENDING으로 되돌려 OutboxPublisher가 같은 규칙으로 발행하게 한다
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminOutboxService {

    // 한꺼번에 되돌려 발행이 몰리지 않게 한다
    public static final int MAX_REPUBLISH_LIMIT = 100;

    private final OutboxEventRepository outboxEventRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final DemoAdminScope demoAdminScope;

    public Slice<OutboxEventResponse> getEvents(OutboxEventStatus status, PageQuery pageQuery, String username) {
        validateAdmin(username);
        return outboxEventRepository.findAllByStatus(status, pageQuery.toPageable())
                .map(OutboxEventResponse::from);
    }

    // 동시에 요청하면 뒤 요청은 409
    @Transactional
    public OutboxEventResponse republish(Long id, String username) {
        validateAdmin(username);
        OutboxEvent event = outboxEventRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "이벤트가 없습니다."));
        event.republish(LocalDateTime.now(clock));
        log.info("Outbox 재발행 요청 eventId={}, type={}, aggregateId={}",
                event.getEventId(), event.getEventType(), event.getAggregateId());
        return OutboxEventResponse.from(event);
    }

    @Transactional
    public OutboxRepublishResponse republishFailed(int limit, String username) {
        validateAdmin(username);
        if (limit < 1 || limit > MAX_REPUBLISH_LIMIT) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "limit: 1 이상 " + MAX_REPUBLISH_LIMIT + " 이하여야 합니다.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        List<OutboxEvent> events = outboxEventRepository.findFailedForUpdate(limit);
        events.forEach(event -> event.republish(now));
        log.info("Outbox 일괄 재발행 요청 count={}", events.size());
        return new OutboxRepublishResponse(events.size());
    }

    // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
    private void validateAdmin(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        if (currentUser.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 이벤트를 관리할 수 있습니다.");
        }
        // 다른 회원의 주문 내용이 담겨 있어 목록도 보여 주지 않는다
        demoAdminScope.deny(currentUser, "데모 관리자는 Outbox 이벤트를 볼 수 없습니다. "
                + "Outbox에는 다른 방문자의 주문·결제 정보가 담긴 시스템 전체 이벤트가 있어, 데모 매장 데이터만 다루는 데모 관리자에게는 열지 않습니다.");
    }
}
