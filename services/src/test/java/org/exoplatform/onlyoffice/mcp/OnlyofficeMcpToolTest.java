/*
 * Copyright (C) 2003-2026 eXo Platform SAS.
 *
 * This is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as
 * published by the Free Software Foundation; either version 2.1 of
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
package org.exoplatform.onlyoffice.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

import javax.jcr.AccessDeniedException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;
import javax.jcr.Value;
import javax.jcr.ValueFactory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.documents.model.AbstractNode;
import org.exoplatform.documents.model.FileNode;
import org.exoplatform.documents.service.DocumentFileService;
import org.exoplatform.onlyoffice.DocumentServerTokens;
import org.exoplatform.onlyoffice.OnlyofficeEditorService;
import org.exoplatform.onlyoffice.OnlyofficeEditorServiceImpl;
import org.exoplatform.onlyoffice.mcp.OnlyofficeMcpTool.UserSession;
import org.exoplatform.onlyoffice.mcp.model.OfficeDocumentModel;
import org.exoplatform.onlyoffice.mcp.model.SpreadsheetCellsModel;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.config.RepositoryEntry;
import org.exoplatform.services.jcr.core.ManageableRepository;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.services.security.MembershipEntry;
import org.exoplatform.social.attachment.AttachmentService;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.upload.UploadService;

import com.sun.net.httpserver.HttpServer;

/**
 * Mockito unit tests for {@link OnlyofficeMcpTool}. The user JCR session, the
 * shared {@code runDocBuilderScript} primitive and the static upload helper are
 * stubbed through the tool's protected seams so every tool's orchestration, its
 * Document Builder script generation and its error mapping can be exercised
 * without a live Document Server or JCR.
 * <p>
 * <b>Golden-string tests.</b> The {@code goldenScript_*} tests below are
 * regression guards: they pin the <i>exact</i> Document Builder JavaScript the
 * generators emit for representative inputs (captured via an {@code
 * ArgumentCaptor} on the mocked {@code runDocBuilderScript}). They protect the
 * verified-correct emission — notably {@code Api.CreateTable(rowCount, colCount)}
 * (rows first) — from silent regressions. They do NOT prove the emitted API is
 * accepted by a Document Server: true API-correctness (arg order, method names,
 * signatures) was validated manually by running each generated script through a
 * live Document Server docbuilder endpoint and asserting a valid OOXML result
 * with the expected content. Re-run that DS integration check whenever a
 * generator's emitted API surface changes.
 */
public class OnlyofficeMcpToolTest {

  private static final String     USER = "john";

  /** An internal detail of a Document Server failure, which the caller must not get. */
  private static final String     DOCUMENT_SERVER_DETAIL = "internal-host-10.9.9.9";

  /** Internal details of a repository failure, which the caller must not get. */
  private static final String     REPOSITORY_DETAIL = "/Users/alice/Private/budget.xlsx in space secret-space, owner alice";

  private OnlyofficeEditorService editorService;

  private DocumentFileService     documentFileService;

  private IdentityManager         identityManager;

  private UserACL                 userAcl;

  private RepositoryService       repositoryService;

  private UploadService           uploadService;

  private AttachmentService       attachmentService;

  private FileService             fileService;

  private TrashService            trashService;

  private OnlyofficeMcpTool       tool;

  private Session                 session;

  @Before
  public void setUp() {
    editorService = mock(OnlyofficeEditorService.class);
    documentFileService = mock(DocumentFileService.class);
    identityManager = mock(IdentityManager.class);
    userAcl = mock(UserACL.class);
    repositoryService = mock(RepositoryService.class);
    uploadService = mock(UploadService.class);
    attachmentService = mock(AttachmentService.class);
    fileService = mock(FileService.class);
    trashService = mock(TrashService.class);

    tool = spy(new OnlyofficeMcpTool(editorService,
                                     documentFileService,
                                     identityManager,
                                     userAcl,
                                     repositoryService,
                                     uploadService,
                                     attachmentService,
                                     fileService,
                                     trashService,
                                     mock(ObjectProvider.class)));

    ConversationState.setCurrent(new ConversationState(new Identity(USER)));

    org.exoplatform.social.core.identity.model.Identity socialIdentity =
                                                                       mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(socialIdentity.getIdentityId()).thenReturn(1L);
    when(identityManager.getOrCreateUserIdentity(USER)).thenReturn(socialIdentity);

    session = mock(Session.class);
    SessionProvider provider = mock(SessionProvider.class);
    doReturn(new UserSession(provider, session)).when(tool).openUserSession();
    doReturn("upload-1").when(tool).materializeUpload(any(byte[].class), anyString());
  }

  @After
  public void tearDown() {
    ConversationState.setCurrent(null);
  }

  // ---------------------------------------------------------------------------
  // edit_spreadsheet
  // ---------------------------------------------------------------------------

  @Test
  public void editSpreadsheet_create_generatesCreateScript_andStoresFile() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "budget.xlsx", "new-xlsx-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1, 2, 3 });

    String ops = "[{\"type\":\"set_cells\",\"start\":\"A1\",\"values\":[[\"Region\",\"Sales\"],[\"North\",120]]},"
        + "{\"type\":\"set_formula\",\"cell\":\"B3\",\"formula\":\"=SUM(B2:B2)\"},"
        + "{\"type\":\"add_chart\",\"chart\":\"bar\",\"range\":\"Sheet1!$A$1:$B$2\",\"title\":\"Sales\"}]";
    OfficeDocumentModel result = tool.editSpreadsheet(null, "folder-1", "budget", ops);

    assertNotNull(result);
    assertEquals("new-xlsx-id", result.getId());
    assertEquals("budget.xlsx", result.getName());

