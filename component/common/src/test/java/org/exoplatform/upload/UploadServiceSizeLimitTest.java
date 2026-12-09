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
package org.exoplatform.upload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import org.apache.commons.fileupload2.core.FileUploadException;
import org.apache.commons.fileupload2.core.FileUploadSizeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.exoplatform.container.xml.InitParams;
import org.exoplatform.container.xml.PortalContainerInfo;
import org.exoplatform.container.xml.ValueParam;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * The upload size limit holds whatever length the request declares: above the
 * range of an int, unknown, or understated. A refused request leaves no file in
 * the staging folder, and a request without a length is refused before its
 * body is read.
 */
public class UploadServiceSizeLimitTest {

  private static final String BOUNDARY     = "----uploadSizeLimitBoundary";

  private static final long   ONE_MB       = 1024L * 1024;

  private static final long   THREE_GIB    = 3L * 1024 * 1024 * 1024;

  private static final String UPLOAD_ID    = "sizeLimitId";

  @TempDir
  Path                        stagingRoot;

  private Path                stagingFolder;

  @BeforeEach
  public void setUp() {
    stagingFolder = stagingRoot.resolve("uploadServiceSizeLimitTest").resolve("eXoUpload");
  }

  @Test
  public void aRequestAboveTwoGiBIsRefusedWhateverItsLength() throws Exception {
    UploadService uploadService = uploadService("10");
    // Tomcat reports -1 through getContentLength() above 2 GiB
    ScriptedRequest request = new ScriptedRequest(multipartBody(10), THREE_GIB, -1);

    uploadService.createUploadResource(UPLOAD_ID, request.request);

    UploadResource resource = uploadService.getUploadResource(UPLOAD_ID);
    assertNotNull(resource);
    assertEquals(UploadResource.FAILED_STATUS, resource.getStatus());
    assertEquals(0, request.bytesRead.get(), "the body of a refused request is not read");
    assertTrue(stagedFiles().isEmpty(), "no file is left in the staging folder: " + stagedFiles());
  }

  @Test
  public void aRequestAboveTheLimitWithinTheRangeOfAnIntIsRefused() throws Exception {
    UploadService uploadService = uploadService("10");
    ScriptedRequest request = new ScriptedRequest(multipartBody(10), 11 * ONE_MB, (int) (11 * ONE_MB));

    uploadService.createUploadResource(UPLOAD_ID, request.request);

    assertEquals(UploadResource.FAILED_STATUS, uploadService.getUploadResource(UPLOAD_ID).getStatus());
    assertEquals(0, request.bytesRead.get());
    assertTrue(stagedFiles().isEmpty(), "no file is left in the staging folder: " + stagedFiles());
  }

  @Test
  public void aRequestAboveTheLimitOfItsOwnUploadIdIsRefused() throws Exception {
    UploadService uploadService = uploadService("10");
    uploadService.addUploadLimit(UPLOAD_ID, 1, UploadService.UploadUnit.KB);
    ScriptedRequest request = new ScriptedRequest(multipartBody(2048), 2048 + multipartBody(0).length, 2048 + multipartBody(0).length);

    uploadService.createUploadResource(UPLOAD_ID, request.request);

    assertEquals(UploadResource.FAILED_STATUS, uploadService.getUploadResource(UPLOAD_ID).getStatus());
    assertEquals(0, request.bytesRead.get());
    assertTrue(stagedFiles().isEmpty(), "no file is left in the staging folder: " + stagedFiles());
  }

  @Test
  public void aRequestWithoutALengthIsRefusedBeforeItsBodyIsReadWhenALimitIsConfigured() throws Exception {
    UploadService uploadService = uploadService("10");
    ScriptedRequest request = new ScriptedRequest(multipartBody(100), -1, -1);

    FileUploadSizeException refusal = assertThrows(FileUploadSizeException.class,
                                                   () -> uploadService.createUploadResource(UPLOAD_ID, request.request));

    assertEquals(-1, refusal.getActualSize());
    assertEquals(10 * ONE_MB, refusal.getPermitted());
    assertEquals(0, request.bytesRead.get(), "the body of a refused request is not read");
    assertNull(uploadService.getUploadResource(UPLOAD_ID), "a refused request leaves no registered upload");
    assertTrue(stagedFiles().isEmpty(), "no file is left in the staging folder: " + stagedFiles());
  }

  /**
   * An upload whose length is unknown was never reported complete, with or
   * without a limit: its file stayed in the staging folder. It is refused in
   * both configurations.
   */
  @Test
  public void aRequestWithoutALengthIsRefusedWhenNoLimitIsConfigured() throws Exception {
    UploadService uploadService = uploadService(null);
    ScriptedRequest request = new ScriptedRequest(multipartBody(100), -1, -1);

    FileUploadSizeException refusal = assertThrows(FileUploadSizeException.class,
                                                   () -> uploadService.createUploadResource(UPLOAD_ID, request.request));

    assertEquals(-1, refusal.getActualSize());
    assertEquals(0, request.bytesRead.get(), "the body of a refused request is not read");
    assertNull(uploadService.getUploadResource(UPLOAD_ID));
    assertTrue(stagedFiles().isEmpty(), "no file is left in the staging folder: " + stagedFiles());
  }

