package com.sparta.deliverybackoffice.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

// 체험 관리자가 볼 수 있는 범위. 누구나 비밀번호 없이 들어오므로 다른 방문자의 데이터를 보여 주지 않는다.
// 회원이나 주문을 조회하는 API는 모두 이 값을 SQL 조건으로 넘겨야 한다.
// 데모 매장에 주문한 다른 방문자의 아이디도 보이면 안 되므로 회원은 visibleUsernames로 따로 제한한다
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

    // 이 사장님의 매장만 볼 수 있다. null이면 제한이 없다.
    // 데모 사장님이 DB에 없으면 전체가 아니라 빈 결과가 나온다
    public String visibleOwner(String username) {
        return adminUsername.equals(username) ? ownerUsername : null;
    }

    // 아이디를 볼 수 있는 회원. null이면 제한 없음(일반 관리자)
    public List<String> visibleUsernames(String username) {
        return adminUsername.equals(username) ? demoUsernames : null;
    }
}
