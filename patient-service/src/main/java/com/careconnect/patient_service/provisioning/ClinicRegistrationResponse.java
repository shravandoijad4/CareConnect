package com.careconnect.patient_service.provisioning;

public record ClinicRegistrationResponse(String status, String message) {

    static final String PENDING_APPROVAL = "PENDING_APPROVAL";

    static ClinicRegistrationResponse pendingApproval() {
        return new ClinicRegistrationResponse(PENDING_APPROVAL,
                "Registration received. The clinic has to be approved before anyone can sign in, "
                        + "and the admin account will not work until then.");
    }
}
