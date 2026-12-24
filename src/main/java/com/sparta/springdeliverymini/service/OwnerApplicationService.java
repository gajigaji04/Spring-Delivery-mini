package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.dto.OwnerApplicationResponse;
import com.sparta.springdeliverymini.dto.PageQuery;
import com.sparta.springdeliverymini.entity.OrderStatus;
import com.sparta.springdeliverymini.entity.OwnerApplication;
import com.sparta.springdeliverymini.entity.OwnerApplicationStatus;
import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;
import com.sparta.springdeliverymini.exception.ApiException;
import com.sparta.springdeliverymini.repository.OrderRepository;
import com.sparta.springdeliverymini.repository.OwnerApplicationRepository;
import com.sparta.springdeliverymini.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;

// 사장님은 신청한 뒤 관리자가 승인해야 OWNER가 된다.
// 전환하면 고객 API를 쓸 수 없어 주문을 취소할 수 없으므로, 진행 중인 주문이 있으면 신청도 승인도 409
@Slf4j
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class OwnerApplicationService {

    // 끝난 상태를 빼는 방식이라 중간 단계가 늘어도 빠뜨리지 않는다
    static final Set<OrderStatus> IN_PROGRESS_ORDER_STATUSES =
            EnumSet.complementOf(EnumSet.of(OrderStatus.DELIVERY_COMPLETED, OrderStatus.ORDER_CANCELLED));

    private final OwnerApplicationRepository ownerApplicationRepository;
    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final Clock clock;
    private final DemoAdminScope demoAdminScope;

    @Transactional
    public OwnerApplicationResponse apply(String username, String businessName) {
        User user = findUser(username);
        demoAdminScope.rejectPublicDemoAccount(user,
                "공개 데모 계정으로는 사장님 전환을 신청할 수 없습니다. 방문자 모두가 함께 쓰는 계정이라 역할이 바뀌면 데모가 깨집니다.");
        if (user.getRole() != Role.CUSTOMER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "고객 계정만 사장님 전환을 신청할 수 있습니다.");
        }
        if (ownerApplicationRepository.existsByUserIdAndStatus(user.getId(), OwnerApplicationStatus.REQUESTED)) {
            throw new ApiException(HttpStatus.CONFLICT, "이미 승인 대기 중인 신청이 있습니다.");
        }
        requireNoInProgressOrders(user);

        OwnerApplication application = new OwnerApplication(user, businessName, LocalDateTime.now(clock));
        // 동시에 신청하면 위 검사를 둘 다 통과할 수 있어, 바로 INSERT해서 UNIQUE 위반을 409로 바꾼다
        try {
            ownerApplicationRepository.saveAndFlush(application);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "이미 승인 대기 중인 신청이 있습니다.");
        }
        log.info("사장님 전환 신청 applicationId={}, userId={}", application.getId(), user.getId());
        return OwnerApplicationResponse.from(application);
    }

    // 승인돼 OWNER가 된 뒤에도 결과를 볼 수 있도록 역할은 확인하지 않는다
    public OwnerApplicationResponse getMyLatest(String username) {
        User user = findUser(username);
        return ownerApplicationRepository.findFirstByUserIdOrderByIdDesc(user.getId())
                .map(OwnerApplicationResponse::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "사장님 전환 신청 내역이 없습니다."));
    }

    public Slice<OwnerApplicationResponse> getApplications(OwnerApplicationStatus status, PageQuery pageQuery,
                                                           String adminUsername) {
        User admin = validateAdmin(adminUsername);
        Slice<OwnerApplication> applications = demoAdminScope.isDemoAdmin(admin)
                ? ownerApplicationRepository.findAllByStatusAndUserUsernameIn(
                        status, demoAdminScope.demoUsernames(), pageQuery.toPageable())
                : ownerApplicationRepository.findAllByStatus(status, pageQuery.toPageable());
        return applications.map(OwnerApplicationResponse::from);
    }

    @Transactional
    public OwnerApplicationResponse approve(Long applicationId, String adminUsername) {
        User admin = validateAdmin(adminUsername);
        OwnerApplication application = findForUpdate(applicationId);
        demoAdminScope.requireUser(admin, application.getUser());
        // 신청한 뒤 새로 주문했을 수 있다. 이미 처리된 신청에는 주문 오류가 나가지 않도록 대기 중일 때만 본다
        if (application.getStatus() == OwnerApplicationStatus.REQUESTED) {
            requireNoInProgressOrders(application.getUser());
        }
        application.approve(admin, LocalDateTime.now(clock));
        log.info("사장님 전환 승인 applicationId={}, userId={}, actorId={}",
                application.getId(), application.getUser().getId(), admin.getId());
        return OwnerApplicationResponse.from(application);
    }

    @Transactional
    public OwnerApplicationResponse reject(Long applicationId, String reason, String adminUsername) {
        User admin = validateAdmin(adminUsername);
        OwnerApplication application = findForUpdate(applicationId);
        demoAdminScope.requireUser(admin, application.getUser());
        application.reject(admin, reason, LocalDateTime.now(clock));
        log.info("사장님 전환 거절 applicationId={}, userId={}, actorId={}",
                application.getId(), application.getUser().getId(), admin.getId());
        return OwnerApplicationResponse.from(application);
    }

    private void requireNoInProgressOrders(User user) {
        if (orderRepository.existsByUserIdAndStatusIn(user.getId(), IN_PROGRESS_ORDER_STATUSES)) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "진행 중인 주문이 있어 사장님으로 전환할 수 없습니다. 주문이 배달완료되거나 취소된 뒤 다시 시도해주세요.");
        }
    }

    private OwnerApplication findForUpdate(Long applicationId) {
        return ownerApplicationRepository.findByIdForUpdate(applicationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "사장님 전환 신청이 없습니다."));
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "존재하지 않는 회원입니다."));
    }

    // 토큰을 발급한 뒤 역할이 바뀌었을 수 있어 DB에서 다시 확인한다
    private User validateAdmin(String username) {
        User user = findUser(username);
        if (user.getRole() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 사장님 전환 신청을 처리할 수 있습니다.");
        }
        return user;
    }
}
