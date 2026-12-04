/*
 * Copyright (C) 2026 eXo Platform SAS
 *
 * This is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation; either version 3 of
 * the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this software; if not, write to the Free
 * Software Foundation, Inc., 51 Franklin St, Fifth Floor, Boston, MA
 * 02110-1301 USA, or see the FSF site: http://www.fsf.org.
 */
package org.exoplatform.onlyoffice.webui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import org.exoplatform.onlyoffice.Config;
import org.exoplatform.onlyoffice.OnlyofficeEditorService;
import org.exoplatform.portal.application.PortalRequestContext;
import org.exoplatform.portal.webui.util.Util;
import org.exoplatform.services.wcm.utils.WCMCoreUtils;

/**
 * Pins the document preview's configuration: a visitor without an account
 * gets the visitor copy, a user the configuration as created.
 */
class OnlyofficeFileViewerTest {

  private OnlyofficeEditorService            editorService;

  private HttpServletRequest                 request;

  private MockedStatic<WCMCoreUtils>         wcmCoreUtils;

  private MockedStatic<Util>                 util;

  @BeforeEach
  void setUp() {
    editorService = mock(OnlyofficeEditorService.class);
    request = mock(HttpServletRequest.class);
    when(request.getScheme()).thenReturn("http");
    when(request.getServerName()).thenReturn("localhost");
    when(request.getServerPort()).thenReturn(8080);
    PortalRequestContext requestContext = mock(PortalRequestContext.class);
    when(requestContext.getRequest()).thenReturn(request);
    wcmCoreUtils = mockStatic(WCMCoreUtils.class);
    wcmCoreUtils.when(() -> WCMCoreUtils.getService(OnlyofficeEditorService.class)).thenReturn(editorService);
    util = mockStatic(Util.class);
    util.when(Util::getPortalRequestContext).thenReturn(requestContext);
  }

  @AfterEach
  void tearDown() {
    util.close();
    wcmCoreUtils.close();
  }

  @Test
  void aVisitorWithoutAccountGetsTheVisitorConfiguration() throws Exception {
    when(request.getRemoteUser()).thenReturn(null);
    Config config = mock(Config.class);
    Config visitorConfig = mock(Config.class);
    when(config.forVisitor()).thenReturn(visitorConfig);
    when(editorService.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    assertSame(visitorConfig, new OnlyofficeFileViewer().getFileViewerConfig("file-id", "collaboration"));
  }

  @Test
  void aVisitorWithoutAccountGetsTheIdBasedDownloadLink() throws Exception {
    when(request.getRemoteUser()).thenReturn(null);
    Config config = realConfig();
    when(editorService.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    assertEquals("http://localhost:8080/rest/onlyoffice/editor/download/collaboration/file-id",
                 new OnlyofficeFileViewer().getFileViewerConfig("file-id", "collaboration").getDownloadUrl());
  }

  @Test
  void aUserKeepsTheDownloadLink() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = Config.editor("http://documentserver/", "word", "collaboration", "/Users/j/john/report.docx", "file-id")
                          .key("document-key")
                          .downloadUrl("http://localhost:8080/download")
                          .canAccessDocumentLocation(true)
                          .generateUrls("http://localhost:8080/rest")
                          .build();
    when(editorService.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    assertEquals("http://localhost:8080/download",
                 new OnlyofficeFileViewer().getFileViewerConfig("file-id", "collaboration").getDownloadUrl());
  }

  @Test
  void aUserWhoCannotBrowseTheFolderGetsNoDocumentLocation() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = realConfig();
    when(editorService.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    Config viewerConfig = new OnlyofficeFileViewer().getFileViewerConfig("file-id", "collaboration");

    assertNull(viewerConfig.getPath());
    assertNull(viewerConfig.getExplorerUrl());
    assertEquals("http://localhost:8080/rest/onlyoffice/editor/download/collaboration/file-id", viewerConfig.getDownloadUrl());
  }

  @Test
  void aUserWhoCanBrowseTheFolderKeepsTheDocumentLocation() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = Config.editor("http://documentserver/", "word", "collaboration", "/Users/j/john/report.docx", "file-id")
                          .key("document-key")
                          .canAccessDocumentLocation(true)
                          .generateUrls("http://localhost:8080/rest")
                          .build();
    when(editorService.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    assertSame(config, new OnlyofficeFileViewer().getFileViewerConfig("file-id", "collaboration"));
  }

  private Config realConfig() {
    return Config.editor("http://documentserver/", "word", "collaboration", "/Users/j/john/report.docx", "file-id")
                 .key("document-key")
                 .downloadUrl("http://localhost:8080/download")
                 .generateUrls("http://localhost:8080/rest")
                 .build();
  }

  @Test
  void aUserGetsTheConfigurationAsCreated() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = mock(Config.class);
    when(editorService.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    assertSame(config, new OnlyofficeFileViewer().getFileViewerConfig("file-id", "collaboration"));
    verify(config, never()).forVisitor();
  }
}
