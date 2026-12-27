package com.lifeflow.account;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 管理本地账号。
 *
 * <p>每个账号对应 profiles 目录中的一个 SQLite 文件。账号密码和该账号的课程、
 * DDL、提醒、统计等数据保存在同一个文件中，账号之间默认互不可见。</p>
 */
public final class LocalAccountService {

    private static final String USERNAME_PATTERN = "[A-Za-z0-9._-]{3,32}";
    private final Path profilesDirectory;
    private final Path legacyDatabase;

    public LocalAccountService(Path profilesDirectory, Path legacyDatabase) {
        this.profilesDirectory = profilesDirectory.toAbsolutePath().normalize();
        this.legacyDatabase = legacyDatabase.toAbsolutePath().normalize();
    }

    public static LocalAccountService openDefault() {
        Path home = Paths.get(System.getProperty("user.home"), ".lifeflow");
        return new LocalAccountService(
                home.resolve("profiles"),
                home.resolve("ddl-management.db"));
    }

    /**
     * 首次运行时创建演示账号。旧版共享数据库会作为 demo-admin 的数据库备份保留。
     */
    public void initializeDefaults() {
        try {
            Files.createDirectories(profilesDirectory);
            if (!Files.isRegularFile(profilePath("demo-admin"))) {
                if (Files.isRegularFile(legacyDatabase)) {
                    DataLayer legacy = DataLayer.open(legacyDatabase);
                    ServiceResult<Path> migrated =
                            legacy.backupService().backup(profilePath("demo-admin"));
                    if (!migrated.isOk()) {
                        throw new IllegalStateException(
                                "迁移原有数据库失败：" + migrated.getMessage());
                    }
                    DataLayer migratedLayer = DataLayer.open(profilePath("demo-admin"));
                    if (migratedLayer.authService().listUsers().isEmpty()) {
                        migratedLayer.createDemoDataIfEmpty();
                    }
                } else {
                    DataLayer.open(profilePath("demo-admin")).createDemoDataIfEmpty();
                }
            }
            if (!Files.isRegularFile(profilePath("demo-member"))) {
                DataLayer member = DataLayer.open(profilePath("demo-member"));
                member.authService().createUser(
                        "demo-member", "Member123", "演示成员", UserRole.MEMBER);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("无法创建本地账号目录：" + exception.getMessage(), exception);
        }
    }

    public ServiceResult<AccountSession> register(String username, String password,
            String displayName, UserRole role) {
        String normalizedUsername = normalizeUsername(username);
        if (normalizedUsername == null) {
            return ServiceResult.failure(
                    "用户名应为 3-32 位字母、数字、点、横线或下划线");
        }
        Path profile = profilePath(normalizedUsername);
        if (Files.exists(profile)) {
            return ServiceResult.failure("用户名已存在");
        }

        DataLayer layer;
        try {
            Files.createDirectories(profilesDirectory);
            layer = DataLayer.open(profile);
        } catch (IOException | RuntimeException exception) {
            return ServiceResult.failure("无法创建账号数据库：" + exception.getMessage());
        }
        ServiceResult<User> created = layer.authService().createUser(
                normalizedUsername,
                password,
                displayName,
                role == null ? UserRole.MEMBER : role);
        if (!created.isOk()) {
            deleteProfile(profile);
            return ServiceResult.failure(created.getMessage());
        }
        return ServiceResult.success(new AccountSession(
                profileName(profile), created.getValue(), layer));
    }

    public ServiceResult<AccountSession> login(String username, String password) {
        String normalizedUsername = normalizeUsername(username);
        if (normalizedUsername == null) {
            return ServiceResult.failure("用户名或密码错误");
        }
        Path profile = profilePath(normalizedUsername);
        if (!Files.isRegularFile(profile)) {
            return ServiceResult.failure("用户名或密码错误");
        }
        DataLayer layer = DataLayer.open(profile);
        Optional<User> primary = primaryAccount(layer, profileName(profile));
        if (primary.isEmpty()) {
            return ServiceResult.failure("用户名或密码错误");
        }
        ServiceResult<User> authenticated =
                layer.authService().login(primary.get().getUsername(), password);
        if (!authenticated.isOk()) {
            return ServiceResult.failure(authenticated.getMessage());
        }
        return ServiceResult.success(new AccountSession(
                profileName(profile), authenticated.getValue(), layer));
    }

    public ServiceResult<AccountSession> loginWithoutPassword(String username) {
        String normalizedUsername = normalizeUsername(username);
        if (normalizedUsername == null) {
            return ServiceResult.failure("本地账号不存在");
        }
        Path profile = profilePath(normalizedUsername);
        if (!Files.isRegularFile(profile)) {
            return ServiceResult.failure("本地账号不存在");
        }
        DataLayer layer = DataLayer.open(profile);
        Optional<User> primary = primaryAccount(layer, profileName(profile));
        if (primary.isEmpty()) {
            return ServiceResult.failure("本地账号不存在");
        }
        ServiceResult<User> authenticated =
                layer.authService().loginWithoutPassword(primary.get().getUsername());
        if (!authenticated.isOk()) {
            return ServiceResult.failure(authenticated.getMessage());
        }
        return ServiceResult.success(new AccountSession(
                profileName(profile), authenticated.getValue(), layer));
    }

    public List<AccountSummary> listAccounts() {
        if (!Files.isDirectory(profilesDirectory)) {
            return List.of();
        }
        List<Path> profiles;
        try (Stream<Path> stream = Files.list(profilesDirectory)) {
            profiles = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".db"))
                    .sorted(Comparator.comparing(path ->
                            path.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .toList();
        } catch (IOException exception) {
            return List.of();
        }

        List<AccountSummary> accounts = new ArrayList<AccountSummary>();
        for (Path profile : profiles) {
            try {
                DataLayer layer = DataLayer.open(profile);
                Optional<User> primary = primaryAccount(layer, profileName(profile));
                primary.ifPresent(user -> accounts.add(
                        new AccountSummary(profileName(profile), user)));
            } catch (RuntimeException ignored) {
                // 不是 LifeFlow 账号数据库的文件不进入账号选择列表。
            }
        }
        return List.copyOf(accounts);
    }

    public Path profilePath(String username) {
        String normalized = normalizeUsername(username);
        if (normalized == null) {
            throw new IllegalArgumentException("用户名格式无效");
        }
        return profilesDirectory.resolve(
                normalized.toLowerCase(Locale.ROOT) + ".db");
    }

    public Path profilesDirectory() {
        return profilesDirectory;
    }

    private static String normalizeUsername(String username) {
        if (username == null) {
            return null;
        }
        String normalized = username.trim();
        return normalized.matches(USERNAME_PATTERN) ? normalized : null;
    }

    private static String profileName(Path profile) {
        String fileName = Objects.requireNonNull(profile.getFileName()).toString();
        return fileName.substring(0, fileName.length() - 3);
    }

    private static Optional<User> primaryAccount(DataLayer layer, String profileName) {
        return layer.authService().listUsers().stream()
                .filter(user -> user.getUsername().equalsIgnoreCase(profileName))
                .findFirst();
    }

    private static void deleteProfile(Path profile) {
        try {
            Files.deleteIfExists(profile);
            Files.deleteIfExists(Path.of(profile + "-journal"));
            Files.deleteIfExists(Path.of(profile + "-wal"));
            Files.deleteIfExists(Path.of(profile + "-shm"));
        } catch (IOException ignored) {
            // 清理失败不覆盖原始注册错误。
        }
    }
}
