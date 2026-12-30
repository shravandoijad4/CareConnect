package com.careconnet.appointment_service.security;

/** What the verified token says about the caller, carried on the Authentication's details. */
public record TokenDetails(Long doctorId, Long clinicId) {
}