  /**
   * An empty declared length is a length: the parser, not the length rule,
   * refuses a request with no body.
   */
  @Test
  public void aDeclaredLengthOfZeroIsNotAnUnknownLength() throws Exception {
    UploadService uploadService = uploadService("10");
    ScriptedRequest request = new ScriptedRequest(new byte[0], 0, 0);

    FileUploadException refusal = assertThrows(FileUploadException.class,
                                               () -> uploadService.createUploadResource(UPLOAD_ID, request.request));

    assertFalse(refusal instanceof FileUploadSizeException, refusal.getMessage());
  }

  @Test
  public void aRequestWithinTheLimitIsReceived() throws Exception {
    UploadService uploadService = uploadService("10");
    byte[] body = multipartBody(1000);
    ScriptedRequest request = new ScriptedRequest(body, body.length, body.length);

    uploadService.createUploadResource(UPLOAD_ID, request.request);

    UploadResource resource = uploadService.getUploadResource(UPLOAD_ID);
    assertEquals(UploadResource.UPLOADED_STATUS, resource.getStatus());
    assertEquals(body.length, resource.getUploadedSize());
    assertEquals(1000, Files.size(Path.of(resource.getStoreLocation())));
    assertEquals(List.of(UPLOAD_ID), stagedFiles());
  }

  /**
   * The limit is on the request length, as {@link UploadService#isLimited}
   * compares it: a request of exactly the limit is received, the parser's own
   * bound included.
   */
  @Test
  public void aRequestOfExactlyTheLimitIsReceived() throws Exception {
    UploadService uploadService = uploadService("10");
    uploadService.addUploadLimit(UPLOAD_ID, 1, UploadService.UploadUnit.KB);
    byte[] body = multipartBody(1024 - multipartBody(0).length);
    assertEquals(1024, body.length);
    ScriptedRequest request = new ScriptedRequest(body, body.length, body.length);

    uploadService.createUploadResource(UPLOAD_ID, request.request);

    UploadResource resource = uploadService.getUploadResource(UPLOAD_ID);
    assertEquals(UploadResource.UPLOADED_STATUS, resource.getStatus());
    assertEquals(1024 - multipartBody(0).length, Files.size(Path.of(resource.getStoreLocation())));
    assertEquals(List.of(UPLOAD_ID), stagedFiles());
  }

  /**
   * With no limit configured the size is not bounded, as before: a request of
   * 11 MB is received.
   */
  @Test
  public void aLargeRequestIsReceivedWhenNoLimitIsConfigured() throws Exception {
    UploadService uploadService = uploadService(null);
    byte[] body = multipartBody((int) (11 * ONE_MB));
    ScriptedRequest request = new ScriptedRequest(body, body.length, body.length);

    uploadService.createUploadResource(UPLOAD_ID, request.request);

    UploadResource resource = uploadService.getUploadResource(UPLOAD_ID);
    assertEquals(UploadResource.UPLOADED_STATUS, resource.getStatus());
    assertEquals(11 * ONE_MB, Files.size(Path.of(resource.getStoreLocation())));
    assertEquals(List.of(UPLOAD_ID), stagedFiles());
  }

  /**
   * A request whose body does not match its declared length (a request wrapper
   * inside the webapp) hands the parser more bytes than declared. The parser is
   * cut off at the limit, and the file it had begun to write is deleted. Tomcat
   * itself stops a body at its declared length, so this covers what sits
   * between the container and the service.
   */
  @Test
  public void aBodyThatOutgrowsItsDeclaredLengthIsCutOffAtTheLimitWithNoFileLeft() throws Exception {
    UploadService uploadService = uploadService("10");
    uploadService.addUploadLimit(UPLOAD_ID, 1, UploadService.UploadUnit.KB);
    byte[] body = multipartBody(64 * 1024);
    ScriptedRequest request = new ScriptedRequest(body, 200, 200);

    assertThrows(FileUploadSizeException.class, () -> uploadService.createUploadResource(UPLOAD_ID, request.request));

    assertTrue(request.bytesRead.get() <= 1024 + 1, "the parser stopped at the limit, it read " + request.bytesRead.get());
    assertNull(uploadService.getUploadResource(UPLOAD_ID), "a refused request leaves no registered upload");
    assertTrue(stagedFiles().isEmpty(), "no file is left in the staging folder: " + stagedFiles());
  }

  /**
   * A request refused once it is parsed leaves none of the parts the parser
   * stored in the staging folder.
   */
  @Test
  public void aRequestOfSeveralFilesIsRefusedWithNoFileLeft() throws Exception {
    assertRefusedAsNotOneFileWithNoFileLeft(multipartParts(filePart("a.txt", "first"), filePart("b.txt", "second")));
  }

