package com.careconnet.appointment_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnet.appointment_service.client.DoctorClient;
import com.careconnet.appointment_service.client.PatientClient;
import com.careconnet.appointment_service.dto.DoctorResponse;
import com.careconnet.appointment_service.dto.PatientResponse;
import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;
import com.careconnet.appointment_service.repository.AppointmentRepository;
import com.careconnet.appointment_service.security.ClinicContext;
import com.careconnet.appointment_service.support.TestDatabase;

import feign.FeignException;
import feign.Request;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AppointmentApiIntegrationTest {

    private static final String URL = "/api/appointments";

    @MockitoBean
    PatientClient patientClient;

    @MockitoBean
    DoctorClient doctorClient;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    AppointmentRepository appointmentRepository;

    @Autowired
    PostgreSQLContainer postgres;

    /** The container owner is a superuser, so it sees every clinic: fixtures and raw probes only. */
    private static JdbcTemplate ownerJdbc;

    @Value("${app.jwt.secret}")
    String jwtSecret;

    @BeforeEach
    void cleanTableAndStubClients() {
        if (ownerJdbc == null) {
            ownerJdbc = TestDatabase.ownerJdbc(postgres);
        }
        TestDatabase.truncateAppointments(ownerJdbc);
        when(patientClient.getPatientById(anyLong())).thenReturn(patient("Asha", "Rao"));
        when(doctorClient.getDoctorById(anyLong())).thenReturn(doctor("Dr. Vikram Mehta"));
    }

    @Test
    void requestWithoutTokenIsRejectedWith401() throws Exception {
        mockMvc.perform(get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void adminBooksAppointmentWithNamesResolvedFromPatientService() throws Exception {
        mockMvc.perform(as(adminToken(), post(URL)).content(bookingJson(1L, 7L, tomorrow())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientName").value("Asha Rao"))
                .andExpect(jsonPath("$.doctorName").value("Dr. Vikram Mehta"))
                .andExpect(jsonPath("$.status").value("SCHEDULED"));

        assertThat(allInClinic()).singleElement().satisfies(row -> {
            assertThat(row.getPatientId()).isEqualTo(1L);
            assertThat(row.getDoctorId()).isEqualTo(7L);
            assertThat(row.getPatientName()).isEqualTo("Asha Rao");
            assertThat(row.getDoctorName()).isEqualTo("Dr. Vikram Mehta");
        });
    }

    @Test
    void doctorBooksForThemselves() throws Exception {
        mockMvc.perform(as(doctorToken(7L), post(URL)).content(bookingJson(1L, 7L, tomorrow())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.doctorId").value(7));

        assertThat(countInClinic()).isEqualTo(1);
    }

    @Test
    void doctorCannotBookForAnotherDoctor() throws Exception {
        mockMvc.perform(as(doctorToken(7L), post(URL)).content(bookingJson(1L, 8L, tomorrow())))
                .andExpect(status().isForbidden());

        assertThat(countInClinic()).isZero();
        verify(patientClient, never()).getPatientById(any());
    }

    @Test
    void doctorTokenWithoutDoctorIdClaimCannotBook() throws Exception {
        mockMvc.perform(as(doctorToken(null), post(URL)).content(bookingJson(1L, 7L, tomorrow())))
                .andExpect(status().isForbidden());

        assertThat(countInClinic()).isZero();
    }

    @Test
    void bookingForUnknownPatientReturns404() throws Exception {
        when(patientClient.getPatientById(99L)).thenThrow(
                new FeignException.NotFound("Not Found", feignRequest(), null, Map.of()));

        mockMvc.perform(as(adminToken(), post(URL)).content(bookingJson(99L, 7L, tomorrow())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        assertThat(countInClinic()).isZero();
    }

    @Test
    void bookingWhilePatientServiceIsDownReturns503() throws Exception {
        when(patientClient.getPatientById(1L)).thenThrow(
                new FeignException.ServiceUnavailable("Service Unavailable", feignRequest(), null, Map.of()));

        mockMvc.perform(as(adminToken(), post(URL)).content(bookingJson(1L, 7L, tomorrow())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));

        assertThat(countInClinic()).isZero();
    }

    @Test
    void bookingInThePastIsRejectedWith400() throws Exception {
        mockMvc.perform(as(adminToken(), post(URL))
                        .content(bookingJson(1L, 7L, LocalDateTime.now().minusDays(1).withNano(0))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.appointmentDateTime").exists());

        assertThat(countInClinic()).isZero();
    }

    @Test
    void doctorChangesStatusOfOwnAppointment() throws Exception {
        Appointment own = seed(1L, 7L);

        mockMvc.perform(as(doctorToken(7L), patch(URL + "/" + own.getId() + "/status"))
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(inClinicById(own.getId()).getStatus())
                .isEqualTo(AppointmentStatus.COMPLETED);
    }

    @Test
    void doctorCannotChangeStatusOfAnotherDoctorsAppointment() throws Exception {
        Appointment other = seed(1L, 8L);

        mockMvc.perform(as(doctorToken(7L), patch(URL + "/" + other.getId() + "/status"))
                        .content("{\"status\":\"CANCELLED\"}"))
                .andExpect(status().isForbidden());

        assertThat(inClinicById(other.getId()).getStatus())
                .isEqualTo(AppointmentStatus.SCHEDULED);
    }

    @Test
    void doctorCannotDeleteAppointment() throws Exception {
        Appointment own = seed(1L, 7L);

        mockMvc.perform(as(doctorToken(7L), delete(URL + "/" + own.getId())))
                .andExpect(status().isForbidden());

        assertThat(existsInClinic(own.getId())).isTrue();
    }

    @Test
    void adminDeletesAppointment() throws Exception {
        Appointment appointment = seed(1L, 7L);

        mockMvc.perform(as(adminToken(), delete(URL + "/" + appointment.getId())))
                .andExpect(status().isNoContent());

        assertThat(existsInClinic(appointment.getId())).isFalse();
    }

    @Test
    void listByPatientReadsStoredSnapshotWithoutCallingPatientService() throws Exception {
        seed(1L, 7L);
        seed(1L, 8L);
        seed(2L, 7L);

        mockMvc.perform(as(doctorToken(7L), get(URL).param("patientId", "1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[*].patientId").value(everyItem(
                        is(1))))
                .andExpect(jsonPath("$.content[0].patientName").value("Stored Patient"));

        verify(patientClient, never()).getPatientById(any());
        verify(doctorClient, never()).getDoctorById(any());
    }

    /**
     * Every row written through the application has to declare its clinic: the V5 policy rejects
     * an insert whose clinic_id is not the one in app.clinic_id, and a read without the setting
     * comes back empty, so the probes above run inside the clinic too.
     */
    private <T> T inClinic(Supplier<T> work) {
        return ClinicContext.callInClinic(CLINIC_ID, work);
    }

    private List<Appointment> allInClinic() {
        return inClinic(appointmentRepository::findAll);
    }

    private long countInClinic() {
        return inClinic(appointmentRepository::count);
    }

    private Appointment inClinicById(Long id) {
        return inClinic(() -> appointmentRepository.findById(id)).orElseThrow();
    }

    private boolean existsInClinic(Long id) {
        return inClinic(() -> appointmentRepository.existsById(id));
    }

    private Appointment seed(Long patientId, Long doctorId) {
        return inClinic(() -> appointmentRepository.save(Appointment.builder()
                .clinicId(CLINIC_ID)
                .patientId(patientId)
                .doctorId(doctorId)
                .patientName("Stored Patient")
                .doctorName("Stored Doctor")
                .appointmentDateTime(tomorrow())
                .status(AppointmentStatus.SCHEDULED)
                .build()));
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON);
    }

    private static final long CLINIC_ID = 1L;

    private String adminToken() {
        return token("admin@careconnect.test", "ADMIN", null);
    }

    private String doctorToken(Long doctorId) {
        return token("doctor@careconnect.test", "DOCTOR", doctorId);
    }

    private String token(String email, String role, Long doctorId) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        var builder = Jwts.builder()
                .subject(email)
                .claim("role", role)
                .claim("clinic_id", CLINIC_ID)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000));
        if (doctorId != null) {
            builder.claim("doctorId", doctorId);
        }
        return builder.signWith(key).compact();
    }

    private static String bookingJson(Long patientId, Long doctorId, LocalDateTime when) {
        return """
                {"patientId": %d, "doctorId": %d, "appointmentDateTime": "%s"}
                """.formatted(patientId, doctorId, when);
    }

    private static LocalDateTime tomorrow() {
        return LocalDateTime.now().plusDays(1).withNano(0);
    }

    private static PatientResponse patient(String firstName, String lastName) {
        return new PatientResponse(1L, firstName, lastName, null, null, LocalDate.of(1990, 1, 1),
                null, null, null, null, null, null, null);
    }

    private static DoctorResponse doctor(String fullName) {
        return new DoctorResponse(7L, fullName, true, "Cardiology", "Cardiology");
    }

    private static Request feignRequest() {
        return Request.create(Request.HttpMethod.GET, "http://patient-service/api/patients/1",
                Map.of(), null, StandardCharsets.UTF_8, null);
    }
}
