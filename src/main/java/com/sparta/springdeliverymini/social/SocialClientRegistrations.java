package com.sparta.springdeliverymini.social;

import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// 키가 설정된 공급자만 담는다.
// Spring Boot 기본 설정은 키가 비어 있으면 기동하지 않아 로컬이나 CI에서 공급자를 끌 수 없다
public class SocialClientRegistrations implements ClientRegistrationRepository, Iterable<ClientRegistration> {

    private final Map<String, ClientRegistration> registrations;
    private final Map<String, SocialProvider> providers;

    public SocialClientRegistrations(Map<SocialProvider, ClientRegistration> enabled) {
        Map<String, ClientRegistration> regs = new LinkedHashMap<>();
        Map<String, SocialProvider> provs = new LinkedHashMap<>();
        enabled.forEach((provider, registration) -> {
            regs.put(provider.registrationId(), registration);
            provs.put(provider.registrationId(), provider);
        });
        this.registrations = Map.copyOf(regs);
        this.providers = Map.copyOf(provs);
    }

    @Override
    public ClientRegistration findByRegistrationId(String registrationId) {
        return registrationId == null ? null : registrations.get(registrationId);
    }

    // 키가 없는 공급자는 비어 있다
    public Optional<SocialProvider> provider(String registrationId) {
        return Optional.ofNullable(registrationId == null ? null : providers.get(registrationId));
    }

    // 버튼 순서가 바뀌지 않도록 이름순으로 정한다
    public List<String> enabledIds() {
        return registrations.keySet().stream().sorted().toList();
    }

    @Override
    public Iterator<ClientRegistration> iterator() {
        return registrations.values().iterator();
    }
}
