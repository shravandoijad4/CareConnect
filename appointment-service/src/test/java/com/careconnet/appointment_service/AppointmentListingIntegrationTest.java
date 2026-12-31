package com.careconnet.appointment_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Predicate;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnet.appointment_service.client.DoctorClient;
import com.careconnet.appointment_service.client.PatientClient;
import com.careconnet.appointment_service.dto.AppointmentResponse;
import com.careconnet.appointment_service.dto.AppointmentStatsResponse;
import com.careconnet.appointment_service.dto.PageResponse;
import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;
import com.careconnet.appointment_service.repository.AppointmentRepository;
import com.careconnet.appointment_service.service.AppointmentService;
import com.careconnet.appointment_service.support.TestAuth;
import com.careconnet.appointment_service.support.TestDatabase;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Paging, searching, filtering and counting against a REAL PostgreSQL: the failures that matter
 * here - a count query that disagrees with the row query, or an offset page that repeats a row -
 * only show up in the generated SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AppointmentListingIntegrationTest {

    private static final String URL = "/api/appointments";

    private static final int UPCOMING = 25;
    private static final int PAST = 5;
    private static final int ALL = UPCOMING + PAST;

    private static final LocalDateTime DAWN = LocalDateTime.of(2000, 1, 1, 0, 0);
    private static final LocalDateTime FIRST_UPCOMING =
            LocalDateTime.now().plusDays(1).truncatedTo(ChronoUnit.MINUTES);

    private static final String[] PATIENT_NAMES = {"Asha Rao", "Bimal Sen"};
    private static final String[] DOCTOR_NAMES = {"Dr. Vikram Mehta", "Dr. Nalini Iyer", "Dr. Rahul Das"};

    @MockitoBean
    PatientClient patientClient;

    @MockitoBean
    DoctorClient doctorClient;

    @Autowired
    AppointmentService service;

    @Autowired
    AppointmentRepository appointmentRepository;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    PostgreSQLContainer postgres;

    /** The container owner is a superuser, so it sees every clinic: fixtures and raw probes only. */
    private static JdbcTemplate ownerJdbc;

    @Value("${app.jwt.secret}")
    String jwtSecret;

    private List<Appointment> seeded;

    @BeforeEach
    void seed() {
        TestAuth.set("admin@careconnect.test", "ADMIN", CLINIC_ID, null);
        if (ownerJdbc == null) {
            ownerJdbc = TestDatabase.ownerJdbc(postgres);
        }
        TestDatabase.truncateAppointments(ownerJdbc);

        List<Appointment> rows = new ArrayList<>();
        for (int i = 0; i < UPCOMING; i++) {
            rows.add(row(FIRST_UPCOMING.plusDays(i), i, AppointmentStatus.values()[i % 4]));
        }
        for (int i = 0; i < PAST; i++) {
            rows.add(row(FIRST_UPCOMING.minusDays(i + 2L), i, AppointmentStatus.COMPLETED));
        }
        seeded = appointmentRepository.saveAll(rows);
    }

    @AfterEach
    void clearAuthentication() {
        TestAuth.clear();
    }

    private static Appointment row(LocalDateTime when, int i, AppointmentStatus status) {
        long patientId = 1L + (i % 2);
        long doctorId = 7L + (i % 3);
        return Appointment.builder()
                .clinicId(CLINIC_ID)
                .patientId(patientId)
                .doctorId(doctorId)
                .patientName(PATIENT_NAMES[i % 2])
                .doctorName(DOCTOR_NAMES[i % 3])
                .appointmentDateTime(when)
                .status(status)
                .build();
    }

    private PageResponse<AppointmentResponse> defaultView(int page, int size) {
        return service.getAll(null, null, null, null, null, null, page, size, null);
    }

    private PageResponse<AppointmentResponse> everything(int page, int size) {
        return service.getAll(null, null, null, null, DAWN, null, page, size, null);
    }

    private PageResponse<AppointmentResponse> history(String search, String status, Long patientId, Long doctorId) {
        return service.getAll(search, status, patientId, doctorId, DAWN, null, 0, 100, null);
    }

    private static List<Long> ids(PageResponse<AppointmentResponse> page) {
        return page.content().stream().map(AppointmentResponse::id).toList();
    }

    private long countSeeded(Predicate<Appointment> predicate) {
        return seeded.stream().filter(predicate).count();
    }

    @Test
    void consecutivePagesNeitherRepeatNorSkipAnyAppointment() {
        PageResponse<AppointmentResponse> first = defaultView(0, 10);
        PageResponse<AppointmentResponse> second = defaultView(1, 10);
        PageResponse<AppointmentResponse> third = defaultView(2, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(second.content()).hasSize(10);
        assertThat(third.content()).hasSize(UPCOMING - 20);
        assertThat(first.totalElements()).isEqualTo(UPCOMING);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(first.first()).isTrue();
        assertThat(first.last()).isFalse();
        assertThat(third.last()).isTrue();

        List<Long> seen = new ArrayList<>(ids(first));
        seen.addAll(ids(second));
        seen.addAll(ids(third));
        assertThat(seen).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(seeded.stream()
                        .filter(a -> a.getAppointmentDateTime().isAfter(LocalDateTime.now()))
                        .map(Appointment::getId)
                        .toList());
    }

    @Test
    void hugePageSizeIsClampedToOneHundred() {
        PageResponse<AppointmentResponse> page = everything(0, 100_000);

        assertThat(page.size()).isEqualTo(100);
        assertThat(page.content()).hasSize(ALL);
        assertThat(page.totalPages()).isEqualTo(1);
    }

    @Test
    void defaultViewStartsAtNowSoPastAppointmentsAreHidden() {
        PageResponse<AppointmentResponse> page = defaultView(0, 100);

        assertThat(page.totalElements()).isEqualTo(UPCOMING);
        assertThat(page.content()).allSatisfy(a ->
                assertThat(a.appointmentDateTime()).isAfter(LocalDateTime.now()));
        assertThat(page.content().getFirst().appointmentDateTime()).isEqualTo(FIRST_UPCOMING);
    }

    @Test
    void explicitFromBringsThePastBack() {
        PageResponse<AppointmentResponse> page = service.getAll(
                null, null, null, null, DAWN, null, 0, 100, null);

        assertThat(page.totalElements()).isEqualTo(ALL);
        assertThat(page.content().getFirst().appointmentDateTime())
                .isEqualTo(FIRST_UPCOMING.minusDays(PAST + 1L));
    }

    @Test
    void explicitSortDisablesTheUpcomingOnlyDefault() {
        PageResponse<AppointmentResponse> ascending = service.getAll(
                null, null, null, null, null, null, 0, 100, "appointmentDateTime,asc");
        PageResponse<AppointmentResponse> descending = service.getAll(
                null, null, null, null, null, null, 0, 100, "appointmentDateTime,desc");

        assertThat(ascending.totalElements()).isEqualTo(ALL);
        assertThat(descending.totalElements()).isEqualTo(ALL);
        assertThat(ascending.content().getFirst().appointmentDateTime())
                .isEqualTo(FIRST_UPCOMING.minusDays(PAST + 1L));
        assertThat(descending.content().getFirst().appointmentDateTime())
                .isEqualTo(FIRST_UPCOMING.plusDays(UPCOMING - 1L));
    }

    @Test
    void anUnknownSortPropertyFallsBackToTheDefaultAndKeepsTheUpcomingOnlyViewOff() {
        PageResponse<AppointmentResponse> page = service.getAll(
                null, null, null, null, null, null, 0, 100, "passwordHash,desc");

        assertThat(page.totalElements()).isEqualTo(ALL);
        assertThat(page.content().getFirst().appointmentDateTime())
                .isEqualTo(FIRST_UPCOMING.minusDays(PAST + 1L));
    }

    @Test
    void fromIsInclusiveAndToIsExclusive() {
        LocalDateTime from = FIRST_UPCOMING.plusDays(2);
        LocalDateTime to = FIRST_UPCOMING.plusDays(5);

        PageResponse<AppointmentResponse> page = service.getAll(
                null, null, null, null, from, to, 0, 100, null);

        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.content()).extracting(AppointmentResponse::appointmentDateTime)
                .containsExactly(from, FIRST_UPCOMING.plusDays(3), FIRST_UPCOMING.plusDays(4))
                .doesNotContain(to);
    }

    @Test
    void toAloneBoundsTheWindowFromAbove() {
        LocalDateTime to = FIRST_UPCOMING.plusDays(1);

        PageResponse<AppointmentResponse> page = service.getAll(
                null, null, null, null, null, to, 0, 100, null);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.content().getFirst().appointmentDateTime()).isEqualTo(FIRST_UPCOMING);
    }

    @Test
    void searchMatchesPatientNameIgnoringCase() {
        PageResponse<AppointmentResponse> page = history("BIMAL", null, null, null);

        assertThat(page.totalElements()).isEqualTo(countSeeded(a -> a.getPatientName().equals("Bimal Sen")));
        assertThat(page.totalElements()).isPositive();
        assertThat(page.content()).allSatisfy(a -> assertThat(a.patientName()).isEqualTo("Bimal Sen"));
    }

    @Test
    void searchMatchesDoctorNameIgnoringCase() {
        PageResponse<AppointmentResponse> page = history("nalini", null, null, null);

        assertThat(page.totalElements()).isEqualTo(countSeeded(a -> a.getDoctorName().contains("Nalini")));
        assertThat(page.totalElements()).isPositive();
        assertThat(page.content()).allSatisfy(a -> assertThat(a.doctorName()).contains("Nalini"));
    }

    @Test
    void statusFiltersToThatStatusOnlyAndTheFourAddUpToEverything() {
        long summed = 0;
        for (AppointmentStatus status : AppointmentStatus.values()) {
            PageResponse<AppointmentResponse> page = history(null, status.name(), null, null);
            assertThat(page.totalElements()).isEqualTo(countSeeded(a -> a.getStatus() == status));
            assertThat(page.content()).allSatisfy(a -> assertThat(a.status()).isEqualTo(status));
            summed += page.totalElements();
        }
        assertThat(summed).isEqualTo(ALL);
    }

    @Test
    void anUnknownOrBlankStatusIsNotAFilter() {
        assertThat(history(null, "NONSENSE", null, null).totalElements()).isEqualTo(ALL);
        assertThat(history(null, "   ", null, null).totalElements()).isEqualTo(ALL);
    }

    @Test
    void patientIdAndDoctorIdStillWorkOnTheirOwn() {
        PageResponse<AppointmentResponse> byPatient = history(null, null, 1L, null);
        PageResponse<AppointmentResponse> byDoctor = history(null, null, null, 7L);

        assertThat(byPatient.totalElements()).isEqualTo(countSeeded(a -> a.getPatientId() == 1L));
        assertThat(byPatient.content()).allSatisfy(a -> assertThat(a.patientId()).isEqualTo(1L));
        assertThat(byDoctor.totalElements()).isEqualTo(countSeeded(a -> a.getDoctorId() == 7L));
        assertThat(byDoctor.content()).allSatisfy(a -> assertThat(a.doctorId()).isEqualTo(7L));
    }

    @Test
    void patientIdAndDoctorIdAreCombinedWithAndNotByPrecedence() {
        PageResponse<AppointmentResponse> both = history(null, null, 1L, 7L);
        long expected = countSeeded(a -> a.getPatientId() == 1L && a.getDoctorId() == 7L);

        assertThat(expected).isPositive();
        assertThat(both.totalElements()).isEqualTo(expected);
        assertThat(both.totalElements()).isLessThan(history(null, null, 1L, null).totalElements());
        assertThat(both.totalElements()).isLessThan(history(null, null, null, 7L).totalElements());
        assertThat(both.content()).allSatisfy(a -> {
            assertThat(a.patientId()).isEqualTo(1L);
            assertThat(a.doctorId()).isEqualTo(7L);
        });
    }

    @Test
    void idFiltersComposeWithSearchStatusAndTheDateRange() {
        assertThat(history("bimal", null, 1L, null).totalElements()).isZero();

        PageResponse<AppointmentResponse> narrow = service.getAll(
                "asha", AppointmentStatus.SCHEDULED.name(), 1L, null,
                DAWN, null, 0, 100, null);

        assertThat(narrow.totalElements()).isEqualTo(countSeeded(a ->
                a.getPatientId() == 1L
                        && a.getPatientName().equals("Asha Rao")
                        && a.getStatus() == AppointmentStatus.SCHEDULED));
        assertThat(narrow.content()).allSatisfy(a -> {
            assertThat(a.patientId()).isEqualTo(1L);
            assertThat(a.status()).isEqualTo(AppointmentStatus.SCHEDULED);
        });
    }

    @Test
    void statsCountEveryAppointmentAndSumToTheTotal() {
        AppointmentStatsResponse stats = service.stats();

        assertThat(stats.total()).isEqualTo(ALL);
        assertThat(stats.scheduled() + stats.completed() + stats.rescheduled() + stats.cancelled())
                .isEqualTo(stats.total());
    }

    @Test
    void statsAgreeWithWhatThePagedEndpointReportsForTheSameFilter() {
        AppointmentStatsResponse stats = service.stats();

        assertThat(stats.total()).isEqualTo(everything(0, 1).totalElements());
        assertThat(stats.scheduled())
                .isEqualTo(history(null, "SCHEDULED", null, null).totalElements());
        assertThat(stats.completed())
                .isEqualTo(history(null, "COMPLETED", null, null).totalElements());
        assertThat(stats.rescheduled())
                .isEqualTo(history(null, "RESCHEDULED", null, null).totalElements());
        assertThat(stats.cancelled())
                .isEqualTo(history(null, "CANCELLED", null, null).totalElements());
    }

    @Test
    void listEndpointReturnsThePageEnvelope() throws Exception {
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
                        .param("size", "10").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(UPCOMING))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(false));
    }

    @Test
    void listEndpointAcceptsTheDateRangeAsIsoLocalDateTime() throws Exception {
        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken())
                        .param("from", FIRST_UPCOMING.plusDays(2).toString())
                        .param("to", FIRST_UPCOMING.plusDays(5).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void statsPathIsNotSwallowedByTheIdPath() throws Exception {
        AppointmentStatsResponse stats = service.stats();

        mockMvc.perform(get(URL + "/stats").header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(ALL))
                .andExpect(jsonPath("$.scheduled").value(stats.scheduled()))
                .andExpect(jsonPath("$.completed").value(stats.completed()))
                .andExpect(jsonPath("$.rescheduled").value(stats.rescheduled()))
                .andExpect(jsonPath("$.cancelled").value(stats.cancelled()));
    }

    @Test
    void anyLoggedInStaffMemberMaySeeTheStats() throws Exception {
        mockMvc.perform(get(URL + "/stats").header(HttpHeaders.AUTHORIZATION, "Bearer " + doctorToken(7L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(ALL));
    }

    @Test
    void statsPathRequiresAuthentication() throws Exception {
        mockMvc.perform(get(URL + "/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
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
}
