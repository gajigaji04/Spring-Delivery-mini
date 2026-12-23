package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidRejectReasonException;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

// 사장님의 주문 거절 기록 (V27) — Order.reject()에서 한 번만 저장하고 바꾸지 않음
// 고객이 취소한 주문과 같은 ORDER_CANCELLED지만 이 값이 있으면 매장이 거절한 주문
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderRejection {

    public static final int DETAIL_MAX = 100;
    // "기타"만으로는 고객이 이유를 알 수 없음 → 설명 필수
    public static final String ETC = "ETC";
    private static final Pattern CONTROL_CHARS = Pattern.compile("\\p{Cntrl}");

    // 공통코드 ORDER_REJECT_REASON의 코드 (V26)
    @Column(name = "reject_code", length = 50)
    private String code;

    // 거절 당시의 사유 이름 — 공통코드 이름이 나중에 바뀌어도 고객이 본 사유가 남도록 복사
    @Column(name = "reject_reason", length = 100)
    private String reason;

    // 사장님이 덧붙인 설명 (없으면 null)
    @Column(name = "reject_detail", length = DETAIL_MAX)
    private String detail;

    private LocalDateTime rejectedAt;

    // code·reason은 서버가 공통코드에서 읽은 값, detail만 사용자 입력 → 형식 위반은 400
    public OrderRejection(String code, String reason, String detail, LocalDateTime rejectedAt) {
        if (code == null || reason == null || rejectedAt == null) {
            throw new IllegalArgumentException("거절 기록에는 사유 코드·이름·시각이 필요합니다.");
        }
        this.code = code;
        this.reason = reason;
        this.detail = normalize(detail);
        this.rejectedAt = rejectedAt;
        if (ETC.equals(code) && this.detail == null) {
            throw new InvalidRejectReasonException("기타 사유는 설명을 함께 입력해야 합니다.");
        }
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.length() > DETAIL_MAX) {
            throw new InvalidRejectReasonException("거절 설명은 " + DETAIL_MAX + "자 이하여야 합니다.");
        }
        if (CONTROL_CHARS.matcher(trimmed).find()) {
            throw new InvalidRejectReasonException("거절 설명에 줄바꿈 등 사용할 수 없는 문자가 있습니다.");
        }
        return trimmed;
    }

    // 알림 한 줄에 넣을 사유 — 설명이 있으면 더 구체적인 설명을 씀
    // (둘을 합치면 알림 문구 컬럼 255자를 넘을 수 있음, 전체는 주문 상세에서 보임)
    public String summary() {
        return detail == null ? reason : detail;
    }
}
