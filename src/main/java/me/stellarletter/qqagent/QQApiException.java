package me.stellarletter.qqagent;

/** Error returned by the QQ OpenAPI or its token endpoint. Never contains the token. */
public final class QQApiException extends Exception {
    private final int code;

    public QQApiException(int code, String message) {
        super(message);
        this.code = code;
    }

    public QQApiException(String message) {
        super(message);
        this.code = -1;
    }

    public int code() {
        return code;
    }
}
