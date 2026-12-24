package com.sparta.deliverybackoffice.schema;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

// 마이그레이션이 덜 적용됐으면 요청마다 500이 나므로 기동할 때 막는다
@Component
public class SchemaVersionCheck implements ApplicationRunner {

    // 이 모듈이 쓰는 테이블과 컬럼이 모두 있는 버전
    static final int REQUIRED_VERSION = 29;

    private final SchemaService schemaService;

    public SchemaVersionCheck(SchemaService schemaService) {
        this.schemaService = schemaService;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        schemaService.requireVersion(REQUIRED_VERSION);
    }
}
