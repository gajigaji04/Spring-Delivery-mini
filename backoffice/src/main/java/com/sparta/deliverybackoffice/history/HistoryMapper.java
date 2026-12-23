package com.sparta.deliverybackoffice.history;

import org.apache.ibatis.annotations.Param;
import org.egovframe.rte.psl.dataaccess.mapper.EgovMapper;

import java.util.List;

@EgovMapper("historyMapper")
public interface HistoryMapper {

    // type이 null이면 전체. owner·usernames는 체험 관리자의 조회 범위 (DemoScope)
    List<HistoryItem> findHistories(@Param("type") HistoryType type, @Param("owner") String owner,
                                    @Param("usernames") List<String> usernames,
                                    @Param("limit") int limit, @Param("offset") int offset);
}
