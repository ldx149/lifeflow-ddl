package com.lifeflow.dao;

import com.lifeflow.model.Task;
import com.lifeflow.model.TaskStatus;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface TaskRepository {
    long insert(Connection connection, Task task) throws SQLException;

    void update(Connection connection, Task task) throws SQLException;

    boolean delete(Connection connection, long id) throws SQLException;

    Optional<Task> findById(Connection connection, long id) throws SQLException;

    List<Task> findAll(Connection connection) throws SQLException;

    List<Task> findByStatus(Connection connection, TaskStatus status) throws SQLException;

    List<Task> findByAssignee(Connection connection, long assigneeId) throws SQLException;

    boolean existsOpenDuplicate(Connection connection, String title, Long courseId,
            String dueAt) throws SQLException;

    boolean existsDuplicate(Connection connection, String title, Long courseId,
            String dueAt) throws SQLException;
}
