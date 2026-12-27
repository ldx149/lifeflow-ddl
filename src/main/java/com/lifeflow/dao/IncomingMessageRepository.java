package com.lifeflow.dao;

import com.lifeflow.model.IncomingMessage;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

public interface IncomingMessageRepository {
    long insert(Connection connection, IncomingMessage message) throws SQLException;

    boolean existsByHash(Connection connection, String contentHash) throws SQLException;

    Optional<IncomingMessage> findByHash(Connection connection, String contentHash)
            throws SQLException;

    Optional<IncomingMessage> findById(Connection connection, long id) throws SQLException;
}
