package com.sparta.springdeliverymini.dto;

import com.sparta.springdeliverymini.entity.SocialAccount;

import java.time.LocalDateTime;
import java.util.List;

// hasPassword가 false면 마지막 소셜 계정은 해제할 수 없어 화면에서 버튼을 막는다
public record SocialAccountsResponse(boolean hasPassword, List<Item> accounts) {

    public record Item(String provider, LocalDateTime linkedAt) {

        public static Item from(SocialAccount account) {
            return new Item(account.getProvider(), account.getCreatedAt());
        }
    }
}
