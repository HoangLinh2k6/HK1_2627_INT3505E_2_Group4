package group4.backend.soa.error;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AiServiceException extends ApiException {
    private static final HttpStatusCode UNPROCESSABLE_STATUS = HttpStatusCode.valueOf(422);

    public AiServiceException(HttpStatusCode status, String code, String detail) {
        super(status, code, detail);
    }

    public AiServiceException(HttpStatusCode status, String code, String detail, Throwable cause) {
        super(status, code, detail, cause);
    }

    public AiServiceException(HttpStatusCode status, String code, String detail,
                              List<ApiErrorResponse.FieldError> fieldErrors) {
        super(status, code, detail, fieldErrors);
    }

    public static AiServiceException serviceUnavailable(String code, String detail) {
        return new AiServiceException(HttpStatus.SERVICE_UNAVAILABLE, code, detail);
    }

    public static AiServiceException serviceUnavailable(String code, String detail, Throwable cause) {
        return new AiServiceException(HttpStatus.SERVICE_UNAVAILABLE, code, detail, cause);
    }

    public static AiServiceException unprocessableEntity(String code, String detail) {
        return new AiServiceException(UNPROCESSABLE_STATUS, code, detail);
    }

    public static AiServiceException unprocessableEntity(String code, String detail, Throwable cause) {
        return new AiServiceException(UNPROCESSABLE_STATUS, code, detail, cause);
    }
}
