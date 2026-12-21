package com.careconnet.appointment_service.controller;

import com.careconnet.appointment_service.dto.AppointmentResponse;
import com.careconnet.appointment_service.dto.CreateAppointmentRequest;
import com.careconnet.appointment_service.service.AppointmentService;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;

import java.util.List;

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private final AppointmentService appointmentService;

    public AppointmentController(
            AppointmentService appointmentService) {
        this.appointmentService = appointmentService;
    }

    @PostMapping
    public AppointmentResponse createAppointment(
            @Valid @RequestBody CreateAppointmentRequest request) {
        return appointmentService.createAppointment(request);
    }
    @GetMapping("/{id}")
    public AppointmentResponse getAppointmentById(
            @PathVariable Long id) {

        return appointmentService.findById(
                id);
    }




    @GetMapping
    public List<AppointmentResponse> getAllAppointments() {
        return appointmentService.getAllAppointments();

    }
}
