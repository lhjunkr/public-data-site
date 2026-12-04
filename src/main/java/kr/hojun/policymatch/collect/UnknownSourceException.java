package kr.hojun.policymatch.collect;

/** 없는 출처이거나, 출처는 있지만 수집기가 없을 때 던진다. 관리 API 는 400 으로 응답한다. */
public class UnknownSourceException extends RuntimeException {

    public UnknownSourceException(String message) {
        super(message);
    }
}
