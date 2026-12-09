/*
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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301, USA.
 */
package org.exoplatform.web.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.PortalContainerInfo;
import org.exoplatform.container.xml.ValueParam;
import org.exoplatform.upload.UploadResource;
import org.exoplatform.upload.UploadService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * The progress action reports the failed status of an upload past its limit
 * with the limit that applies to it, the one of its upload id when it has one,
 * else the platform default, against a real {@link UploadService}.
 */
public class UploadHandlerProgressTest {

  private static final String               UPLOAD_ID = "progressId";

  private MockedStatic<ExoContainerContext> containerContext;

  private UploadService                     uploadService;

  private UploadHandler                     handler;

  @BeforeEach
  public void setUp() throws Exception {
    PortalContainerInfo containerInfo = mock(PortalContainerInfo.class);
    when(containerInfo.getContainerName()).thenReturn("uploadHandlerProgressTest");
    InitParams params = new InitParams();
    ValueParam defaultLimit = new ValueParam();
    defaultLimit.setName("upload.limit.size");
    defaultLimit.setValue("1");
    params.addParameter(defaultLimit);
    uploadService = new UploadService(containerInfo, params);
    containerContext = mockStatic(ExoContainerContext.class);
    containerContext.when(() -> ExoContainerContext.getService(UploadService.class)).thenReturn(uploadService);
    handler = new UploadHandler(null);
  }

  @AfterEach
  public void tearDown() {
    uploadService.removeUploadResource(UPLOAD_ID);
    containerContext.close();
  }

  @Test
  public void theProgressOfAnUploadWithNoLimitOfItsOwnReadsTheDefaultLimitAsFailed() throws Exception {
    uploadRequestOfTwoMegabytes();

    assertEquals(UploadResource.FAILED_STATUS, uploadService.getUploadResource(UPLOAD_ID).getStatus());
    String progress = progress();
    assertTrue(progress.contains("\"status\":\"failed\""), progress);
    assertTrue(progress.contains("\"size\":\"1\""), progress);
    assertTrue(progress.contains("\"unit\":\"MB\""), progress);
  }

  @Test
  public void theProgressOfAnUploadWithALimitOfItsOwnReadsThatLimit() throws Exception {
    uploadService.addUploadLimit(UPLOAD_ID, 1, UploadService.UploadUnit.KB);
    uploadRequestOfTwoMegabytes();

    String progress = progress();
    assertTrue(progress.contains("\"status\":\"failed\""), progress);
    assertTrue(progress.contains("\"size\":\"1\""), progress);
    assertTrue(progress.contains("\"unit\":\"KB\""), progress);
  }

  /**
   * An upload request above the default limit of 1 MB, refused before its body
   * is read.
   */
  private void uploadRequestOfTwoMegabytes() throws Exception {
    HttpServletRequest request = mock(HttpServletRequest.class);
    HttpSession session = mock(HttpSession.class);
    when(request.getParameter("action")).thenReturn("upload");
    when(request.getParameter("uploadId")).thenReturn(UPLOAD_ID);
    when(request.getRemoteUser()).thenReturn("john");
    when(request.getSession(anyBoolean())).thenReturn(session);
    when(request.getContentLength()).thenReturn(2 * 1024 * 1024);
    when(request.getContentLengthLong()).thenReturn(2L * 1024 * 1024);
    handler.execute(request, mock(HttpServletResponse.class));
  }

  private String progress() throws Exception {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getParameter("action")).thenReturn("progress");
    when(request.getParameterValues("uploadId")).thenReturn(new String[] { UPLOAD_ID });
    HttpServletResponse response = mock(HttpServletResponse.class);
    StringWriter body = new StringWriter();
    when(response.getWriter()).thenReturn(new PrintWriter(body, true));
    handler.execute(request, response);
    return body.toString();
  }

}
