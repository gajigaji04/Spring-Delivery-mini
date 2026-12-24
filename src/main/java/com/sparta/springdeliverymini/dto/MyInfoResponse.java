package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.Role;
import com.sparta.springdeliverymini.entity.User;

import java.time.LocalDateTime;
import java.util.List;

// 토큰이 아니라 DB의 현재 회원 정보라 바뀐 역할이 바로 보인다
public record MyInfoResponse(
        Long id,
        String username,
        Role role,
        LocalDateTime createdAt,
        List<Long> storeIds, // OWNER가 아니면 빈 배열
        String email, // 없으면 null
        boolean hasPassword,     // false면 소셜로만 가입한 회원이라 현재 비밀번호 없이 새로 설정한다
        boolean demoAccount, // 화면에서 비밀번호와 이메일 변경을 숨긴다
        boolean emailVerified, // false면 비밀번호 찾기에 쓸 수 없다
        String pendingEmail) { // 인증을 기다리는 주소. 없으면 null

    public static MyInfoResponse of(User user, List<Long> storeIds, boolean demoAccount, String pendingEmail) {
        return new MyInfoResponse(user.getId(), user.getUsername(), user.getRole(), user.getCreatedAt(), storeIds,
                user.getEmail(), user.hasPassword(), demoAccount, user.isEmailVerified(), pendingEmail);
    }
}
