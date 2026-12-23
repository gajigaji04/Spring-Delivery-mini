package com.sparta.deliverybackoffice.code;

import java.time.LocalDateTime;

// 필드 순서 = CommonCodeMapper.xml의 SELECT 컬럼 순서 (MyBatis가 record 생성자에 순서대로 넣음)
// updated_by는 응답에 넣지 않음 — 체험 관리자에게 실제 관리자 아이디가 보이지 않도록
public record CodeGroup(String groupCode, String name, String description, int version, LocalDateTime updatedAt,
                        int codeCount) {
}
