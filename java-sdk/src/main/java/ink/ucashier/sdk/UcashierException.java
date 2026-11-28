package ink.ucashier.sdk;

/**
 * errorCode: server code (e.g. "100010"), NETWORK_ERROR (result unknown),
 * HTTP_&lt;status&gt; (unexpected response) or INVALID_NOTIFY.
 */
public class UcashierException extends RuntimeException {

    private final String errorCode;
    private final String requestId;

    public UcashierException(String errorCode, String message, String requestId) {
        super(errorCode + " " + message);
        this.errorCode = errorCode;
        this.requestId = requestId;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getRequestId() {
        return requestId;
    }
}
