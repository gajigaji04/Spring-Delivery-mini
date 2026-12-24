package com.sparta.springdeliverymini.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.util.List;

// demo-data.*
//
// password: 로그인 화면의 체험하기 버튼이 채우는 공개 비밀번호
// admin-password: 공개하지 않는다. 방문자는 비밀번호 없이 데모 관리자 로그인 API로 들어온다.
// applicant-username: 승인 대기 신청을 가진 데모 회원
@ConfigurationProperties(prefix = "demo-data")
public record DemoDataProperties(boolean enabled, String password, String adminUsername, String adminPassword,
                                 String ownerUsername, String customerUsername, String applicantUsername) {

    public DemoDataProperties {
        if (!StringUtils.hasText(adminUsername)) {
            adminUsername = "demoadmin";
        }
        if (!StringUtils.hasText(ownerUsername)) {
            ownerUsername = "demoowner";
        }
        if (!StringUtils.hasText(customerUsername)) {
            customerUsername = "democustomer";
        }
        if (!StringUtils.hasText(applicantUsername)) {
            applicantUsername = "demoapplicant";
        }
        if (enabled && (!StringUtils.hasText(password) || password.length() < 8)) {
            throw new IllegalArgumentException(
                    "demo-data.enabled=true이면 demo-data.password(DEMO_PASSWORD, 8자 이상)가 필요합니다.");
        }
        if (enabled && StringUtils.hasText(adminPassword) && adminPassword.length() < 8) {
            throw new IllegalArgumentException("demo-data.admin-password(DEMO_ADMIN_PASSWORD)는 8자 이상이어야 합니다.");
        }
    }

    // 데모가 꺼져 있으면 같은 아이디의 일반 회원을 막지 않는다
    public boolean isPublicDemoAccount(String username) {
        return enabled && (ownerUsername.equals(username) || customerUsername.equals(username)
                || adminUsername.equals(username) || applicantUsername.equals(username));
    }

    public boolean isDemoAdmin(String username) {
        return enabled && adminUsername.equals(username);
    }

    public List<String> demoUsernames() {
        return List.of(adminUsername, ownerUsername, customerUsername, applicantUsername);
    }

    // 비밀번호가 로그에 남지 않게 한다
    @Override
    public String toString() {
        return "DemoDataProperties[enabled=" + enabled + ", ownerUsername=" + ownerUsername
                + ", customerUsername=" + customerUsername + ", adminUsername=" + adminUsername
                + ", applicantUsername=" + applicantUsername + "]";
    }
}
