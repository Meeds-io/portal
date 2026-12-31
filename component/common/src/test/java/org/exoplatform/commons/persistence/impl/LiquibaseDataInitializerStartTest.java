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
package org.exoplatform.commons.persistence.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.UUID;

import javax.sql.DataSource;

import org.hsqldb.jdbc.JDBCDataSource;
import org.junit.jupiter.api.Test;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.container.xml.ValuesParam;

/**
 * The initializer of a portal container is started by a container lifecycle
 * plugin, then by the container itself
 */
class LiquibaseDataInitializerStartTest {

  private static final String DATASOURCE  = "start-once";

  private static final String OTHER       = "start-once-other";

  private static final String CHANGELOG   = "db/changelog/start-once.db.changelog.xml";

  private static final String NEEDS_TABLE = "db/changelog/start-once-needs-table.db.changelog.xml";

  private static final String ADDED_LATER = "db/changelog/start-once-added-later.db.changelog.xml";

  private final DataSource    dataSource  = newDataSource();

  @Test
  void runsEachFileOnceOverTwoStarts() {
    LiquibaseDataInitializer initializer = newInitializer(dataSource);
    register(initializer, null, CHANGELOG, ADDED_LATER);

    initializer.start();
    initializer.start();

    verify(initializer, times(1)).applyChangeLog(dataSource, CHANGELOG);
    verify(initializer, times(1)).applyChangeLog(dataSource, ADDED_LATER);
  }

  @Test
  void runsAgainAFileThatFailed() throws SQLException {
    LiquibaseDataInitializer initializer = newInitializer(dataSource);
    register(initializer, null, CHANGELOG, NEEDS_TABLE);

    initializer.start();
    execute("CREATE TABLE START_ONCE_LATE (ID BIGINT)");
    initializer.start();
    initializer.start();

    verify(initializer, times(1)).applyChangeLog(dataSource, CHANGELOG);
    verify(initializer, times(2)).applyChangeLog(dataSource, NEEDS_TABLE);
    assertEquals(1, count("START_ONCE_LATE"));
  }

  @Test
  void runsAgainAFileThatGotNoConnection() throws SQLException {
    DataSource unreachableOnce = mock(DataSource.class);
    when(unreachableOnce.getConnection()).thenThrow(new SQLException("No connection"))
                                         .thenAnswer(invocation -> dataSource.getConnection());
    LiquibaseDataInitializer initializer = newInitializer(unreachableOnce);
    register(initializer, null, CHANGELOG);

    initializer.start();
    initializer.start();
    initializer.start();

    verify(initializer, times(2)).applyChangeLog(unreachableOnce, CHANGELOG);
    assertEquals(0, count("START_ONCE"));
  }

  @Test
  void runsAFileRegisteredBetweenTwoStarts() throws SQLException {
    LiquibaseDataInitializer initializer = newInitializer(dataSource);
    register(initializer, null, CHANGELOG);

    initializer.start();
    register(initializer, null, ADDED_LATER);
    initializer.start();

    verify(initializer, times(1)).applyChangeLog(dataSource, CHANGELOG);
    verify(initializer, times(1)).applyChangeLog(dataSource, ADDED_LATER);
    assertEquals(0, count("START_ONCE_ADDED_LATER"));
  }

  @Test
  void runsAFileOnceOnEachDatasource() {
    DataSource other = newDataSource();
    LiquibaseDataInitializer initializer = newInitializer(dataSource);
    doReturn(other).when(initializer).getDatasource(OTHER);
    register(initializer, null, CHANGELOG);
    register(initializer, OTHER, CHANGELOG);

    initializer.start();
    initializer.start();

    verify(initializer, times(1)).applyChangeLog(dataSource, CHANGELOG);
    verify(initializer, times(1)).applyChangeLog(other, CHANGELOG);
  }

  private static DataSource newDataSource() {
    JDBCDataSource hsqlDataSource = new JDBCDataSource();
    hsqlDataSource.setUrl("jdbc:hsqldb:mem:" + UUID.randomUUID());
    hsqlDataSource.setUser("sa");
    return hsqlDataSource;
  }

  private static LiquibaseDataInitializer newInitializer(DataSource defaultDataSource) {
    InitParams initParams = new InitParams();
    initParams.addParam(valueParam(LiquibaseDataInitializer.LIQUIBASE_DATASOURCE_PARAM_NAME, DATASOURCE));
    LiquibaseDataInitializer initializer = spy(new LiquibaseDataInitializer(initParams));
    doReturn(defaultDataSource).when(initializer).getDatasource(DATASOURCE);
    return initializer;
  }

  private static void register(LiquibaseDataInitializer initializer, String datasourceName, String... changelogs) {
    ValuesParam changelogsParam = new ValuesParam();
    changelogsParam.setName(ChangeLogsPlugin.CHANGELOGS_PARAM_NAME);
    changelogsParam.setValues(Arrays.asList(changelogs));
    InitParams initParams = new InitParams();
    initParams.addParam(changelogsParam);
    if (datasourceName != null) {
      initParams.addParam(valueParam(ChangeLogsPlugin.DATASOURCE_PARAM_NAME, datasourceName));
    }
    initializer.addChangeLogsPlugin(new ChangeLogsPlugin(initParams));
  }

  private static ValueParam valueParam(String name, String value) {
    ValueParam valueParam = new ValueParam();
    valueParam.setName(name);
    valueParam.setValue(value);
    return valueParam;
  }

  private void execute(String sql) throws SQLException {
    try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  private int count(String table) throws SQLException {
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement();
        ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
      resultSet.next();
      return resultSet.getInt(1);
    }
  }
}
