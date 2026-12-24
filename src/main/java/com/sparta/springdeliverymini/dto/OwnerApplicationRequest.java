package com.sparta.springdeliverymini.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 신청자는 토큰의 회원으로 정한다
public record OwnerApplicationRequest(
        // 승인된 뒤 매장 이름으로 쓸 수 있도록 상한을 매장 이름과 같게 둔다
        @NotBlank(message = "상호를 입력해야 합니다.")
        @Size(max = 50, message = "상호는 50자 이하여야 합니다.")
        String businessName
) {
}
