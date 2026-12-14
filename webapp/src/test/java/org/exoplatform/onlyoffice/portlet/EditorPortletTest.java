/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <gnu.org/licenses>.
 */
package org.exoplatform.onlyoffice.portlet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Locale;
import java.util.ResourceBundle;

import javax.jcr.AccessDeniedException;
import javax.portlet.PortletConfig;
import javax.portlet.PortletContext;
import javax.portlet.PortletRequestDispatcher;
import javax.portlet.RenderRequest;
import javax.portlet.RenderResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.onlyoffice.Config;
import org.exoplatform.onlyoffice.DocumentNotFoundException;
import org.exoplatform.onlyoffice.OnlyofficeEditorService;
import org.exoplatform.onlyoffice.webui.OnlyofficeContext;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.web.application.RequestContext;
import org.exoplatform.web.application.RequireJS;

/**
 * Pins the editor page's choice between the viewer and the editor: an
 * anonymous visitor of a public site gets the viewer whatever mode the link
 * asks for, a user gets the mode the link asks for.
 */
@ExtendWith(MockitoExtension.class)
class EditorPortletTest {

  private static final String                DOC_ID = "doc-id";

  @Mock
  private OnlyofficeEditorService            onlyoffice;

  @Mock
  private ResourceBundleService              i18nService;

  @Mock
  private RequestContext                     requestContext;

  @Mock
  private RenderRequest                      request;

  @Mock
  private RenderResponse                     response;

  private MockedStatic<ExoContainerContext>  containerContext;

  private MockedStatic<RequestContext>       requestContextStatic;

  private MockedStatic<OnlyofficeContext>    onlyofficeContext;

  private EditorPortlet                      portlet;

  @BeforeEach
  void setUp() throws Exception {
    ExoContainer container = mock(ExoContainer.class);
    when(container.getComponentInstanceOfType(OnlyofficeEditorService.class)).thenReturn(onlyoffice);
    when(container.getComponentInstanceOfType(ResourceBundleService.class)).thenReturn(i18nService);
    containerContext = mockStatic(ExoContainerContext.class);
    containerContext.when(ExoContainerContext::getCurrentContainer).thenReturn(container);

    requestContextStatic = mockStatic(RequestContext.class);
    requestContextStatic.when(RequestContext::getCurrentInstance).thenReturn(requestContext);
    when(requestContext.getRequestParameter("docId")).thenReturn(DOC_ID);

    RequireJS requireJS = mock(RequireJS.class);
    onlyofficeContext = mockStatic(OnlyofficeContext.class);
    onlyofficeContext.when(OnlyofficeContext::requireJS).thenReturn(requireJS);

    ResourceBundle resourceBundle = mock(ResourceBundle.class);
    lenient().when(resourceBundle.getString(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
    when(i18nService.getResourceBundle(any(String[].class), any())).thenReturn(resourceBundle);
    when(request.getLocale()).thenReturn(Locale.ENGLISH);
    lenient().when(request.getScheme()).thenReturn("http");
    lenient().when(request.getServerName()).thenReturn("localhost");
    lenient().when(request.getServerPort()).thenReturn(8080);

    PortletRequestDispatcher dispatcher = mock(PortletRequestDispatcher.class);
    PortletContext portletContext = mock(PortletContext.class);
    when(portletContext.getRequestDispatcher(anyString())).thenReturn(dispatcher);
    PortletConfig portletConfig = mock(PortletConfig.class);
    when(portletConfig.getPortletContext()).thenReturn(portletContext);
    portlet = new EditorPortlet();
    portlet.init(portletConfig);
  }

  @AfterEach
  void tearDown() {
    onlyofficeContext.close();
    requestContextStatic.close();
    containerContext.close();
  }

  @Test
  void testAnonymousVisitorGetsTheViewerForALinkWithoutMode() throws Exception {
    when(request.getRemoteUser()).thenReturn(null);
    when(requestContext.getRequestParameter("mode")).thenReturn(null);
    Config config = config();
    when(onlyoffice.createViewer(eq("http"), eq("localhost"), eq(8080), isNull(), isNull(), eq(DOC_ID))).thenReturn(config);

    Config visitorConfig = mock(Config.class);
    when(visitorConfig.toJSON()).thenReturn("{\"visitor\":true}");
    when(config.forVisitor()).thenReturn(visitorConfig);

    portlet.view(request, response);

    verify(onlyoffice, never()).createEditor(anyString(), anyString(), anyInt(), any(), any(), anyString(), any());
    // the page carries the visitor's configuration, without the document location
    onlyofficeContext.verify(() -> OnlyofficeContext.callModule(argThat(code -> code.contains("initViewer({\"visitor\":true})"))));
  }

  @Test
  void testAnonymousVisitorPageCarriesOnlyTheIdBasedDownloadLink() throws Exception {
    when(request.getRemoteUser()).thenReturn(null);
    when(requestContext.getRequestParameter("mode")).thenReturn(OnlyofficeEditorService.VIEW_MODE);
    Config config = Config.editor("http://documentserver/", "word", "collaboration", "/Users/j/john/report.docx", DOC_ID)
                          .key("document-key")
                          .downloadUrl("http://localhost:8080/portal/rest/download/report.docx")
                          .generateUrls("http://localhost:8080/rest")
                          .build();
    when(onlyoffice.createViewer(eq("http"), eq("localhost"), eq(8080), isNull(), isNull(), eq(DOC_ID))).thenReturn(config);

    portlet.view(request, response);

    onlyofficeContext.verify(() -> OnlyofficeContext.callModule(argThat(code -> code.contains("initViewer(")
        && code.contains("http://localhost:8080/rest/onlyoffice/editor/download/collaboration/" + DOC_ID)
        && !code.contains("rest/download/report.docx"))));
  }

  @Test
  void testUserWhoCannotBrowseTheFolderGetsNoDocumentLocationInThePage() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    when(requestContext.getRequestParameter("mode")).thenReturn(OnlyofficeEditorService.VIEW_MODE);
    Config config = Config.editor("http://documentserver/", "word", "collaboration", "/Users/j/john/Folder/report.docx", DOC_ID)
                          .key("document-key")
                          .canAccessDocumentLocation(false)
                          .generateUrls("http://localhost:8080/rest")
                          .build();
    when(onlyoffice.createViewer(eq("http"), eq("localhost"), eq(8080), eq("john"), isNull(), eq(DOC_ID))).thenReturn(config);

    portlet.view(request, response);

    onlyofficeContext.verify(() -> OnlyofficeContext.callModule(argThat(code -> code.contains("initViewer(")
        && !code.contains("Folder"))));
  }

  @Test
  void testUserWhoCannotBrowseTheFolderGetsNoDocumentLocationInTheEditorPage() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    when(requestContext.getRequestParameter("mode")).thenReturn(OnlyofficeEditorService.EDIT_MODE);
    Config config = Config.editor("http://documentserver/", "word", "collaboration", "/Users/j/john/Folder/report.docx", DOC_ID)
                          .key("document-key")
                          .canAccessDocumentLocation(false)
                          .generateUrls("http://localhost:8080/rest")
                          .build();
    when(onlyoffice.createEditor(eq("http"),
                                 eq("localhost"),
                                 eq(8080),
                                 eq("john"),
                                 isNull(),
                                 eq(DOC_ID),
                                 eq(OnlyofficeEditorService.EDIT_MODE))).thenReturn(config);

    portlet.view(request, response);

    onlyofficeContext.verify(() -> OnlyofficeContext.callModule(argThat(code -> code.contains("initEditor(")
        && !code.contains("Folder"))));
    assertEquals("/Users/j/john/Folder/report.docx", config.getPath());
  }

