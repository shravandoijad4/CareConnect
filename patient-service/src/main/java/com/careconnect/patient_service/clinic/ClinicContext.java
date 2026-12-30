package com.careconnect.patient_service.clinic;

import java.util.Objects;
import java.util.function.Supplier;

import com.careconnect.patient_service.auth.CurrentUser;

/** The clinic every database transaction on this thread is allowed to touch. */
public final class ClinicContext {

    private static final ThreadLocal<Long> OVERRIDE = new ThreadLocal<>();

    private ClinicContext() {
    }

    public static Long currentClinicId() {
        Long override = OVERRIDE.get();
        return override != null ? override : CurrentUser.clinicId();
    }

    public static void runInClinic(Long clinicId, Runnable work) {
        callInClinic(clinicId, () -> {
            work.run();
            return null;
        });
    }

    public static <T> T callInClinic(Long clinicId, Supplier<T> work) {
        Objects.requireNonNull(clinicId, "clinicId");
        Long previous = OVERRIDE.get();
        OVERRIDE.set(clinicId);
        try {
            return work.get();
        } finally {
            if (previous == null) {
                OVERRIDE.remove();
            } else {
                OVERRIDE.set(previous);
            }
        }
    }
}
