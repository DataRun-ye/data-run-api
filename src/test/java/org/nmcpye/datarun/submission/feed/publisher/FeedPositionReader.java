package org.nmcpye.datarun.submission.feed.publisher;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

/**
 * A reader of the feed's two submission tables by position (contract 8, items 1 and 2): it keeps, for each table, the
 * last position it read; a read takes the table's records at or after that position, keeps the highest position of
 * each key, and keeps the highest position it saw as the last read. A record that committed with a position below one
 * already read past is never read: the reader then holds an older position for that key than the table, which
 * {@link #missed} counts.
 */
final class FeedPositionReader {

    private final Connection connection;
    private long submissionPosition;
    private long rowPosition;
    private final Map<String, Long> seen = new HashMap<>();

    FeedPositionReader(Connection connection) {
        this.connection = connection;
    }

    /** One read of both tables from the last positions read, as a reader of what changed makes it. */
    void read() throws SQLException {
        submissionPosition = read("SELECT 's|' || id, position FROM feed.submission WHERE position >= ?",
            submissionPosition);
        rowPosition = read("""
            SELECT 'r|' || submission_id || '|' || id, position FROM feed.submission_row WHERE position >= ?""",
            rowPosition);
    }

    private long read(String sql, long lastRead) throws SQLException {
        long highest = lastRead;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, lastRead);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    long position = rows.getLong(2);
                    seen.merge(rows.getString(1), position, Math::max);
                    highest = Math.max(highest, position);
                }
            }
        }
        return highest;
    }

    /** Keys whose current record (the table's) the reader never read: it holds an older position, or none. */
    long missed() throws SQLException {
        long missed = 0;
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT 's|' || id, position FROM feed.submission
                UNION ALL
                SELECT 'r|' || submission_id || '|' || id, position FROM feed.submission_row""");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                Long read = seen.get(rows.getString(1));
                if (read == null || read != rows.getLong(2)) {
                    missed++;
                }
            }
        }
        return missed;
    }
}
