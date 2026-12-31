package com.careconnet.appointment_service.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.AfterEach;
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

import com.careconnet.appointment_service.TestcontainersConfiguration;
import com.careconnet.appointment_service.client.DoctorClient;
import com.careconnet.appointment_service.client.PatientClient;
import com.careconnet.appointment_service.dto.AppointmentResponse;
import com.careconnet.appointment_service.dto.AppointmentStatsResponse;
import com.careconnet.appointment_service.dto.DoctorResponse;
import com.careconnet.appointment_service.dto.PageResponse;
import com.careconnet.appointment_service.dto.PatientResponse;
import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;
import com.careconnet.appointment_service.repository.AppointmentRepository;
import com.careconnet.appointment_service.security.ClinicContext;
import com.careconnet.appointment_service.service.AppointmentService;
import com.careconnet.appointment_service.support.TestAuth;
import com.careconnet.appointment_service.support.TestDatabase;

import feign.FeignException;
import feign.Request;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Stage 4 of multi-tenancy, and the appointment half of the project's most important test:
 * two clinics share the appointments table, and a caller from one must not be able to see,
 * count, reach or change a single row of the other - by list, search, status, patient id,
 * doctor id, date range, stats, get by id, update, status change, delete or booking.
 *
 * The clinic boundary is checked before doctor ownership, so a cross-clinic request is a 404
 * and never the 403 that would confirm the appointment exists.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ClinicIsolationIntegrationTest {

    private static final String URL = "/api/appointments";

    private static final long CLINIC_ONE = 1L;
    private static final long CLINIC_TWO = 2L;

    private static final String ADMIN_ONE = "admin@one.test";
    private static final String ADMIN_TWO = "admin@two.test";
    private static final String DOCTOR_ONE = "asha@one.test";

    private static final long ONE_PATIENT = 11L;
    private static final long ONE_DOCTOR = 7L;
    private static final long ONE_OTHER_DOCTOR = 9L;
    private static final long TWO_PATIENT = 22L;
    private static final long TWO_DOCTOR = 8L;

    private static final int ONE_TOTAL = 5;
    private static final int TWO_TOTAL = 6;

    private static final LocalDateTime DAWN = LocalDateTime.of(2000, 1, 1, 0, 0);
    private static final LocalDateTime ONE_FIRST =
            LocalDateTime.now().plusDays(1).truncatedTo(ChronoUnit.MINUTES);
    private static final LocalDateTime TWO_FIRST = ONE_FIRST.plusDays(40);

    @MockitoBean
    PatientClient patientClient;

    @MockitoBean
    DoctorClient doctorClient;

    @Autowired MockMvc mockMvc;
    @Autowired AppointmentService service;
    @Autowired AppointmentRepository appointmentRepository;
    @Autowired PostgreSQLContainer postgres;

    /** The container owner is a superuser, so it sees every clinic: fixtures and raw probes only. */
    private static JdbcTemplate ownerJdbc;

    @Value("${app.jwt.secret}")
    String jwtSecret;

    private List<Long> clinicOneIds;
    private List<Long> clinicTwoIds;
    private Long clinicOneOtherDoctorsId;
    private Long clinicTwoId;

    @BeforeEach
    void seed() {
        TestAuth.clear();
        if (ownerJdbc == null) {
            ownerJdbc = TestDatabase.ownerJdbc(postgres);
        }
        TestDatabase.truncateAppointments(ownerJdbc);
        when(patientClient.getPatientById(anyLong())).thenReturn(patient("Asha", "Rao"));
        when(doctorClient.getDoctorById(anyLong())).thenReturn(doctor("Dr. Alpha One"));

        clinicOneIds = new ArrayList<>();
        for (int i = 0; i < ONE_TOTAL; i++) {
            boolean last = i == ONE_TOTAL - 1;
            clinicOneIds.add(row(CLINIC_ONE, ONE_PATIENT, last ? ONE_OTHER_DOCTOR : ONE_DOCTOR,
                    "Asha One", "Dr. Alpha One", ONE_FIRST.plusDays(i), AppointmentStatus.SCHEDULED));
        }
        clinicOneOtherDoctorsId = clinicOneIds.getLast();

        clinicTwoIds = new ArrayList<>();
        for (int i = 0; i < TWO_TOTAL; i++) {
            clinicTwoIds.add(row(CLINIC_TWO, TWO_PATIENT, TWO_DOCTOR,
                    "Bimal Bravo", "Dr. Bravo Two", TWO_FIRST.plusDays(i), AppointmentStatus.CANCELLED));
        }
        clinicTwoId = clinicTwoIds.getFirst();
    }

    @AfterEach
    void clearAuthentication() {
        TestAuth.clear();
    }

    // ---------------------------------------------------------------- reads

    @Test
    void pagedListNeverLeaksAnotherClinicsAppointmentsAtAnyPageSize() {
        for (int size : new int[]{1, 2, 3, 5, 100}) {
            List<Long> seen = new ArrayList<>();
            PageResponse<AppointmentResponse> first = listAs(ADMIN_ONE, "ADMIN", CLINIC_ONE, null, 0, size);
            assertThat(first.totalElements()).isEqualTo(ONE_TOTAL);
            for (int page = 0; page < first.totalPages(); page++) {
                listAs(ADMIN_ONE, "ADMIN", CLINIC_ONE, null, page, size).content()
                        .forEach(a -> seen.add(a.id()));
            }
            assertThat(seen).containsExactlyInAnyOrderElementsOf(clinicOneIds)
                    .doesNotContainAnyElementsOf(clinicTwoIds);
        }
    }

    @Test
    void pagedListNeverLeaksAnotherClinicsAppointmentsToADoctorEither() {
        PageResponse<AppointmentResponse> page =
                listAs(DOCTOR_ONE, "DOCTOR", CLINIC_ONE, ONE_DOCTOR, 0, 100);

        assertThat(page.totalElements()).isEqualTo(ONE_TOTAL);
        assertThat(page.content().stream().map(AppointmentResponse::id).toList())
                .doesNotContainAnyElementsOf(clinicTwoIds);
    }

    @Test
    void pagedTotalElementsCountsOnlyTheCallersClinic() {
        assertThat(listAs(ADMIN_ONE, "ADMIN", CLINIC_ONE, null, 0, 1).totalElements())
                .isEqualTo(ONE_TOTAL);
        assertThat(listAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, null, 0, 1).totalElements())
                .isEqualTo(TWO_TOTAL);
    }

    @Test
    void searchNeverFindsAnotherClinicsAppointment() {
        for (String term : List.of("Bravo", "bimal", "Dr. Bravo Two")) {
            assertThat(searchAs(ADMIN_ONE, "ADMIN", CLINIC_ONE, term).totalElements())
                    .as("clinic one searching for %s", term)
                    .isZero();
        }
        assertThat(searchAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, "Bravo").totalElements())
                .isEqualTo(TWO_TOTAL);
    }

    @Test
    void statusFilterNeverCrossesTheClinicBoundary() {
        assertThat(filterAs(ADMIN_ONE, "ADMIN", CLINIC_ONE, AppointmentStatus.CANCELLED.name(), null, null)
                .totalElements()).isZero();
        assertThat(filterAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, AppointmentStatus.CANCELLED.name(), null, null)
                .totalElements()).isEqualTo(TWO_TOTAL);
        assertThat(filterAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, AppointmentStatus.SCHEDULED.name(), null, null)
                .totalElements()).isZero();
    }

    @Test
    void patientIdFilterNeverCrossesTheClinicBoundary() {
        assertThat(filterAs(ADMIN_ONE, "ADMIN", CLINIC_ONE, null, TWO_PATIENT, null)
                .totalElements()).isZero();
        assertThat(filterAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, null, ONE_PATIENT, null)
                .totalElements()).isZero();
        assertThat(filterAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, null, TWO_PATIENT, null)
                .totalElements()).isEqualTo(TWO_TOTAL);
    }

    @Test
    void doctorIdFilterNeverCrossesTheClinicBoundary() {
        assertThat(filterAs(ADMIN_ONE, "ADMIN", CLINIC_ONE, null, null, TWO_DOCTOR)
                .totalElements()).isZero();
        assertThat(filterAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, null, null, ONE_DOCTOR)
                .totalElements()).isZero();
        assertThat(filterAs(ADMIN_TWO, "ADMIN", CLINIC_TWO, null, null, TWO_DOCTOR)
                .totalElements()).isEqualTo(TWO_TOTAL);
    }

    @Test
    void dateRangeFilterNeverCrossesTheClinicBoundary() {
        LocalDateTime from = TWO_FIRST.minusDays(1);
        LocalDateTime to = TWO_FIRST.plusDays(TWO_TOTAL + 1L);

        TestAuth.set(ADMIN_ONE, "ADMIN", CLINIC_ONE, null);
        assertThat(service.getAll(null, null, null, null, from, to, 0, 100, null).totalElements())
                .isZero();
        TestAuth.set(ADMIN_ONE, "ADMIN", CLINIC_ONE, null);
        assertThat(service.getAll(null, null, null, null, DAWN, null, 0, 100, null).totalElements())
                .isEqualTo(ONE_TOTAL);

        TestAuth.set(ADMIN_TWO, "ADMIN", CLINIC_TWO, null);
        assertThat(service.getAll(null, null, null, null, from, to, 0, 100, null).totalElements())
                .isEqualTo(TWO_TOTAL);
    }

    @Test
    void statsCountOnlyTheCallersClinic() {
        TestAuth.set(ADMIN_ONE, "ADMIN", CLINIC_ONE, null);
        assertThat(service.stats())
                .isEqualTo(new AppointmentStatsResponse(ONE_TOTAL, ONE_TOTAL, 0, 0, 0));

        TestAuth.set(ADMIN_TWO, "ADMIN", CLINIC_TWO, null);
        assertThat(service.stats())
                .isEqualTo(new AppointmentStatsResponse(TWO_TOTAL, 0, 0, 0, TWO_TOTAL));
    }

    @Test
    void statsEndpointCountsOnlyTheCallersClinic() throws Exception {
        mockMvc.perform(as(get(URL + "/stats"), ADMIN_ONE, "ADMIN", CLINIC_ONE, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(ONE_TOTAL))
                .andExpect(jsonPath("$.cancelled").value(0));

        mockMvc.perform(as(get(URL + "/stats"), ADMIN_TWO, "ADMIN", CLINIC_TWO, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(TWO_TOTAL))
                .andExpect(jsonPath("$.cancelled").value(TWO_TOTAL));
    }

    @Test
    void getByIdOfAnotherClinicsAppointmentIsNotFoundAndNeverForbidden() throws Exception {
        for (Long id : clinicTwoIds) {
            mockMvc.perform(as(get(URL + "/" + id), ADMIN_ONE, "ADMIN", CLINIC_ONE, null))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404));
            mockMvc.perform(as(get(URL + "/" + id), DOCTOR_ONE, "DOCTOR", CLINIC_ONE, ONE_DOCTOR))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404));
        }
    }

    // --------------------------------------------------------------- writes

    @Test
    void updateOfAnotherClinicsAppointmentIsNotFoundAndChangesNothing() throws Exception {
        mockMvc.perform(as(put(URL + "/" + clinicTwoId), ADMIN_ONE, "ADMIN", CLINIC_ONE, null)
                        .content(bookingJson(ONE_PATIENT, ONE_DOCTOR, ONE_FIRST)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        assertThat(patientIdOf(clinicTwoId)).isEqualTo(TWO_PATIENT);
        assertThat(clinicIdOf(clinicTwoId)).isEqualTo(CLINIC_TWO);
    }

    /**
     * The ordering test. The clinic-two row belongs to doctor 8, so if the ownership check ran
     * first this clinic-one doctor would get a 403 - which would confirm the row exists. The
     * clinic boundary is the outer one, so the answer is 404.
     */
    @Test
    void statusChangeOfAnotherClinicsAppointmentIs404AndNotThe403OwnershipWouldGive() throws Exception {
        mockMvc.perform(as(patch(URL + "/" + clinicTwoId + "/status"),
                        DOCTOR_ONE, "DOCTOR", CLINIC_ONE, ONE_DOCTOR)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(as(patch(URL + "/" + clinicTwoId + "/status"), ADMIN_ONE, "ADMIN", CLINIC_ONE, null)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isNotFound());

        assertThat(statusOf(clinicTwoId)).isEqualTo(AppointmentStatus.CANCELLED.name());
    }

    /** The same doctor, the same request, inside their own clinic: still 403, so the 404 above is the clinic. */
    @Test
    void statusChangeOfAnotherDoctorsAppointmentInsideTheOwnClinicIsStill403() throws Exception {
        mockMvc.perform(as(patch(URL + "/" + clinicOneOtherDoctorsId + "/status"),
                        DOCTOR_ONE, "DOCTOR", CLINIC_ONE, ONE_DOCTOR)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        assertThat(statusOf(clinicOneOtherDoctorsId)).isEqualTo(AppointmentStatus.SCHEDULED.name());
    }

    @Test
    void deleteOfAnotherClinicsAppointmentIsNotFoundAndLeavesTheRow() throws Exception {
        mockMvc.perform(as(delete(URL + "/" + clinicTwoId), ADMIN_ONE, "ADMIN", CLINIC_ONE, null))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        assertThat(ownerJdbc.queryForObject(
                "select count(*) from appointments where id = ?", Integer.class, clinicTwoId)).isEqualTo(1);
        assertThat(totalRows()).isEqualTo(ONE_TOTAL + TWO_TOTAL);
    }

    /**
     * Booking for another clinic's patient: patient-service answers 404 for a patient outside the
     * caller's clinic since Stage 3, and the Feign client forwards the caller's own token, so the
     * name resolution fails before anything is written.
     */
    @Test
    void bookingForAnotherClinicsPatientIsRejectedAndWritesNothing() throws Exception {
        when(patientClient.getPatientById(TWO_PATIENT)).thenThrow(
                new FeignException.NotFound("Not Found", feignRequest(), null, Map.of()));

        mockMvc.perform(as(post(URL), ADMIN_ONE, "ADMIN", CLINIC_ONE, null)
                        .content(bookingJson(TWO_PATIENT, ONE_DOCTOR, ONE_FIRST.plusDays(100))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.path").value(URL));

        assertThat(totalRows()).isEqualTo(ONE_TOTAL + TWO_TOTAL);
    }

    @Test
    void anAppointmentBookedByAClinicTwoUserLandsInClinicTwo() throws Exception {
        mockMvc.perform(as(post(URL), ADMIN_TWO, "ADMIN", CLINIC_TWO, null)
                        .content(bookingJson(TWO_PATIENT, TWO_DOCTOR, ONE_FIRST.plusDays(200))))
                .andExpect(status().isCreated());

        assertThat(clinicIdOf(newestId())).isEqualTo(CLINIC_TWO);
    }

    /** clinic_id is not a field of CreateAppointmentRequest, so a body that invents one is ignored. */
    @Test
    void aClinicIdInTheRequestBodyIsIgnoredAndTheTokenWins() throws Exception {
        mockMvc.perform(as(post(URL), ADMIN_ONE, "ADMIN", CLINIC_ONE, null)
                        .content("""
                                {"patientId": %d, "doctorId": %d, "appointmentDateTime": "%s",
                                 "clinicId": %d, "patientName": "Forged", "doctorName": "Forged"}
                                """.formatted(ONE_PATIENT, ONE_DOCTOR, ONE_FIRST.plusDays(300), CLINIC_TWO)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientName").value("Asha Rao"));

        assertThat(clinicIdOf(newestId())).isEqualTo(CLINIC_ONE);
    }

    // -------------------------------------------------------------- helpers

    private PageResponse<AppointmentResponse> listAs(String email, String role, Long clinicId,
                                                     Long doctorId, int page, int size) {
        TestAuth.set(email, role, clinicId, doctorId);
        return service.getAll(null, null, null, null, DAWN, null, page, size, null);
    }

    private PageResponse<AppointmentResponse> searchAs(String email, String role, Long clinicId, String search) {
        TestAuth.set(email, role, clinicId, null);
        return service.getAll(search, null, null, null, DAWN, null, 0, 100, null);
    }

    private PageResponse<AppointmentResponse> filterAs(String email, String role, Long clinicId,
                                                       String status, Long patientId, Long doctorId) {
        TestAuth.set(email, role, clinicId, null);
        return service.getAll(null, status, patientId, doctorId, DAWN, null, 0, 100, null);
    }

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String email,
                                             String role, Long clinicId, Long doctorId) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token(email, role, clinicId, doctorId))
                .contentType(MediaType.APPLICATION_JSON);
    }

    private String token(String email, String role, Long clinicId, Long doctorId) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        var builder = Jwts.builder()
                .subject(email)
                .claim("role", role)
                .claim("clinic_id", clinicId)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000));
        if (doctorId != null) {
            builder.claim("doctorId", doctorId);
        }
        return builder.signWith(key).compact();
    }

    /**
     * Written through the application, so it has to declare its clinic: the V5 policy rejects an
     * insert whose clinic_id is not the one in app.clinic_id.
     */
    private Long row(long clinicId, long patientId, long doctorId, String patientName,
                     String doctorName, LocalDateTime when, AppointmentStatus status) {
        return ClinicContext.callInClinic(clinicId, () -> appointmentRepository.save(Appointment.builder()
                .clinicId(clinicId)
                .patientId(patientId)
                .doctorId(doctorId)
                .patientName(patientName)
                .doctorName(doctorName)
                .appointmentDateTime(when)
                .status(status)
                .build()).getId());
    }

    private static String bookingJson(Long patientId, Long doctorId, LocalDateTime when) {
        return """
                {"patientId": %d, "doctorId": %d, "appointmentDateTime": "%s"}
                """.formatted(patientId, doctorId, when);
    }

    private Long clinicIdOf(Long id) {
        return ownerJdbc.queryForObject("select clinic_id from appointments where id = ?", Long.class, id);
    }

    private Long patientIdOf(Long id) {
        return ownerJdbc.queryForObject("select patient_id from appointments where id = ?", Long.class, id);
    }

    private String statusOf(Long id) {
        return ownerJdbc.queryForObject("select status from appointments where id = ?", String.class, id);
    }

    private Long newestId() {
        return ownerJdbc.queryForObject("select max(id) from appointments", Long.class);
    }

    private int totalRows() {
        return ownerJdbc.queryForObject("select count(*) from appointments", Integer.class);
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
