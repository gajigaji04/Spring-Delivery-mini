package com.sparta.deliverybackoffice.code;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 공통코드 요청 본문 — 길이·형식은 V26의 컬럼 길이·CHECK와 같음
// 수정 요청에 코드 값이 없는 이유: 만든 뒤 바꾸지 않음. version은 화면이 조회할 때 받은 값
final class CodeRequests {

    private static final String CODE_PATTERN = "[A-Z][A-Z0-9_]{0,49}";
    private static final String CODE_MESSAGE = "코드는 영문 대문자로 시작하고 대문자·숫자·밑줄만 50자까지 쓸 수 있습니다.";
    private static final String NAME_REQUIRED = "이름을 입력해주세요.";
    private static final String NAME_SIZE = "이름은 100자 이하로 입력해주세요.";
    private static final String DESCRIPTION_SIZE = "설명은 255자 이하로 입력해주세요.";
    private static final String SORT_ORDER = "정렬 순서는 0~9999 사이 숫자로 입력해주세요.";
    private static final String VERSION_REQUIRED = "version이 필요합니다.";

    private CodeRequests() {
    }

    record CreateGroup(
            @NotNull(message = CODE_MESSAGE) @Pattern(regexp = CODE_PATTERN, message = CODE_MESSAGE) String groupCode,
            @NotBlank(message = NAME_REQUIRED) @Size(max = 100, message = NAME_SIZE) String name,
            @Size(max = 255, message = DESCRIPTION_SIZE) String description) {
    }

    record UpdateGroup(
            @NotBlank(message = NAME_REQUIRED) @Size(max = 100, message = NAME_SIZE) String name,
            @Size(max = 255, message = DESCRIPTION_SIZE) String description,
            @NotNull(message = VERSION_REQUIRED) Integer version) {
    }

    record CreateCode(
            @NotNull(message = CODE_MESSAGE) @Pattern(regexp = CODE_PATTERN, message = CODE_MESSAGE) String code,
            @NotBlank(message = NAME_REQUIRED) @Size(max = 100, message = NAME_SIZE) String name,
            @NotNull(message = SORT_ORDER) @Min(value = 0, message = SORT_ORDER)
            @Max(value = 9999, message = SORT_ORDER) Integer sortOrder) {
    }

    record UpdateCode(
            @NotBlank(message = NAME_REQUIRED) @Size(max = 100, message = NAME_SIZE) String name,
            @NotNull(message = SORT_ORDER) @Min(value = 0, message = SORT_ORDER)
            @Max(value = 9999, message = SORT_ORDER) Integer sortOrder,
            @NotNull(message = "사용 여부가 필요합니다.") Boolean enabled,
            @NotNull(message = VERSION_REQUIRED) Integer version) {
    }
}
