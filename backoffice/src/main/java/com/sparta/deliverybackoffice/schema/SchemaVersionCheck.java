package com.sparta.deliverybackoffice.schema;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

// 기존 앱의 마이그레이션이 덜 적용됐으면 기동 실패 — 요청마다 "테이블 없음" 500이 나는 것보다 원인을 바로 알 수 있음
@Component
public class SchemaVersionCheck implements ApplicationRunner {

    // 이 모듈이 쓰는 테이블이 모두 있는 버전 (V26: 공통코드, V29: 환불 처리자·수수료율 변경 이력)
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
