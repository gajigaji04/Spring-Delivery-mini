package com.sparta.springdeliverymini;

import com.sparta.springdeliverymini.entity.DeliveryAddress;

// 주소 자체를 확인하지 않는 테스트에서 쓰는 주소
public final class TestAddresses {

    private TestAddresses() {
    }

    public static DeliveryAddress seoul() {
        return new DeliveryAddress("06236", "서울 강남구 테헤란로 152", "101호");
    }
}
