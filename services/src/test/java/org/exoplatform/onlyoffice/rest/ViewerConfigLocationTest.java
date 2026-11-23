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
package org.exoplatform.onlyoffice.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;

import javax.jcr.AccessDeniedException;
import javax.jcr.RepositoryException;
import jakarta.servlet.http.HttpServletRequest;
import javax.ws.rs.core.CacheControl;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriInfo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.exoplatform.onlyoffice.Config;
import org.exoplatform.onlyoffice.DocumentNotFoundException;
import org.exoplatform.onlyoffice.OnlyofficeEditorService;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;

/**
 * Pins what the viewer configuration request gives away: an error answer
 * carries no storage location, a visitor without an account gets a
 * configuration without the document location, a signed-in user who cannot
 * browse the folder gets one without its path and explorer page link, and
 * the editor configuration follows the same rule. The configuration answer
 * is not cached, and the download is refused while the administrator
 * suspended it.
 */
class ViewerConfigLocationTest {

  private static final String     PATH         = "/Users/o___/ow___/owner/Private/Folder/report.docx";

  private static final String     EXPLORER_URL = "http://localhost:8080/portal/private/documents?path=Folder/report.docx";

  private OnlyofficeEditorService editors;

  private HttpServletRequest      request;

  private EditorService           service;

  @BeforeEach
  void setUp() {
    editors = mock(OnlyofficeEditorService.class);
    request = mock(HttpServletRequest.class);
    when(request.getScheme()).thenReturn("http");
    when(request.getServerName()).thenReturn("localhost");
    when(request.getServerPort()).thenReturn(8080);
    service = new EditorService(editors);
  }

