package kr.hojun.policymatch.usage;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * /go/{id} 가 브라우저를 보낼 주소 만들기 (12/19).
 *
 *  - DB 에 저장된 그 정책의 주소만 쓴다. 요청에서 주소를 받지 않으므로, 남의 사이트로 아무 데나 보내는
 *    "열린 리다이렉트(open redirect)"로 악용될 수 없다.
 *  - http · https 만 보낸다. javascript: 같은 것은 버린다 (화면의 링크 만들기와 같은 기준).
 *  - 원본 주소에 한글 · 공백이 섞여 있으면 Location 헤더에 그대로 넣을 수 없다(헤더는 ASCII).
 *    ASCII 가 아닌 글자 · 공백 · 제어 문자 · 주소에 쓸 수 없는 기호만 %XX 로 바꾸고, 이미 %XX 인 것은 그대로 둔다
 *    (두 번 바꾸면 %25XX 가 되어 주소가 깨진다). 줄바꿈도 %0D%0A 가 되므로 헤더를 끊고 다른 헤더를 끼워 넣을 수 없다.
 */
public final class RedirectTarget {

    private static final Pattern HTTP_URL = Pattern.compile("^https?://[^\\s/?#]+.*",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final String UNSAFE_ASCII = "\"<>\\^`{|}";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private RedirectTarget() {
    }

    public static Optional<String> of(String stored) {
        if (stored == null) {
            return Optional.empty();
        }
        String url = stored.strip();
        if (!HTTP_URL.matcher(url).matches()) {
            return Optional.empty();
        }
        return Optional.of(encode(url));
    }

    static String encode(String url) {
        StringBuilder sb = new StringBuilder(url.length() + 16);
        for (byte b : url.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if (c > 0x20 && c < 0x7F && UNSAFE_ASCII.indexOf(c) < 0) {
                sb.append((char) c);
            } else {
                sb.append('%').append(HEX[c >> 4]).append(HEX[c & 0xF]);
            }
        }
        return sb.toString();
    }
}
