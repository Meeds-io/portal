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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.sql.DataSource;

import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * {@link AbstractIdmLowerNameIndexIT} on PostgreSQL: {@code postgres:16}, or the image of the
 * {@code idm.it.postgresql.image} property.
 * The driver sends the values as parameters of a prepared statement, so the statement is planned as bound: prepared
 * with its parameters typed as the driver binds a string ({@code varchar}), then planned twice, as the custom plan
 * the server builds for the first executions and as the generic plan the driver reaches after its prepare threshold
 * ({@code plan_cache_mode = force_generic_plan}).
 */
public class IdmLowerNameIndexPostgreSQLIT extends AbstractIdmLowerNameIndexIT {

  private PostgreSQLContainer database;

  @Override
  protected void startDatabase() {
    database = new PostgreSQLContainer(DockerImageName.parse(System.getProperty("idm.it.postgresql.image", "postgres:16"))
                                                      .asCompatibleSubstituteFor("postgres"));
    database.start();
  }

  @Override
  protected void stopDatabase() {
    if (database != null) {
      database.stop();
    }
  }

  @Override
  protected DataSource createDataSource() throws SQLException {
    PGSimpleDataSource postgresql = new PGSimpleDataSource();
    postgresql.setURL(database.getJdbcUrl());
    postgresql.setUser(database.getUsername());
    postgresql.setPassword(database.getPassword());
    return postgresql;
  }

  @Override
  protected String engine() {
    return "PostgreSQL";
  }

  @Override
  protected void analyze(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.execute("ANALYZE jbid_realm");
      statement.execute("ANALYZE jbid_io_type");
      statement.execute("ANALYZE jbid_io");
    }
  }

  @Override
  protected List<Plan> explain(Connection connection, String sql, String... values) throws SQLException {
    String name = "idm_lookup";
    List<String> literals = new ArrayList<>();
    for (String value : values) {
      literals.add(literal(value));
    }
    StringBuilder bound = new StringBuilder();
    int parameter = 0;
    for (char c : sql.toCharArray()) {
      bound.append(c == '?' ? "$" + ++parameter : String.valueOf(c));
    }
    assertEquals(values.length, parameter, "The statement has " + parameter + " parameters: " + sql);
    String types = String.join(", ", Collections.nCopies(values.length, "varchar"));
    String execute = "EXPLAIN EXECUTE " + name + "(" + String.join(", ", literals) + ")";
    try (Statement statement = connection.createStatement()) {
      statement.execute("PREPARE " + name + "(" + types + ") AS " + bound);
      try {
        List<String> custom = lines(statement, execute);
        assertTrue(String.join("", custom).contains(literals.get(1)),
                   "The custom plan is built for the values of this execution:\n" + String.join("\n", custom));
        statement.execute("SET plan_cache_mode = force_generic_plan");
        List<String> generic = lines(statement, execute);
        assertTrue(String.join("", generic).contains("$2"),
                   "The generic plan is built for the parameters, not for their values:\n" + String.join("\n", generic));
        return List.of(plan("custom plan of the prepared statement", custom),
                       plan("generic plan of the prepared statement", generic));
      } finally {
        statement.execute("RESET plan_cache_mode");
        statement.execute("DEALLOCATE " + name);
      }
    }
  }

  private static List<String> lines(Statement statement, String explain) throws SQLException {
    List<String> lines = new ArrayList<>();
    try (ResultSet plan = statement.executeQuery(explain)) {
      while (plan.next()) {
        lines.add(plan.getString(1));
      }
    }
    return lines;
  }

  /**
   * The plan reads {@code jbid_io} through the index when the line that names the index is followed by an
   * {@code Index Cond} on {@code lower(name)}; it reads it without when {@code lower(name)} is compared in a
   * {@code Filter} and no line names the index.
   */
  private static Plan plan(String label, List<String> lines) {
    String index = INDEX_NAME.toLowerCase(Locale.ROOT);
    boolean namesTheIndex = false;
    boolean usesIndex = false;
    boolean filtersOnLowerName = false;
    for (int i = 0; i < lines.size(); i++) {
      String line = lines.get(i).trim();
      if (line.toLowerCase(Locale.ROOT).contains(index)) {
        namesTheIndex = true;
        usesIndex |= i + 1 < lines.size() && lines.get(i + 1).trim().startsWith("Index Cond: (lower(");
      }
      filtersOnLowerName |= line.startsWith("Filter: (lower(");
    }
    return new Plan(label, String.join(System.lineSeparator(), lines), usesIndex, filtersOnLowerName && !namesTheIndex);
  }

}
