package com.careconnect.patient_service.logging;

import org.slf4j.MDC;

/**
 * Information about the current HTTP request (who is calling, request id, IP).
 *
 * It is stored in the logging "MDC" (Mapped Diagnostic Context) - a per-request
 * notepad. RequestLoggingFilter fills it at the start of every request and clears
 * it at the end. Because it lives in the MDC, every log line printed during the
 * request automatically shows the requestId and userId, and the audit code can
 * read the same values from here.
 */
public final class RequestContext {

    public static final String REQUEST_ID = "requestId";

    /**
     * The logged-in user's DATABASE ID as text ("42"), or "anonymous" / "system".
     * Never the email: this value is printed in every log line and logs must not
     * carry personal data. AuditService resolves the id back to an email.
     */
    public static final String USER_ID = "userId";
    public static final String CLIENT_IP = "clientIp";

    /** Used when there is no HTTP request (e.g. background jobs, tests). */
    public static final String SYSTEM_USER = "system";

    private RequestContext() {
    }

    public static String requestId() {
        return MDC.get(REQUEST_ID);
    }

    public static String userId() {
        String user = MDC.get(USER_ID);
        return user != null ? user : SYSTEM_USER;
    }

    public static String clientIp() {
        return MDC.get(CLIENT_IP);
    }
}
