package com.novatech.cybertech.services.implementation.catalog;

import com.novatech.cybertech.dto.request.user.UserCreateRequestDto;
import com.novatech.cybertech.dto.request.user.UserSelfUpdateRequestDto;
import com.novatech.cybertech.dto.request.user.UserUpdateRequestDto;
import com.novatech.cybertech.dto.response.user.UserResponseDto;
import com.novatech.cybertech.entities.BankCardEntity;
import com.novatech.cybertech.entities.CartEntity;
import com.novatech.cybertech.entities.UserEntity;
import com.novatech.cybertech.entities.enums.Role;
import com.novatech.cybertech.events.UserDeletedEvent;
import com.novatech.cybertech.exceptions.UserNotFoundException;
import com.novatech.cybertech.fixtures.builders.BankCardEntityBuilder;
import com.novatech.cybertech.fixtures.builders.CartEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import com.novatech.cybertech.fixtures.dto.UserDtoFixtures;
import com.novatech.cybertech.mappers.entity.UserMapper;
import com.novatech.cybertech.repositories.BankCardRepository;
import com.novatech.cybertech.repositories.CartRepository;
import com.novatech.cybertech.repositories.UserRepository;
import com.novatech.cybertech.services.core.KeycloakOutboxService;
import com.novatech.cybertech.services.core.KeycloakUserManagementService;
import com.novatech.cybertech.services.core.UserPersistenceService;
import com.novatech.cybertech.services.implementation.UserManagementServiceImp;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Mockito unit tests for {@link UserManagementServiceImp}.
 *
 * <p>Pins the following, verified after the fix:
 * <ul>
 *   <li>auto-admin guard: {@code create()} hardcodes {@link Role#USER} — request payload cannot
 *       elevate.</li>
 *   <li>compensating Keycloak delete when DB persistence fails — runs OUTSIDE any transaction
 *       (delegated to {@link UserPersistenceService} for the SQL work).</li>
 *   <li>compensation failure is logged but the original cause still propagates.</li>
 *   <li>email-change push to Keycloak with no verify-new-email step (tech debt — pinned).</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class UserManagementServiceImpTest {

    @Mock UserMapper userMapper;
    @Mock UserRepository userRepository;
    @Mock CartRepository cartRepository;
    @Mock BankCardRepository bankCardRepository;
    @Mock KeycloakUserManagementService keycloakUserManagementService;
    @Mock UserPersistenceService userPersistenceService;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock KeycloakOutboxService keycloakOutboxService;

    @InjectMocks UserManagementServiceImp service;

    // -----------------------------------------------------------------
    @Nested
    @DisplayName("create")
    class Create {

        @Test
        @DisplayName("happy path — Keycloak first, then delegates DB persistence to UserPersistenceService, returns mapped DTO")
        void create_happyPath() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            String kcId = "kc-123";
            when(keycloakUserManagementService.createUser(req.getEmail(), req.getFirstName(),
                    req.getLastName(), req.getPassword(), Role.USER)).thenReturn(kcId);
            UserResponseDto expected = UserDtoFixtures.aSampleUserResponse();
            when(userPersistenceService.saveNewUser(req, kcId)).thenReturn(expected);

            UserResponseDto result = service.create(req, "kc-admin");

            assertThat(result).isSameAs(expected);
            InOrder order = inOrder(keycloakUserManagementService, userPersistenceService);
            order.verify(keycloakUserManagementService).createUser(req.getEmail(), req.getFirstName(),
                    req.getLastName(), req.getPassword(), Role.USER);
            order.verify(userPersistenceService).saveNewUser(req, kcId);
            verify(keycloakUserManagementService, never()).deleteUser(any());
        }

        @Test
        @DisplayName("auto-admin guard: Role.USER is hardcoded regardless of payload (cannot elevate)")
        void create_autoAdminGuard_hardcodesRoleUSER() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            String kcId = "kc-x";
            when(keycloakUserManagementService.createUser(any(), any(), any(), any(), any())).thenReturn(kcId);
            when(userPersistenceService.saveNewUser(any(), eq(kcId))).thenReturn(UserDtoFixtures.aSampleUserResponse());

            service.create(req, "kc-admin");

            verify(keycloakUserManagementService).createUser(req.getEmail(), req.getFirstName(),
                    req.getLastName(), req.getPassword(), Role.USER);
        }

        @Test
        @DisplayName("DB persistence fails after Keycloak success → compensating Keycloak delete + propagates original cause")
        void create_persistenceFailAfterKeycloak_compensatesKeycloakDelete() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            String kcId = "kc-rollback";
            when(keycloakUserManagementService.createUser(any(), any(), any(), any(), any())).thenReturn(kcId);
            when(userPersistenceService.saveNewUser(req, kcId)).thenThrow(new RuntimeException("db down"));

            assertThatThrownBy(() -> service.create(req, "kc-admin"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("db down");

            verify(keycloakUserManagementService).deleteUser(kcId);
        }

        @Test
        @DisplayName("Keycloak create itself fails → no compensating delete (no kcId yet) and DB never touched")
        void create_keycloakFails_noCompensation() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            when(keycloakUserManagementService.createUser(any(), any(), any(), any(), any()))
                    .thenThrow(new RuntimeException("kc 500"));

            assertThatThrownBy(() -> service.create(req, "kc-admin"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("kc 500");

            verify(keycloakUserManagementService, never()).deleteUser(any());
            verifyNoInteractions(userPersistenceService);
        }

        @Test
        @DisplayName("compensating delete itself fails → original cause still propagates (operator must reconcile)")
        void create_compensationFails_originalCausePropagates() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            String kcId = "kc-double-fail";
            when(keycloakUserManagementService.createUser(any(), any(), any(), any(), any())).thenReturn(kcId);
            when(userPersistenceService.saveNewUser(req, kcId)).thenThrow(new RuntimeException("db down"));
            doThrow(new RuntimeException("kc delete 500"))
                    .when(keycloakUserManagementService).deleteUser(kcId);

            assertThatThrownBy(() -> service.create(req, "kc-admin"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("db down");

            verify(keycloakUserManagementService).deleteUser(kcId);
        }

        // ---------- OUTBOX (crash-safe saga) ----------

        @Test
        @DisplayName("OUTBOX — breadcrumb recorded FIRST, then Keycloak, then DB persist, then row marked DONE")
        void create_breadcrumb_thenKeycloak_thenPersist_thenDone() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            UUID outboxUuid = UUID.randomUUID();
            when(keycloakOutboxService.recordCreatePending(req.getEmail())).thenReturn(outboxUuid);
            when(keycloakUserManagementService.createUser(any(), any(), any(), any(), any())).thenReturn("kc-1");
            UserResponseDto mapped = UserDtoFixtures.aSampleUserResponse();
            when(userPersistenceService.saveNewUser(req, "kc-1")).thenReturn(mapped);

            UserResponseDto result = service.create(req, "kc-admin");

            assertThat(result).isSameAs(mapped);
            InOrder inOrder = inOrder(keycloakOutboxService, keycloakUserManagementService, userPersistenceService);
            inOrder.verify(keycloakOutboxService).recordCreatePending(req.getEmail());
            inOrder.verify(keycloakUserManagementService).createUser(any(), any(), any(), any(), any());
            inOrder.verify(userPersistenceService).saveNewUser(req, "kc-1");
            inOrder.verify(keycloakOutboxService).markDone(outboxUuid, "kc-1");
            verify(keycloakOutboxService, never()).markFailed(any(), any());
        }

        @Test
        @DisplayName("OUTBOX — DB failure: in-line compensation runs AND the row is marked terminal FAILED")
        void create_dbFailure_compensatesKeycloak_andMarksOutboxFailed() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            UUID outboxUuid = UUID.randomUUID();
            when(keycloakOutboxService.recordCreatePending(req.getEmail())).thenReturn(outboxUuid);
            when(keycloakUserManagementService.createUser(any(), any(), any(), any(), any())).thenReturn("kc-2");
            when(userPersistenceService.saveNewUser(req, "kc-2")).thenThrow(new RuntimeException("dup"));

            assertThatThrownBy(() -> service.create(req, "kc-admin")).isInstanceOf(RuntimeException.class);

            verify(keycloakUserManagementService).deleteUser("kc-2"); // compensation
            verify(keycloakOutboxService).markFailed(eq(outboxUuid), any());
            verify(keycloakOutboxService, never()).markDone(any(), any());
        }

        @Test
        @DisplayName("OUTBOX — clean Keycloak failure: row marked terminal FAILED (job has nothing to reconcile)")
        void create_keycloakFailure_marksOutboxFailed() {
            UserCreateRequestDto req = UserDtoFixtures.aValidCreateRequest();
            UUID outboxUuid = UUID.randomUUID();
            when(keycloakOutboxService.recordCreatePending(req.getEmail())).thenReturn(outboxUuid);
            when(keycloakUserManagementService.createUser(any(), any(), any(), any(), any()))
                    .thenThrow(new RuntimeException("kc 500"));

            assertThatThrownBy(() -> service.create(req, "kc-admin")).hasMessage("kc 500");

            verify(keycloakOutboxService).markFailed(eq(outboxUuid), any());
            verify(keycloakOutboxService, never()).markDone(any(), any());
        }
    }

    // -----------------------------------------------------------------
    @Nested
    @DisplayName("getAll(Pageable) / getByUUID")
    class Reads {

        @Test
        @DisplayName("getAll(Pageable) maps repository.findAll(Pageable) through the mapper")
        void getAll_happyPath() {
            org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(0, 10);
            UserEntity entity = UserEntityBuilder.aValidUser();
            UserResponseDto expected = UserDtoFixtures.aSampleUserResponse();
            org.springframework.data.domain.Page<UserEntity> page =
                    new org.springframework.data.domain.PageImpl<>(List.of(entity), pageable, 1);

            when(userRepository.findAll(pageable)).thenReturn(page);
            when(userMapper.mapFromEntityToResponseDto(entity)).thenReturn(expected);

            org.springframework.data.domain.Page<UserResponseDto> result = service.getAll(pageable);

            assertThat(result.getContent()).containsExactly(expected);
        }

        @Test
        @DisplayName("getByUUID maps the entity when found")
        void getByUUID_happyPath() {
            UUID id = UUID.randomUUID();
            UserEntity entity = UserEntityBuilder.aValidUserBuilder().uuid(id).build();
            UserResponseDto expected = UserDtoFixtures.aSampleUserResponse();
            when(userRepository.findByUuid(id)).thenReturn(Optional.of(entity));
            when(userMapper.mapFromEntityToResponseDto(entity)).thenReturn(expected);

            assertThat(service.getByUUID(id, "kc-admin")).isSameAs(expected);
        }

        @Test
        @DisplayName("getByUUID throws UserNotFoundException with the requested uuid")
        void getByUUID_notFound_throws() {
            UUID id = UUID.randomUUID();
            when(userRepository.findByUuid(id)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getByUUID(id, "kc-admin"))
                    .isInstanceOf(UserNotFoundException.class)
                    .hasMessageContaining(id.toString());
        }

        @Test
        @DisplayName("getMe resolves the caller by keycloakId and maps the entity")
        void getMe_happyPath() {
            final String keycloakId = "kc-me-1";
            final UserEntity entity = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).build();
            final UserResponseDto expected = UserDtoFixtures.aSampleUserResponse();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(entity));
            when(userMapper.mapFromEntityToResponseDto(entity)).thenReturn(expected);

            assertThat(service.getMe(keycloakId)).isSameAs(expected);
        }

        @Test
        @DisplayName("getMe throws UserNotFoundException when the subject has no local user")
        void getMe_notFound_throws() {
            final String keycloakId = "kc-me-missing";
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getMe(keycloakId))
                    .isInstanceOf(UserNotFoundException.class)
                    .hasMessageContaining(keycloakId);
        }

    }

    // -----------------------------------------------------------------
    @Nested
    @DisplayName("update")
    class Update {

        @Test
        @DisplayName("Bug 3 (Option B) — Keycloak FIRST, THEN DB persisted via UserPersistenceService (REQUIRES_NEW); returns mapped DTO")
        void updateShouldCallKeycloakBeforePersistingInDb() {
            // Bug 3 fix (Option B): Keycloak is called BEFORE the DB write, so a Keycloak rejection
            // (the common failure mode) aborts before either system is mutated. The DB save runs
            // afterwards in UserPersistenceService.updateUser (REQUIRES_NEW).
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(dto.getUuid()).keycloakId("kc-1").build();
            UserResponseDto expected = UserDtoFixtures.aSampleUserResponse();

            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(dto, user)).thenReturn(expected);

            UserResponseDto result = service.update(dto, "kc-admin");

            assertThat(result).isSameAs(expected);
            InOrder order = inOrder(keycloakUserManagementService, userPersistenceService);
            order.verify(keycloakUserManagementService).updateUser("kc-1", dto);
            order.verify(userPersistenceService).updateUser(dto, user);
        }

        @Test
        @DisplayName("missing user throws UserNotFoundException — Keycloak and persistence both untouched")
        void update_notFound_throws() {
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.update(dto, "kc-admin"))
                    .isInstanceOf(UserNotFoundException.class)
                    .hasMessageContaining(dto.getUuid().toString());

            verifyNoInteractions(keycloakUserManagementService);
            verifyNoInteractions(userPersistenceService);
        }

        @Test
        @DisplayName("Bug 3 — email change still propagated to Keycloak (after DB save)")
        void update_emailChange_pushedToKeycloak_noVerifyEmail() {
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            dto.setEmail("changed@example.com");
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(dto.getUuid()).keycloakId("kc-9").build();

            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(dto, user)).thenReturn(UserDtoFixtures.aSampleUserResponse());

            service.update(dto, "kc-admin");

            ArgumentCaptor<UserUpdateRequestDto> dtoCaptor = ArgumentCaptor.forClass(UserUpdateRequestDto.class);
            verify(keycloakUserManagementService).updateUser(org.mockito.ArgumentMatchers.eq("kc-9"), dtoCaptor.capture());
            assertThat(dtoCaptor.getValue().getEmail()).isEqualTo("changed@example.com");
            // No verify-new-email API exists — pin: KeycloakUserManagementService is the only outbound call.
        }

        @Test
        @DisplayName("Bug 3 (Option B) — Keycloak fails → DB never touched (no orphan DB mutation)")
        void updateShouldNotPersistInDbWhenKeycloakFails() {
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(dto.getUuid()).keycloakId("kc-1").build();
            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.of(user));
            doThrow(new RuntimeException("kc down")).when(keycloakUserManagementService).updateUser("kc-1", dto);

            assertThatThrownBy(() -> service.update(dto, "kc-admin"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("kc down");

            verifyNoInteractions(userPersistenceService);
        }

        @Test
        @DisplayName("Bug 3 (Option B) — Keycloak OK then DB fails → original DB exception propagates (rare: Keycloak now ahead, logged)")
        void updateShouldPropagateWhenDbFailsAfterKeycloakSuccess() {
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(dto.getUuid()).keycloakId("kc-2").build();
            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(dto, user)).thenThrow(new RuntimeException("db down"));

            assertThatThrownBy(() -> service.update(dto, "kc-admin"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("db down");

            // Keycloak was already updated (phase 1) before the DB write failed.
            verify(keycloakUserManagementService).updateUser("kc-2", dto);
        }

        // ---------- OUTBOX (crash-safe saga) ----------

        @Test
        @DisplayName("OUTBOX — breadcrumb (with payload) recorded FIRST, then Keycloak, then DB, then row DONE")
        void update_breadcrumbFirst_thenKeycloak_thenDb_thenDone() {
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(dto.getUuid()).keycloakId("kc-ob").build();
            UUID outboxUuid = UUID.randomUUID();
            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.of(user));
            when(keycloakOutboxService.recordUpdatePending("kc-ob", dto)).thenReturn(outboxUuid);
            when(userPersistenceService.updateUser(dto, user)).thenReturn(UserDtoFixtures.aSampleUserResponse());

            service.update(dto, "kc-admin");

            InOrder order = inOrder(keycloakOutboxService, keycloakUserManagementService, userPersistenceService);
            order.verify(keycloakOutboxService).recordUpdatePending("kc-ob", dto);
            order.verify(keycloakUserManagementService).updateUser("kc-ob", dto);
            order.verify(userPersistenceService).updateUser(dto, user);
            order.verify(keycloakOutboxService).markDone(outboxUuid, "kc-ob");
            verify(keycloakOutboxService, never()).markFailed(any(), any());
        }

        @Test
        @DisplayName("OUTBOX — Keycloak rejection (neither system mutated) → row marked terminal FAILED, caller retries")
        void update_keycloakRejection_marksOutboxFailedTerminal() {
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(dto.getUuid()).keycloakId("kc-rej").build();
            UUID outboxUuid = UUID.randomUUID();
            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.of(user));
            when(keycloakOutboxService.recordUpdatePending("kc-rej", dto)).thenReturn(outboxUuid);
            doThrow(new RuntimeException("duplicate realm email")).when(keycloakUserManagementService).updateUser("kc-rej", dto);

            assertThatThrownBy(() -> service.update(dto, "kc-admin")).hasMessage("duplicate realm email");

            verify(keycloakOutboxService).markFailed(eq(outboxUuid), any());
            verify(keycloakOutboxService, never()).markDone(any(), any());
            verifyNoInteractions(userPersistenceService);
        }

        @Test
        @DisplayName("OUTBOX — DB failure AFTER Keycloak success → row deliberately STAYS PENDING (job re-applies the payload)")
        void update_dbFailureAfterKeycloak_leavesRowPendingForJob() {
            UserUpdateRequestDto dto = UserDtoFixtures.aValidUpdateRequest();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(dto.getUuid()).keycloakId("kc-div").build();
            UUID outboxUuid = UUID.randomUUID();
            when(userRepository.findByUuid(dto.getUuid())).thenReturn(Optional.of(user));
            when(keycloakOutboxService.recordUpdatePending("kc-div", dto)).thenReturn(outboxUuid);
            when(userPersistenceService.updateUser(dto, user)).thenThrow(new RuntimeException("db down"));

            assertThatThrownBy(() -> service.update(dto, "kc-admin")).hasMessage("db down");

            // THE pinned contract: this is the divergence window the outbox exists to close.
            // No terminal markFailed, no markDone — the PENDING row lets the job converge the DB side.
            verify(keycloakOutboxService, never()).markFailed(any(), any());
            verify(keycloakOutboxService, never()).markDone(any(), any());
        }
    }

    // -----------------------------------------------------------------
    @Nested
    @DisplayName("updateRole — admin-only promotion/demotion, reuses the update() outbox saga")
    class UpdateRole {

        @Test
        @DisplayName("happy path: builds a uuid+role-only patch and routes it through the same Keycloak-then-DB saga as update()")
        void updateRole_happyPath_reusesOutboxSaga() {
            UUID userUuid = UUID.randomUUID();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(userUuid).keycloakId("kc-promote").build();
            UUID outboxUuid = UUID.randomUUID();
            UserResponseDto expected = UserDtoFixtures.aSampleUserResponse();

            when(userRepository.findByUuid(userUuid)).thenReturn(Optional.of(user));
            when(keycloakOutboxService.recordUpdatePending(eq("kc-promote"), any(UserUpdateRequestDto.class)))
                    .thenReturn(outboxUuid);
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user))).thenReturn(expected);

            UserResponseDto result = service.updateRole(userUuid, Role.ADMIN, "kc-admin-caller");

            assertThat(result).isSameAs(expected);

            ArgumentCaptor<UserUpdateRequestDto> patchCaptor = ArgumentCaptor.forClass(UserUpdateRequestDto.class);
            InOrder order = inOrder(keycloakOutboxService, keycloakUserManagementService, userPersistenceService);
            order.verify(keycloakOutboxService).recordUpdatePending(eq("kc-promote"), patchCaptor.capture());
            order.verify(keycloakUserManagementService).updateUser(eq("kc-promote"), any(UserUpdateRequestDto.class));
            order.verify(userPersistenceService).updateUser(any(UserUpdateRequestDto.class), eq(user));
            order.verify(keycloakOutboxService).markDone(outboxUuid, "kc-promote");

            // The transient patch carries ONLY uuid + role — no other field leaks in.
            UserUpdateRequestDto patch = patchCaptor.getValue();
            assertThat(patch.getUuid()).isEqualTo(userUuid);
            assertThat(patch.getRole()).isEqualTo(Role.ADMIN);
            assertThat(patch.getFirstName()).isNull();
            assertThat(patch.getEmail()).isNull();
        }

        @Test
        @DisplayName("missing user throws UserNotFoundException — Keycloak and outbox both untouched")
        void updateRole_notFound_throws() {
            UUID userUuid = UUID.randomUUID();
            when(userRepository.findByUuid(userUuid)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateRole(userUuid, Role.ADMIN, "kc-admin-caller"))
                    .isInstanceOf(UserNotFoundException.class)
                    .hasMessageContaining(userUuid.toString());

            verifyNoInteractions(keycloakOutboxService, keycloakUserManagementService, userPersistenceService);
        }

        @Test
        @DisplayName("Keycloak rejection aborts before any DB write, same as a plain update()")
        void updateRole_keycloakFails_dbUntouched() {
            UUID userUuid = UUID.randomUUID();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(userUuid).keycloakId("kc-reject").build();
            UUID outboxUuid = UUID.randomUUID();
            when(userRepository.findByUuid(userUuid)).thenReturn(Optional.of(user));
            when(keycloakOutboxService.recordUpdatePending(eq("kc-reject"), any(UserUpdateRequestDto.class)))
                    .thenReturn(outboxUuid);
            doThrow(new RuntimeException("kc down"))
                    .when(keycloakUserManagementService).updateUser(eq("kc-reject"), any(UserUpdateRequestDto.class));

            assertThatThrownBy(() -> service.updateRole(userUuid, Role.ADMIN, "kc-admin-caller"))
                    .hasMessage("kc down");

            verify(keycloakOutboxService).markFailed(eq(outboxUuid), any());
            verifyNoInteractions(userPersistenceService);
        }
    }

    // -----------------------------------------------------------------
    @Nested
    @DisplayName("delete")
    class Delete {

        @Test
        @DisplayName("OUTBOX — DB delete first, DELETE outbox row co-committed, event carries the row's uuid")
        void deleteShouldDeleteFromDbAndPublishEvent() {
            UUID id = UUID.randomUUID();
            UUID outboxUuid = UUID.randomUUID();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(id).keycloakId("kc-d").build();
            when(userRepository.findByUuid(id)).thenReturn(Optional.of(user));
            when(keycloakOutboxService.recordDeletePending("kc-d")).thenReturn(outboxUuid);

            service.deleteByUUID(id, "kc-admin");

            InOrder order = inOrder(userRepository, keycloakOutboxService, eventPublisher);
            order.verify(userRepository).deleteByUuid(id);
            order.verify(keycloakOutboxService).recordDeletePending("kc-d"); // co-commits with the delete TX
            ArgumentCaptor<UserDeletedEvent> evt = ArgumentCaptor.forClass(UserDeletedEvent.class);
            order.verify(eventPublisher).publishEvent(evt.capture());
            assertThat(evt.getValue().getOutboxUuid()).isEqualTo(outboxUuid);
            // The service no longer calls Keycloak directly — that's the listener's/job's job.
            verifyNoInteractions(keycloakUserManagementService);
        }

        @Test
        @DisplayName("Bug 4 — when DB delete throws, no outbox row and no event (the shared TX rolls everything back)")
        void deleteShouldNotPublishEventWhenDbDeleteFails() {
            UUID id = UUID.randomUUID();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(id).keycloakId("kc-d").build();
            when(userRepository.findByUuid(id)).thenReturn(Optional.of(user));
            doThrow(new RuntimeException("FK violation")).when(userRepository).deleteByUuid(id);

            assertThatThrownBy(() -> service.deleteByUUID(id, "kc-admin"))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("FK violation");

            verifyNoInteractions(eventPublisher);
            verifyNoInteractions(keycloakUserManagementService);
            verifyNoInteractions(keycloakOutboxService);
        }

        @Test
        @DisplayName("deleteByUUID — missing user throws UserNotFoundException, no event, no Keycloak call")
        void deleteByUUID_notFound_throws() {
            UUID id = UUID.randomUUID();
            when(userRepository.findByUuid(id)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.deleteByUUID(id, "kc-admin"))
                    .isInstanceOf(UserNotFoundException.class)
                    .hasMessageContaining(id.toString());

            verifyNoInteractions(keycloakUserManagementService);
            verifyNoInteractions(eventPublisher);
            verifyNoInteractions(cartRepository, bankCardRepository);
        }

        @Test
        @DisplayName("deleteByUUID — the user's cart and bank card are deleted explicitly BEFORE the user (no inverse cascade)")
        void deleteByUUID_deletesCartAndCardBeforeUser() {
            UUID id = UUID.randomUUID();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().id(42L).uuid(id).keycloakId("kc-d").build();
            CartEntity cart = CartEntityBuilder.aValidCartBuilder().userEntity(user).build();
            BankCardEntity card = BankCardEntityBuilder.aValidBankCardBuilder().userEntity(user).build();
            when(userRepository.findByUuid(id)).thenReturn(Optional.of(user));
            when(cartRepository.findByUserEntity_Id(42L)).thenReturn(Optional.of(cart));
            when(bankCardRepository.findByUserEntity_Id(42L)).thenReturn(Optional.of(card));

            service.deleteByUUID(id, "kc-admin");

            InOrder order = inOrder(cartRepository, bankCardRepository, userRepository);
            order.verify(cartRepository).delete(cart);
            order.verify(bankCardRepository).delete(card);
            order.verify(userRepository).deleteByUuid(id);
        }

        @Test
        @DisplayName("deleteByUUID — a user without cart nor card: nothing extra deleted, the user still is")
        void deleteByUUID_noCartNoCard_onlyDeletesUser() {
            UUID id = UUID.randomUUID();
            UserEntity user = UserEntityBuilder.aValidUserBuilder().id(43L).uuid(id).keycloakId("kc-d").build();
            when(userRepository.findByUuid(id)).thenReturn(Optional.of(user));
            when(cartRepository.findByUserEntity_Id(43L)).thenReturn(Optional.empty());
            when(bankCardRepository.findByUserEntity_Id(43L)).thenReturn(Optional.empty());

            service.deleteByUUID(id, "kc-admin");

            verify(cartRepository, never()).delete(any(CartEntity.class));
            verify(bankCardRepository, never()).delete(any(BankCardEntity.class));
            verify(userRepository).deleteByUuid(id);
        }

    }

    // -----------------------------------------------------------------
    @Nested
    @DisplayName("updateMe — Frontend-gap #3 self-service profile update")
    class UpdateMe {

        private UserSelfUpdateRequestDto selfDto() {
            return UserSelfUpdateRequestDto.builder()
                    .firstName("Alice")
                    .lastName("Doe")
                    .phoneNumber("+33611111111")
                    .street("42 rue Selfservice")
                    .city("Paris")
                    .zipCode("75001")
                    .country("FR")
                    .build();
        }

        @Test
        @DisplayName("happy path — Keycloak push first, then DB save via persistence service, returns mapped DTO")
        void updateMe_happyPath_keycloakThenDb() {
            final String keycloakId = "kc-self-1";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder()
                    .uuid(UUID.randomUUID()).keycloakId(keycloakId).build();
            final UserResponseDto expected = UserDtoFixtures.aSampleUserResponse();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user))).thenReturn(expected);

            final UserResponseDto result = service.updateMe(keycloakId, selfDto());

            assertThat(result).isSameAs(expected);
            // Option B: Keycloak MUST be called before the DB write (mirrors update() ordering).
            InOrder order = inOrder(keycloakUserManagementService, userPersistenceService);
            order.verify(keycloakUserManagementService).updateUser(eq(keycloakId), any(UserUpdateRequestDto.class));
            order.verify(userPersistenceService).updateUser(any(UserUpdateRequestDto.class), eq(user));
        }

        @Test
        @DisplayName("adapts UserSelfUpdateRequestDto into UserUpdateRequestDto carrying ONLY first/last name + address (admin fields stay untouched)")
        void updateMe_adaptsToUpdateRequestDto_minimalSurface() {
            final String keycloakId = "kc-self-2";
            final UUID userUuid = UUID.randomUUID();
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().uuid(userUuid).keycloakId(keycloakId).build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user)))
                    .thenReturn(UserDtoFixtures.aSampleUserResponse());

            service.updateMe(keycloakId, selfDto());

            ArgumentCaptor<UserUpdateRequestDto> dtoCaptor = ArgumentCaptor.forClass(UserUpdateRequestDto.class);
            verify(userPersistenceService).updateUser(dtoCaptor.capture(), eq(user));
            final UserUpdateRequestDto adapted = dtoCaptor.getValue();
            assertThat(adapted.getUuid()).isEqualTo(userUuid);
            assertThat(adapted.getFirstName()).isEqualTo("Alice");
            assertThat(adapted.getLastName()).isEqualTo("Doe");
            assertThat(adapted.getStreet()).isEqualTo("42 rue Selfservice");
            assertThat(adapted.getCity()).isEqualTo("Paris");
            assertThat(adapted.getZipCode()).isEqualTo("75001");
            assertThat(adapted.getCountry()).isEqualTo("FR");
            // Privilege-elevation guard: email is admin-managed (would resync Keycloak login) so the
            // self-update path must never propagate it. The DTO surface itself has no role/status field,
            // so the only sensitive write the adapter could leak is email.
            assertThat(adapted.getEmail()).isNull();
            assertThat(adapted.getSex()).isNull();
            assertThat(adapted.getBirthDate()).isNull();
        }

        @Test
        @DisplayName("phone number patched directly on the entity (UserUpdateRequestDto has no phoneNumber field)")
        void updateMe_patchesPhoneNumberDirectlyOnEntity() {
            final String keycloakId = "kc-self-3";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).phoneNumber("+33600000000").build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user)))
                    .thenReturn(UserDtoFixtures.aSampleUserResponse());

            service.updateMe(keycloakId, selfDto());

            assertThat(user.getPhoneNumber()).isEqualTo("+33611111111");
            verify(userRepository).save(user);
        }

        @Test
        @DisplayName("null phone number short-circuits the side write (no extra repository.save)")
        void updateMe_nullPhoneNumberSkipsExtraSave() {
            final String keycloakId = "kc-self-no-phone";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).phoneNumber("+33600000000").build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user)))
                    .thenReturn(UserDtoFixtures.aSampleUserResponse());

            final UserSelfUpdateRequestDto noPhone = UserSelfUpdateRequestDto.builder()
                    .firstName("Alice").lastName("Doe").street("42 rue").build();
            service.updateMe(keycloakId, noPhone);

            verify(userRepository, never()).save(any(UserEntity.class));
            // Pin: the entity's phoneNumber stays whatever it was (impl must NOT overwrite with null).
            assertThat(user.getPhoneNumber()).isEqualTo("+33600000000");
        }

        @Test
        @DisplayName("recommendationEmailEnabled=false unsubscribes: entity saved, response reflects it")
        void updateMe_unsubscribesFromSuggestionEmail() {
            final String keycloakId = "kc-self-digest-off";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user)))
                    .thenReturn(UserDtoFixtures.aSampleUserResponse());

            final UserResponseDto result = service.updateMe(keycloakId,
                    UserSelfUpdateRequestDto.builder().recommendationEmailEnabled(false).build());

            assertThat(user.isRecommendationEmailEnabled()).isFalse();
            assertThat(result.getRecommendationEmailEnabled()).isFalse();
            verify(userRepository).save(user);
        }

        @Test
        @DisplayName("recommendationEmailEnabled=true subscribes again")
        void updateMe_subscribesAgainToSuggestionEmail() {
            final String keycloakId = "kc-self-digest-on";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).recommendationEmailEnabled(false).build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user)))
                    .thenReturn(UserDtoFixtures.aSampleUserResponse());

            service.updateMe(keycloakId, UserSelfUpdateRequestDto.builder().recommendationEmailEnabled(true).build());

            assertThat(user.isRecommendationEmailEnabled()).isTrue();
            verify(userRepository).save(user);
        }

        @Test
        @DisplayName("recommendationEmailEnabled null leaves the choice unchanged")
        void updateMe_nullSuggestionEmailChoiceUnchanged() {
            final String keycloakId = "kc-self-digest-null";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).recommendationEmailEnabled(false).build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user)))
                    .thenReturn(UserDtoFixtures.aSampleUserResponse());

            service.updateMe(keycloakId, UserSelfUpdateRequestDto.builder().firstName("Alice").build());

            assertThat(user.isRecommendationEmailEnabled()).isFalse();
            verify(userRepository, never()).save(any(UserEntity.class));
        }

        @Test
        @DisplayName("missing user → UserNotFoundException; persistence service and Keycloak both untouched")
        void updateMe_missingUser_throws() {
            final String keycloakId = "kc-missing";
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.updateMe(keycloakId, selfDto()))
                    .isInstanceOf(UserNotFoundException.class)
                    .hasMessageContaining(keycloakId);

            verifyNoInteractions(userPersistenceService);
            verifyNoInteractions(keycloakUserManagementService);
        }

        @Test
        @DisplayName("Option B — Keycloak fails → DB never touched (no orphan DB mutation)")
        void updateMe_keycloakFails_dbNeverCalled() {
            final String keycloakId = "kc-self-kcfail";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            doThrow(new RuntimeException("kc down"))
                    .when(keycloakUserManagementService).updateUser(eq(keycloakId), any(UserUpdateRequestDto.class));

            assertThatThrownBy(() -> service.updateMe(keycloakId, selfDto()))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("kc down");

            verifyNoInteractions(userPersistenceService);
            verify(userRepository, never()).save(any(UserEntity.class));
        }

        @Test
        @DisplayName("Option B — Keycloak ok then DB fails → original DB exception propagates (rare: Keycloak now ahead)")
        void updateMe_dbFailsAfterKeycloakSuccess_propagates() {
            final String keycloakId = "kc-self-dbfail";
            final UserEntity user = UserEntityBuilder.aValidUserBuilder().keycloakId(keycloakId).build();
            when(userRepository.findByKeycloakId(keycloakId)).thenReturn(Optional.of(user));
            when(userPersistenceService.updateUser(any(UserUpdateRequestDto.class), eq(user)))
                    .thenThrow(new RuntimeException("db down"));

            assertThatThrownBy(() -> service.updateMe(keycloakId, selfDto()))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("db down");

            // Keycloak was already updated (phase 1) before the DB write failed.
            verify(keycloakUserManagementService).updateUser(eq(keycloakId), any(UserUpdateRequestDto.class));
        }
    }
}
