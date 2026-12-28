package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidOwnerApplicationStatusException;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.Locale;

@Entity
@Table(name = "users") // user는 PostgreSQL 예약어
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, length = 20)
    private String username;

    // BCrypt 해시. 소셜로만 가입한 회원은 null
    @Column
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    // 비밀번호 재설정 링크를 받는 주소. 소문자로 저장하고 한 주소는 한 회원만 쓴다.
    // 인증 대기 중인 주소는 email_verification_tokens에 있다
    @Column(unique = true)
    private String email;

    // null이면 확인하지 않은 주소라 비밀번호 찾기에 쓸 수 없다
    private LocalDateTime emailVerifiedAt;

    public User(String username, String password, Role role) {
        this.username = username;
        this.password = password;
        this.role = role;
    }

    // 일반 가입과 같이 항상 CUSTOMER
    public static User socialCustomer(String username) {
        return new User(username, null, Role.CUSTOMER);
    }

    // 인증 링크를 열었을 때만 주소가 바뀐다
    public void verifyEmail(String email, LocalDateTime now) {
        String normalized = normalizeEmail(email);
        if (normalized == null || now == null) {
            throw new IllegalArgumentException("인증할 이메일과 시각이 필요합니다.");
        }
        this.email = normalized;
        this.emailVerifiedAt = now;
    }

    public boolean isEmailVerified() {
        return email != null && emailVerifiedAt != null;
    }

    // 해시된 값만 받는다
    public void changePassword(String encodedPassword) {
        if (encodedPassword == null || encodedPassword.isBlank()) {
            throw new IllegalArgumentException("비밀번호 해시가 필요합니다.");
        }
        this.password = encodedPassword;
    }

    // 저장할 때와 조회할 때 같은 규칙을 쓴다
    public static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public boolean hasPassword() {
        return password != null;
    }

    // 관리자가 승인했을 때만 부른다. 이미 발급한 Access Token의 역할은 재발급할 때 바뀐다
    public void promoteToOwner() {
        if (role != Role.CUSTOMER) {
            throw new InvalidOwnerApplicationStatusException("고객 계정만 사장님으로 전환할 수 있습니다. 현재 역할: " + role);
        }
        this.role = Role.OWNER;
    }
}