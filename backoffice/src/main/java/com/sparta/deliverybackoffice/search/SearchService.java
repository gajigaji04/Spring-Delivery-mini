package com.sparta.deliverybackoffice.search;

import com.sparta.deliverybackoffice.auth.DemoScope;
import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SearchService extends EgovAbstractServiceImpl {

    static final int LIMIT = 10;
    private static final int MAX_LENGTH = 50; // 매장 이름의 최대 길이
    // "123" 또는 "#123" — 18자리까지는 항상 long 범위 안
    private static final Pattern ORDER_ID = Pattern.compile("#?([0-9]{1,18})");

    private final SearchMapper mapper;
    private final DemoScope demoScope;

    public SearchService(SearchMapper mapper, DemoScope demoScope) {
        this.mapper = mapper;
        this.demoScope = demoScope;
    }

    @Transactional(readOnly = true)
    public SearchResult search(String input, String admin) throws Exception {
        String keyword = input.strip();
        Matcher matcher = ORDER_ID.matcher(keyword);
        Long orderId = matcher.matches() ? Long.valueOf(matcher.group(1)) : null;
        // 한 글자는 거의 모든 회원·매장이 걸려 의미가 없음 (주문번호는 한 자리도 있으므로 허용)
        // NUL 문자는 PostgreSQL이 받지 못해 500이 되므로 미리 거절
        if (keyword.length() > MAX_LENGTH || keyword.indexOf('\0') >= 0 || (orderId == null && keyword.length() < 2)) {
            throw processException("search.keyword.invalid", new String[]{String.valueOf(MAX_LENGTH)});
        }
        String pattern = "%" + escapeLike(keyword) + "%";
        String owner = demoScope.visibleOwner(admin);
        List<String> usernames = demoScope.visibleUsernames(admin);
        int limit = LIMIT + 1;
        return new SearchResult(
                SearchResult.Section.of(mapper.findMembers(pattern, usernames, limit), LIMIT),
                SearchResult.Section.of(mapper.findStores(pattern, owner, limit), LIMIT),
                SearchResult.Section.of(mapper.findOrders(keyword, orderId, owner, usernames, limit), LIMIT));
    }

    // 검색어의 %·_가 "아무 글자"로 해석되지 않도록 (PostgreSQL의 기본 이스케이프 문자는 \)
    private static String escapeLike(String keyword) {
        return keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
