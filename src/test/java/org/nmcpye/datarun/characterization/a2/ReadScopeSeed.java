package org.nmcpye.datarun.characterization.a2;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;

/**
 * Rows for the read-scope tests, beside the A2 seed, for the resources it leaves empty: user groups, org unit groups
 * and their sets, an option set, an org unit level and an enabled project. Seeded once per database, never changed,
 * each with its last modification time, as a save through the API sets it ({@code byLastModified} needs one). No
 * golden reads these resources.
 */
final class ReadScopeSeed {

    /** field1 and field2. */
    static final String GROUP_ONE = "a2GroupOne1";
    static final String GROUP_ONE_ID = "a2-group-one";
    /** field3. */
    static final String GROUP_TWO = "a2GroupTwo1";
    /** field1, disabled. */
    static final String GROUP_OFF = "a2GroupOff1";
    /** The editor; manages group one. */
    static final String GROUP_EDITOR = "a2GroupEdt1";

    private ReadScopeSeed() {
    }

    static synchronized void ensure(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        Integer seeded = jdbc.queryForObject("SELECT count(*) FROM user_group WHERE uid = :uid",
            Map.of("uid", GROUP_ONE), Integer.class);
        if (seeded != null && seeded > 0) {
            return;
        }
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            group(jdbc, GROUP_ONE_ID, GROUP_ONE, false, "a2-user-field1", "a2-user-field2");
            group(jdbc, "a2-group-two", GROUP_TWO, false, "a2-user-field3");
            group(jdbc, "a2-group-off", GROUP_OFF, true, "a2-user-field1");
            group(jdbc, "a2-group-editor", GROUP_EDITOR, false, "a2-user-editor");
            jdbc.update("""
                INSERT INTO user_group_managed_groups (user_group_id, managed_group_id)
                VALUES ('a2-group-editor', :managed)""", Map.of("managed", GROUP_ONE_ID));

            named(jdbc, "org_unit_group", "a2-oug-field1", "a2OuGrpFld1", "a2-field1");
            named(jdbc, "org_unit_group", "a2-oug-seed", "a2OuGrpSeed", "a2-seed");
            named(jdbc, "org_unit_groupset", "a2-ougs-field1", "a2OuSetFld1", "a2-field1");
            named(jdbc, "org_unit_groupset", "a2-ougs-seed", "a2OuSetSeed", "a2-seed");
            named(jdbc, "option_set", "a2-option-set", "a2OptSet001", "a2-seed");
            jdbc.update("""
                INSERT INTO ou_level (id, uid, code, name, level, created_by, last_modified_date)
                VALUES ('a2-ou-level', 'a2OuLevel01', 'a2OuLevel01', 'a2 level', 91, 'a2-seed', now())""", Map.of());
            jdbc.update("""
                INSERT INTO project (id, uid, code, name, disabled, created_by, last_modified_date)
                VALUES ('a2-project-on', 'a2ProjectOn', 'a2ProjectOn', 'a2 enabled project', false, 'a2-seed',
                        now())""",
                Map.of());
        });
    }

    private static void group(NamedParameterJdbcTemplate jdbc, String id, String uid, boolean disabled,
                              String... memberIds) {
        jdbc.update("""
                INSERT INTO user_group (id, uid, code, name, disabled, created_by, last_modified_date)
                VALUES (:id, :uid, :uid, :name, :disabled, 'a2-seed', now())""",
            new MapSqlParameterSource().addValue("id", id).addValue("uid", uid).addValue("name", "a2 group " + uid)
                .addValue("disabled", disabled));
        for (String member : memberIds) {
            jdbc.update("INSERT INTO user_group_users (user_group_id, user_id) VALUES (:group, :user)",
                Map.of("group", id, "user", member));
        }
    }

    private static void named(NamedParameterJdbcTemplate jdbc, String table, String id, String uid, String createdBy) {
        jdbc.update("INSERT INTO " + table + " (id, uid, code, name, created_by, last_modified_date)"
                + " VALUES (:id, :uid, :uid, :name, :by, now())",
            Map.of("id", id, "uid", uid, "name", "a2 " + uid, "by", createdBy));
    }
}
