package com.lifeflow.dao;

import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class JdbcTaskRepository implements TaskRepository {
    private static final String SELECT_COLUMNS = "SELECT id, title, description, course_id, "
            + "due_at, priority, status, assignee_id, source_type, created_at, updated_at, "
            + "completed_at FROM tasks ";

    @Override
    public long insert(Connection connection, Task task) throws SQLException {
        String sql = "INSERT INTO tasks "
                + "(title, description, course_id, due_at, priority, status, assignee_id, "
                + "source_type, created_at, updated_at, completed_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement statement =
                     connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(statement, task, false);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    task.setId(keys.getLong(1));
                    return task.getId();
                }
            }
        }
        throw new SQLException("创建任务后没有返回主键");
    }

    @Override
    public void update(Connection connection, Task task) throws SQLException {
        String sql = "UPDATE tasks SET title = ?, description = ?, course_id = ?, due_at = ?, "
                + "priority = ?, status = ?, assignee_id = ?, source_type = ?, "
                + "updated_at = ?, completed_at = ? WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, task.getTitle());
            statement.setString(2, task.getDescription() == null ? "" : task.getDescription());
            JdbcValues.setNullableLong(statement, 3, task.getCourseId());
            statement.setString(4, JdbcValues.format(task.getDueAt()));
            statement.setString(5, task.getPriority().value());
            statement.setString(6, task.getStatus().value());
            JdbcValues.setNullableLong(statement, 7, task.getAssigneeId());
            statement.setString(8, task.getSourceType());
            statement.setString(9, JdbcValues.format(task.getUpdatedAt()));
            statement.setString(10, JdbcValues.format(task.getCompletedAt()));
            statement.setLong(11, task.getId());
            if (statement.executeUpdate() != 1) {
                throw new SQLException("任务不存在，无法更新");
            }
        }
    }

    @Override
    public boolean delete(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement("DELETE FROM tasks WHERE id = ?")) {
            statement.setLong(1, id);
            return statement.executeUpdate() == 1;
        }
    }

    @Override
    public Optional<Task> findById(Connection connection, long id) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement(SELECT_COLUMNS + "WHERE id = ?")) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
            }
        }
    }

    @Override
    public List<Task> findAll(Connection connection) throws SQLException {
        return queryList(connection, SELECT_COLUMNS + orderBy(), null);
    }

    @Override
    public List<Task> findByStatus(Connection connection, TaskStatus status)
            throws SQLException {
        return queryList(connection, SELECT_COLUMNS + "WHERE status = ? " + orderBy(),
                status.value());
    }

    @Override
    public List<Task> findByAssignee(Connection connection, long assigneeId)
            throws SQLException {
        List<Task> tasks = new ArrayList<Task>();
        String sql = SELECT_COLUMNS + "WHERE assignee_id = ? " + orderBy();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, assigneeId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    tasks.add(map(resultSet));
                }
            }
        }
        return tasks;
    }

    @Override
    public boolean existsOpenDuplicate(Connection connection, String title, Long courseId,
            String dueAt) throws SQLException {
        String sql = "SELECT 1 FROM tasks WHERE status = 'pending' AND title = ? "
                + "AND COALESCE(course_id, -1) = COALESCE(?, -1) "
                + "AND COALESCE(due_at, '') = COALESCE(?, '') LIMIT 1";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, title);
            JdbcValues.setNullableLong(statement, 2, courseId);
            statement.setString(3, dueAt);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    @Override
    public boolean existsDuplicate(Connection connection, String title, Long courseId,
            String dueAt) throws SQLException {
        String sql = "SELECT 1 FROM tasks WHERE title = ? "
                + "AND COALESCE(course_id, -1) = COALESCE(?, -1) "
                + "AND COALESCE(due_at, '') = COALESCE(?, '') LIMIT 1";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, title);
            JdbcValues.setNullableLong(statement, 2, courseId);
            statement.setString(3, dueAt);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    private static void bind(PreparedStatement statement, Task task, boolean update)
            throws SQLException {
        statement.setString(1, task.getTitle());
        statement.setString(2, task.getDescription() == null ? "" : task.getDescription());
        JdbcValues.setNullableLong(statement, 3, task.getCourseId());
        statement.setString(4, JdbcValues.format(task.getDueAt()));
        statement.setString(5, task.getPriority().value());
        statement.setString(6, task.getStatus().value());
        JdbcValues.setNullableLong(statement, 7, task.getAssigneeId());
        statement.setString(8, task.getSourceType());
        statement.setString(9, JdbcValues.format(task.getCreatedAt()));
        statement.setString(10, JdbcValues.format(task.getUpdatedAt()));
        statement.setString(11, JdbcValues.format(task.getCompletedAt()));
    }

    private static List<Task> queryList(Connection connection, String sql, String parameter)
            throws SQLException {
        List<Task> tasks = new ArrayList<Task>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            if (parameter != null) {
                statement.setString(1, parameter);
            }
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    tasks.add(map(resultSet));
                }
            }
        }
        return tasks;
    }

    private static String orderBy() {
        return "ORDER BY CASE WHEN due_at IS NULL THEN 1 ELSE 0 END, due_at, id";
    }

    private static Task map(ResultSet resultSet) throws SQLException {
        Task task = new Task();
        task.setId(resultSet.getLong("id"));
        task.setTitle(resultSet.getString("title"));
        task.setDescription(resultSet.getString("description"));
        task.setCourseId(JdbcValues.getNullableLong(resultSet, "course_id"));
        task.setDueAt(JdbcValues.parseDateTime(resultSet, "due_at"));
        task.setPriority(TaskPriority.fromValue(resultSet.getString("priority")));
        task.setStatus(TaskStatus.fromValue(resultSet.getString("status")));
        task.setAssigneeId(JdbcValues.getNullableLong(resultSet, "assignee_id"));
        task.setSourceType(resultSet.getString("source_type"));
        task.setCreatedAt(JdbcValues.parseDateTime(resultSet, "created_at"));
        task.setUpdatedAt(JdbcValues.parseDateTime(resultSet, "updated_at"));
        task.setCompletedAt(JdbcValues.parseDateTime(resultSet, "completed_at"));
        return task;
    }
}
