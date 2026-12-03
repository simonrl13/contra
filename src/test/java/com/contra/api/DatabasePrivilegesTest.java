package com.contra.api;

import java.sql.SQLException;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The app's connection pool uses a DML-only role, not the schema owner. The other integration tests
 * prove that role can do everything the app needs. These prove it can't do anything else.
 *
 * Each statement runs outside a transaction (plain JdbcTemplate), so one refusal doesn't abort the next.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabasePrivilegesTest {

	private static final String INSUFFICIENT_PRIVILEGE = "42501"; // PostgreSQL SQLSTATE

	@Autowired
	JdbcTemplate jdbcTemplate;

	@Autowired
	Flyway flyway;

	@Test
	void appConnectsAsTheApplicationRoleWhichOwnsNoTable() {
		String user = jdbcTemplate.queryForObject("SELECT current_user", String.class);
		Integer ownedTables = jdbcTemplate.queryForObject(
				"SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tableowner = current_user",
				Integer.class);

		assertThat(user).isEqualTo(TestcontainersConfiguration.APP_DB_USER);
		assertThat(ownedTables).isZero();
	}

	@Test
	void ledgerEntriesAndTransfersAreAppendOnly() {
		assertPermissionDenied("UPDATE ledger_entries SET amount = amount");
		assertPermissionDenied("DELETE FROM ledger_entries");
		assertPermissionDenied("UPDATE transfers SET status = status");
		assertPermissionDenied("DELETE FROM transfers");
	}

	@Test
	void accountsCanBeUpdatedButNotDeleted() {
		assertThatCode(() -> jdbcTemplate.update("UPDATE accounts SET balance = balance WHERE false"))
				.doesNotThrowAnyException();
		assertPermissionDenied("DELETE FROM accounts");
		assertPermissionDenied("TRUNCATE accounts");
	}

	@Test
	void schemaCanNotBeChanged() {
		assertPermissionDenied("CREATE TABLE intruder (id INT)");
		assertPermissionDenied("ALTER TABLE accounts DROP CONSTRAINT accounts_balance_not_negative");
		assertPermissionDenied("DROP TABLE ledger_entries");
	}

	@Test
	void migrationHistoryIsNotVisible() {
		assertPermissionDenied("SELECT count(*) FROM flyway_schema_history");
	}

	@Test
	void runningTheMigrationsAgainIsHarmless() {
		// Every app start (every new ECS task) runs afterMigrate.sql again against the same database.
		assertThatCode(flyway::migrate).doesNotThrowAnyException();

		String user = jdbcTemplate.queryForObject("SELECT current_user", String.class);
		assertThat(user).isEqualTo(TestcontainersConfiguration.APP_DB_USER);
		assertPermissionDenied("DELETE FROM ledger_entries");
	}

	private void assertPermissionDenied(String sql) {
		assertThatThrownBy(() -> jdbcTemplate.execute(sql))
				.as(sql)
				.rootCause()
				.isInstanceOfSatisfying(SQLException.class,
						exception -> assertThat(exception.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE));
	}
}
