package com.sparta.springdeliverymini.entity;

import com.sparta.springdeliverymini.exception.InvalidAddressException;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.regex.Pattern;

// 배송 주소. 만들 때 한 번 검증하고 바꾸지 않는다.
// 규칙은 프론트의 validateAddress.ts, DB CHECK와 같아야 한다. 알림 한 줄 표시가 깨지지 않도록 제어 문자는 받지 않는다
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DeliveryAddress {

    public static final int ROAD_ADDRESS_MAX = 150;
    public static final int DETAIL_ADDRESS_MAX = 100;

    private static final Pattern ZIP_CODE = Pattern.compile("^[0-9]{5}$");
    private static final Pattern CONTROL_CHARS = Pattern.compile("\\p{Cntrl}");

    // V18 이전 주문은 세 컬럼이 모두 null
    @Column(name = "zip_code", length = 5)
    private String zipCode;

    @Column(name = "road_address", length = ROAD_ADDRESS_MAX)
    private String roadAddress;

    // 없으면 빈 문자열이 아니라 null로 저장한다
    @Column(name = "detail_address", length = DETAIL_ADDRESS_MAX)
    private String detailAddress;

    public DeliveryAddress(String zipCode, String roadAddress, String detailAddress) {
        String zip = trim(zipCode);
        String road = trim(roadAddress);
        String detail = trim(detailAddress);

        if (zip == null || !ZIP_CODE.matcher(zip).matches()) {
            throw new InvalidAddressException("우편번호는 숫자 5자리여야 합니다.");
        }
        if (road == null) {
            throw new InvalidAddressException("도로명 주소를 입력해야 합니다.");
        }
        if (road.length() > ROAD_ADDRESS_MAX) {
            throw new InvalidAddressException("도로명 주소는 " + ROAD_ADDRESS_MAX + "자 이하여야 합니다.");
        }
        if (detail != null && detail.length() > DETAIL_ADDRESS_MAX) {
            throw new InvalidAddressException("상세 주소는 " + DETAIL_ADDRESS_MAX + "자 이하여야 합니다.");
        }
        if (CONTROL_CHARS.matcher(road).find() || (detail != null && CONTROL_CHARS.matcher(detail).find())) {
            throw new InvalidAddressException("주소에 줄바꿈 등 사용할 수 없는 문자가 있습니다.");
        }

        this.zipCode = zip;
        this.roadAddress = road;
        this.detailAddress = detail;
    }

    // 기존 delivery_address 컬럼과 응답에 쓴다
    public String fullAddress() {
        return detailAddress == null ? roadAddress : roadAddress + " " + detailAddress;
    }

    // 공백뿐이면 없는 값으로 본다
    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
