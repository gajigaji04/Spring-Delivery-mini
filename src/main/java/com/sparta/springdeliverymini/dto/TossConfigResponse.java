package com.sparta.springdeliverymini.dto;

// 화면이 어느 결제 버튼과 결제창을 보여 줄지 정하는 값.
// clientKey는 공개 키다. 키를 서버 설정 한 곳에서만 관리하려고 프론트 빌드 변수 대신 API로 준다
public record TossConfigResponse(boolean enabled, String clientKey, String mode) {
}