  @Test
  public void aRequestOfAFileAndAFormFieldIsRefusedWithNoFileLeft() throws Exception {
    assertRefusedAsNotOneFileWithNoFileLeft(multipartParts(filePart("a.txt", "first"), formField("comment", "second")));
  }

  @Test
  public void aRequestOfAFormFieldAloneIsRefusedWithNoFileLeft() throws Exception {
    assertRefusedAsNotOneFileWithNoFileLeft(multipartParts(formField("comment", "only a value")));
  }

  private void assertRefusedAsNotOneFileWithNoFileLeft(byte[] body) throws Exception {
    UploadService uploadService = uploadService("10");
    ScriptedRequest request = new ScriptedRequest(body, body.length, body.length);

    FileUploadException refusal = assertThrows(FileUploadException.class,
                                               () -> uploadService.createUploadResource(UPLOAD_ID, request.request));

    assertEquals("You can upload 1 file per request", refusal.getMessage());
    assertNull(uploadService.getUploadResource(UPLOAD_ID), "a refused request leaves no registered upload");
    assertTrue(stagedFiles().isEmpty(), "no file is left in the staging folder: " + stagedFiles());
  }

  private UploadService uploadService(String limitMB) throws Exception {
    PortalContainerInfo containerInfo = mock(PortalContainerInfo.class);
    when(containerInfo.getContainerName()).thenReturn("uploadServiceSizeLimitTest");
    InitParams params = new InitParams();
    params.addParameter(valueParam("upload.location", stagingRoot.toString()));
    if (limitMB != null) {
      params.addParameter(valueParam("upload.limit.size", limitMB));
    }
    return new UploadService(containerInfo, params) {
      /**
       * The validators are resolved through the Kernel container, which a
       * unit test does not boot
       */
      @Override
      List<UploadFileValidator> getUploadFileValidators() {
        return List.of();
      }
    };
  }

  private static ValueParam valueParam(String name, String value) {
    ValueParam param = new ValueParam();
    param.setName(name);
    param.setValue(value);
    return param;
  }

  /**
   * Names of the files in the staging folder: the staged and stored files of
   * the upload, and the parser's temporary files.
   */
  private List<String> stagedFiles() throws IOException {
    if (!Files.exists(stagingFolder)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(stagingFolder)) {
      return files.map(file -> file.getFileName().toString()).toList();
    }
  }

  /**
   * A multipart body of one file part of the given content size.
   */
  private static byte[] multipartBody(int contentSize) {
    String head = "--" + BOUNDARY + "\r\n"
                  + "Content-Disposition: form-data; name=\"file\"; filename=\"file.txt\"\r\n"
                  + "Content-Type: text/plain\r\n\r\n";
    String tail = "\r\n--" + BOUNDARY + "--\r\n";
    return (head + "x".repeat(contentSize) + tail).getBytes(StandardCharsets.UTF_8);
  }

  private static String filePart(String fileName, String content) {
    return "--" + BOUNDARY + "\r\n"
           + "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
           + "Content-Type: text/plain\r\n\r\n"
           + content + "\r\n";
  }

  private static String formField(String name, String value) {
    return "--" + BOUNDARY + "\r\n"
           + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
           + value + "\r\n";
  }

  private static byte[] multipartParts(String... parts) {
    return (String.join("", parts) + "--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8);
  }

  /**
   * A request as the container hands it over, whose declared lengths and body
   * are scripted apart, and which counts the bytes read from its body.
   */
  private static class ScriptedRequest {

    private final HttpServletRequest request   = mock(HttpServletRequest.class);

    private final AtomicLong         bytesRead = new AtomicLong();

    ScriptedRequest(byte[] body, long contentLengthLong, int contentLength) throws IOException {
      HttpSession session = mock(HttpSession.class);
      when(request.getRemoteUser()).thenReturn("john");
      when(request.getSession(anyBoolean())).thenReturn(session);
      when(request.getMethod()).thenReturn("POST");
      when(request.getContentType()).thenReturn("multipart/form-data; boundary=" + BOUNDARY);
      when(request.getContentLength()).thenReturn(contentLength);
      when(request.getContentLengthLong()).thenReturn(contentLengthLong);
      // the parser reads the length as a long from the header, and from getContentLength() without it
      when(request.getHeader("Content-length")).thenReturn(contentLengthLong < 0 ? null : String.valueOf(contentLengthLong));
      when(request.getInputStream()).thenReturn(new ServletInputStream() {
        private final ByteArrayInputStream delegate = new ByteArrayInputStream(body);

        @Override
        public int read() {
          int read = delegate.read();
          if (read >= 0) {
            bytesRead.incrementAndGet();
          }
          return read;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
          int read = delegate.read(buffer, offset, length);
          if (read > 0) {
            bytesRead.addAndGet(read);
          }
          return read;
        }

        @Override
        public boolean isFinished() {
          return delegate.available() == 0;
        }

        @Override
        public boolean isReady() {
          return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
          // read synchronously
        }
      });
    }
  }

}
