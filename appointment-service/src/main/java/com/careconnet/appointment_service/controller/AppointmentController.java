package com.careconnet.appointment_service.controller;

import java.util.List;

import com.careconnet.appointment_service.client.PatientClient;
import com.careconnet.appointment_service.dto.PatientResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.careconnet.appointment_service.dto.AppointmentResponse;
import com.careconnet.appointment_service.dto.CreateAppointmentRequest;
import com.careconnet.appointment_service.dto.UpdateStatusRequest;
import com.careconnet.appointment_service.service.AppointmentService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Appointments", description = "Book, view, reschedule and cancel appointments. "
        + "Any logged-in member of staff may read every appointment; a DOCTOR may only modify their own; "
        + "only an ADMIN may delete.")
@RestController
@RequestMapping("/api/appointments")
@RequiredArgsConstructor
public class AppointmentController {

    private final AppointmentService appointmentService;
    private final PatientClient patientClient;



    @GetMapping("/test-patient/{id}")
    public PatientResponse testPatient(@PathVariable Long id) {
        return patientClient.getPatientById(id);
    }

    @Operation(summary = "Book an appointment",
            description = "patientName and doctorName are stored as a snapshot taken now, so a later rename "
                    + "does not rewrite history. A DOCTOR may only book for themselves.")
    @ApiResponse(responseCode = "201", description = "Appointment booked")
    @ApiResponse(responseCode = "400", description = "Validation failed (for example a date in the past)")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "403", description = "A DOCTOR tried to book for another doctor")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AppointmentResponse createAppointment(@Valid @RequestBody CreateAppointmentRequest request) {
        return appointmentService.createAppointment(request);
    }

    @Operation(summary = "List appointments",
            description = "Optionally filter by patientId or by doctorId. "
                    + "patientId wins if both are sent. Every logged-in user sees every appointment.")
    @ApiResponse(responseCode = "200", description = "Matching appointments (may be empty)")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @GetMapping
    public List<AppointmentResponse> getAppointments(@RequestParam(required = false) Long patientId,
                                                     @RequestParam(required = false) Long doctorId) {
        if (patientId != null) {
            return appointmentService.findByPatientId(patientId);
        }
        if (doctorId != null) {
            return appointmentService.findByDoctorId(doctorId);
        }
        return appointmentService.getAllAppointments();
    }

    @Operation(summary = "Get one appointment")
    @ApiResponse(responseCode = "200", description = "The appointment")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "404", description = "No such appointment")
    @GetMapping("/{id}")
    public AppointmentResponse getAppointmentById(
            @Parameter(description = "Appointment id", example = "1") @PathVariable Long id) {
        return appointmentService.findById(id);
    }

    @Operation(summary = "Reschedule or correct an appointment",
            description = "Replaces every field. A DOCTOR may only change their own appointments.")
    @ApiResponse(responseCode = "200", description = "The updated appointment")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "403", description = "Not this doctor's appointment")
    @ApiResponse(responseCode = "404", description = "No such appointment")
    @PutMapping("/{id}")
    public AppointmentResponse updateAppointment(@PathVariable Long id,
                                                 @Valid @RequestBody CreateAppointmentRequest request) {
        return appointmentService.update(id, request);
    }

    @Operation(summary = "Change the status",
            description = "SCHEDULED, COMPLETED, CANCELLED or RESCHEDULED. "
                    + "A DOCTOR may only change their own appointments.")
    @ApiResponse(responseCode = "200", description = "The updated appointment")
    @ApiResponse(responseCode = "400", description = "Unknown status")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "403", description = "Not this doctor's appointment")
    @ApiResponse(responseCode = "404", description = "No such appointment")
    @PatchMapping("/{id}/status")
    public AppointmentResponse changeStatus(@PathVariable Long id,
                                            @Valid @RequestBody UpdateStatusRequest request) {
        return appointmentService.changeStatus(id, request.status());
    }

    @Operation(summary = "Delete an appointment", description = "ADMIN only.")
    @ApiResponse(responseCode = "204", description = "Deleted")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "403", description = "Not an ADMIN")
    @ApiResponse(responseCode = "404", description = "No such appointment")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAppointment(@PathVariable Long id) {
        appointmentService.delete(id);
    }
}