  @Test
  void aDocumentTheCallerCannotReadIsNotFoundWithoutItsLocation() throws Exception {
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString()))
                                                                                             .thenThrow(new AccessDeniedException("marker "
                                                                                                 + PATH));

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    assertEquals(404, response.getStatus());
    assertFalse(String.valueOf(response.getEntity()).contains("/Users/"));
  }

  @Test
  void aMissingDocumentIsNotFound() throws Exception {
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString()))
                                                                                             .thenThrow(new DocumentNotFoundException("The document not found with uuid: file-id"));

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    assertEquals(404, response.getStatus());
    assertFalse(String.valueOf(response.getEntity()).contains("file-id"));
  }

  @Test
  void anotherErrorAnswersWithoutItsMessage() throws Exception {
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString()))
                                                                                             .thenThrow(new RepositoryException("Cannot read "
                                                                                                 + PATH));

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    assertEquals(500, response.getStatus());
    assertFalse(String.valueOf(response.getEntity()).contains("/Users/"));
  }

  @Test
  void aVisitorWithoutAccountGetsNoDocumentLocation() throws Exception {
    when(request.getRemoteUser()).thenReturn(null);
    Config config = config();
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    assertEquals(200, response.getStatus());
    Config visitorConfig = (Config) response.getEntity();
    assertNull(visitorConfig.getPath());
    assertNull(visitorConfig.getExplorerUrl());
    assertEquals("file-id", visitorConfig.getDocId());
    assertEquals(config.getDocument().getKey(), visitorConfig.getDocument().getKey());
    String json = visitorConfig.toJSON();
    assertFalse(json.contains("Folder"), json);
    // the stored configuration keeps its location for the server's own use
    assertEquals(PATH, config.getPath());
  }

  @Test
  void theVisitorConfigurationKeepsWhatTheViewerNeeds() throws Exception {
    Config config = Config.editor("http://documentserver/", "word", "collaboration", PATH, "file-id")
                          .key("document-key")
                          .title("report.docx")
                          .fileType("docx")
                          .mode(OnlyofficeEditorService.VIEW_MODE)
                          .explorerUri(EXPLORER_URL)
                          .downloadUrl("http://localhost:8080/download")
                          .secret("a-document-server-secret-of-at-least-32-bytes")
                          .generateUrls("http://localhost:8080/rest")
                          .build();
    config.setBackTo("/portal/dw/news");

    Config visitorConfig = config.forVisitor();

    assertNotNull(config.getToken());
    assertEquals(config.getToken(), visitorConfig.getToken());
    assertEquals(config.getBackTo(), visitorConfig.getBackTo());
    assertNull(visitorConfig.getDownloadUrl());
    assertEquals(config.getEditorUrl(), visitorConfig.getEditorUrl());
    assertSame(config.getEditorConfig(), visitorConfig.getEditorConfig());
    assertEquals(config.getDocumentserverJsUrl(), visitorConfig.getDocumentserverJsUrl());
  }

  @Test
  void aConfigurationWithoutExplorerLinkBuildsWithoutOne() {
    Config config = Config.editor("http://documentserver/", "word", "collaboration", PATH, "file-id")
                          .key("document-key")
                          .explorerUri((String) null)
                          .build();

    assertNull(config.getExplorerUrl());
  }

  @Test
  void aVisitorWithoutAccountGetsNoDownloadLink() throws Exception {
    when(request.getRemoteUser()).thenReturn(null);
    Config config = configWithDownloadLink();
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    Config visitorConfig = (Config) response.getEntity();
    assertNull(visitorConfig.getDownloadUrl());
    assertFalse(visitorConfig.toJSON().contains("jcr/repository"), visitorConfig.toJSON());
    // the document server reads the content through the document url, which the copy keeps
    assertEquals(config.getDocument().getUrl(), visitorConfig.getDocument().getUrl());
    assertNotNull(visitorConfig.getDocument().getUrl());
    assertNotNull(config.getDownloadUrl());
  }

  @Test
  void aUserKeepsTheDownloadLink() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = configWithDownloadLink();
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    assertEquals("http://localhost:8080/portal/rest/jcr/repository/collaboration/Users/j/john/report.docx", ((Config) response.getEntity()).getDownloadUrl());
  }

  @Test
  void aUserWhoCannotBrowseTheFolderGetsNoDocumentLocation() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = configWithoutBrowsableFolder();
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    assertEquals(200, response.getStatus());
    Config readerConfig = (Config) response.getEntity();
    assertNull(readerConfig.getPath());
    assertNull(readerConfig.getExplorerUrl());
    String json = readerConfig.toJSON();
    assertFalse(json.contains("Folder"), json);
    assertEquals("file-id", readerConfig.getDocId());
    assertEquals("http://localhost:8080/rest/onlyoffice/editor/download/collaboration/file-id", readerConfig.getDownloadUrl());
    assertFalse(readerConfig.toJSON().contains("Users"), readerConfig.toJSON());
    assertEquals(PATH, config.getPath());
  }

  @Test
  void aUserWhoCanBrowseTheFolderKeepsTheDocumentLocation() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = config();
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    Config readerConfig = (Config) service.viewerConfig(request, "collaboration", "file-id").getEntity();

    assertEquals(PATH, readerConfig.getPath());
    assertNotNull(readerConfig.getExplorerUrl());
  }

  @Test
  void aUserGetsTheConfigurationAsCreated() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    Config config = config();
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config);

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    assertEquals(200, response.getStatus());
    assertSame(config, response.getEntity());
  }

  @Test
  void theViewerConfigurationIsNotCached() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    when(editors.createViewer(anyString(), anyString(), anyInt(), any(), anyString(), anyString())).thenReturn(config());

    Response response = service.viewerConfig(request, "collaboration", "file-id");

    CacheControl cacheControl = (CacheControl) response.getMetadata().getFirst("Cache-Control");
    assertTrue(cacheControl.isNoStore() && cacheControl.isPrivate());
  }

  @Test
  void theDownloadIsForbiddenWhileTheAdministratorSuspendedIt() {
    when(editors.isDownloadSuspended()).thenReturn(true);

    Response response = service.download("collaboration", "0123456789abcdef0123456789abcdef");

    assertEquals(403, response.getStatus());
  }

  @Test
  void anEditorConfigurationOfAUserWhoCannotBrowseTheFolderHasNoDocumentLocation() throws Exception {
    Config config = configWithoutBrowsableFolder();

    Config editorConfig = Config.forEditor(config);

    assertNull(editorConfig.getPath());
    assertNull(editorConfig.getExplorerUrl());
    assertFalse(editorConfig.toJSON().contains("Folder"), editorConfig.toJSON());
    assertEquals(PATH, config.getPath());
  }

  @Test
  void anEditorConfigurationOfAUserWhoCanBrowseTheFolderIsKept() {
    Config config = config();

    assertSame(config, Config.forEditor(config));
  }

  @Test
  void theEditorConfigurationRequestOfAUserWhoCannotBrowseTheFolderHasNoDocumentLocation() throws Exception {
    ConversationState.setCurrent(new ConversationState(new Identity("john")));
    try {
      UriInfo uriInfo = mock(UriInfo.class);
      when(uriInfo.getRequestUri()).thenReturn(URI.create("http://localhost:8080/rest/onlyoffice/editor/config/collaboration/x"));
      Config config = configWithoutBrowsableFolder();
      when(editors.createEditor(anyString(), anyString(), anyInt(), anyString(), anyString(), anyString(), anyString())).thenReturn(config);

      Response response = service.configPost(uriInfo, request, "collaboration", "Users/j/john/Folder/report.docx");

      assertEquals(200, response.getStatus());
      Config editorConfig = (Config) response.getEntity();
      assertNull(editorConfig.getPath());
      assertNull(editorConfig.getExplorerUrl());
    } finally {
      ConversationState.setCurrent(null);
    }
  }

  private Config configWithDownloadLink() {
    return Config.editor("http://documentserver/", "word", "collaboration", PATH, "file-id")
                 .key("document-key")
                 .title("report.docx")
                 .fileType("docx")
                 .mode(OnlyofficeEditorService.VIEW_MODE)
                 .downloadUrl("http://localhost:8080/portal/rest/jcr/repository/collaboration/Users/j/john/report.docx")
                 .canAccessDocumentLocation(true)
                 .generateUrls("http://localhost:8080/rest")
                 .build();
  }

  private Config config() {
    return Config.editor("http://documentserver/", "word", "collaboration", PATH, "file-id")
                 .key("document-key")
                 .title("report.docx")
                 .fileType("docx")
                 .mode(OnlyofficeEditorService.VIEW_MODE)
                 .explorerUri(EXPLORER_URL)
                 .canAccessDocumentLocation(true)
                 .generateUrls("http://localhost:8080/rest")
                 .build();
  }

  private Config configWithoutBrowsableFolder() {
    return Config.editor("http://documentserver/", "word", "collaboration", PATH, "file-id")
                 .key("document-key")
                 .title("report.docx")
                 .fileType("docx")
                 .mode(OnlyofficeEditorService.VIEW_MODE)
                 .explorerUri(EXPLORER_URL)
                 .downloadUrl("http://localhost:8080/download")
                 .canAccessDocumentLocation(false)
                 .generateUrls("http://localhost:8080/rest")
                 .build();
  }
}
