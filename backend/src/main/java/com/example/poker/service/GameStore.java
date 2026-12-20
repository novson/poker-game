package com.example.poker.service;

import com.example.poker.domain.PokerTable;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static com.example.poker.service.AccountService.StoredAccount;

/** Single-process store. Called under AccountService's monitor. Never expose snapshots as API DTOs. */
final class GameStore {
    private static final int SCHEMA = 1;
    private final String url;
    private final ObjectMapper codec = new ObjectMapper().registerModule(new JavaTimeModule())
            .setVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
            .setVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY);
    private final Map<UUID, StoredAccount> saved = new LinkedHashMap<>();
    private final Map<UUID, String> checkpoints = new LinkedHashMap<>();

    GameStore(Path file, Supplier<Map<UUID, StoredAccount>> legacy) {
        url = "jdbc:sqlite:" + file.toAbsolutePath();
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (var db = DriverManager.getConnection(url); var sql = db.createStatement()) {
                db.setAutoCommit(false);
                int version;
                try (var rs = sql.executeQuery("PRAGMA user_version")) {
                    version = rs.getInt(1);
                }
                if (version == 0) {
                    sql.executeUpdate("CREATE TABLE accounts(id TEXT PRIMARY KEY, data TEXT NOT NULL)");
                    sql.executeUpdate("CREATE TABLE active_tables(id TEXT PRIMARY KEY, data TEXT NOT NULL)");
                    sql.executeUpdate("""
                            CREATE TABLE chip_ledger(
                                seq INTEGER PRIMARY KEY, account_id TEXT NOT NULL, delta INTEGER NOT NULL,
                                balance INTEGER NOT NULL, reason TEXT NOT NULL, table_id TEXT, hand_no INTEGER,
                                created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)
                            """);
                    var initial = legacy.get();
                    for (var account : initial.values()) writeAccount(db, account, null, "IMPORT");
                    sql.executeUpdate("PRAGMA user_version = " + SCHEMA);
                } else if (version != SCHEMA) {
                    throw new IllegalStateException("不支持的数据库版本 " + version);
                }
                try (var rows = sql.executeQuery("SELECT id,data FROM accounts")) {
                    while (rows.next()) {
                        var account = codec.readValue(rows.getString(2), StoredAccount.class);
                        if (!account.id().toString().equals(rows.getString(1))) throw new IOException("账号编号不一致");
                        saved.put(account.id(), account);
                    }
                }
                try (var rows = sql.executeQuery("SELECT id,data FROM active_tables")) {
                    while (rows.next()) checkpoints.put(UUID.fromString(rows.getString(1)), rows.getString(2));
                }
                db.commit();
            }
        } catch (IOException | SQLException e) {
            throw new IllegalStateException("无法打开牌局数据库", e);
        }
    }

    Map<UUID, StoredAccount> accounts() { return new LinkedHashMap<>(saved); }

    PokerTable recover(UUID id) {
        String json = checkpoints.get(id);
        if (json == null) return null;
        try {
            PokerTable table = codec.readValue(json, PokerTable.class);
            if (!id.equals(table.id()) || table.players().isEmpty() || table.phase() == null)
                throw new IOException("无效牌桌");
            return table;
        } catch (IOException e) {
            throw new IllegalStateException("无法恢复牌桌 " + id, e);
        }
    }

    List<PokerTable> tables() {
        return checkpoints.keySet().stream().map(this::recover).toList();
    }

    private void writeAccount(Connection db, StoredAccount account, PokerTable table, String reason)
            throws SQLException, IOException {
        try (var row = db.prepareStatement("INSERT OR REPLACE INTO accounts VALUES (?,?)")) {
            row.setString(1, account.id().toString());
            row.setString(2, codec.writeValueAsString(account));
            row.executeUpdate();
        }
        var old = saved.get(account.id());
        int delta = account.chips() - (old == null ? 0 : old.chips());
        if (delta != 0) ledger(db, account.id(), delta, account.chips(), table, reason);
    }

    private void ledger(Connection db, UUID id, int delta, int balance, PokerTable table, String reason)
            throws SQLException {
        try (var row = db.prepareStatement("""
                INSERT INTO chip_ledger(account_id,delta,balance,reason,table_id,hand_no)
                VALUES (?,?,?,?,?,?)
                """)) {
            row.setString(1, id.toString());
            row.setInt(2, delta);
            row.setInt(3, balance);
            row.setString(4, reason);
            row.setString(5, table == null ? null : table.id().toString());
            row.setObject(6, table == null ? null : table.handNumber());
            row.executeUpdate();
        }
    }

    void save(Map<UUID, StoredAccount> next, PokerTable table, boolean closed) {
        String json = null;
        try (var db = DriverManager.getConnection(url)) {
            db.setAutoCommit(false);
            try {
                if (next != null) {
                    for (var account : next.values()) {
                        if (saved.get(account.id()) == account) continue;
                        String reason = table != null ? "TABLE" : saved.containsKey(account.id()) ? "UPDATE" : "CREATE";
                        writeAccount(db, account, table, reason);
                    }
                    for (var old : saved.values()) {
                        if (next.containsKey(old.id())) continue;
                        try (var delete = db.prepareStatement("DELETE FROM accounts WHERE id=?")) {
                            delete.setString(1, old.id().toString());
                            delete.executeUpdate();
                        }
                        ledger(db, old.id(), -old.chips(), 0, null, "DELETE");
                    }
                }
                if (table != null) {
                    try (var row = db.prepareStatement(closed ? "DELETE FROM active_tables WHERE id=?"
                            : "INSERT OR REPLACE INTO active_tables VALUES (?,?)")) {
                        row.setString(1, table.id().toString());
                        if (!closed) {
                            json = codec.writeValueAsString(table);
                            row.setString(2, json);
                        }
                        row.executeUpdate();
                    }
                }
                db.commit();
            } catch (Exception e) {
                db.rollback();
                throw e;
            }
        } catch (IOException | SQLException e) {
            throw new IllegalStateException("牌局数据库写入失败", e);
        }
        if (next != null) {
            saved.clear();
            saved.putAll(next);
        }
        if (table != null) {
            if (closed) checkpoints.remove(table.id());
            else checkpoints.put(table.id(), json);
        }
    }
}
