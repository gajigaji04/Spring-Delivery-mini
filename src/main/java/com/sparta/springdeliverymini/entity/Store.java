package com.sparta.springdeliverymini.entity;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "stores")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Store extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String name;

    private String description;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    // 매장 수수료율. null이면 공통 수수료율을 쓰고, 0은 수수료가 없다는 뜻이다.
    // 결제할 때 Payment.feeRate에 복사하므로 바꿔도 이미 저장된 결제는 그대로다
    @Column(precision = 5, scale = 4)
    private BigDecimal feeRate;

    public Store(String name, User owner) {
        this.name = name;
        this.owner = owner;
    }

    // 주문과 정산은 매장 이름을 복사해 두지 않아 지난 주문에도 새 이름이 보인다
    public void updateInfo(String name, String description) {
        this.name = name.strip();
        this.description = description == null || description.isBlank() ? null : description.strip();
    }

    public BigDecimal effectiveFeeRate(BigDecimal defaultRate) {
        return feeRate != null ? feeRate : defaultRate;
    }

    // DB에 저장되는 값(소수점 4자리)과 같게 맞춘다
    public void changeFeeRate(BigDecimal feeRate) {
        PaymentFee.validateRate(feeRate);
        this.feeRate = feeRate.setScale(PaymentFee.RATE_SCALE);
    }

    // 이후 결제는 공통 수수료율을 쓴다
    public void clearFeeRate() {
        this.feeRate = null;
    }

    // 메뉴, 주문, 정산이 모두 이 메서드로 소유권을 확인한다
    public boolean isOwnedBy(User user) {
        return user != null && owner.getId().equals(user.getId());
    }
}