  @Test
  void testUserGetsTheViewerConfigurationAsCreated() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    when(requestContext.getRequestParameter("mode")).thenReturn(OnlyofficeEditorService.VIEW_MODE);
    Config config = config();
    when(config.toJSON()).thenReturn("{\"user\":true}");
    when(onlyoffice.createViewer(eq("http"), eq("localhost"), eq(8080), eq("john"), isNull(), eq(DOC_ID))).thenReturn(config);

    portlet.view(request, response);

    verify(config, never()).forVisitor();
    onlyofficeContext.verify(() -> OnlyofficeContext.callModule(argThat(code -> code.contains("initViewer({\"user\":true})"))));
  }

  @Test
  void testUserGetsTheEditorForAnEditLink() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    when(requestContext.getRequestParameter("mode")).thenReturn(OnlyofficeEditorService.EDIT_MODE);
    Config config = config();
    when(onlyoffice.createEditor(eq("http"),
                                 eq("localhost"),
                                 eq(8080),
                                 eq("john"),
                                 isNull(),
                                 eq(DOC_ID),
                                 eq(OnlyofficeEditorService.EDIT_MODE))).thenReturn(config);

    portlet.view(request, response);

    verify(onlyoffice, never()).createViewer(anyString(), anyString(), anyInt(), any(), any(), anyString());
    onlyofficeContext.verify(() -> OnlyofficeContext.callModule(argThat(code -> code.contains("initEditor"))));
  }

  /**
   * An edit link to a document of the trash tells the user the document cannot
   * be found, and asks for no retry.
   */
  @Test
  void testUserIsToldADocumentOfTheTrashCannotBeFound() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    when(requestContext.getRequestParameter("mode")).thenReturn(OnlyofficeEditorService.EDIT_MODE);
    when(onlyoffice.createEditor(eq("http"),
                                 eq("localhost"),
                                 eq(8080),
                                 eq("john"),
                                 isNull(),
                                 eq(DOC_ID),
                                 eq(OnlyofficeEditorService.EDIT_MODE))).thenThrow(new DocumentNotFoundException("in the trash"));

    portlet.view(request, response);

    onlyofficeContext.verify(() -> OnlyofficeContext.showError(anyString(), eq("OnlyofficeEditor.error.DocumentNotFound")));
  }

  /**
   * A view link to a document the user may not read tells them the document
   * cannot be found.
   */
  @Test
  void testUserIsToldADocumentTheyMayNotReadCannotBeFound() throws Exception {
    when(request.getRemoteUser()).thenReturn("john");
    when(requestContext.getRequestParameter("mode")).thenReturn(OnlyofficeEditorService.VIEW_MODE);
    when(onlyoffice.createViewer(eq("http"), eq("localhost"), eq(8080), eq("john"), isNull(), eq(DOC_ID)))
                                                                                                   .thenThrow(new AccessDeniedException("denied"));

    portlet.view(request, response);

    onlyofficeContext.verify(() -> OnlyofficeContext.showError(anyString(), eq("OnlyofficeEditor.error.DocumentNotFound")));
  }

  private Config config() throws Exception {
    Config config = mock(Config.class, RETURNS_DEEP_STUBS);
    when(config.getEditorConfig().getLang()).thenReturn("en");
    lenient().when(config.toJSON()).thenReturn("{}");
    return config;
  }
}
