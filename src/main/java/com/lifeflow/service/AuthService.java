package com.lifeflow.service;

import com.lifeflow.common.AuthenticationException;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.common.ValidationException;
import com.lifeflow.dao.UserRepository;
import com.lifeflow.database.Database;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;

import java.sql.Connection;
import java.util.List;

public final class AuthService {
    private final Database database;
    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;

    public AuthService(Database database, UserRepository userRepository,
            PasswordHasher passwordHasher) {
        this.database = database;
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
    }

    public ServiceResult<User> createUser(String username, String password,
            String displayName, UserRole role) {
        try {
            validateUsername(username);
            passwordHasher.validatePassword(password);
            if (displayName == null || displayName.isBlank()) {
                throw new ValidationException("显示名称不能为空");
            }
            User user = new User(
                    username.trim(),
                    passwordHasher.hash(password),
                    displayName.trim(),
                    role == null ? UserRole.MEMBER : role);
            long id = database.inTransaction(connection -> {
                if (userRepository.findByUsername(connection, user.getUsername()).isPresent()) {
                    throw new ValidationException("用户名已存在");
                }
                return userRepository.insert(connection, user);
            });
            user.setId(id);
            return ServiceResult.success(user);
        } catch (RuntimeException exception) {
            return ServiceResult.failure(exception.getMessage());
        }
    }

    public ServiceResult<User> login(String username, String password) {
        try {
            if (username == null || username.isBlank() || password == null) {
                throw new AuthenticationException("请输入用户名和密码");
            }
            User user = database.inTransaction(connection ->
                    userRepository.findByUsername(connection, username.trim())
                            .orElseThrow(() ->
                                    new AuthenticationException("用户名或密码错误")));
            if (!user.isActive()
                    || !passwordHasher.verify(password, user.getPasswordHash())) {
                throw new AuthenticationException("用户名或密码错误");
            }
            return ServiceResult.success(user);
        } catch (RuntimeException exception) {
            return ServiceResult.failure(exception.getMessage());
        }
    }

    /**
     * 本地免密登录：只校验账号存在且启用，不验证密码。
     */
    public ServiceResult<User> loginWithoutPassword(String username) {
        try {
            if (username == null || username.isBlank()) {
                throw new AuthenticationException("请选择或输入用户名");
            }
            User user = database.inTransaction(connection ->
                    userRepository.findByUsername(connection, username.trim())
                            .orElseThrow(() ->
                                    new AuthenticationException("本地账号不存在")));
            if (!user.isActive()) {
                throw new AuthenticationException("该账号已停用");
            }
            return ServiceResult.success(user);
        } catch (RuntimeException exception) {
            return ServiceResult.failure(exception.getMessage());
        }
    }

    public List<User> listUsers() {
        return database.inTransaction(userRepository::findAll);
    }

    private static void validateUsername(String username) {
        if (username == null || username.isBlank()) {
            throw new ValidationException("用户名不能为空");
        }
        if (!username.trim().matches("[A-Za-z0-9._-]{3,32}")) {
            throw new ValidationException("用户名应为 3-32 位字母、数字、点、横线或下划线");
        }
    }
}
