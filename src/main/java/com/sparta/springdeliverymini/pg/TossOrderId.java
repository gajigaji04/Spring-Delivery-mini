package com.sparta.springdeliverymini.pg;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 토스에 보내는 주문번호. order-{주문 id}-{난수 16자리}
// 토스 공개 테스트 키는 여러 개발자가 함께 써서 주문 id만으로는 번호가 겹칠 수 있다
public final class TossOrderId {

    private static final Pattern FORMAT = Pattern.compile("order-(\\d{1,19})-[0-9a-f]{16}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private TossOrderId() {
    }

    public static String issue(Long orderId) {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return "order-" + orderId + "-" + HexFormat.of().formatHex(bytes);
    }

    // 대사에서 같은 토스 상점의 다른 거래를 걸러 낸다
    public static boolean isIssuedByUs(String tossOrderId) {
        return tossOrderId != null && FORMAT.matcher(tossOrderId).matches();
    }

    public static boolean belongsTo(String tossOrderId, Long orderId) {
        if (tossOrderId == null) {
            return false;
        }
        Matcher matcher = FORMAT.matcher(tossOrderId);
        return matcher.matches() && matcher.group(1).equals(String.valueOf(orderId));
    }

    // 우리 주문번호가 아니면 null
    public static Long orderIdOf(String tossOrderId) {
        if (tossOrderId == null) {
            return null;
        }
        Matcher matcher = FORMAT.matcher(tossOrderId);
        try {
            return matcher.matches() ? Long.valueOf(matcher.group(1)) : null;
        } catch (NumberFormatException e) {
            return null; // 19자리 숫자는 long 범위를 넘을 수 있다
        }
    }
}
