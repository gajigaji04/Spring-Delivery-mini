package com.sparta.springdeliverymini.service;

import com.sparta.springdeliverymini.config.DemoDataProperties;
import com.sparta.springdeliverymini.repository.StoreRepository;
import com.sparta.springdeliverymini.repository.UserRepository;

import static org.mockito.Mockito.mock;

// 데모가 꺼져 아무것도 제한하지 않는 DemoAdminScope
final class DemoAdminScopes {

    private DemoAdminScopes() {
    }

    static DemoAdminScope disabled() {
        return new DemoAdminScope(new DemoDataProperties(false, null, null, null, null, null, null),
                mock(UserRepository.class), mock(StoreRepository.class));
    }
}
