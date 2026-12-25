package com.ayojon.model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** All SQL for the users table. */
@Repository
public class UserRepository {

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<User> findByEmail(String email) {
        String sql = "SELECT user_id, name, email, role, points, password_hash FROM users WHERE email = ?";
        return jdbc.query(sql, (row, rowNumber) -> toUser(row), email)
                .stream()
                .findFirst();
    }

    public void create(String name, String email, String passwordHash, String role) {
        String sql = "INSERT INTO users(name,email,password_hash,role) VALUES (?,?,?,?)";
        jdbc.update(sql, name, email, passwordHash, role);
    }

    public List<User> findAll() {
        String sql = "SELECT user_id, name, email, role, points, password_hash FROM users ORDER BY created_at DESC";
        return jdbc.query(sql, (row, rowNumber) -> toUser(row));
    }

    public int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class);
    }

    private static User toUser(ResultSet row) throws SQLException {
        return new User(
                row.getInt("user_id"),
                row.getString("name"),
                row.getString("email"),
                row.getString("role"),
                row.getObject("points", Integer.class),
                row.getString("password_hash"));
    }
}
