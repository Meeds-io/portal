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

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.mysql.cj.jdbc.MysqlDataSource;

/**
 * {@link AbstractIdmLowerNameIndexIT} on MySQL: {@code mysql:8.4}, or the image of the {@code idm.it.mysql.image}
 * property. The functional key part of the index needs MySQL 8.0.13.
 * Connector/J prepares the statements on the client by default ({@code useServerPrepStmts=false}, which the
 * platform's IDM datasource does not change): the driver sends the values inlined in the statement, which is the
 * statement planned here.
 */
public class IdmLowerNameIndexMySQLIT extends AbstractIdmLowerNameIndexIT {

  private MySQLContainer database;

  @Override
  protected void startDatabase() {
    database = new MySQLContainer(DockerImageName.parse(System.getProperty("idm.it.mysql.image", "mysql:8.4"))
                                                 .asCompatibleSubstituteFor("mysql"));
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
    MysqlDataSource mysql = new MysqlDataSource();
    mysql.setURL(database.getJdbcUrl());
    mysql.setUser(database.getUsername());
    mysql.setPassword(database.getPassword());
    return mysql;
  }

  @Override
  protected String engine() {
    return "MySQL";
  }

  @Override
  protected void analyze(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.execute("ANALYZE TABLE jbid_realm, jbid_io_type, jbid_io");
    }
  }

  @Override
  protected List<Plan> explain(Connection connection, String sql, String... values) throws SQLException {
    Matcher alias = Pattern.compile("from jbid_io (\\w+)").matcher(sql);
    assertTrue(alias.find(), "The statement reads jbid_io: " + sql);
    StringBuilder text = new StringBuilder();
    boolean usesIndex = false;
    boolean readsWithoutIndex = false;
    try (Statement statement = connection.createStatement();
        ResultSet plan = statement.executeQuery("EXPLAIN " + inline(sql, values))) {
      while (plan.next()) {
        String key = plan.getString("key");
        String type = plan.getString("type");
        String ref = plan.getString("ref");
        long rows = plan.getLong("rows");
        text.append("table=").append(plan.getString("table"))
            .append(" type=").append(type)
            .append(" possible_keys=").append(plan.getString("possible_keys"))
            .append(" key=").append(key)
            .append(" ref=").append(ref)
            .append(" rows=").append(rows)
            .append(" Extra=").append(plan.getString("Extra"))
            .append(System.lineSeparator());
        if (alias.group(1).equals(plan.getString("table"))) {
          boolean onTheIndex = INDEX_NAME.equalsIgnoreCase(key);
          usesIndex = onTheIndex && "ref".equals(type) && "const".equals(ref);
          readsWithoutIndex = !onTheIndex && rows > 1;
        }
      }
    }
    return List.of(new Plan("values inlined by the driver", text.toString(), usesIndex, readsWithoutIndex));
  }

}
