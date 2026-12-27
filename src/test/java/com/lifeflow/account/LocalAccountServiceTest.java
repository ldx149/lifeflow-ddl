package com.lifeflow.account;

import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalAccountServiceTest {

    @TempDir
    Path tempDirectory;

    @Test
    void eachRegisteredAccountUsesAnIsolatedDatabase() {
        LocalAccountService accounts = new LocalAccountService(
                tempDirectory.resolve("profiles"),
                tempDirectory.resolve("legacy.db"));
        accounts.initializeDefaults();

        assertTrue(accounts.listAccounts().stream()
                .anyMatch(account -> "demo-admin".equals(account.profileName())));
        assertTrue(accounts.listAccounts().stream()
                .anyMatch(account -> "demo-member".equals(account.profileName())));

        ServiceResult<AccountSession> aliceResult = accounts.register(
                "Alice-Local", "alice123", "爱丽丝", UserRole.MEMBER);
        ServiceResult<AccountSession> bobResult = accounts.register(
                "bob-local", "bob12345", "鲍勃", UserRole.MEMBER);
        assertTrue(aliceResult.isOk(), aliceResult.getMessage());
        assertTrue(bobResult.isOk(), bobResult.getMessage());

        AccountSession alice = aliceResult.getValue();
        AccountSession bob = bobResult.getValue();
        assertFalse(alice.dataLayer().database().getDatabasePath()
                .equals(bob.dataLayer().database().getDatabasePath()));
        assertTrue(Files.isRegularFile(alice.dataLayer().database().getDatabasePath()));
        assertTrue(Files.isRegularFile(bob.dataLayer().database().getDatabasePath()));

        assertTrue(alice.dataLayer().taskService().createTask(new Task(
                "Alice 的 DDL", "", null, null, TaskPriority.HIGH, null)).isOk());
        assertEquals(1, alice.dataLayer().taskService().listTasks().size());
        assertTrue(bob.dataLayer().taskService().listTasks().isEmpty());

        ServiceResult<AccountSession> aliceAgain =
                accounts.loginWithoutPassword("alice-local");
        assertTrue(aliceAgain.isOk(), aliceAgain.getMessage());
        assertEquals("Alice-Local", aliceAgain.getValue().user().getUsername());
        assertEquals(1, aliceAgain.getValue().dataLayer().taskService().listTasks().size());

        ServiceResult<AccountSession> duplicate = accounts.register(
                "alice-local", "another123", "重复账号", UserRole.MEMBER);
        assertFalse(duplicate.isOk());
        assertTrue(duplicate.getMessage().contains("用户名已存在"));
    }
}
