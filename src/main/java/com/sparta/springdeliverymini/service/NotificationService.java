package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.entity.Notification;
import com.sparta.springdeliverymini.dto.OwnerOrderEventResponse;
import com.sparta.springdeliverymini.entity.OutboxEventType;
import com.sparta.springdeliverymini.event.DeliveryEventMessage;
import com.sparta.springdeliverymini.event.OwnerOrderNotified;
import com.sparta.springdeliverymini.repository.ConsumedEventRepository;
import com.sparta.springdeliverymini.repository.NotificationRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import com.sparta.springdeliverymini.dto.NotificationResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

// 이벤트를 받아 알림을 저장한다. 발송은 NotificationDispatcher가 따로 한다.
// 처리 기록과 알림을 한 트랜잭션에 저장해, 같은 이벤트가 다시 와도 알림이 두 번 생기지 않고 실패하면 다시 처리된다
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final Set<OutboxEventType> OWNER_LIVE_EVENTS = EnumSet.of(
            OutboxEventType.PAYMENT_COMPLETED, OutboxEventType.PAYMENT_REFUNDED, OutboxEventType.ORDER_CANCELLED);

    private final ConsumedEventRepository consumedEventRepository;
    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public Slice<NotificationResponse> getMyNotifications(String username, PageQuery pageQuery) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        return notificationRepository.findAllByRecipientUserId(currentUser.getId(), pageQuery.toPageable())
                .map(NotificationResponse::from);
    }

    // 이미 읽은 알림이어도 성공으로 응답한다
    @Transactional
    public void markAsRead(String username, Long notificationId) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        Notification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다."));
        if (!notification.isRecipient(currentUser.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "본인의 알림만 읽음 처리할 수 있습니다.");
        }
        // 동시에 여러 번 와도 처음 읽은 시각만 남는다
        notificationRepository.markReadIfUnread(notificationId, LocalDateTime.now(clock));
    }

    @Transactional(readOnly = true)
    public long countMyUnread(String username) {
        User currentUser = userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
        return notificationRepository.countByRecipientUserIdAndReadAtIsNull(currentUser.getId());
    }

    // 이미 처리한 이벤트면 false
    @Transactional
    public boolean handle(DeliveryEventMessage event) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (consumedEventRepository.insertIfAbsent(event.eventId(), event.eventType().name(), now) == 0) {
            return false;
        }
        List<Notification> saved = notificationRepository.saveAll(notificationsOf(event, now));
        publishOwnerOrderNotified(event, saved);
        return true;
    }

    // 롤백된 알림이 화면에 뜨지 않도록 실제 전송은 커밋된 뒤에 한다.
    // 배달 완료와 거절은 사장님이 직접 한 일이라 실시간으로 알리지 않는다
    private void publishOwnerOrderNotified(DeliveryEventMessage e, List<Notification> saved) {
        if (!OWNER_LIVE_EVENTS.contains(e.eventType())) {
            return;
        }
        saved.stream()
                .filter(n -> n.isRecipient(e.ownerId()))
                .findFirst()
                .ifPresent(n -> eventPublisher.publishEvent(new OwnerOrderNotified(e.ownerId(),
                        new OwnerOrderEventResponse(n.getId(), e.eventType(), e.orderId(), e.storeId(), e.amount(),
                                n.getMessage(), e.occurredAt()))));
    }

    private static List<Notification> notificationsOf(DeliveryEventMessage e, LocalDateTime now) {
        String amount = String.format("%,d원", e.amount());
        return switch (e.eventType()) {
            case PAYMENT_COMPLETED -> List.of(
                    notification(e, e.customerId(), "주문 #" + e.orderId() + " 결제가 완료되었습니다. (" + amount + ")", now),
                    notification(e, e.ownerId(), "새 주문 #" + e.orderId() + "의 결제가 완료되었습니다. (" + amount + ")", now));
            case PAYMENT_REFUNDED -> List.of(
                    notification(e, e.customerId(), "주문 #" + e.orderId() + " 결제 " + amount + "이 환불되었습니다.", now),
                    notification(e, e.ownerId(), "주문 #" + e.orderId() + " 결제 " + amount + "이 환불되어 다음 정산에서 차감됩니다.", now));
            case DELIVERY_COMPLETED -> List.of(
                    notification(e, e.customerId(), "주문 #" + e.orderId() + " 배달이 완료되었습니다.", now));
            // 거절은 사장님이 한 일이라 고객에게만 알린다
            case ORDER_REJECTED -> List.of(
                    notification(e, e.customerId(), "매장 사정으로 주문 #" + e.orderId() + " 접수가 거절되어 결제 " + amount
                            + "이 전액 취소되었습니다. 사유: " + e.reason(), now));
            // 취소는 고객이 한 일이라 사장님에게만 알린다
            case ORDER_CANCELLED -> List.of(
                    notification(e, e.ownerId(), "고객이 주문을 취소해 #" + e.orderId() + " 결제 " + amount
                            + "이 전액 취소되었습니다.", now));
        };
    }

    private static Notification notification(DeliveryEventMessage e, Long recipientUserId, String message,
                                             LocalDateTime now) {
        return new Notification(e.eventId(), e.eventType(), recipientUserId, e.orderId(), message, now);
    }
}
