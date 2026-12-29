package com.careconnet.appointment_service.controller;

import java.time.LocalDateTime;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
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
import com.careconnet.appointment_service.dto.AppointmentStatsResponse;
import com.careconnet.appointment_service.dto.CreateAppointmentRequest;
import com.careconnet.appointment_service.dto.PageResponse;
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

    @Operation(summary = "List appointments, one page at a time",
            description = "Every logged-in user sees every appointment. Paging, searching, filtering and "
                    + "sorting all happen in the database, so the response size does not grow with the "
                    + "appointments table. The body is a PageResponse envelope "
                    + "({content, page, size, totalElements, totalPages, first, last}), never a bare array. "
                    + "Upcoming first: with neither from nor sort supplied, the window starts at the current "
                    + "date-time, so page 1 is today and the days ahead rather than the oldest history. "
                    + "Sending from, or sending sort, drops that implicit start and the whole history is in "
                    + "range. All filters are combined with AND.")
    @ApiResponse(responseCode = "200", description = "One page of appointments (content may be empty)")
    @ApiResponse(responseCode = "400", description = "A query parameter is not a number or not a date-time")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @GetMapping
    public PageResponse<AppointmentResponse> getAppointments(
            @Parameter(description = "Page number, starting at 0. Negative values are treated as 0.", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Rows per page. Clamped to at least 1 and at most 100.", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "property,direction. Sortable: id, appointmentDateTime, status, "
                    + "patientName, doctorName, patientId, doctorId. An unknown property falls back to "
                    + "appointmentDateTime,asc, which is also the default. id,asc is always appended so pages "
                    + "never repeat or skip a row. Sending this parameter at all turns off the upcoming-first "
                    + "start date.", example = "appointmentDateTime,asc")
            @RequestParam(required = false) String sort,
            @Parameter(description = "Case-insensitive text matched against the stored patientName and "
                    + "doctorName snapshots. Blank or absent means no filtering.", example = "asha")
            @RequestParam(required = false) String search,
            @Parameter(description = "SCHEDULED, COMPLETED, CANCELLED or RESCHEDULED. "
                    + "Blank or unknown means no filtering.", example = "SCHEDULED")
            @RequestParam(required = false) String status,
            @Parameter(description = "Only appointments for this patient.", example = "1")
            @RequestParam(required = false) Long patientId,
            @Parameter(description = "Only appointments for this doctor. Combined with patientId by AND.",
                    example = "7")
            @RequestParam(required = false) Long doctorId,
            @Parameter(description = "ISO-8601 local date-time. Only appointments at or after this moment "
                    + "(inclusive). Sending it turns off the upcoming-first start date.",
                    example = "2026-12-29T00:00:00")
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @Parameter(description = "ISO-8601 local date-time. Only appointments strictly before this "
                    + "moment (exclusive).", example = "2027-01-05T00:00:00")
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        return appointmentService.getAll(search, status, patientId, doctorId, from, to, page, size, sort);
    }

    @Operation(summary = "Appointment counts for the stat cards",
            description = "One aggregate query over every appointment, ignoring search, status, patientId, "
                    + "doctorId and the date range. The four per-status counts always add up to total.")
    @ApiResponse(responseCode = "200", description = "The total and the four per-status counts")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @GetMapping("/stats")
    public AppointmentStatsResponse stats() {
        return appointmentService.stats();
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
