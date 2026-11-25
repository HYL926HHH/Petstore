package edu.csu.petstore.admin.account;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAccountServiceTest {

    private static final String TEACHING_HASH =
            "$2a$10$TWF0IW1UuBapXm2v.rwh2u9CemHHGhrjybt9CLxmNcXG1t6boGrtK";

    @Mock
    private StoreUserMapper storeUserMapper;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private AdminAccountService service;

    @BeforeEach
    void setUp() {
        service = new AdminAccountService(storeUserMapper, passwordEncoder);
    }

    @Test
    void teachingPasswordMatchesThePublishedHash() {
        assertThat(passwordEncoder.matches("PetStore123!", TEACHING_HASH)).isTrue();
    }

    @Test
    void enabledAdminCanLoginAndPrincipalKeepsNoPassword() {
        when(storeUserMapper.selectOne(any())).thenReturn(admin("admin", TEACHING_HASH, "ENABLED"));

        Optional<AdminPrincipal> principal = service.authenticate(" admin ", "PetStore123!");

        assertThat(principal).isPresent();
        assertThat(principal.orElseThrow().id()).isEqualTo(4L);
        assertThat(principal.orElseThrow().username()).isEqualTo("admin");
        assertThat(principal.orElseThrow().displayName()).isEqualTo("商城管理员");
    }

    @Test
    void wrongPasswordCustomerDisabledAndMissingAccountAreRejected() {
        when(storeUserMapper.selectOne(any())).thenReturn(admin("admin", TEACHING_HASH, "ENABLED"));
        assertThat(service.authenticate("admin", "wrong-pass")).isEmpty();

        when(storeUserMapper.selectOne(any())).thenReturn(customer());
        assertThat(service.authenticate("alice", "PetStore123!")).isEmpty();

        when(storeUserMapper.selectOne(any())).thenReturn(admin("admin", TEACHING_HASH, "DISABLED"));
        assertThat(service.authenticate("admin", "PetStore123!")).isEmpty();

        when(storeUserMapper.selectOne(any())).thenReturn(null);
        assertThat(service.login("nobody", "PetStore123!").message()).isEqualTo(AdminAccountService.PLEASE_REGISTER);
    }

    @Test
    void emptyLoginAsksForAccountAndPassword() {
        assertThat(service.login("", "").message()).isEqualTo(AdminAccountService.ENTER_ACCOUNT);
        assertThat(service.login("admin", "").message()).isEqualTo(AdminAccountService.ENTER_ACCOUNT);
        verify(storeUserMapper, never()).selectOne(any());
    }

    @Test
    void wrongPasswordSaysAccountOrPasswordIsWrong() {
        when(storeUserMapper.selectOne(any())).thenReturn(admin("admin", TEACHING_HASH, "ENABLED"));
        assertThat(service.login("admin", "Wrong123a").message()).isEqualTo(AdminAccountService.WRONG_ACCOUNT);
    }

    @Test
    void blankOrTooLongUsernameDoesNotQuery() {
        assertThat(service.authenticate("  ", "PetStore123!")).isEmpty();
        assertThat(service.authenticate("a".repeat(51), "PetStore123!")).isEmpty();
        assertThat(service.authenticate("admin", "")).isEmpty();
        verify(storeUserMapper, never()).selectOne(any());
    }

    @Test
    void passwordSpacesArePartOfThePassword() {
        String raw = "Aa1 bc23";
        when(storeUserMapper.selectOne(any())).thenReturn(admin("admin", passwordEncoder.encode(raw), "ENABLED"));

        assertThat(service.authenticate("admin", raw)).isPresent();
        assertThat(service.authenticate("admin", "Aa1bc23")).isEmpty();
    }

    @Test
    void passwordMustIncludeLengthAndLetterCasesAndDigits() {
        assertThat(AdminAccountService.meetsPolicy("PetStore123!")).isTrue();
        assertThat(AdminAccountService.meetsPolicy("petstore1")).isFalse();
        assertThat(AdminAccountService.meetsPolicy("PETSTORE1")).isFalse();
        assertThat(AdminAccountService.meetsPolicy("PetStore")).isFalse();
        assertThat(AdminAccountService.meetsPolicy("Pet1")).isFalse();
        assertThat(AdminAccountService.meetsPolicy("PetStore1234!")).isFalse();
    }

    @Test
    void onlyEnabledAdminCountsAsActive() {
        when(storeUserMapper.selectCount(any())).thenReturn(1L, 0L);

        assertThat(service.isEnabledAdmin(4L)).isTrue();
        assertThat(service.isEnabledAdmin(1L)).isFalse();
    }

    private static StoreUser admin(String username, String hash, String status) {
        StoreUser user = new StoreUser();
        user.setId(4L);
        user.setUsername(username);
        user.setPasswordHash(hash);
        user.setDisplayName("商城管理员");
        user.setRole(StoreUser.ROLE_ADMIN);
        user.setStatus(status);
        return user;
    }

    private static StoreUser customer() {
        StoreUser user = new StoreUser();
        user.setId(1L);
        user.setUsername("alice");
        user.setPasswordHash(TEACHING_HASH);
        user.setDisplayName("Alice");
        user.setRole("CUSTOMER");
        user.setStatus(StoreUser.STATUS_ENABLED);
        return user;
    }
}
