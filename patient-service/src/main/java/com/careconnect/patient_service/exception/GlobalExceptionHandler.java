package com.careconnect.patient_service.exception;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.careconnect.patient_service.logging.RequestContext;
import com.careconnect.patient_service.provisioning.ClinicProvisioningException;

import lombok.extern.slf4j.Slf4j;

/**
 * Catches exceptions thrown by any controller and turns them into clean JSON
 * error responses with the correct HTTP status code.
 *
 * Log levels used:
 *   WARN  - the client did something wrong (4xx). Worth noticing, not a bug.
 *   ERROR - our code crashed (5xx). Logged with the full stack trace so it can be fixed.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // 404: the patient id doesn't exist
    @ExceptionHandler(PatientNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(PatientNotFoundException ex) {
        log.warn("Not found: {}", ex.getMessage());
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), null);
    }

    // 409: the email is already taken
    @ExceptionHandler(DuplicateEmailException.class)
    public ResponseEntity<ApiError> handleDuplicateEmail(DuplicateEmailException ex) {
        log.warn("Rejected duplicate email on patient registration"); // don't put the email in logs
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    // 409: a staff account with this email already exists
    @ExceptionHandler(DuplicateUserEmailException.class)
    public ResponseEntity<ApiError> handleDuplicateUserEmail(DuplicateUserEmailException ex) {
        log.warn("Rejected duplicate email on user creation"); // don't put the email in logs
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    // 404: the doctor does not exist
    @ExceptionHandler(DoctorNotFoundException.class)
    public ResponseEntity<ApiError> handleDoctorNotFound(DoctorNotFoundException ex) {
        log.warn("Not found: {}", ex.getMessage());
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), null);
    }

    // 409: a DOCTOR account has no doctor profile to own patients
    @ExceptionHandler(DoctorProfileMissingException.class)
    public ResponseEntity<ApiError> handleDoctorProfileMissing(DoctorProfileMissingException ex) {
        log.warn("Doctor account without profile tried to create a patient");
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    // 409: the patient is already assigned to a doctor (claim lost the race, or not claimable)
    @ExceptionHandler(PatientAlreadyAssignedException.class)
    public ResponseEntity<ApiError> handleAlreadyAssigned(PatientAlreadyAssignedException ex) {
        log.warn("Patient claim rejected: already assigned");
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    // 409: the license number belongs to another doctor
    @ExceptionHandler(DuplicateLicenseException.class)
    public ResponseEntity<ApiError> handleDuplicateLicense(DuplicateLicenseException ex) {
        log.warn("Rejected duplicate license number"); // don't put the license in logs
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    @ExceptionHandler(DuplicateClinicSlugException.class)
    public ResponseEntity<ApiError> handleDuplicateClinicSlug(DuplicateClinicSlugException ex) {
        log.warn("Rejected duplicate clinic slug on registration");
        return build(HttpStatus.CONFLICT, ex.getMessage(), null);
    }

    @ExceptionHandler(ClinicProvisioningException.class)
    public ResponseEntity<ApiError> handleClinicProvisioning(ClinicProvisioningException ex) {
        log.warn("Clinic registration refused: {}", ex.getMessage());
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), null);
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ApiError> handleTooManyRequests(TooManyRequestsException ex) {
        log.warn("Rate limit hit");
        return build(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage(), null);
    }

    // 401: wrong email or password at login
    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ApiError> handleInvalidCredentials(InvalidCredentialsException ex) {
        log.warn("Failed login attempt"); // never log the email or password that was tried
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage(), null);
    }

    // 400: the request body broke a rule in PatientRequest (@NotBlank, @Email, ...)
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(fe -> fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage()));
        log.warn("Validation failed for fields {}", fieldErrors.keySet());
        return build(HttpStatus.BAD_REQUEST, "Validation failed", fieldErrors);
    }

    // 400: the body isn't valid JSON, or a value has the wrong type (e.g. a bad date)
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadable(HttpMessageNotReadableException ex) {
        log.warn("Unreadable request body: {}", ex.getMostSpecificCause().getClass().getSimpleName());
        return build(HttpStatus.BAD_REQUEST, "Malformed JSON request", null);
    }

    // 400: a URL value has the wrong type, e.g. /api/patients/abc
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        log.warn("Invalid value for parameter '{}'", ex.getName());
        return build(HttpStatus.BAD_REQUEST, "Invalid value for '" + ex.getName() + "'", null);
    }

    // Anything else
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleOther(Exception ex) {
        // Spring's own web errors (unknown URL, wrong HTTP method, ...) already know their status.
        if (ex instanceof ErrorResponse er) {
            HttpStatusCode status = er.getStatusCode();
            log.warn("{}: {}", status.value(), ex.getMessage());
            return build(status, ex.getMessage(), null);
        }
        // A real bug: log the full stack trace, but don't leak internals to the client.
        log.error("Unexpected error", ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR,
                "Something went wrong. Quote requestId when reporting this.", null);
    }

    private ResponseEntity<ApiError> build(HttpStatusCode status, String message, Map<String, String> fieldErrors) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        ApiError body = new ApiError(
                status.value(),
                resolved != null ? resolved.getReasonPhrase() : "Error",
                message,
                fieldErrors,
                RequestContext.requestId(),
                LocalDateTime.now());
        return ResponseEntity.status(status).body(body);
    }
}
