package com.lifeflow.dao;

import com.lifeflow.model.IncomingMessage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

public final class JdbcIncomingMessageRepository implements IncomingMessageRepository {
    @Override
    public long insert(Connection connection, IncomingMessage message) throws SQLException {
        String sql = "INSERT INTO incoming_messages (source, raw_text, content_hash, created_at) "
                + "VALUES (?, ?, ?, ?)";
        try (PreparedStatement statement =
                     connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, message.getSource());
            statement.setString(2, message.getRawText());
            statement.setString(3, message.getContentHash());
            statement.setString(4, JdbcValues.format(message.getCreatedAt()));
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    message.setId(keys.getLong(1));
                    return message.getId();
                }
            }
        }
        throw new SQLException("创建消息后没有返回主键");
    }

    @Override
    public boolean existsByHash(Connection connection, String contentHash)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM incoming_messages WHERE content_hash = ? LIMIT 1")) {
            statement.setString(1, contentHash);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    @Override
    public Optional<IncomingMessage> findByHash(Connection connection, String contentHash)
            throws SQLException {
        String sql = "SELECT id, source, raw_text, content_hash, created_at "
                + "FROM incoming_messages WHERE content_hash = ? LIMIT 1";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, contentHash);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
            }
        }
    }

    @Override
    public Optional<IncomingMessage> findById(Connection connection, long id)
            throws SQLException {
        String sql = "SELECT id, source, raw_text, content_hash, created_at "
                + "FROM incoming_messages WHERE id = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return Optional.empty();
                }
                return Optional.of(map(resultSet));
            }
        }
    }

    private static IncomingMessage map(ResultSet resultSet) throws SQLException {
        IncomingMessage message = new IncomingMessage();
        message.setId(resultSet.getLong("id"));
        message.setSource(resultSet.getString("source"));
        message.setRawText(resultSet.getString("raw_text"));
        message.setContentHash(resultSet.getString("content_hash"));
        message.setCreatedAt(JdbcValues.parseDateTime(resultSet, "created_at"));
        return message;
    }
}