    String script = captureScript("xlsx", "result.xlsx");
    assertTrue(script.contains("builder.CreateFile(\"xlsx\")"));
    assertTrue(script.contains("GetRangeByNumber(0, 0).SetValue(\"Region\")"));
    assertTrue(script.contains("SetValue(120)"));
    assertTrue(script.contains(".SetValue(\"=SUM(B2:B2)\")"));
    assertTrue(script.contains("AddChart(\"Sheet1!$A$1:$B$2\", true, \"bar\""));
    assertTrue(script.contains("builder.SaveFile(\"xlsx\", \"result.xlsx\")"));
  }

  @Test
  public void editSpreadsheet_modify_opensFile_andSavesNewVersion() throws Exception {
    Node node = stubExistingDocument("xlsx-1", "budget.xlsx",
                                     "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 9 });

    String ops = "[{\"type\":\"add_sheet\",\"name\":\"Q3\"}]";
    OfficeDocumentModel result = tool.editSpreadsheet("xlsx-1", null, null, ops);

    assertNotNull(result);
    assertEquals("xlsx-1", result.getId());
    verify(editorService).saveNewVersion(eq(node), any(byte[].class), eq(USER));

    String script = captureScript("xlsx", "result.xlsx");
    assertTrue(script.contains("builder.OpenFile(\"@@ASSET:input@@\", \"\")"));
    assertTrue(script.contains("Api.AddSheet(\"Q3\")"));
  }

  @Test
  public void editSpreadsheet_failedBuild_throwsIllegalState() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    when(editorService.runDocBuilderScript(anyString(), any(), anyString(), anyString(), eq(USER))).thenReturn(null);

    IllegalStateException e = assertThrows(IllegalStateException.class,
                                           () -> tool.editSpreadsheet(null,
                                                                      "folder-1",
                                                                      "budget",
                                                                      "[{\"type\":\"add_sheet\",\"name\":\"S\"}]"));
    assertTrue(e.getMessage().contains("Document Server"));
  }

  @Test
  public void editSpreadsheet_neitherIdNorFolder_throwsIllegalArgument() {
    assertThrows(IllegalArgumentException.class,
                 () -> tool.editSpreadsheet(null, null, null, "[{\"type\":\"add_sheet\",\"name\":\"S\"}]"));
  }

  @Test
  public void editSpreadsheet_badOperationsJson_throwsIllegalArgument() {
    assertThrows(IllegalArgumentException.class, () -> tool.editSpreadsheet(null, "folder-1", "b", "not json"));
  }

  // ---------------------------------------------------------------------------
  // edit_presentation
  // ---------------------------------------------------------------------------

  @Test
  public void editPresentation_create_generatesSlideScript() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "deck.pptx", "new-pptx-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("pptx"), eq("result.pptx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 7 });

    String ops = "[{\"type\":\"add_slide\",\"title\":\"Review\",\"bullets\":[\"One\",\"Two\"]}]";
    OfficeDocumentModel result = tool.editPresentation(null, "folder-1", "deck", ops, null, null);

    assertEquals("new-pptx-id", result.getId());
    String script = captureScript("pptx", "result.pptx");
    assertTrue(script.contains("builder.CreateFile(\"pptx\")"));
    // On CREATE the first add_slide populates the blank default slide that
    // builder.CreateFile("pptx") already produced, instead of appending a new one.
    assertTrue(script.contains("oPresentation.GetSlideByIndex(0)"));
    assertTrue(script.contains("__setSlideText(oSlide, \"Review\", [\"One\", \"Two\"])"));
  }

  @Test
  public void editSpreadsheet_modify_givesPathAndParentToCallerWhoMayBrowseFolder() throws Exception {
    Node node = stubExistingDocument("xlsx-2", "budget.xlsx",
                                     "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    stubParent(node, "folder-uuid");
    when(editorService.canAccessDocumentLocation(node, USER)).thenReturn(true);
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 9 });

    OfficeDocumentModel result = tool.editSpreadsheet("xlsx-2", null, null, "[{\"type\":\"add_sheet\",\"name\":\"Q3\"}]");

    assertEquals("/Users/john/budget.xlsx", result.getPath());
    assertEquals("folder-uuid", result.getParentFolderId());
  }

  @Test
  public void editSpreadsheet_modify_givesNoPathNorParentToCallerWhoMayNotBrowseFolder() throws Exception {
    Node node = stubExistingDocument("xlsx-3", "budget.xlsx",
                                     "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    stubParent(node, "folder-uuid");
    when(editorService.canAccessDocumentLocation(node, USER)).thenReturn(false);
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 9 });

    OfficeDocumentModel result = tool.editSpreadsheet("xlsx-3", null, null, "[{\"type\":\"add_sheet\",\"name\":\"Q3\"}]");

    assertEquals("xlsx-3", result.getId());
    assertEquals("", result.getPath());
    assertNull(result.getParentFolderId());
    verify(editorService).saveNewVersion(eq(node), any(byte[].class), eq(USER));
  }

  @Test
  public void editPresentation_modify_opensFile_andSavesNewVersion() throws Exception {
    Node node = stubExistingDocument("pptx-1", "deck.pptx",
                                     "application/vnd.openxmlformats-officedocument.presentationml.presentation");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("pptx"), eq("result.pptx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 3 });

    OfficeDocumentModel result = tool.editPresentation("pptx-1", null, null,
                                                       "[{\"type\":\"set_slide\",\"index\":0,\"title\":\"Hi\"}]", null, null);

    assertEquals("pptx-1", result.getId());
    verify(editorService).saveNewVersion(eq(node), any(byte[].class), eq(USER));
    String script = captureScript("pptx", "result.pptx");
    assertTrue(script.contains("builder.OpenFile(\"@@ASSET:input@@\", \"\")"));
    assertTrue(script.contains("GetSlideByIndex(0)"));
  }

  // ---------------------------------------------------------------------------
  // edit_document
  // ---------------------------------------------------------------------------

  @Test
  public void editDocument_create_generatesStructuredScript() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "report.docx", "new-docx-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 5 });

    String ops = "[{\"type\":\"add_heading\",\"level\":1,\"text\":\"Title\"},"
        + "{\"type\":\"add_paragraph\",\"text\":\"Body\"},"
        + "{\"type\":\"add_table\",\"rows\":[[\"A\",\"B\"],[\"1\",\"2\"]]},"
        + "{\"type\":\"replace_text\",\"search\":\"{{x}}\",\"replace\":\"y\"}]";
    OfficeDocumentModel result = tool.editDocument(null, "folder-1", "report", ops, null, null);

    assertEquals("new-docx-id", result.getId());
    String script = captureScript("docx", "result.docx");
    assertTrue(script.contains("builder.CreateFile(\"docx\")"));
    assertTrue(script.contains("oR.AddText(\"Title\"); oR.SetBold(true)"));
    assertTrue(script.contains("Api.CreateTable(2, 2)"));
    assertTrue(script.contains("SearchAndReplace({\"searchString\":\"{{x}}\", \"replaceString\":\"y\"})"));
  }

  @Test
  public void editDocument_modify_opensFile_andSavesNewVersion() throws Exception {
    Node node = stubExistingDocument("docx-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 2 });

    OfficeDocumentModel result = tool.editDocument("docx-1", null, null,
                                                   "[{\"type\":\"add_paragraph\",\"text\":\"More\"}]", null, null);

    assertEquals("docx-1", result.getId());
    verify(editorService).saveNewVersion(eq(node), any(byte[].class), eq(USER));
    String script = captureScript("docx", "result.docx");
    assertTrue(script.contains("builder.OpenFile(\"@@ASSET:input@@\", \"\")"));
  }

  @Test
  public void editDocument_setHtml_create_usesConversionPath() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubTempNodeCreation(parent);
    Node tmp = parent.addNode("x", "nt:file");
    when(editorService.convertNodeContent(eq(tmp), eq("docx"), eq("html"), eq(USER))).thenReturn(new byte[] { 1 });
    stubStorage("folder-1", "page.docx", "html-docx-id");

    OfficeDocumentModel result = tool.editDocument(null,
                                                   "folder-1",
                                                   "page",
                                                   "[{\"type\":\"set_html\",\"html\":\"<h1>Hi</h1>\"}]",
                                                   null,
                                                   null);

    assertEquals("html-docx-id", result.getId());
    verify(editorService).convertNodeContent(eq(tmp), eq("docx"), eq("html"), eq(USER));
  }

  @Test
  public void editDocument_create_withMacOsMetadataName_throwsIllegalArgument() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 5 });

    IllegalArgumentException ex =
                                assertThrows(IllegalArgumentException.class,
                                             () -> tool.editDocument(null,
                                                                     "folder-1",
                                                                     "._draft",
                                                                     "[{\"type\":\"add_paragraph\",\"text\":\"Body\"}]",
                                                                     null,
                                                                     null));

    assertTrue(ex.getMessage().contains("'._draft.docx' is a macOS metadata name"));
    assertTrue(ex.getMessage().contains("Ask the user for another name for the new document"));
    verify(documentFileService, never()).importFiles(any(), any(), any(), any(), any(), any(), anyLong());
  }

  @Test
  public void editDocument_setHtml_withDocumentId_throwsIllegalArgument() {
    assertThrows(IllegalArgumentException.class,
                 () -> tool.editDocument("doc-1", null, null, "[{\"type\":\"set_html\",\"html\":\"<p>x</p>\"}]", null, null));
  }

  @Test
  public void editDocument_setHtml_mixedWithStructured_throwsIllegalArgument() {
    String ops = "[{\"type\":\"set_html\",\"html\":\"<p>x</p>\"},{\"type\":\"add_paragraph\",\"text\":\"y\"}]";
    assertThrows(IllegalArgumentException.class, () -> tool.editDocument(null, "folder-1", "p", ops, null, null));
  }

  @Test
  public void editDocument_unsupportedOperation_throwsIllegalArgument() {
    assertThrows(IllegalArgumentException.class,
                 () -> tool.editDocument(null, "folder-1", "p", "[{\"type\":\"add_footnote\",\"text\":\"x\"}]", null, null));
  }

  // ---------------------------------------------------------------------------
  // generate_document
  // ---------------------------------------------------------------------------

  @Test
  public void generateDocument_fillsTemplate_andStoresNewFile() throws Exception {
    Node template = stubExistingDocument("tpl-1", "contract.docx",
                                         "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    Node templateParent = mock(Node.class);
    when(template.getParent()).thenReturn(templateParent);
    when(templateParent.isNodeType("mix:referenceable")).thenReturn(true);
    when(templateParent.getUUID()).thenReturn("tpl-folder");
    stubStorage("out-folder", "filled.docx", "gen-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 4 });

    OfficeDocumentModel result = tool.generateDocument("tpl-1",
                                                       "out-folder",
                                                       "filled",
                                                       "{\"{{client}}\":\"ACME\",\"{{amount}}\":\"42000\"}");

    assertEquals("gen-id", result.getId());
    String script = captureScript("docx", "result.docx");
    assertTrue(script.contains("builder.OpenFile(\"@@ASSET:input@@\", \"\")"));
    assertTrue(script.contains("SearchAndReplace({\"searchString\":\"{{client}}\", \"replaceString\":\"ACME\"})"));
  }

  @Test
  public void generateDocument_blankData_throwsIllegalArgument() {
    assertThrows(IllegalArgumentException.class, () -> tool.generateDocument("tpl-1", null, null, "{}"));
  }

  // ---------------------------------------------------------------------------
  // convert_document
  // ---------------------------------------------------------------------------

  @Test
  public void convertDocument_convertsAndStores() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    Node parent = mock(Node.class);
    when(node.getParent()).thenReturn(parent);
    when(parent.isNodeType("mix:referenceable")).thenReturn(true);
    when(parent.getUUID()).thenReturn("src-folder");
    stubStorage("src-folder", "report.odt", "odt-id");
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    OfficeDocumentModel result = tool.convertDocument("doc-1", "odt", null);

    assertEquals("odt-id", result.getId());
    assertEquals("report.odt", result.getName());
  }

  @Test
  public void convertDocument_ofADocumentInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(trashService.isInTrash(node)).thenReturn(true);

    ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, () -> tool.convertDocument("doc-1", "odt", null));

    assertTrue(e.getMessage(), e.getMessage().startsWith("No document found with id doc-1"));
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void convertDocument_ofADocumentInTheTrash_isConvertedForAnAdministrator() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(trashService.isInTrash(node)).thenReturn(true);
    when(userAcl.getUserIdentity(USER)).thenReturn(administrator());
    stubParent(node, "src-folder");
    stubStorage("src-folder", "report.odt", "odt-id");
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    OfficeDocumentModel result = notAnsweredAsMissing(() -> tool.convertDocument("doc-1", "odt", null));

    assertEquals("odt-id", result.getId());
  }

  @Test
  public void convertDocument_ofAVersionOfADocumentInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubVersionOf("version-1", "doc-1");
    when(trashService.isInTrash(node)).thenReturn(true);

    ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, () -> tool.convertDocument("version-1", "odt", null));

    assertTrue(e.getMessage(), e.getMessage().startsWith("No document found with id version-1"));
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void convertDocument_ofAVersionOfADocumentInTheTrash_isConvertedForAnAdministrator() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    Node version = stubVersionOf("version-1", "doc-1");
    when(trashService.isInTrash(node)).thenReturn(true);
    when(userAcl.getUserIdentity(USER)).thenReturn(administrator());
    stubParent(version, "src-folder");
    stubStorage("src-folder", "report.odt", "odt-id");
    when(editorService.convertNodeContent(version, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    OfficeDocumentModel result = notAnsweredAsMissing(() -> tool.convertDocument("version-1", "odt", null));

    assertEquals("odt-id", result.getId());
  }

  @Test
  public void convertDocument_ofAVersionWhoseDocumentCannotBeFound_isAnsweredAsAMissingOneToAUser() throws Exception {
    stubExistingDocument("doc-1", "report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubVersionOf("version-1", "doc-1");
    when(session.getNodeByUUID("doc-1")).thenThrow(new javax.jcr.ItemNotFoundException("gone"));

    ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, () -> tool.convertDocument("version-1", "odt", null));

    assertTrue(e.getMessage(), e.getMessage().startsWith("No document found with id version-1"));
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void exportDocumentAsPdf_ofADocumentInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(trashService.isInTrash(node)).thenReturn(true);

    ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, () -> tool.exportDocumentAsPdf("doc-1", "target-folder"));

    assertTrue(e.getMessage(), e.getMessage().startsWith("No document found with id doc-1"));
    verify(editorService, never()).convertNodeContentToPdf(any(), anyString());
  }

  @Test
  public void exportDocumentAsPdf_ofADocumentInTheTrash_isExportedForAnAdministrator() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(trashService.isInTrash(node)).thenReturn(true);
    when(userAcl.getUserIdentity(USER)).thenReturn(administrator());
    when(editorService.convertNodeContentToPdf(node, USER)).thenReturn(new byte[] { 9 });
    stubStorage("target-folder", "Quarter.pdf", "pdf-doc-id");

    OfficeDocumentModel result = notAnsweredAsMissing(() -> tool.exportDocumentAsPdf("doc-1", "target-folder"));

    assertEquals("pdf-doc-id", result.getId());
  }

  @Test
  public void getSpreadsheetCells_ofASpreadsheetInTheTrash_isAnsweredAsAMissingOneToAUserBeforeReadingIt() throws Exception {
    Node node = stubExistingDocument("xlsx-1", "budget.xlsx",
                                     "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    when(trashService.isInTrash(node)).thenReturn(true);

    ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertTrue(e.getMessage(), e.getMessage().startsWith("No document found with id xlsx-1"));
    verify(node, never()).getNode("jcr:content");
  }

  @Test
  public void editDocument_modify_ofADocumentInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    documentInTheTrash("docx-1");

    assertAnsweredAsMissing("docx-1", () -> tool.editDocument("docx-1", null, null, "[{\"type\":\"add_paragraph\",\"text\":\"Hi\"}]",
                                                              null, null));
    verify(editorService, never()).runDocBuilderScript(anyString(), any(), anyString(), anyString(), anyString());
    verify(editorService, never()).saveNewVersion(any(Node.class), any(byte[].class), anyString());
  }

  @Test
  public void generateDocument_ofATemplateInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    documentInTheTrash("tpl-1");

    assertAnsweredAsMissing("tpl-1", () -> tool.generateDocument("tpl-1", "out-folder", "filled", "{\"{{client}}\":\"ACME\"}"));
    verify(editorService, never()).runDocBuilderScript(anyString(), any(), anyString(), anyString(), anyString());
  }

  @Test
  public void getDocumentEditorLink_ofADocumentInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    documentInTheTrash("doc-1");

    assertAnsweredAsMissing("doc-1", () -> tool.getDocumentEditorLink("doc-1"));
  }

  @Test
  public void editDocument_setHtml_intoAFolderInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    Node folder = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(folder);
    when(trashService.isInTrash(folder)).thenReturn(true);

    assertAnsweredAsMissing("folder-1", () -> tool.editDocument(null, "folder-1", "page",
                                                                "[{\"type\":\"set_html\",\"html\":\"<h1>Hi</h1>\"}]", null, null));
    verify(folder, never()).addNode(anyString(), anyString());
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void editDocument_addImage_ofADocumentInTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    documentInTheTrash("img-1");

    assertAnsweredAsMissing("img-1", () -> tool.editDocument(null, "folder-1", "report",
                                                             "[{\"type\":\"add_image\",\"document_id\":\"img-1\"}]", null, null));
    verify(editorService, never()).runDocBuilderScript(anyString(), any(), anyString(), anyString(), anyString());
  }

  @Test
  public void convertDocument_ofADocumentThatCannotBeTestedForTheTrash_isAnsweredAsAMissingOneToAUser() throws Exception {
    stubExistingDocument("doc-1", "report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(trashService.isInTrash(any(Node.class))).thenThrow(new javax.jcr.RepositoryException("engine detail"));

    ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, () -> tool.convertDocument("doc-1", "odt", null));

    assertEquals("No document found with id doc-1. Verify the id (it must be a JCR uuid).", e.getMessage());
    assertFalse(e.getMessage(), e.getMessage().contains("engine detail"));
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
  }

  @Test
  public void convertDocument_nullConversion_throwsIllegalState() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    Node parent = mock(Node.class);
    when(node.getParent()).thenReturn(parent);
    when(parent.isNodeType("mix:referenceable")).thenReturn(true);
    when(parent.getUUID()).thenReturn("src-folder");
    when(editorService.convertNodeContent(eq(node), eq("odt"), anyString(), eq(USER))).thenReturn(null);

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.convertDocument("doc-1", "odt", null));
    assertTrue(e.getMessage().contains("Document Server"));
  }

  @Test
  public void convertDocument_intoTheSourceFolder_givesNoPathNorParentToCallerWhoMayNotBrowseIt() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubParent(node, "src-folder");
    stubStorage("src-folder", "report.odt", "odt-id");
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    when(editorService.canAccessDocumentLocation(node, USER)).thenReturn(false);
    OfficeDocumentModel hidden = tool.convertDocument("doc-1", "odt", null);
    assertEquals("odt-id", hidden.getId());
    assertEquals("", hidden.getPath());
    assertNull(hidden.getParentFolderId());

    stubStorage("src-folder", "report.odt", "odt-id");
    when(editorService.canAccessDocumentLocation(node, USER)).thenReturn(true);
    OfficeDocumentModel shown = tool.convertDocument("doc-1", "odt", null);
    assertEquals("/Users/john/report.odt", shown.getPath());
    assertEquals("src-folder", shown.getParentFolderId());
  }

  @Test
  public void generateDocument_intoTheTemplateFolder_givesNoPathNorParentToCallerWhoMayNotBrowseIt() throws Exception {
    Node template = stubExistingDocument("tpl-1", "contract.docx",
                                         "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubParent(template, "tpl-folder");
    stubStorage("tpl-folder", "contract.docx", "gen-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 4 });
    when(editorService.canAccessDocumentLocation(template, USER)).thenReturn(false);

    OfficeDocumentModel result = tool.generateDocument("tpl-1", null, null, "{\"{{client}}\":\"ACME\"}");

    assertEquals("gen-id", result.getId());
    assertEquals("", result.getPath());
    assertNull(result.getParentFolderId());
  }

  @Test
  public void convertDocument_intoTheSourceFolder_namesNeitherTheFolderNorItsOwnerWhenTheStoreRefuses() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubParent(node, "src-folder");
    AbstractNode sourceFolder = mock(AbstractNode.class);
    when(documentFileService.getDocumentById("src-folder", USER)).thenReturn(sourceFolder);
    when(documentFileService.getRootFolderOwnerId("src-folder")).thenReturn(5L);
    when(documentFileService.getFolderChildNodes(any(), anyInt(), anyInt(), anyLong())).thenReturn(Collections.emptyList());
    doThrow(new IllegalAccessException("User john attempts to access private documents of user alice in src-folder"))
                                                                                           .when(documentFileService)
                                                                                           .importFiles(any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        anyLong());
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });
    when(editorService.canAccessDocumentLocation(node, USER)).thenReturn(false);

    IllegalAccessException e = assertThrows(IllegalAccessException.class, () -> tool.convertDocument("doc-1", "odt", null));

    assertFalse(e.getMessage().contains("alice"));
    assertFalse(e.getMessage().contains("src-folder"));
    assertTrue(e.getMessage().contains("folder_id"));
  }

  @Test
  public void convertDocument_intoTheSourceFolder_storedLater_namesTheDocumentButNotTheFolder() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubParent(node, "src-folder");
    AbstractNode sourceFolder = mock(AbstractNode.class);
    when(documentFileService.getDocumentById("src-folder", USER)).thenReturn(sourceFolder);
    when(documentFileService.getRootFolderOwnerId("src-folder")).thenReturn(5L);
    when(documentFileService.getFolderChildNodes(any(), anyInt(), anyInt(), anyLong())).thenReturn(Collections.emptyList());
    doNothing().when(tool).waitBeforeNextPoll();
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });
    when(editorService.canAccessDocumentLocation(node, USER)).thenReturn(false);

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.convertDocument("doc-1", "odt", null));

    assertTrue(e.getMessage().contains("report.odt"));
    assertFalse(e.getMessage().contains("src-folder"));
  }

  @Test
  public void exportDocumentAsPdf_intoAGivenFolder_givesItsLocationWithoutCheckingTheSourceFolder() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.convertNodeContentToPdf(node, USER)).thenReturn(new byte[] { 9 });
    stubStorage("target-folder", "Quarter.pdf", "pdf-doc-id");

    OfficeDocumentModel result = tool.exportDocumentAsPdf("doc-1", "target-folder");

    assertEquals("target-folder", result.getParentFolderId());
    verify(editorService, never()).canAccessDocumentLocation(any(), anyString());
  }

  // ---------------------------------------------------------------------------
  // export_document_as_pdf
  // ---------------------------------------------------------------------------

  @Test
  public void exportDocumentAsPdf_intoTheSourceFolder_pointsToItsOwnFolderParameterWhenTheStoreRefuses() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubParent(node, "src-folder");
    AbstractNode sourceFolder = mock(AbstractNode.class);
    when(documentFileService.getDocumentById("src-folder", USER)).thenReturn(sourceFolder);
    when(documentFileService.getRootFolderOwnerId("src-folder")).thenReturn(5L);
    when(documentFileService.getFolderChildNodes(any(), anyInt(), anyInt(), anyLong())).thenReturn(Collections.emptyList());
    doThrow(new IllegalAccessException("User john attempts to access private documents of user alice in src-folder"))
                                                                                           .when(documentFileService)
                                                                                           .importFiles(any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        any(),
                                                                                                        anyLong());
    when(editorService.convertNodeContentToPdf(node, USER)).thenReturn(new byte[] { 9 });
    when(editorService.canAccessDocumentLocation(node, USER)).thenReturn(false);

    IllegalAccessException e = assertThrows(IllegalAccessException.class, () -> tool.exportDocumentAsPdf("doc-1", null));

    assertFalse(e.getMessage().contains("src-folder"));
    assertTrue(e.getMessage().contains("'parent_folder_id'"));
  }

  @Test
  public void exportDocumentAsPdf_happyPath_storesPdf() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.convertNodeContentToPdf(node, USER)).thenReturn(new byte[] { 9 });
    stubStorage("target-folder", "Quarter.pdf", "pdf-doc-id");

    OfficeDocumentModel result = tool.exportDocumentAsPdf("doc-1", "target-folder");

    assertNotNull(result);
    assertEquals("pdf-doc-id", result.getId());
    assertEquals("Quarter.pdf", result.getName());
  }

  @Test
  public void exportDocumentAsPdf_sourceWithMacOsMetadataName_throwsIllegalArgument() throws Exception {
    Node node = stubExistingDocument("doc-1", "._notes.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.convertNodeContentToPdf(node, USER)).thenReturn(new byte[] { 9 });

    IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                                               () -> tool.exportDocumentAsPdf("doc-1", "target-folder"));

    assertTrue(ex.getMessage().contains("'._notes.pdf' is a macOS metadata name"));
    assertTrue(ex.getMessage().contains("when the name comes from a source document, to rename that document first"));
    verify(documentFileService, never()).importFiles(any(), any(), any(), any(), any(), any(), anyLong());
  }

  @Test
  public void exportDocumentAsPdf_blankId_throwsIllegalArgument() {
    assertThrows(IllegalArgumentException.class, () -> tool.exportDocumentAsPdf("  ", null));
  }

  // ---------------------------------------------------------------------------
  // Golden-string regression guards (exact emitted Document Builder script).
  // These pin the DS-verified emission; they run with NO Document Server.
  // ---------------------------------------------------------------------------

  /**
   * add_table with 3 data rows + a header (4 total) x 3 columns must emit
   * {@code Api.CreateTable(rowCount, colCount)} = {@code (4, 3)} (rows first) and
   * address the last cell as {@code GetRow(3).GetCell(2)}. This is the exact bug
   * the DS check caught: emitting {@code (colCount, rowCount)} built a 3-row table
   * and {@code GetRow(3)} threw "Row index out of bounds".
   */
  @Test
  public void goldenScript_addTable_rowsFirst_and_lastCellAddressing() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "report.docx", "docx-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1 });

    String ops = "[{\"type\":\"add_table\",\"rows\":["
        + "[\"H1\",\"H2\",\"H3\"],[\"a\",\"b\",\"c\"],[\"d\",\"e\",\"f\"],[\"g\",\"h\",\"i\"]]}]";
    tool.editDocument(null, "folder-1", "report", ops, null, null);

    String script = captureScript("docx", "result.docx");
    assertTrue("rows-first CreateTable(4, 3)", script.contains("Api.CreateTable(4, 3)"));
    assertTrue("last cell GetRow(3).GetCell(2)", script.contains("oTable.GetRow(3).GetCell(2)"));
    assertTrue("header cell text", script.contains("oTable.GetRow(0).GetCell(0).GetContent().GetElement(0).AddText(\"H1\")"));
    assertTrue("last cell text", script.contains("oTable.GetRow(3).GetCell(2).GetContent().GetElement(0).AddText(\"i\")"));
    assertTrue("table width", script.contains("oTable.SetWidth(\"percent\", 100)"));
    assertTrue("table pushed", script.contains("oDocument.Push(oTable)"));
  }

  /**
   * set_cells over a 2x2 range starting at A1 must emit 0-based
   * {@code GetRangeByNumber(row, col)} calls (row first), one per cell, with
   * numeric values unquoted.
   */
  @Test
  public void goldenScript_setCells_rangeByNumberRowColOrder() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "grid.xlsx", "xlsx-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1 });

    String ops = "[{\"type\":\"set_cells\",\"start\":\"A1\",\"values\":[[\"Region\",\"Sales\"],[\"North\",120]]}]";
    tool.editSpreadsheet(null, "folder-1", "grid", ops);

    String script = captureScript("xlsx", "result.xlsx");
    assertTrue(script.contains("oWorksheet.GetRangeByNumber(0, 0).SetValue(\"Region\")"));
    assertTrue(script.contains("oWorksheet.GetRangeByNumber(0, 1).SetValue(\"Sales\")"));
    assertTrue(script.contains("oWorksheet.GetRangeByNumber(1, 0).SetValue(\"North\")"));
    assertTrue(script.contains("oWorksheet.GetRangeByNumber(1, 1).SetValue(120)"));
  }

  /**
   * add_chart must emit the DS-verified 10-argument {@code AddChart} signature:
   * {@code (range, true, type, styleIndex=2, extX, extY, fromCol, colOff, fromRow,
   * rowOff)} where extX/extY are EMU (100*36000 / 70*36000).
   */
  @Test
  public void goldenScript_addChart_tenArgSignature() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "chart.xlsx", "xlsx-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1 });

    String ops = "[{\"type\":\"add_chart\",\"chart\":\"bar\",\"range\":\"Sheet1!$A$1:$B$2\",\"title\":\"Sales\"}]";
    tool.editSpreadsheet(null, "folder-1", "chart", ops);

    String script = captureScript("xlsx", "result.xlsx");
    assertTrue(script.contains("var oChart = oWorksheet.AddChart(\"Sheet1!$A$1:$B$2\", true, \"bar\", 2, 3600000, 2520000, 3, 0, 8, 0)"));
    assertTrue(script.contains("oChart.SetTitle(\"Sales\", 14)"));
  }

  /**
   * add_slide must create+append a slide and drive the {@code __setSlideText}
   * helper with the title and the bullets array literal.
   */
  @Test
  public void goldenScript_addSlide_createAndSetText() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "deck.pptx", "pptx-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("pptx"), eq("result.pptx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1 });

    String ops = "[{\"type\":\"add_slide\",\"title\":\"Review\",\"bullets\":[\"One\",\"Two\"]}]";
    tool.editPresentation(null, "folder-1", "deck", ops, null, null);

    String script = captureScript("pptx", "result.pptx");
    // CREATE reuses the default slide, so no Api.CreateSlide()/AddSlide() pair here.
    assertTrue(script.contains("var oSlide = oPresentation.GetSlideByIndex(0);"));
    assertTrue(script.contains("__setSlideText(oSlide, \"Review\", [\"One\", \"Two\"]);"));
  }

  /**
   * The MODIFY path must open the source asset with
   * {@code builder.OpenFile("@@ASSET:input@@", "")} (not CreateFile) before
   * applying operations.
   */
  @Test
  public void goldenScript_modifyPath_opensAssetInsteadOfCreate() throws Exception {
    Node node = stubExistingDocument("docx-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1 });

    tool.editDocument("docx-1", null, null, "[{\"type\":\"add_paragraph\",\"text\":\"More\"}]", null, null);

    verify(editorService).saveNewVersion(eq(node), any(byte[].class), eq(USER));
    String script = captureScript("docx", "result.docx");
    assertTrue(script.contains("builder.OpenFile(\"@@ASSET:input@@\", \"\");"));
    assertTrue("modify path must not CreateFile", !script.contains("builder.CreateFile"));
  }

  // ---------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------

  private String captureScript(String format, String outputName) {
    ArgumentCaptor<String> scriptCaptor = ArgumentCaptor.forClass(String.class);
    verify(editorService).runDocBuilderScript(scriptCaptor.capture(), any(), eq(format), eq(outputName), eq(USER));
    return scriptCaptor.getValue();
  }

  /**
   * Stubs an existing document node resolvable by uuid, exposing a readable
   * jcr:content/jcr:data stream (for the MODIFY OpenFile path) and a title.
   */
  /** The result of a call a platform administrator is entitled to: being answered as for a missing document is a failed assertion. */
  private static <T> T notAnsweredAsMissing(Callable<T> call) throws Exception {
    try {
      return call.call();
    } catch (ObjectNotFoundException e) {
      throw new AssertionError("answered as for a missing document: " + e.getMessage(), e);
    }
  }

  /** A document in the trash, found by its id. */
  private Node documentInTheTrash(String id) throws Exception {
    Node node = stubExistingDocument(id, "report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(trashService.isInTrash(node)).thenReturn(true);
    return node;
  }

  /** The call is answered as for a document that does not exist, with no failure of the engine in the answer. */
  private static void assertAnsweredAsMissing(String id, ThrowingRunnable call) {
    ObjectNotFoundException e = assertThrows(ObjectNotFoundException.class, call);
    assertEquals("No document found with id " + id + ". Verify the id (it must be a JCR uuid).", e.getMessage());
  }

  private static Identity administrator() {
    return new Identity(USER, java.util.List.of(new MembershipEntry("/platform/administrators", "member")));
  }

  private Node stubExistingDocument(String id, String title, String mimeType) throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID(id)).thenReturn(node);
    when(node.hasProperty("exo:title")).thenReturn(true);
    Property titleProp = mock(Property.class);
    when(titleProp.getString()).thenReturn(title);
    when(node.getProperty("exo:title")).thenReturn(titleProp);
    when(node.getPath()).thenReturn("/Users/john/" + title);

    Node content = mock(Node.class);
    when(node.getNode("jcr:content")).thenReturn(content);
    Property dataProp = mock(Property.class);
    when(content.getProperty("jcr:data")).thenReturn(dataProp);
    when(dataProp.getStream()).thenReturn(new ByteArrayInputStream(new byte[] { 1, 2, 3, 4 }));
    Property mimeProp = mock(Property.class);
    when(content.getProperty("jcr:mimeType")).thenReturn(mimeProp);
    when(mimeProp.getString()).thenReturn(mimeType);
    return node;
  }

  /** A version, found by its id, of the document the given id names. */
  private Node stubVersionOf(String versionId, String documentId) throws Exception {
    Node version = stubExistingDocument(versionId, "report.docx",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    Property frozenUuid = mock(Property.class);
    when(frozenUuid.getString()).thenReturn(documentId);
    when(version.isNodeType("nt:frozenNode")).thenReturn(true);
    when(version.getProperty("jcr:frozenUuid")).thenReturn(frozenUuid);
    when(version.getSession()).thenReturn(session);
    return version;
  }

  private void stubParent(Node node, String parentUuid) throws Exception {
    Node parent = mock(Node.class);
    when(parent.isNodeType("mix:referenceable")).thenReturn(true);
    when(parent.getUUID()).thenReturn(parentUuid);
    when(node.getParent()).thenReturn(parent);
  }

  private void stubTempNodeCreation(Node parent) throws Exception {
    Node tmp = mock(Node.class);
    Node resource = mock(Node.class);
    ValueFactory valueFactory = mock(ValueFactory.class);
    Value value = mock(Value.class);
    when(parent.addNode(anyString(), eq("nt:file"))).thenReturn(tmp);
    when(tmp.isNodeType("mix:referenceable")).thenReturn(false);
    when(tmp.addNode("jcr:content", "nt:resource")).thenReturn(resource);
    when(tmp.getSession()).thenReturn(session);
    when(session.getValueFactory()).thenReturn(valueFactory);
    when(valueFactory.createValue(any(InputStream.class))).thenReturn(value);
  }

  /**
   * Stubs the Documents import path so it resolves the created file: the folder
   * is readable, and the child listing returns nothing before the import then the
   * new file afterwards (the poll).
   */
  private void stubStorage(String folderId, String expectedName, String newDocId) throws Exception {
    when(documentFileService.getDocumentById(folderId, USER)).thenReturn(mock(AbstractNode.class));
    when(documentFileService.getRootFolderOwnerId(folderId)).thenReturn(5L);

    FileNode created = mock(FileNode.class);
    when(created.getId()).thenReturn(newDocId);
    when(created.getName()).thenReturn(expectedName);
    when(created.getPath()).thenReturn("/Users/john/" + expectedName);
    when(created.getMimeType()).thenReturn("application/octet-stream");
    when(created.getParentFolderId()).thenReturn(folderId);
    List<AbstractNode> afterImport = new ArrayList<>();
    afterImport.add(created);

    when(documentFileService.getFolderChildNodes(any(), anyInt(), anyInt(), anyLong())).thenReturn(Collections.emptyList())
                                                                                       .thenReturn(afterImport);
  }

  // ---------------------------------------------------------------------------
  // The errors the tools return to the caller are fixed texts
  // ---------------------------------------------------------------------------

  /**
   * Asserts the caller gets the given text, and nothing of the repository's.
   *
   * @param expected the exact text the caller gets
   * @param error the error the tool returned
   */
  private static void assertFixedText(String expected, Exception error) {
    assertEquals(expected, error.getMessage());
    assertFalse(error.getMessage().contains("/Users"));
    assertFalse(error.getMessage().contains("alice"));
    assertFalse(error.getMessage().contains("secret-space"));
  }

  /**
   * Saving a new version, refused by the repository, gives the refusal text.
   * Mutants: the repository's message returned, the refusal not told apart
   * from a failure.
   */
  @Test
  public void editDocument_modify_saveRefused_givesTheFixedRefusal() throws Exception {
    Node node = stubExistingDocument("docx-9", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1 });
    doThrow(new AccessDeniedException(REPOSITORY_DETAIL)).when(editorService).saveNewVersion(eq(node), any(byte[].class), eq(USER));

    IllegalAccessException e = assertThrows(IllegalAccessException.class,
                                            () -> tool.editDocument("docx-9",
                                                                    null,
                                                                    null,
                                                                    "[{\"type\":\"add_paragraph\",\"text\":\"More\"}]",
                                                                    null,
                                                                    null));

    assertFixedText("You are not allowed to access the document docx-9.", e);
  }

  /**
   * Saving a new version, failing on the repository for another reason,
   * gives the failure text.
   * Mutants: the repository's message returned.
   */
  @Test
  public void editDocument_modify_saveFails_givesTheFixedFailure() throws Exception {
    Node node = stubExistingDocument("docx-9", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER)))
                                                                                                        .thenReturn(new byte[] { 1 });
    doThrow(new RepositoryException(REPOSITORY_DETAIL)).when(editorService).saveNewVersion(eq(node), any(byte[].class), eq(USER));

    IllegalStateException e = assertThrows(IllegalStateException.class,
                                           () -> tool.editDocument("docx-9",
                                                                   null,
                                                                   null,
                                                                   "[{\"type\":\"add_paragraph\",\"text\":\"More\"}]",
                                                                   null,
                                                                   null));

    assertFixedText("The document docx-9 could not be read.", e);
  }

  /**
   * Exporting to PDF, refused by the repository, gives the refusal text.
   * Mutants: the repository's message returned, the refusal read as a failure.
   */
  @Test
  public void exportDocumentAsPdf_refusedByTheRepository_givesTheFixedRefusal() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.convertNodeContentToPdf(node, USER)).thenThrow(new AccessDeniedException(REPOSITORY_DETAIL));

    IllegalAccessException e = assertThrows(IllegalAccessException.class, () -> tool.exportDocumentAsPdf("doc-1", null));

    assertFixedText("You are not allowed to access the document doc-1.", e);
  }

  /**
   * Exporting to PDF, failing on the repository for another reason, gives
   * the failure text.
   * Mutants: the repository's message returned.
   */
  @Test
  public void exportDocumentAsPdf_failsOnTheRepository_givesTheFixedFailure() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.convertNodeContentToPdf(node, USER)).thenThrow(new RepositoryException(REPOSITORY_DETAIL));

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.exportDocumentAsPdf("doc-1", null));

    assertFixedText("The document doc-1 could not be read.", e);
  }

  /**
   * Reading a document, refused by the repository, gives the refusal text.
   * Mutants: the repository's message returned, the refusal read as a failure.
   */
  @Test
  public void getSpreadsheetCells_readRefused_givesTheFixedRefusal() throws Exception {
    Node node = stubSpreadsheet("xlsx-1", SpreadsheetCellReaderTest.buyerGrid());
    when(node.getNode("jcr:content").getProperty("jcr:data").getStream()).thenThrow(new AccessDeniedException(REPOSITORY_DETAIL));

    IllegalAccessException e = assertThrows(IllegalAccessException.class, () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertFixedText("You are not allowed to access the document xlsx-1.", e);
  }

  /**
   * Reading a document, failing on the repository for another reason,
   * gives the failure text.
   * Mutants: the repository's message returned.
   */
  @Test
  public void getSpreadsheetCells_readFailsOnTheRepository_givesTheFixedFailure() throws Exception {
    Node node = stubSpreadsheet("xlsx-1", SpreadsheetCellReaderTest.buyerGrid());
    when(node.getNode("jcr:content").getProperty("jcr:data").getStream()).thenThrow(new RepositoryException(REPOSITORY_DETAIL));

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertFixedText("The document xlsx-1 could not be read.", e);
  }

  /**
   * Reading a document, failing while the stream is read, gives the failure
   * text.
   * Mutants: the message of the stream's failure returned.
   */
  @Test
  public void getSpreadsheetCells_streamFails_givesTheFixedFailure() throws Exception {
    Node node = stubSpreadsheet("xlsx-1", SpreadsheetCellReaderTest.buyerGrid());
    InputStream broken = new InputStream() {
      @Override
      public int read() throws IOException {
        throw new IOException(REPOSITORY_DETAIL);
      }
    };
    when(node.getNode("jcr:content").getProperty("jcr:data").getStream()).thenReturn(broken);

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertFixedText("The document xlsx-1 could not be read.", e);
  }

  /**
   * Finding a document, refused by the repository, gives the refusal text.
   * Mutants: the repository's message returned, the refusal read as a failure.
   */
  @Test
  public void getSpreadsheetCells_findRefused_givesTheFixedRefusal() throws Exception {
    when(session.getNodeByUUID("xlsx-1")).thenThrow(new AccessDeniedException(REPOSITORY_DETAIL));

    IllegalAccessException e = assertThrows(IllegalAccessException.class, () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertFixedText("You are not allowed to access the document xlsx-1.", e);
  }

  /**
   * Finding a document, failing on the repository for another reason, gives
   * the failure text.
   * Mutants: the repository's message returned.
   */
  @Test
  public void getSpreadsheetCells_findFailsOnTheRepository_givesTheFixedFailure() throws Exception {
    when(session.getNodeByUUID("xlsx-1")).thenThrow(new RepositoryException(REPOSITORY_DETAIL));

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertFixedText("The document xlsx-1 could not be read.", e);
  }

  /**
   * An editor link refused by the repository gives the refusal text.
   * Mutants: the repository's message returned, the refusal read as a failure.
   */
  @Test
  public void getDocumentEditorLink_refusedByTheRepository_givesTheFixedRefusal() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.getEditorLink(eq(node), any(), any(), anyInt())).thenThrow(new AccessDeniedException(REPOSITORY_DETAIL));

    String baseUrl = System.getProperty("exo.base.url");
    System.setProperty("exo.base.url", "http://localhost:8080");
    try {
      IllegalAccessException e = assertThrows(IllegalAccessException.class, () -> tool.getDocumentEditorLink("doc-1"));

      assertFixedText("You are not allowed to access the document doc-1.", e);
    } finally {
      restoreBaseUrl(baseUrl);
    }
  }

  /**
   * An editor link failing on the repository for another reason gives the
   * failure text.
   * Mutants: the repository's message returned.
   */
  @Test
  public void getDocumentEditorLink_failsOnTheRepository_givesTheFixedFailure() throws Exception {
    Node node = stubExistingDocument("doc-1", "Quarter.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(editorService.getEditorLink(eq(node), any(), any(), anyInt())).thenThrow(new RepositoryException(REPOSITORY_DETAIL));

    String baseUrl = System.getProperty("exo.base.url");
    System.setProperty("exo.base.url", "http://localhost:8080");
    try {
      IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.getDocumentEditorLink("doc-1"));

      assertFixedText("The document doc-1 could not be read.", e);
    } finally {
      restoreBaseUrl(baseUrl);
    }
  }

  private static void restoreBaseUrl(String baseUrl) {
    if (baseUrl == null) {
      System.clearProperty("exo.base.url");
    } else {
      System.setProperty("exo.base.url", baseUrl);
    }
  }

  /**
   * Staging the HTML of a new document in a folder the repository refuses
   * gives the refusal text of that folder.
   * Mutants: the repository's message returned, the refusal read as a failure.
   */
  @Test
  public void editDocument_setHtml_stagingRefused_givesTheFixedRefusal() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    when(parent.addNode(anyString(), eq("nt:file"))).thenThrow(new AccessDeniedException(REPOSITORY_DETAIL));

    IllegalAccessException e = assertThrows(IllegalAccessException.class,
                                            () -> tool.editDocument(null,
                                                                    "folder-1",
                                                                    "page",
                                                                    "[{\"type\":\"set_html\",\"html\":\"<h1>Hi</h1>\"}]",
                                                                    null,
                                                                    null));

    assertFixedText("You are not allowed to access the document folder-1.", e);
  }

  /**
   * Staging the HTML of a new document, failing on the repository for another
   * reason, gives the failure text.
   * Mutants: the repository's message returned.
   */
  @Test
  public void editDocument_setHtml_stagingFails_givesTheFixedFailure() throws Exception {
    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    when(parent.addNode(anyString(), eq("nt:file"))).thenThrow(new RepositoryException(REPOSITORY_DETAIL));

    IllegalStateException e = assertThrows(IllegalStateException.class,
                                           () -> tool.editDocument(null,
                                                                   "folder-1",
                                                                   "page",
                                                                   "[{\"type\":\"set_html\",\"html\":\"<h1>Hi</h1>\"}]",
                                                                   null,
                                                                   null));

    assertFixedText("Could not stage the HTML content for conversion.", e);
  }

  /**
   * A session the repository can't open for the user gives a fixed text, with
   * nothing of the repository's.
   * Mutants: the repository's message returned.
   */
  @Test
  public void openUserSession_repositoryFails_givesTheFixedFailure() throws Exception {
    doCallRealMethod().when(tool).openUserSession();
    when(userAcl.getUserIdentity(USER)).thenReturn(new Identity(USER));
    ManageableRepository repository = mock(ManageableRepository.class);
    RepositoryEntry configuration = mock(RepositoryEntry.class);
    when(repositoryService.getCurrentRepository()).thenReturn(repository);
    when(repository.getConfiguration()).thenReturn(configuration);
    when(configuration.getDefaultWorkspaceName()).thenReturn("collaboration");
    doThrow(new RepositoryException(REPOSITORY_DETAIL)).when(repository).login("collaboration");

    IllegalStateException e = assertThrows(IllegalStateException.class, () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertFixedText("Could not open a session for the current user, so no document can be accessed.", e);
  }

  /**
   * A store the Documents service fails, in a folder the caller named, gives
   * a fixed text naming the document and nothing of the failure.
   * Mutants: the failure's message returned.
   */
  @Test
  public void convertDocument_intoAGivenFolder_storeFails_givesTheFixedFailure() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubStorage("target-folder", "report.odt", "odt-id");
    doThrow(new IllegalStateException(REPOSITORY_DETAIL)).when(documentFileService)
                                                         .importFiles(any(), any(), any(), any(), any(), any(), anyLong());
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    IllegalStateException e = assertThrows(IllegalStateException.class,
                                           () -> tool.convertDocument("doc-1", "odt", "target-folder"));

    assertFixedText("Could not store the document 'report.odt'.", e);
  }

  /**
   * A store the Documents service refuses, in a folder the caller named,
   * gives the refusal text of that folder, and none of the Documents
   * service's own text.
   * Mutants: the refusal passed on as the Documents service words it.
   */
  @Test
  public void convertDocument_intoAGivenFolder_storeRefused_givesTheFixedRefusal() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubStorage("target-folder", "report.odt", "odt-id");
    doThrow(new IllegalAccessException("User john attempts to access private documents of user alice")).when(documentFileService)
                                                                                                        .importFiles(any(),
                                                                                                                     any(),
                                                                                                                     any(),
                                                                                                                     any(),
                                                                                                                     any(),
                                                                                                                     any(),
                                                                                                                     anyLong());
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    IllegalAccessException e = assertThrows(IllegalAccessException.class,
                                            () -> tool.convertDocument("doc-1", "odt", "target-folder"));

    assertFixedText("You are not allowed to access the document target-folder.", e);
  }

  /**
   * The listing of a folder the Documents service refuses, before the store,
   * gives the same refusal text, with none of the Documents service's own
   * text.
   * Mutants: the refusal of the listing passed on as the Documents service
   * words it.
   */
  @Test
  public void convertDocument_intoAGivenFolder_listingRefused_givesTheFixedRefusal() throws Exception {
    Node node = stubExistingDocument("doc-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    stubStorage("target-folder", "report.odt", "odt-id");
    when(documentFileService.getFolderChildNodes(any(), anyInt(), anyInt(), anyLong()))
                                                                                       .thenThrow(new IllegalAccessException("User john attempts to access documents of space secret-space while it's not a member"));
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    IllegalAccessException e = assertThrows(IllegalAccessException.class,
                                            () -> tool.convertDocument("doc-1", "odt", "target-folder"));

    assertFixedText("You are not allowed to access the document target-folder.", e);
    verify(documentFileService, never()).importFiles(any(), any(), any(), any(), any(), any(), anyLong());
  }

  // ---------------------------------------------------------------------------
  // A Document Server failure on a Document Builder run: one fixed text
  // ---------------------------------------------------------------------------

  /** A call of a tool, on the tool the test builds. */
  private interface ToolCall {
    void run(OnlyofficeMcpTool tool) throws Exception;
  }

  /** An answer of a Document Server. */
  private record DocumentServerAnswer(int status, String body) {
  }

  /**
   * edit_spreadsheet, creating, gives the fixed text whatever the Document
   * Server's failing answer says.
   * Mutants: the Document Server's response or the transport failure's message returned.
   */
  @Test
  public void editSpreadsheet_documentServerFails_givesTheFixedText() throws Exception {
    assertDocumentServerFailureGivesTheFixedText(editor -> editor.editSpreadsheet(null,
                                                                                  "folder-1",
                                                                                  "budget",
                                                                                  "[{\"type\":\"add_sheet\",\"name\":\"S\"}]"));
  }

  /**
   * edit_presentation, creating, gives the fixed text whatever the Document
   * Server's failing answer says.
   * Mutants: the Document Server's response or the transport failure's message returned.
   */
  @Test
  public void editPresentation_documentServerFails_givesTheFixedText() throws Exception {
    assertDocumentServerFailureGivesTheFixedText(editor -> editor.editPresentation(null,
                                                                                   "folder-1",
                                                                                   "deck",
                                                                                   "[{\"type\":\"add_slide\",\"title\":\"Review\"}]",
                                                                                   null,
                                                                                   null));
  }

  /**
   * edit_document, creating, gives the fixed text whatever the Document
   * Server's failing answer says.
   * Mutants: the Document Server's response or the transport failure's message returned.
   */
  @Test
  public void editDocument_documentServerFails_givesTheFixedText() throws Exception {
    assertDocumentServerFailureGivesTheFixedText(editor -> editor.editDocument(null,
                                                                               "folder-1",
                                                                               "page",
                                                                               "[{\"type\":\"add_paragraph\",\"text\":\"Hi\"}]",
                                                                               null,
                                                                               null));
  }

  /**
   * edit_document on an existing document gives the fixed text whatever the
   * Document Server's failing answer says.
   * Mutants: the Document Server's response or the transport failure's message returned.
   */
  @Test
  public void editDocument_modify_documentServerFails_givesTheFixedText() throws Exception {
    Node node = stubExistingDocument("docx-1", "report.docx",
                                     "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(node.getNode("jcr:content").getProperty("jcr:data").getStream()).thenAnswer(call -> new ByteArrayInputStream(new byte[] { 1 }));

    assertDocumentServerFailureGivesTheFixedText(editor -> editor.editDocument("docx-1",
                                                                               null,
                                                                               null,
                                                                               "[{\"type\":\"add_paragraph\",\"text\":\"Hi\"}]",
                                                                               null,
                                                                               null));
  }

  /**
   * generate_document gives the fixed text whatever the Document Server's
   * failing answer says.
   * Mutants: the Document Server's response or the transport failure's message returned.
   */
  @Test
  public void generateDocument_documentServerFails_givesTheFixedText() throws Exception {
    Node template = stubExistingDocument("tpl-1", "contract.docx",
                                         "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    when(template.getNode("jcr:content").getProperty("jcr:data").getStream()).thenAnswer(call -> new ByteArrayInputStream(new byte[] { 1 }));

    assertDocumentServerFailureGivesTheFixedText(editor -> editor.generateDocument("tpl-1",
                                                                                   "out-folder",
                                                                                   "filled",
                                                                                   "{\"{{client}}\":\"ACME\"}"));
  }

  /**
   * Runs the call against the real Document Builder client, a Document
   * Server answering with an HTTP error, with an answer that is not JSON, with
   * one that names no output file, and one nothing listens at, and asserts the
   * caller gets the same fixed text each time, with nothing of the server.
   */
  private void assertDocumentServerFailureGivesTheFixedText(ToolCall call) throws Exception {
    String baseUrl = System.getProperty("exo.base.url");
    System.setProperty("exo.base.url", "http://localhost:8080");
    try {
      for (DocumentServerAnswer answer : List.of(new DocumentServerAnswer(500, "stack at /opt/onlyoffice on " + DOCUMENT_SERVER_DETAIL),
                                                 new DocumentServerAnswer(200, "not json from " + DOCUMENT_SERVER_DETAIL),
                                                 new DocumentServerAnswer(200, "{\"detail\":\"" + DOCUMENT_SERVER_DETAIL + "\"}"))) {
        HttpServer documentServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        documentServer.createContext("/docbuilder", exchange -> {
          exchange.getRequestBody().readAllBytes();
          byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(answer.status(), bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
        documentServer.start();
        try {
          assertFixedDocumentServerText(answer.toString(),
                                        call,
                                        "http://127.0.0.1:" + documentServer.getAddress().getPort() + "/docbuilder");
        } finally {
          documentServer.stop(0);
        }
      }
      int closedPort;
      try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
        closedPort = socket.getLocalPort();
      }
      assertFixedDocumentServerText("nothing listens", call, "http://127.0.0.1:" + closedPort + "/docbuilder");
    } finally {
      restoreBaseUrl(baseUrl);
    }
  }

  private void assertFixedDocumentServerText(String when, ToolCall call, String docbuilderUrl) throws Exception {
    OnlyofficeMcpTool editor = toolOnDocumentServer(docbuilderUrl);

    IllegalStateException e = assertThrows(when, IllegalStateException.class, () -> call.run(editor));

    assertEquals(when, "The document could not be processed by the document server.", e.getMessage());
    assertFalse(when, e.getMessage().contains("127.0.0.1"));
    assertFalse(when, e.getMessage().contains("docbuilder"));
    assertFalse(when, e.getMessage().contains(DOCUMENT_SERVER_DETAIL));
  }

  /**
   * @return a tool whose Document Builder client is the service's own, sending
   *         its requests to the given address
   */
  private OnlyofficeMcpTool toolOnDocumentServer(String docbuilderUrl) throws Exception {
    OnlyofficeEditorServiceImpl documentBuilder =
                                                mock(OnlyofficeEditorServiceImpl.class,
                                                     call -> "isCluster".equals(call.getMethod().getName()) ? Boolean.FALSE :
                                                                                                             call.callRealMethod());
    setServiceField(documentBuilder, "documentServerTokens",
                    new DocumentServerTokens("1fRW5pBZu3UIBEdebbpDpKJ4hwExSQoSe97tw8gyYNhqnM1biHb"));
    setServiceField(documentBuilder, "docbuilderUrl", docbuilderUrl);
    setServiceField(documentBuilder, "docBuilderAssets", new ConcurrentHashMap<>());
    OnlyofficeMcpTool editor = spy(new OnlyofficeMcpTool(documentBuilder,
                                                         documentFileService,
                                                         identityManager,
                                                         userAcl,
                                                         repositoryService,
                                                         uploadService,
                                                         attachmentService,
                                                         fileService,
                                                         trashService,
                                                         mock(ObjectProvider.class)));
    doReturn(new UserSession(mock(SessionProvider.class), session)).when(editor).openUserSession();
    return editor;
  }

  private static void setServiceField(OnlyofficeEditorServiceImpl service, String name, Object value) throws Exception {
    Field field = OnlyofficeEditorServiceImpl.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(service, value);
  }

  // ---------------------------------------------------------------------------
  // get_spreadsheet_cells, and edit_spreadsheet writing in a named sheet
  // ---------------------------------------------------------------------------

  /**
   * Stubs an existing spreadsheet whose content is the given file.
   *
   * @param id the spreadsheet id
   * @param bytes its file
   * @return its node
   * @throws Exception never
   */
  private Node stubSpreadsheet(String id, byte[] bytes) throws Exception {
    Node node = stubExistingDocument(id, "grid.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    Property dataProp = node.getNode("jcr:content").getProperty("jcr:data");
    when(dataProp.getStream()).thenAnswer(invocation -> new ByteArrayInputStream(bytes));
    when(dataProp.getLength()).thenReturn((long) bytes.length);
    return node;
  }

  /**
   * get_spreadsheet_cells reads the stored file of a spreadsheet the user's
   * session resolves, and names it by its title.
   * Mutants: the file not read through the user's node, the sheet or the
   * range not passed on.
   *
   * @throws Exception never
   */
  @Test
  public void getSpreadsheetCells_readsTheStoredFileThroughTheUsersSession() throws Exception {
    stubSpreadsheet("xlsx-1", SpreadsheetCellReaderTest.buyerGrid());

    SpreadsheetCellsModel model = tool.getSpreadsheetCells("xlsx-1", "Grille", "C3");

    assertEquals("xlsx-1", model.id());
    assertEquals("grid.xlsx", model.name());
    assertEquals("Grille", model.sheet());
    assertEquals(List.of("C3"), model.cells().stream().map(org.exoplatform.onlyoffice.mcp.model.SpreadsheetCellModel::ref).toList());
    assertEquals(30L, model.cells().get(0).value());
  }

  /**
   * A spreadsheet over the size its cells are read from is refused before
   * its content is read, pointing to the text reading instead.
   * Mutants: the size check dropped, or run after the read.
   *
   * @throws Exception never
   */
  @Test
  public void getSpreadsheetCells_refusesASpreadsheetTooLargeBeforeReadingIt() throws Exception {
    Node node = stubSpreadsheet("xlsx-1", SpreadsheetCellReaderTest.buyerGrid());
    Property dataProp = node.getNode("jcr:content").getProperty("jcr:data");
    when(dataProp.getLength()).thenReturn(OnlyofficeMcpTool.MAX_SPREADSHEET_BYTES + 1);

    IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                                                  () -> tool.getSpreadsheetCells("xlsx-1", null, null));

    assertTrue(error.getMessage().contains("get_document_content_by_id"));
    verify(dataProp, org.mockito.Mockito.never()).getStream();
  }

  /**
   * An operation naming a sheet writes in that sheet, found whatever its
   * case, through its own variable; it never activates it, and the
   * operations without a sheet still write in the active one.
   * Mutants: the sheet ignored, activated, looked up with the asked case, or
   * the other operations moved to it.
   *
   * @throws Exception never
   */
  @Test
  public void editSpreadsheet_writesInTheNamedSheetWithoutActivatingIt() throws Exception {
    stubSpreadsheet("xlsx-1", SpreadsheetCellReaderTest.buyerGrid());
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER))).thenReturn(new byte[] { 9 });

    String ops = "[{\"type\":\"set_cells\",\"sheet\":\"grille\",\"start\":\"C5\",\"values\":[[\"Oui\"]]},"
        + "{\"type\":\"set_formula\",\"sheet\":\"Grille\",\"cell\":\"C7\",\"formula\":\"=C3+1\"},"
        + "{\"type\":\"set_cells\",\"start\":\"A2\",\"values\":[[\"Intro text\"]]}]";
    tool.editSpreadsheet("xlsx-1", null, null, ops);

    String script = captureScript("xlsx", "result.xlsx");
    assertTrue(script.contains("var __sheet0 = Api.GetSheet(\"Grille\");"));
    assertTrue(script.contains("__sheet0.GetRangeByNumber(4, 2).SetValue(\"Oui\")"));
    assertTrue(script.contains("var __sheet1 = Api.GetSheet(\"Grille\");"));
    assertTrue(script.contains("__sheet1.GetRange(\"C7\").SetValue(\"=C3+1\")"));
    assertTrue(script.contains("oWorksheet.GetRangeByNumber(1, 0).SetValue(\"Intro text\")"));
    assertFalse(script.contains("SetActive"));
  }

  /**
   * A sheet the spreadsheet lacks is refused before the Document Builder
   * runs, with the sheets it has; a sheet added earlier in the same call is
   * known, when modifying as when creating, where the first sheet is Sheet1.
   * Mutants: a missing sheet sent to the Document Builder, a sheet added in
   * the call unknown, the created spreadsheet's first sheet unknown.
   *
   * @throws Exception never
   */
  @Test
  public void editSpreadsheet_knowsTheSheetsOfTheFileAndThoseAddedInTheCall() throws Exception {
    stubSpreadsheet("xlsx-1", SpreadsheetCellReaderTest.buyerGrid());
    when(editorService.runDocBuilderScript(anyString(), any(), eq("xlsx"), eq("result.xlsx"), eq(USER))).thenReturn(new byte[] { 9 });

    IllegalArgumentException missing =
                                     assertThrows(IllegalArgumentException.class,
                                                  () -> tool.editSpreadsheet("xlsx-1",
                                                                             null,
                                                                             null,
                                                                             "[{\"type\":\"set_cells\",\"sheet\":\"Prix\",\"start\":\"A1\",\"values\":[[1]]}]"));
    assertTrue(missing.getMessage().contains("Grille, Intro"));
    verify(editorService, org.mockito.Mockito.never()).runDocBuilderScript(anyString(), any(), anyString(), anyString(), anyString());

    tool.editSpreadsheet("xlsx-1",
                         null,
                         null,
                         "[{\"type\":\"add_sheet\",\"name\":\"Prix\"},{\"type\":\"set_cells\",\"sheet\":\"Prix\",\"start\":\"A1\",\"values\":[[1]]}]");
    assertTrue(captureScript("xlsx", "result.xlsx").contains("var __sheet1 = Api.GetSheet(\"Prix\");"));

    Node parent = mock(Node.class);
    when(session.getNodeByUUID("folder-1")).thenReturn(parent);
    stubStorage("folder-1", "new.xlsx", "new-id");
    org.mockito.Mockito.clearInvocations(editorService);
    tool.editSpreadsheet(null,
                         "folder-1",
                         "new",
                         "[{\"type\":\"set_cells\",\"sheet\":\"Sheet1\",\"start\":\"A1\",\"values\":[[1]]}]");
    assertTrue(captureScript("xlsx", "result.xlsx").contains("var __sheet0 = Api.GetSheet(\"Sheet1\");"));
  }

  /**
   * Naming a sheet of a spreadsheet too large to find its sheets in is
   * refused before the Document Builder runs,
   * and the refusal says how to write without naming one.
   * Mutants: the size check dropped.
   *
   * @throws Exception never
   */
  @Test
  public void editSpreadsheet_refusesToFindASheetInASpreadsheetTooLarge() throws Exception {
    byte[] large = new byte[(int) OnlyofficeMcpTool.MAX_SPREADSHEET_BYTES + 1];
    stubSpreadsheet("xlsx-1", large);

    IllegalArgumentException error =
                                   assertThrows(IllegalArgumentException.class,
                                                () -> tool.editSpreadsheet("xlsx-1",
                                                                           null,
                                                                           null,
                                                                           "[{\"type\":\"set_cells\",\"sheet\":\"Grille\",\"start\":\"A1\",\"values\":[[1]]}]"));

    assertTrue(error.getMessage().contains("Leave out 'sheet'"));
    verify(editorService, org.mockito.Mockito.never()).runDocBuilderScript(anyString(), any(), anyString(), anyString(), anyString());
  }

}
