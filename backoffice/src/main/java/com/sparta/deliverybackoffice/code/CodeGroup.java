package com.sparta.deliverybackoffice.code;

import java.time.LocalDateTime;

// MyBatis가 생성자에 순서대로 넣으므로 필드 순서가 CommonCodeMapper.xml의 SELECT와 같아야 한다.
// updated_by는 체험 관리자에게 실제 관리자 아이디가 보이지 않도록 넣지 않는다
public record CodeGroup(String groupCode, String name, String description, int version, LocalDateTime updatedAt,
                        int codeCount) {
}
