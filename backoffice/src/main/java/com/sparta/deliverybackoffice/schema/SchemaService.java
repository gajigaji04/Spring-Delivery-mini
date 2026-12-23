package com.sparta.deliverybackoffice.schema;

import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 스키마는 기존 앱의 Flyway가 관리하므로, 이 모듈이 기대하는 버전까지 적용됐는지 확인만 함
@Service
@Transactional(readOnly = true)
public class SchemaService extends EgovAbstractServiceImpl {

    private final SchemaMapper schemaMapper;

    public SchemaService(SchemaMapper schemaMapper) {
        this.schemaMapper = schemaMapper;
    }

    public void requireVersion(int required) throws Exception {
        String current = schemaMapper.findCurrentVersion();
        if (current == null || Integer.parseInt(current) < required) {
            throw processException("schema.version.outdated", new String[]{String.valueOf(required), current});
        }
    }
}
