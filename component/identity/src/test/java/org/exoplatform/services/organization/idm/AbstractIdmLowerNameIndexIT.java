/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2026 Meeds Association contact@meeds.io
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301, USA.
 */
package org.exoplatform.services.organization.idm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.sql.DataSource;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.DockerClientFactory;

import org.picketlink.idm.impl.model.hibernate.HibernateIdentityObject;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.LiquibaseException;
import liquibase.resource.ClassLoaderResourceAccessor;

/**
 * The claim of {@code IDX_JBID_IO_LOWER_NAME}, on a real engine in a container: the lookup of an identity by its
 * name, whose HQL compares {@code lower(o.name)}, starts from an index on that expression instead of reading the
 * identities of its type. The schema is the one {@code idm.db.changelog-1.0.0.xml} creates, filled with thousands
 * of identities, and the statements are those Hibernate generates for the named queries on the engine's dialect.
 * An engine's subclass starts its container and says how it plans the statement with its parameters.
 * Skipped without Docker. The failsafe plugin of this module selects no test by default, so it is run by name:
 * {@code -Prun-its -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='IdmLowerNameIndex*IT'
 * -Dfailsafe.failIfNoSpecifiedTests=false}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class AbstractIdmLowerNameIndexIT {

  static final String      CHANGELOG        = "db/changelog/idm.db.changelog-1.0.0.xml";

  static final String      INDEX_NAME       = "IDX_JBID_IO_LOWER_NAME";

  private static final String FIND_QUERY    = "HibernateIdentityObject.findIdentityObjectByNameAndTypeIgnoreCase";

  private static final String COUNT_QUERY   = "HibernateIdentityObject.countIdentityObjectByNameAndTypeIgnoreCase";

  private static final String REALM         = "idm_realm";

  private static final String USER_TYPE     = "USER";

  /** An identity stored with uppercase, as an LDAP import or an OAuth login stores it. */
  private static final String STORED_NAME   = "John.Doe";

  private static final String LOOKED_UP     = "john.doe";

  private static final int    USERS         = 5000;

  private static final int    GROUPS        = 300;

  private final RecordingInspector inspector = new RecordingInspector();

  private DataSource           dataSource;

  private SessionFactory       sessionFactory;

  /** Starts the engine's container, which this class stops with {@link #stopDatabase()}. */
  protected abstract void startDatabase();

  protected abstract void stopDatabase();

  protected abstract DataSource createDataSource() throws SQLException;

  protected abstract String engine();

  /** Refreshes the statistics the engine's planner reads, as its own maintenance does on a deployed database. */
  protected abstract void analyze(Connection connection) throws SQLException;

  /**
   * The plans the engine gives to the statement for these parameter values, in the forms its driver sends it.
   *
   * @param connection a connection to the database
   * @param sql the statement Hibernate generated, with a {@code ?} for each parameter
   * @param values the values of the parameters, in the order of the {@code ?}
   * @return one plan for each form
   * @throws SQLException when the engine refuses a statement
   */
  protected abstract List<Plan> explain(Connection connection, String sql, String... values) throws SQLException;

  /**
   * A plan of the lookup, as text.
   *
   * @param label the form of the statement it plans
   * @param text the plan, as the engine prints it
   * @param usesLowerNameIndex whether it reads {@code jbid_io} by an equality on the indexed expression through
   *          {@link #INDEX_NAME}
   * @param readsWithoutTheIndex whether it reads {@code jbid_io} through another access path and compares
   *          {@code lower(NAME)} on each row it reads
   */
  protected record Plan(String label, String text, boolean usesLowerNameIndex, boolean readsWithoutTheIndex) {
  }

  @BeforeAll
  void startDatabaseAndSeedIdentities() throws Exception {
    assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Docker is needed to run " + engine());
    startDatabase();
    dataSource = createDataSource();
    applyChangelog();
    seedIdentities();
    sessionFactory = buildSessionFactory();
  }

  @AfterAll
  void stopEngine() {
    if (sessionFactory != null) {
      sessionFactory.close();
    }
    stopDatabase();
  }

  @Test
  void testTheLookupFindsAnIdentityStoredWithUppercase() {
    HibernateIdentityObject identity = find(LOOKED_UP);

    assertNotNull(identity, STORED_NAME + " must be found by " + LOOKED_UP);
    assertEquals(STORED_NAME, identity.getName());
    assertEquals(1, count(LOOKED_UP));
    assertNull(find("nobody.stored.so"));
    assertEquals(0, count("nobody.stored.so"));
  }

  @Test
  void testTheLookupStartsFromTheLowerNameIndex() throws SQLException {
    String sql = sqlOf(() -> find(LOOKED_UP));

    assertPlanUsesTheIndex(sql);
  }

  @Test
  void testTheCountBeforeAnInsertStartsFromTheLowerNameIndex() throws SQLException {
    String sql = sqlOf(() -> count(LOOKED_UP));

    assertPlanUsesTheIndex(sql);
  }

  @Test
  void testWithoutTheIndexTheLookupReadsTheIdentitiesOfItsType() throws Exception {
    String sql = sqlOf(() -> find(LOOKED_UP));
    String lastChangeSet = lastChangeSetId();
    assertTrue(lastChangeSet.startsWith("1.0.0-exo-94752-"),
               "The index is created by the last changeset of the changelog, which is " + lastChangeSet);
    try {
      rollbackLastChangeSet();
      try (Connection connection = dataSource.getConnection()) {
        analyze(connection);
        for (Plan plan : explain(connection, sql, REALM, LOOKED_UP, USER_TYPE)) {
          log("%s plan without %s, %s:%n%s", engine(), INDEX_NAME, plan.label(), plan.text());
          assertTrue(plan.readsWithoutTheIndex(),
                     "Without " + INDEX_NAME + " the plan reads jbid_io through another path, comparing lower(NAME) on each row:\n"
                         + plan.text());
        }
        assertFalse(hasIndex(connection), INDEX_NAME + " must be dropped by the rollback of " + lastChangeSet);
      }
      assertNotNull(find(LOOKED_UP), "The lookup is correct without the index too");
    } finally {
      applyChangelog();
      try (Connection connection = dataSource.getConnection()) {
        analyze(connection);
        assertTrue(hasIndex(connection), INDEX_NAME + " must be created again by the changelog");
      }
    }
  }

  private void assertPlanUsesTheIndex(String sql) throws SQLException {
    try (Connection connection = dataSource.getConnection()) {
      assertEquals(1, matches(connection, inline(sql, REALM, LOOKED_UP, USER_TYPE)),
                   "The statement, with its parameters in this order, finds the identity");
      for (Plan plan : explain(connection, sql, REALM, LOOKED_UP, USER_TYPE)) {
        log("%s plan with %s, %s:%n%s", engine(), INDEX_NAME, plan.label(), plan.text());
        assertTrue(plan.usesLowerNameIndex(), "The plan must read jbid_io through " + INDEX_NAME + ":\n" + plan.text());
      }
    }
  }

  private HibernateIdentityObject find(String lowerCasedName) {
    try (Session session = sessionFactory.openSession()) {
      return session.createNamedQuery(FIND_QUERY, HibernateIdentityObject.class)
                    .setParameter("name", lowerCasedName)
                    .setParameter("realmName", REALM)
                    .setParameter("typeName", USER_TYPE)
                    .uniqueResult();
    }
  }

  private long count(String lowerCasedName) {
    try (Session session = sessionFactory.openSession()) {
      return session.createNamedQuery(COUNT_QUERY, Number.class)
                    .setParameter("name", lowerCasedName)
                    .setParameter("realmName", REALM)
                    .setParameter("typeName", USER_TYPE)
                    .uniqueResult()
                    .longValue();
    }
  }

  /** The statement Hibernate sends for a lookup: the one that compares lower(NAME). */
  private String sqlOf(Runnable lookup) {
    inspector.statements.clear();
    lookup.run();
    String sql = inspector.statements.stream().filter(s -> s.contains("lower(")).findFirst().orElse(null);
    assertNotNull(sql, "No statement compares lower(NAME): " + inspector.statements);
    log("%s statement: %s", engine(), sql);
    return sql;
  }

  /** The parameters in the order of the HQL where clause: the realm, the lower-cased name, the type. */
  static String inline(String sql, String... values) {
    StringBuilder inlined = new StringBuilder();
    int next = 0;
    for (char c : sql.toCharArray()) {
      if (c == '?') {
        inlined.append(literal(values[next++]));
      } else {
        inlined.append(c);
      }
    }
    assertEquals(values.length, next, "The statement has " + next + " parameters: " + sql);
    return inlined.toString();
  }

  static String literal(String value) {
    return '\'' + value.replace("'", "''") + '\'';
  }

  /** The identities a statement finds, or the number it counts. */
  static long matches(Connection connection, String sql) throws SQLException {
    long rows = 0;
    try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
      while (result.next()) {
        rows++;
        if (sql.contains("count(")) {
          return result.getLong(1);
        }
      }
    }
    return rows;
  }

  private SessionFactory buildSessionFactory() {
    IdmHibernateConfiguration configuration = new IdmHibernateConfiguration();
    configuration.getStandardServiceRegistryBuilder()
                 .applySetting(AvailableSettings.DATASOURCE, dataSource)
                 .applySetting(AvailableSettings.STATEMENT_INSPECTOR, inspector);
    return configuration.buildSessionFactory();
  }

  private void applyChangelog() throws SQLException, LiquibaseException {
    try (Connection connection = dataSource.getConnection(); Liquibase liquibase = liquibase(connection)) {
      liquibase.update();
    }
  }

  private void rollbackLastChangeSet() throws SQLException, LiquibaseException {
    try (Connection connection = dataSource.getConnection(); Liquibase liquibase = liquibase(connection)) {
      liquibase.rollback(1, new Contexts(), new LabelExpression());
    }
  }

  private Liquibase liquibase(Connection connection) throws LiquibaseException {
    Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(connection));
    return new Liquibase(CHANGELOG, new ClassLoaderResourceAccessor(), database);
  }

  private String lastChangeSetId() throws SQLException {
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery("SELECT ID FROM DATABASECHANGELOG ORDER BY ORDEREXECUTED DESC")) {
      assertTrue(result.next(), "The changelog has not been applied");
      return result.getString(1);
    }
  }

  private boolean hasIndex(Connection connection) throws SQLException {
    try (ResultSet indexes = connection.getMetaData().getIndexInfo(connection.getCatalog(), connection.getSchema(), "jbid_io", false, true)) {
      while (indexes.next()) {
        if (INDEX_NAME.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) {
          return true;
        }
      }
      return false;
    }
  }

  /** A deployed platform's population: thousands of users, a few groups, the names of some stored with uppercase. */
  private void seedIdentities() throws SQLException {
    try (Connection connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try (Statement statement = connection.createStatement()) {
        statement.executeUpdate("INSERT INTO jbid_realm (ID, NAME) VALUES (1, '" + REALM + "')");
        statement.executeUpdate("INSERT INTO jbid_io_type (ID, NAME) VALUES (1, '" + USER_TYPE + "'), (2, 'GROUP')");
      }
      try (PreparedStatement insert = connection.prepareStatement("INSERT INTO jbid_io (ID, IDENTITY_TYPE, NAME, REALM) VALUES (?, ?, ?, 1)")) {
        long id = 1;
        for (int i = 0; i < USERS; i++) {
          String name = i == USERS / 2 ? STORED_NAME : i % 3 == 0 ? "Imported.User" + i : "user" + i;
          addIdentity(insert, id++, 1, name);
        }
        for (int i = 0; i < GROUPS; i++) {
          addIdentity(insert, id++, 2, "/platform/group" + i);
        }
        insert.executeBatch();
      }
      connection.commit();
    }
    try (Connection connection = dataSource.getConnection()) {
      analyze(connection);
    }
  }

  private void addIdentity(PreparedStatement insert, long id, long type, String name) throws SQLException {
    insert.setLong(1, id);
    insert.setLong(2, type);
    insert.setString(3, name);
    insert.addBatch();
  }

  private static void log(String format, Object... arguments) {
    System.out.println("[IDX_JBID_IO_LOWER_NAME] " + String.format(format, arguments)); // NOSONAR the plan is the evidence
  }

  private static final class RecordingInspector implements StatementInspector {

    private final List<String> statements = new CopyOnWriteArrayList<>();

    @Override
    public String inspect(String sql) {
      statements.add(sql);
      return sql;
    }
  }

}
