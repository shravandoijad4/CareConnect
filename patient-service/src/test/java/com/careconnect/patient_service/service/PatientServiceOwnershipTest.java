package com.careconnect.patient_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import com.careconnect.patient_service.audit.AuditAction;
import com.careconnect.patient_service.audit.AuditService;
import com.careconnect.patient_service.auth.Role;
import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.clinic.ClinicRepository;
import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.doctor.DoctorProfileRepository;
import com.careconnect.patient_service.dto.PageResponse;
import com.careconnect.patient_service.dto.PatientRequest;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.dto.PatientStatsResponse;
import com.careconnect.patient_service.exception.PatientAlreadyAssignedException;
import com.careconnect.patient_service.exception.PatientNotFoundException;
import com.careconnect.patient_service.model.Patient;
import com.careconnect.patient_service.repository.PatientRepository;
import com.careconnect.patient_service.support.TestAuth;

/** Unit tests (no Spring, no database): repositories are mocked. */
@ExtendWith(MockitoExtension.class)
class PatientServiceOwnershipTest {

    private static final String DOCTOR_EMAIL = "doc@clinic.test";
    private static final Long CLINIC = 7L;

    @Mock PatientRepository patientRepository;
    @Mock AuditService auditService;
    @Mock DoctorProfileRepository doctorProfileRepository;
    @Mock ClinicRepository clinicRepository;
    @InjectMocks PatientService service;

    /** The service reads the clinic from the request's authentication, exactly as JwtAuthFilter set it. */
    @BeforeEach
    void authenticate() {
        TestAuth.set(DOCTOR_EMAIL, Role.DOCTOR, CLINIC);
    }

    @AfterEach
    void clearAuthentication() {
        TestAuth.clear();
    }

    private static DoctorProfile doctor(long id, String email) {
        User u = User.builder().id(id).email(email).fullName("Dr " + id).build();
        return DoctorProfile.builder().id(id).user(u).department("Cardiology").build();
    }

    private static PatientRequest request(Long doctorId) {
        return new PatientRequest("A", "B", "a@b.test", null, null, null, null, doctorId);
    }

    @Test
    void doctorCreatesPatient_isAutoAssignedToOwnProfile_ignoringRequestDoctorId() {
        DoctorProfile me = doctor(1L, DOCTOR_EMAIL);
        when(patientRepository.existsByEmailAndClinicId("a@b.test", CLINIC)).thenReturn(false);
        when(doctorProfileRepository.findByUserEmailAndClinicId(DOCTOR_EMAIL, CLINIC)).thenReturn(Optional.of(me));
        when(patientRepository.save(any(Patient.class))).thenAnswer(i -> i.getArgument(0));

        PatientResponse res = service.create(request(99L), DOCTOR_EMAIL, false); // 99 must be ignored

        assertThat(res.doctorId()).isEqualTo(1L);
        assertThat(res.doctorName()).isEqualTo("Dr 1");
        assertThat(res.department()).isEqualTo("Cardiology");
        verify(doctorProfileRepository, never()).findByIdAndClinicId(any(), any());
    }

