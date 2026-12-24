package com.sparta.springdeliverymini.repository;

import com.sparta.springdeliverymini.entity.SocialAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SocialAccountRepository extends JpaRepository<SocialAccount, Long> {

    Optional<SocialAccount> findByProviderAndProviderUserId(String provider, String providerUserId);

    Optional<SocialAccount> findByUserIdAndProvider(Long userId, String provider);

    List<SocialAccount> findAllByUserIdOrderByIdAsc(Long userId);

    long countByUserId(Long userId);
}
