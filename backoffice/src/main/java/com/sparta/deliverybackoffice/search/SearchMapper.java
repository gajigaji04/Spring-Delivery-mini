package com.sparta.deliverybackoffice.search;

import org.apache.ibatis.annotations.Param;
import org.egovframe.rte.psl.dataaccess.mapper.EgovMapper;

import java.util.List;

// pattern: LIKE 특수문자를 이스케이프한 부분 일치 패턴 / keyword: 입력 그대로 (정확히 일치)
// owner·usernames: 체험 관리자의 조회 범위, 둘 다 null이면 제한 없음 (DemoScope)
@EgovMapper("searchMapper")
public interface SearchMapper {

    List<SearchResult.Member> findMembers(@Param("pattern") String pattern,
                                          @Param("usernames") List<String> usernames, @Param("limit") int limit);

    List<SearchResult.StoreItem> findStores(@Param("pattern") String pattern,
                                            @Param("owner") String owner, @Param("limit") int limit);

    // 주문번호·주문한 회원 아이디·매장 이름이 정확히 일치하는 주문, 최신순. orderId는 숫자 검색어가 아니면 null
    List<SearchResult.OrderItem> findOrders(@Param("keyword") String keyword, @Param("orderId") Long orderId,
                                            @Param("owner") String owner, @Param("usernames") List<String> usernames,
                                            @Param("limit") int limit);
}
