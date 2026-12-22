package com.cloudforge.controlplane.health;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DatabaseHealthIndicatorTest {

    private DataSource dataSource;

    private Connection connection;

    private DatabaseHealthIndicator indicator;

    @BeforeEach
    void setUp() throws SQLException {
        dataSource = mock(DataSource.class);
        connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        indicator = new DatabaseHealthIndicator(dataSource);
    }

    @Test
    void shouldBeUpWhenTheConnectionIsValidWithinTheLimit()
            throws SQLException {
        when(connection.isValid(anyInt())).thenReturn(true);

        assertEquals(Status.UP, indicator.health().getStatus());
        verify(connection).isValid(
            DatabaseHealthIndicator.VALIDATION_TIMEOUT_SECONDS);
        verify(connection).close();
    }

    @Test
    void shouldUseAPositiveValidationLimit() {
        assertTrue(DatabaseHealthIndicator.VALIDATION_TIMEOUT_SECONDS > 0);
    }

    @Test
    void shouldBeDownWhenTheConnectionDoesNotAnswer() throws SQLException {
        when(connection.isValid(anyInt())).thenReturn(false);

        assertEquals(Status.DOWN, indicator.health().getStatus());
        verify(connection).close();
    }

    @Test
    void shouldBeDownWhenNoConnectionCanBeBorrowed() throws SQLException {
        when(dataSource.getConnection())
            .thenThrow(new SQLTransientConnectionException("timeout"));

        assertEquals(Status.DOWN, indicator.health().getStatus());
    }

    @Test
    void shouldBeDownAndCloseTheConnectionWhenValidationFails()
            throws SQLException {
        when(connection.isValid(anyInt()))
            .thenThrow(new SQLException("broken"));

        assertEquals(Status.DOWN, indicator.health().getStatus());
        verify(connection).close();
    }

    @Test
    void shouldBeDownWhenThePoolFailsUnexpectedly() throws SQLException {
        when(dataSource.getConnection())
            .thenThrow(new IllegalStateException("closed"));

        assertEquals(Status.DOWN, indicator.health().getStatus());
    }

    @Test
    void shouldNotExposeDetails() throws SQLException {
        when(connection.isValid(anyInt())).thenReturn(true);

        assertTrue(indicator.health().getDetails().isEmpty());
    }
}
