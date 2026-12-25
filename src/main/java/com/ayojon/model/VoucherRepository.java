package com.ayojon.model;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** F4 (Sabbir): all SQL for sponsor vouchers. */
@Repository
public class VoucherRepository {

    private final JdbcTemplate jdbc;

    public VoucherRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** What the user sees before claiming. The promo code is left out until it is claimed. */
    public record Offer(String sponsorName, BigDecimal discountPercent, boolean claimed) {}

    /**
     * Finds the voucher and whether this user already claimed it.
     * An expired voucher is found only if the user claimed it earlier.
     */
    public Optional<Offer> findOffer(String promoCode, int userId) {
        String sql = """
                SELECT s.sponsor_name,
                       v.discount_percent,
                       c.user_id IS NOT NULL AS claimed
                FROM voucher v
                JOIN sponsor s ON s.sponsor_id = v.sponsor_id
                LEFT JOIN voucher_claim c ON c.voucher_id = v.voucher_id AND c.user_id = ?
                WHERE v.promo_code = ?
                  AND (v.valid_until > LOCALTIMESTAMP OR c.user_id IS NOT NULL)
                """;
        List<Offer> offers = jdbc.query(sql, this::toOffer, userId, promoCode);
        return offers.stream().findFirst();
    }

    /** Returns true if the user now has the voucher, including when they claimed it before. */
    public boolean claim(String promoCode, int userId) {
        // ON CONFLICT DO NOTHING: one user can claim a voucher only once.
        String sql = """
                INSERT INTO voucher_claim (user_id, voucher_id)
                SELECT ?, voucher_id
                FROM voucher
                WHERE promo_code = ? AND valid_until > LOCALTIMESTAMP
                ON CONFLICT (user_id, voucher_id) DO NOTHING
                """;
        int insertedRows = jdbc.update(sql, userId, promoCode);
        if (insertedRows == 1) {
            return true;
        }

        Optional<Offer> offer = findOffer(promoCode, userId);
        return offer.isPresent() && offer.get().claimed();
    }

    /** The vouchers one user has claimed, newest first. */
    public List<Voucher> findClaimed(int userId) {
        String sql = """
                SELECT s.sponsor_name, v.promo_code, v.discount_percent
                FROM voucher_claim c
                JOIN voucher v ON v.voucher_id = c.voucher_id
                JOIN sponsor s ON s.sponsor_id = v.sponsor_id
                WHERE c.user_id = ?
                ORDER BY c.claimed_at DESC, c.voucher_id DESC
                """;
        return jdbc.query(sql, this::toVoucher, userId);
    }

    // ==================== Turning one database row into one Java object ====================

    private Offer toOffer(ResultSet row, int rowNumber) throws SQLException {
        return new Offer(
                row.getString("sponsor_name"),
                row.getBigDecimal("discount_percent"),
                row.getBoolean("claimed"));
    }

    private Voucher toVoucher(ResultSet row, int rowNumber) throws SQLException {
        return new Voucher(
                row.getString("sponsor_name"),
                row.getString("promo_code"),
                row.getBigDecimal("discount_percent"));
    }
}
