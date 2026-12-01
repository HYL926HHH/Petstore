package edu.csu.petstore.admin.account;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class AdminAccountService {

    static final int USERNAME_MAX = 50;
    private static final String DUMMY_HASH =
            "$2a$10$TWF0IW1UuBapXm2v.rwh2u9CemHHGhrjybt9CLxmNcXG1t6boGrtK";

    private final StoreUserMapper storeUserMapper;
    private final PasswordEncoder passwordEncoder;

    public AdminAccountService(StoreUserMapper storeUserMapper, PasswordEncoder passwordEncoder) {
        this.storeUserMapper = storeUserMapper;
        this.passwordEncoder = passwordEncoder;
    }

    public Optional<AdminPrincipal> authenticate(String rawUsername, String rawPassword) {
        return Optional.ofNullable(login(rawUsername, rawPassword).principal());
    }

    public LoginResult login(String rawUsername, String rawPassword) {
        String password = rawPassword == null ? "" : rawPassword;
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (username.isEmpty() || password.isEmpty()) {
            return LoginResult.fail(ENTER_ACCOUNT);
        }
        if (username.length() > USERNAME_MAX) {
            return LoginResult.fail(WRONG_ACCOUNT);
        }

        StoreUser user = storeUserMapper.selectOne(new LambdaQueryWrapper<StoreUser>()
                .eq(StoreUser::getUsername, username));
        String hash = user == null || user.getPasswordHash() == null ? DUMMY_HASH : user.getPasswordHash();
        boolean passwordMatches = passwordEncoder.matches(password, hash);
        if (user == null) {
            return LoginResult.fail(PLEASE_REGISTER);
        }
        if (!passwordMatches || !isEnabledAdmin(user)) {
            return LoginResult.fail(WRONG_ACCOUNT);
        }
        return LoginResult.ok(new AdminPrincipal(user.getId(), user.getUsername(), user.getDisplayName(), user.getAvatar()));
    }

    public record LoginResult(AdminPrincipal principal, String message) {
        static LoginResult ok(AdminPrincipal principal) {
            return new LoginResult(principal, null);
        }

        static LoginResult fail(String message) {
            return new LoginResult(null, message);
        }
    }

    public static final String ENTER_ACCOUNT = "请输入账号和密码";
    public static final String PLEASE_REGISTER = "请注册账号";
    public static final String WRONG_ACCOUNT = "账号或密码错误";

    public boolean isEnabledAdmin(long userId) {
        Long count = storeUserMapper.selectCount(new LambdaQueryWrapper<StoreUser>()
                .eq(StoreUser::getId, userId)
                .eq(StoreUser::getRole, StoreUser.ROLE_ADMIN)
                .eq(StoreUser::getStatus, StoreUser.STATUS_ENABLED));
        return count != null && count == 1;
    }

    private static boolean isEnabledAdmin(StoreUser user) {
        return user.getId() != null
                && StoreUser.ROLE_ADMIN.equals(user.getRole())
                && StoreUser.STATUS_ENABLED.equals(user.getStatus());
    }

    public String register(String rawUsername, String rawDisplayName, String password, String confirm, String rawAvatar) {
        String username = normalizeUsername(rawUsername);
        String nameError = usernameProblem(username);
        if (nameError != null) {
            return nameError;
        }
        String passwordError = passwordProblem(password, confirm);
        if (passwordError != null) {
            return passwordError;
        }
        String displayName = rawDisplayName == null ? "" : rawDisplayName.trim();
        if (displayName.isEmpty()) {
            displayName = username;
        }
        if (displayName.length() > USERNAME_MAX) {
            return "显示名称最多 50 个字符";
        }
        if (findByUsername(username) != null) {
            return "这个管理员账号已经有了";
        }
        StoreUser user = new StoreUser();
        user.setUsername(username);
        user.setDisplayName(displayName);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(StoreUser.ROLE_ADMIN);
        user.setStatus(StoreUser.STATUS_ENABLED);
        user.setAvatar(normalizeAvatar(rawAvatar));
        storeUserMapper.insert(user);
        return null;
    }

    public String resetPassword(String rawUsername, String password, String confirm) {
        String username = normalizeUsername(rawUsername);
        String nameError = usernameProblem(username);
        if (nameError != null) {
            return nameError;
        }
        String passwordError = passwordProblem(password, confirm);
        if (passwordError != null) {
            return passwordError;
        }
        StoreUser user = findByUsername(username);
        if (user == null || !isEnabledAdmin(user)) {
            return "账号不存在或不可用";
        }
        user.setPasswordHash(passwordEncoder.encode(password));
        storeUserMapper.updateById(user);
        return null;
    }

    private StoreUser findByUsername(String username) {
        return storeUserMapper.selectOne(new LambdaQueryWrapper<StoreUser>()
                .eq(StoreUser::getUsername, username));
    }

    private static String normalizeUsername(String rawUsername) {
        return rawUsername == null ? "" : rawUsername.trim();
    }

    private static String usernameProblem(String username) {
        if (username.isEmpty() || username.length() > USERNAME_MAX) {
            return "请填写管理员账号";
        }
        return null;
    }

    private static String passwordProblem(String password, String confirm) {
        String value = password == null ? "" : password;
        String again = confirm == null ? "" : confirm;
        if (value.isEmpty()) {
            return "请填写密码";
        }
        if (!value.equals(again)) {
            return "两次密码不一致";
        }
        if (!meetsPolicy(value)) {
            return PASSWORD_RULE;
        }
        return null;
    }

    public static boolean meetsPolicy(String password) {
        if (password == null || password.length() < 8 || password.length() > 12) {
            return false;
        }
        boolean upper = false;
        boolean lower = false;
        boolean digit = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (Character.isUpperCase(c)) {
                upper = true;
            } else if (Character.isLowerCase(c)) {
                lower = true;
            } else if (Character.isDigit(c)) {
                digit = true;
            }
        }
        return upper && lower && digit;
    }

    public static final String PASSWORD_RULE = "密码需要 8 到 12 个字符，并包含大写字母、小写字母和数字";

    static String normalizeAvatar(String rawAvatar) {
        return switch (rawAvatar == null ? "" : rawAvatar) {
            case "cat", "dog", "bird", "fish", "paw" -> rawAvatar;
            default -> "person";
        };
    }
}
