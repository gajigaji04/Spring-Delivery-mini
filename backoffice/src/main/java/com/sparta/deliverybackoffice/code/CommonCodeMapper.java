package com.sparta.deliverybackoffice.code;

import org.apache.ibatis.annotations.Param;
import org.egovframe.rte.psl.dataaccess.mapper.EgovMapper;

import java.time.LocalDateTime;
import java.util.List;

@EgovMapper("commonCodeMapper")
public interface CommonCodeMapper {

    List<CodeGroup> findGroups();

    // 없으면 null
    CodeGroup findGroup(String groupCode);

    void insertGroup(@Param("groupCode") String groupCode, @Param("name") String name,
                     @Param("description") String description,
                     @Param("now") LocalDateTime now, @Param("admin") String admin);

    // 바뀐 행 수 — 0이면 없거나 version이 다름
    int updateGroup(@Param("groupCode") String groupCode, @Param("name") String name,
                    @Param("description") String description, @Param("version") int version,
                    @Param("now") LocalDateTime now, @Param("admin") String admin);

    // 사용 안 함 코드도 포함 (관리 화면용)
    List<CommonCode> findCodes(String groupCode);

    // 없으면 null
    CommonCode findCode(@Param("groupCode") String groupCode, @Param("code") String code);

    void insertCode(@Param("groupCode") String groupCode, @Param("code") String code, @Param("name") String name,
                    @Param("sortOrder") int sortOrder,
                    @Param("now") LocalDateTime now, @Param("admin") String admin);

    // 바뀐 행 수 — 0이면 없거나 version이 다름
    int updateCode(@Param("groupCode") String groupCode, @Param("code") String code, @Param("name") String name,
                   @Param("sortOrder") int sortOrder, @Param("enabled") boolean enabled, @Param("version") int version,
                   @Param("now") LocalDateTime now, @Param("admin") String admin);
}
