package com.sparta.deliverybackoffice.schema;

import org.egovframe.rte.psl.dataaccess.mapper.EgovMapper;

import java.util.List;

@EgovMapper("schemaMapper")
public interface SchemaMapper {

    // 마지막으로 성공한 Flyway 버전
    String findCurrentVersion();

    // statuses가 비어 있으면 전체
    List<OrderStatusCount> countOrdersByStatus(List<String> statuses);
}
