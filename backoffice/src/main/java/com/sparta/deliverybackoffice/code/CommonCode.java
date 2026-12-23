package com.sparta.deliverybackoffice.code;

import java.time.LocalDateTime;

// 필드 순서 = CommonCodeMapper.xml의 SELECT 컬럼 순서 (CodeGroup과 같은 이유)
public record CommonCode(String groupCode, String code, String name, int sortOrder, boolean enabled, int version,
                         LocalDateTime updatedAt) {
}
