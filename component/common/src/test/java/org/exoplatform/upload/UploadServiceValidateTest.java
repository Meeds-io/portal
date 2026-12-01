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
package org.exoplatform.upload;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.fileupload2.core.FileUploadException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.exoplatform.container.xml.PortalContainerInfo;

/**
 * The checks of an upload's reception, run on a file that came another way.
 */
public class UploadServiceValidateTest {

  private static final String SAFE_SVG   = "<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"1\" height=\"1\"/></svg>";

  private static final String SCRIPT_SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>";

  @TempDir
  Path                        directory;

  private final List<String>  validated  = new ArrayList<>();

  private UploadService       uploadService;

  @BeforeEach
  public void setUp() throws Exception {
    PortalContainerInfo containerInfo = mock(PortalContainerInfo.class);
    when(containerInfo.getContainerName()).thenReturn("uploadServiceValidateTest");
    UploadFileValidator recorder = new UploadFileValidator() {
      @Override
      public boolean supports(String fileName, String mimeType) {
        return "text/plain".equals(mimeType);
      }

      @Override
      public void validate(String fileName, String mimeType, InputStream inputStream) {
        validated.add(fileName);
      }
    };
    uploadService = new UploadService(containerInfo, null) {
      @Override
      List<UploadFileValidator> getUploadFileValidators() {
        return List.of(new SvgUploadValidator(), recorder);
      }
    };
  }

  @Test
  public void anSvgWithAScriptIsRefusedAndTheFileIsLeftInPlace() throws Exception {
    File file = write("image", SCRIPT_SVG);

    FileUploadException refusal = assertThrows(UploadRefusedException.class,
                                               () -> uploadService.validate("image", "image/svg+xml", file));

    assertEquals(SvgUploadValidator.INFECTED_SVG_MESSAGE, refusal.getMessage());
    assertTrue(file.exists());
  }

  @Test
  public void anSvgNamedAsOneIsCheckedWhateverItsDeclaredType() throws Exception {
    File file = write("image.svg", SCRIPT_SVG);

    assertThrows(UploadRefusedException.class, () -> uploadService.validate("image.svg", "image/png", file));
  }

  @Test
  public void aSafeSvgIsAccepted() throws Exception {
    File file = write("image.svg", SAFE_SVG);

    assertDoesNotThrow(() -> uploadService.validate("image.svg", "image/svg+xml", file));
    assertTrue(validated.isEmpty());
  }

  @Test
  public void onlyTheValidatorsThatSupportTheFileReadIt() throws Exception {
    File file = write("notes.txt", SCRIPT_SVG);

    assertDoesNotThrow(() -> uploadService.validate("notes.txt", "text/plain", file));
    assertEquals(List.of("notes.txt"), validated);
  }

  @Test
  public void aFileThatCannotBeReadIsNotReportedAsRefused() {
    File missing = directory.resolve("missing.svg").toFile();

    FileUploadException failure = assertThrows(FileUploadException.class,
                                               () -> uploadService.validate("missing.svg", "image/svg+xml", missing));

    assertEquals(FileUploadException.class, failure.getClass());
  }

  private File write(String name, String content) throws Exception {
    return Files.write(directory.resolve(name), content.getBytes(StandardCharsets.UTF_8)).toFile();
  }

}
