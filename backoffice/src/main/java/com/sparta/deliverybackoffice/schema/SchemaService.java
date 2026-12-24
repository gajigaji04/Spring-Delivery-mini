package com.sparta.deliverybackoffice.schema;

import org.egovframe.rte.fdl.cmmn.EgovAbstractServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 스키마는 기존 앱의 Flyway가 바꾸고, 여기서는 필요한 버전까지 적용됐는지만 확인한다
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
