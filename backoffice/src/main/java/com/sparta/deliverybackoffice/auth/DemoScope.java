package com.sparta.deliverybackoffice.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

// 체험 관리자의 조회 범위 — 기존 앱의 DemoAdminScope와 같은 기준(데모 사장님의 매장, 데모 회원)
// 왜: 누구나 비밀번호 없이 들어오는 계정이라, 다른 방문자·실제 회원의 데이터가 보이면 안 됨
// 회원·주문·매출을 조회하는 API는 모두 이 값을 SQL 조건으로 넘겨야 함 (쓰기는 SecurityConfig가 막음)
// 매장만 제한하면 부족함: 데모 매장에 주문한 다른 방문자의 아이디가 보이므로 회원 아이디는 visibleUsernames로 따로 제한
@Component
public class DemoScope {

    private final String adminUsername;
    private final String ownerUsername;
    private final List<String> demoUsernames;

    public DemoScope(@Value("${demo-data.admin-username}") String adminUsername,
                     @Value("${demo-data.owner-username}") String ownerUsername,
                     @Value("${demo-data.customer-username}") String customerUsername,
                     @Value("${demo-data.applicant-username}") String applicantUsername) {
        this.adminUsername = adminUsername;
        this.ownerUsername = ownerUsername;
        this.demoUsernames = List.of(adminUsername, ownerUsername, customerUsername, applicantUsername);
    }

    // 이 사장님의 매장만 볼 수 있음. null이면 제한 없음(일반 관리자)
    // 데모 사장님이 DB에 없으면 조건에 맞는 매장이 없어 빈 결과가 됨 (전체가 열리지 않음)
    public String visibleOwner(String username) {
        return adminUsername.equals(username) ? ownerUsername : null;
    }

    // 아이디를 볼 수 있는 회원. null이면 제한 없음(일반 관리자)
    public List<String> visibleUsernames(String username) {
        return adminUsername.equals(username) ? demoUsernames : null;
    }
}