    @Test
    void doctorCannotGetAnotherDoctorsPatient_looksLikeNotFound() {
        when(patientRepository.findOwnOrUnassignedById(5L, CLINIC, DOCTOR_EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(5L, DOCTOR_EMAIL, false))
                .isInstanceOf(PatientNotFoundException.class);
        verify(patientRepository, never()).findByIdAndClinicId(any(), any());
    }

    @Test
    void doctorCannotUpdateAnotherDoctorsPatient_looksLikeNotFound() {
        when(patientRepository.findByIdAndClinicIdAndDoctorUserEmail(5L, CLINIC, DOCTOR_EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(5L, request(null), DOCTOR_EMAIL, false))
                .isInstanceOf(PatientNotFoundException.class);
        verify(patientRepository, never()).saveAndFlush(any());
    }

    @Test
    void doctorList_isAlwaysPaged_neverAnUnboundedFindAll() {
        Patient mine = Patient.builder().id(1L).firstName("A").lastName("B").doctor(doctor(1L, DOCTOR_EMAIL)).build();
        Patient unassigned = Patient.builder().id(2L).build();
        when(patientRepository.findAll(ArgumentMatchers.<Specification<Patient>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(mine, unassigned), PageRequest.of(0, 20), 2));

        PageResponse<PatientResponse> page = service.getAll(DOCTOR_EMAIL, false, null, "all", 0, 20, "lastName,asc");

        assertThat(page.content()).hasSize(2);
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.content().get(1).doctorId()).isNull();
        verify(patientRepository, never()).findAll();
    }

    @Test
    void list_clampsPageSizeAndAppendsIdAsTheFinalSort() {
        when(patientRepository.findAll(ArgumentMatchers.<Specification<Patient>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.getAll(DOCTOR_EMAIL, false, null, "all", -3, 100_000, "firstName,desc");

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(patientRepository).findAll(ArgumentMatchers.<Specification<Patient>>any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(100);
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getSort())
                .containsExactly(Sort.Order.desc("firstName"), Sort.Order.asc("id"));
    }

    @Test
    void list_fallsBackToLastNameWhenTheSortPropertyIsUnknown() {
        when(patientRepository.findAll(ArgumentMatchers.<Specification<Patient>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.getAll(DOCTOR_EMAIL, false, null, "all", 0, 20, "passwordHash,desc");

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(patientRepository).findAll(ArgumentMatchers.<Specification<Patient>>any(), pageable.capture());
        assertThat(pageable.getValue().getSort())
                .containsExactly(Sort.Order.asc("lastName"), Sort.Order.asc("id"));
    }

    @Test
    void stats_useTheVisibilityScopedQueryForADoctor() {
        when(patientRepository.statsForDoctor(CLINIC, DOCTOR_EMAIL))
                .thenReturn(new PatientStatsResponse(17, 10, 7, 10));

        assertThat(service.stats(DOCTOR_EMAIL, false)).isEqualTo(new PatientStatsResponse(17, 10, 7, 10));
        verify(patientRepository, never()).statsForAdmin(any());
    }

    @Test
    void stats_useTheUnscopedQueryForAnAdmin() {
        when(patientRepository.statsForAdmin(CLINIC)).thenReturn(new PatientStatsResponse(25, 18, 7, 0));

        assertThat(service.stats("admin@clinic.test", true)).isEqualTo(new PatientStatsResponse(25, 18, 7, 0));
        verify(patientRepository, never()).statsForDoctor(any(), any());
    }

    @Test
    void doctorCanGetUnassignedPatient() {
        Patient unassigned = Patient.builder().id(7L).build();
        when(patientRepository.findOwnOrUnassignedById(7L, CLINIC, DOCTOR_EMAIL)).thenReturn(Optional.of(unassigned));

        assertThat(service.getById(7L, DOCTOR_EMAIL, false).doctorId()).isNull();
        verify(patientRepository, never()).findByIdAndClinicId(any(), any());
    }

    @Test
    void doctorCannotUpdateUnassignedPatient_mustClaimFirst() {
        // update only uses the own-patients query; an unassigned patient is not returned by it
        when(patientRepository.findByIdAndClinicIdAndDoctorUserEmail(7L, CLINIC, DOCTOR_EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(7L, request(null), DOCTOR_EMAIL, false))
                .isInstanceOf(PatientNotFoundException.class);
        verify(patientRepository, never()).findOwnOrUnassignedById(any(), any(), any());
        verify(patientRepository, never()).saveAndFlush(any());
    }

    @Test
    void claim_success_assignsOwnProfile_andAudits() {
        DoctorProfile me = doctor(1L, DOCTOR_EMAIL);
        Patient claimed = Patient.builder().id(7L).doctor(me).build();
        when(doctorProfileRepository.findByUserEmailAndClinicId(DOCTOR_EMAIL, CLINIC)).thenReturn(Optional.of(me));
        when(patientRepository.claim(eq(7L), eq(CLINIC), eq(me), any(LocalDateTime.class))).thenReturn(1);
        when(patientRepository.findByIdAndClinicId(7L, CLINIC)).thenReturn(Optional.of(claimed));

        PatientResponse res = service.claim(7L, DOCTOR_EMAIL);

        assertThat(res.doctorId()).isEqualTo(1L);
        verify(auditService).record(eq(AuditAction.UPDATE), eq("PATIENT"), eq(7L), any());
    }

    @Test
    void claim_whenZeroRowsAndOwnedByOtherDoctor_throwsConflict() {
        DoctorProfile me = doctor(1L, DOCTOR_EMAIL);
        Patient theirs = Patient.builder().id(7L).doctor(doctor(2L, "other@clinic.test")).build();
        when(doctorProfileRepository.findByUserEmailAndClinicId(DOCTOR_EMAIL, CLINIC)).thenReturn(Optional.of(me));
        when(patientRepository.claim(eq(7L), eq(CLINIC), eq(me), any(LocalDateTime.class))).thenReturn(0);
        when(patientRepository.findByIdAndClinicId(7L, CLINIC)).thenReturn(Optional.of(theirs));

        assertThatThrownBy(() -> service.claim(7L, DOCTOR_EMAIL))
                .isInstanceOf(PatientAlreadyAssignedException.class);
        verify(auditService, never()).record(any(), any(), any(), any());
    }

    @Test
    void claim_whenZeroRowsAndPatientMissing_throwsConflict() {
        DoctorProfile me = doctor(1L, DOCTOR_EMAIL);
        when(doctorProfileRepository.findByUserEmailAndClinicId(DOCTOR_EMAIL, CLINIC)).thenReturn(Optional.of(me));
        when(patientRepository.claim(eq(7L), eq(CLINIC), eq(me), any(LocalDateTime.class))).thenReturn(0);
        when(patientRepository.findByIdAndClinicId(7L, CLINIC)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.claim(7L, DOCTOR_EMAIL))
                .isInstanceOf(PatientAlreadyAssignedException.class);
    }

    @Test
    void claim_ofOwnPatient_isIdempotent_withoutNewAudit() {
        DoctorProfile me = doctor(1L, DOCTOR_EMAIL);
        Patient mine = Patient.builder().id(7L).doctor(me).build();
        when(doctorProfileRepository.findByUserEmailAndClinicId(DOCTOR_EMAIL, CLINIC)).thenReturn(Optional.of(me));
        when(patientRepository.claim(eq(7L), eq(CLINIC), eq(me), any(LocalDateTime.class))).thenReturn(0);
        when(patientRepository.findByIdAndClinicId(7L, CLINIC)).thenReturn(Optional.of(mine));

        assertThat(service.claim(7L, DOCTOR_EMAIL).doctorId()).isEqualTo(1L);
        verify(auditService, never()).record(any(), any(), any(), any());
    }

    @Test
    void adminSeesAllPatients_includingUnassigned() {
        Patient assigned = Patient.builder().id(1L).doctor(doctor(1L, DOCTOR_EMAIL)).build();
        Patient unassigned = Patient.builder().id(2L).build();
        when(patientRepository.findAll(ArgumentMatchers.<Specification<Patient>>any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(assigned, unassigned), PageRequest.of(0, 20), 2));

        PageResponse<PatientResponse> all = service.getAll("admin@clinic.test", true, null, "all", 0, 20, "lastName,asc");

        assertThat(all.content()).hasSize(2);
        assertThat(all.content().get(1).doctorId()).isNull();
        assertThat(all.content().get(1).doctorName()).isNull();
    }
}
