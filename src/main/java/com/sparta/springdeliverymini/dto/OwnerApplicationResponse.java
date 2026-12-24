package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.OwnerApplication;
import com.sparta.springdeliverymini.entity.OwnerApplicationStatus;
import com.sparta.springdeliverymini.entity.User;

import java.time.LocalDateTime;

// 신청자에게도 보이므로 처리자는 아이디만 준다
public record OwnerApplicationResponse(
        Long id,
        Long userId,
        String username,
        String businessName,
        OwnerApplicationStatus status,
        String rejectReason,
        LocalDateTime requestedAt,
        LocalDateTime decidedAt,
        String decidedBy
) {
    public static OwnerApplicationResponse from(OwnerApplication application) {
        User user = application.getUser();
        User decider = application.getDecidedBy();
        return new OwnerApplicationResponse(
                application.getId(),
                user.getId(),
                user.getUsername(),
                application.getBusinessName(),
                application.getStatus(),
                application.getRejectReason(),
                application.getRequestedAt(),
                application.getDecidedAt(),
                decider == null ? null : decider.getUsername());
    }
}
