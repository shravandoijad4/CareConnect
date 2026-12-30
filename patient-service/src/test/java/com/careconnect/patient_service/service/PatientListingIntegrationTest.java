package com.careconnect.patient_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnect.patient_service.auth.Role;
import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.auth.UserRepository;
import com.careconnect.patient_service.clinic.Clinic;
import com.careconnect.patient_service.clinic.ClinicContext;
import com.careconnect.patient_service.clinic.ClinicRepository;
import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.doctor.DoctorProfileRepository;
import com.careconnect.patient_service.dto.PageResponse;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.dto.PatientStatsResponse;
import com.careconnect.patient_service.model.Patient;
import com.careconnect.patient_service.repository.PatientRepository;
import com.careconnect.patient_service.support.TestAuth;
import com.careconnect.patient_service.support.TestDatabase;

/**
 * Paging, searching, filtering and counting against a REAL PostgreSQL: the failure that matters
 * here - a count query that disagrees with the row query about what a doctor may see - only
 * shows up in the generated SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class PatientListingIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry, postgres);
    }

    private static final String ADMIN_EMAIL = "admin@clinic.test";
    private static final String MY_EMAIL = "asha@clinic.test";
    private static final String OTHER_EMAIL = "bimal@clinic.test";

    private static final int MINE = 10;
    private static final int THEIRS = 8;
    private static final int UNASSIGNED = 7;
    private static final int ALL = MINE + THEIRS + UNASSIGNED;
    private static final int VISIBLE_TO_ME = MINE + UNASSIGNED;

    @Autowired PatientService service;
    @Autowired PatientRepository patientRepository;
    @Autowired DoctorProfileRepository doctorProfileRepository;
    @Autowired UserRepository userRepository;
    @Autowired ClinicRepository clinicRepository;
    @Autowired MockMvc mockMvc;

    private DoctorProfile me;
    private Clinic clinic;

    @BeforeEach
    void seed() {
        TestAuth.clear();
        TestDatabase.truncateTenantTables(TestDatabase.ownerJdbc(postgres));

        clinic = clinicRepository.findBySlug(Clinic.DEFAULT_SLUG).orElseThrow();
        ClinicContext.runInClinic(clinic.getId(), this::seedClinic);
    }

    private void seedClinic() {
        me = newDoctor(MY_EMAIL, "Asha Rao", "Cardiology", "LIC-1");
        DoctorProfile other = newDoctor(OTHER_EMAIL, "Bimal Sen", "Neurology", "LIC-2");

        List<Patient> patients = new ArrayList<>();
        for (int i = 1; i <= ALL; i++) {
            DoctorProfile doctor = i <= MINE ? me : i <= MINE + THEIRS ? other : null;
            patients.add(Patient.builder()
                    .firstName("First" + i)
                    .lastName(String.format("Last%02d", i))
                    .email(String.format("patient%02d@clinic.test", i))
                    .phone(String.format("55500%03d", i))
                    .doctor(doctor)
                    .clinic(clinic)
                    .build());
        }
        patientRepository.saveAll(patients);
    }

    @AfterEach
    void clearAuthentication() {
        TestAuth.clear();
    }

    private DoctorProfile newDoctor(String email, String fullName, String department, String license) {
        User user = userRepository.save(User.builder()
                .email(email).passwordHash("x").fullName(fullName).role(Role.DOCTOR).enabled(true)
                .clinic(clinic).build());
        return doctorProfileRepository.save(DoctorProfile.builder()
                .user(user).specialization(department).licenseNumber(license).department(department)
                .clinic(clinic).build());
    }

    private PageResponse<PatientResponse> asAdmin(String search, String filter, int page, int size) {
        TestAuth.set(ADMIN_EMAIL, Role.ADMIN, clinic.getId());
        return service.getAll(ADMIN_EMAIL, true, search, filter, page, size, "lastName,asc");
    }

    private PageResponse<PatientResponse> asDoctor(String search, String filter, int page, int size) {
        TestAuth.set(MY_EMAIL, Role.DOCTOR, clinic.getId());
        return service.getAll(MY_EMAIL, false, search, filter, page, size, "lastName,asc");
    }

    private PatientStatsResponse statsAsAdmin() {
        TestAuth.set(ADMIN_EMAIL, Role.ADMIN, clinic.getId());
        return service.stats(ADMIN_EMAIL, true);
    }

    private PatientStatsResponse statsAsDoctor() {
        TestAuth.set(MY_EMAIL, Role.DOCTOR, clinic.getId());
        return service.stats(MY_EMAIL, false);
    }

    private static List<Long> ids(PageResponse<PatientResponse> page) {
        return page.content().stream().map(PatientResponse::id).toList();
    }

    @Test
    void consecutivePagesNeitherRepeatNorSkipAnyPatient() {
        PageResponse<PatientResponse> first = asAdmin(null, "all", 0, 10);
        PageResponse<PatientResponse> second = asAdmin(null, "all", 1, 10);
        PageResponse<PatientResponse> third = asAdmin(null, "all", 2, 10);

        assertThat(first.content()).hasSize(10);
        assertThat(second.content()).hasSize(10);
        assertThat(third.content()).hasSize(ALL - 20);
        assertThat(first.totalElements()).isEqualTo(ALL);
        assertThat(first.totalPages()).isEqualTo(3);
        assertThat(first.first()).isTrue();
        assertThat(first.last()).isFalse();
        assertThat(third.last()).isTrue();

        List<Long> seen = new ArrayList<>(ids(first));
        seen.addAll(ids(second));
        seen.addAll(ids(third));
        assertThat(seen).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(
                        patientRepository.findAll().stream().map(Patient::getId).toList());
    }

    @Test
    void hugePageSizeIsClampedToOneHundred() {
        PageResponse<PatientResponse> page = asAdmin(null, "all", 0, 100_000);

        assertThat(page.size()).isEqualTo(100);
        assertThat(page.content()).hasSize(ALL);
        assertThat(page.totalPages()).isEqualTo(1);
    }

    @Test
    void doctorTotalElementsCountsOnlyTheVisibleSet() {
        PageResponse<PatientResponse> page = asDoctor(null, "all", 0, 5);

        assertThat(page.totalElements()).isEqualTo(VISIBLE_TO_ME);
        assertThat(page.totalElements()).isNotEqualTo(ALL);
        assertThat(page.content()).hasSize(5);
        assertThat(page.totalPages()).isEqualTo(4);
    }

    @Test
    void doctorNeverSeesAnotherDoctorsPatientOnAnyPage() {
        List<Long> seen = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            PageResponse<PatientResponse> result = asDoctor(null, "all", page, 5);
            result.content().forEach(p -> assertThat(p.doctorId()).isIn(null, me.getId()));
            seen.addAll(ids(result));
        }
        assertThat(seen).doesNotHaveDuplicates().hasSize(VISIBLE_TO_ME);
    }

    @Test
    void searchMatchesLastNameIgnoringCase() {
        PageResponse<PatientResponse> page = asAdmin("LAST07", "all", 0, 20);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.content().getFirst().lastName()).isEqualTo("Last07");
    }

    @Test
    void searchMatchesEmailIgnoringCase() {
        PageResponse<PatientResponse> page = asAdmin("PATIENT12@CLINIC.TEST", "all", 0, 20);

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.content().getFirst().email()).isEqualTo("patient12@clinic.test");
    }

    @Test
    void searchMatchesTheDoctorNameAndDepartment() {
        assertThat(asAdmin("bimal", "all", 0, 100).totalElements()).isEqualTo(THEIRS);
        assertThat(asAdmin("CARDIOLOGY", "all", 0, 100).totalElements()).isEqualTo(MINE);
    }

    @Test
    void searchIsCombinedWithVisibility() {
        assertThat(asDoctor("bimal", "all", 0, 100).totalElements()).isZero();
    }

    @Test
    void filterUnassignedReturnsOnlyPatientsWithNoDoctor() {
        PageResponse<PatientResponse> page = asAdmin(null, "unassigned", 0, 100);

        assertThat(page.totalElements()).isEqualTo(UNASSIGNED);
        assertThat(page.content()).allSatisfy(p -> assertThat(p.doctorId()).isNull());
    }

    @Test
    void filterMineIsOwnPatientsForADoctorAndEmptyForAnAdmin() {
        PageResponse<PatientResponse> doctorPage = asDoctor(null, "mine", 0, 100);
        assertThat(doctorPage.totalElements()).isEqualTo(MINE);
        assertThat(doctorPage.content()).allSatisfy(p -> assertThat(p.doctorId()).isEqualTo(me.getId()));

        PageResponse<PatientResponse> adminPage = asAdmin(null, "mine", 0, 100);
        assertThat(adminPage.totalElements()).isZero();
        assertThat(adminPage.content()).isEmpty();
    }

    @Test
    void unknownFilterBehavesLikeAll() {
        assertThat(asAdmin(null, "nonsense", 0, 100).totalElements()).isEqualTo(ALL);
    }

    @Test
    void adminStatsAgreeWithThePagedEndpoint() {
        PatientStatsResponse stats = statsAsAdmin();

        assertThat(stats.total()).isEqualTo(asAdmin(null, "all", 0, 1).totalElements());
        assertThat(stats.assigned()).isEqualTo(asAdmin(null, "assigned", 0, 1).totalElements());
        assertThat(stats.unassigned()).isEqualTo(asAdmin(null, "unassigned", 0, 1).totalElements());
        assertThat(stats.mine()).isEqualTo(asAdmin(null, "mine", 0, 1).totalElements());
        assertThat(stats).isEqualTo(new PatientStatsResponse(ALL, MINE + THEIRS, UNASSIGNED, 0));
    }

    @Test
    void doctorStatsAgreeWithThePagedEndpointAndStayInsideTheVisibleSet() {
        PatientStatsResponse stats = statsAsDoctor();

        assertThat(stats.total()).isEqualTo(asDoctor(null, "all", 0, 1).totalElements());
        assertThat(stats.assigned()).isEqualTo(asDoctor(null, "assigned", 0, 1).totalElements());
        assertThat(stats.unassigned()).isEqualTo(asDoctor(null, "unassigned", 0, 1).totalElements());
        assertThat(stats.mine()).isEqualTo(asDoctor(null, "mine", 0, 1).totalElements());
        assertThat(stats).isEqualTo(new PatientStatsResponse(VISIBLE_TO_ME, MINE, UNASSIGNED, MINE));
    }

    @Test
    void listEndpointReturnsThePageEnvelope() throws Exception {
        mockMvc.perform(get("/api/patients").param("size", "10").param("page", "1")
                        .with(authentication(TestAuth.of(ADMIN_EMAIL, Role.ADMIN, clinic.getId()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(10))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(ALL))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(false));
    }

    @Test
    void statsPathIsNotSwallowedByTheIdPath() throws Exception {
        mockMvc.perform(get("/api/patients/stats")
                        .with(authentication(TestAuth.of(ADMIN_EMAIL, Role.ADMIN, clinic.getId()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(ALL))
                .andExpect(jsonPath("$.assigned").value(MINE + THEIRS))
                .andExpect(jsonPath("$.unassigned").value(UNASSIGNED))
                .andExpect(jsonPath("$.mine").value(0));
    }

    @Test
    void statsPathRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/patients/stats")).andExpect(status().isUnauthorized());
    }
}
