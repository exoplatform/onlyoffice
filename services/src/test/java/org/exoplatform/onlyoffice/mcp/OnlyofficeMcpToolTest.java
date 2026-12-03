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
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.Session;
import javax.jcr.Value;
import javax.jcr.ValueFactory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.documents.model.AbstractNode;
import org.exoplatform.documents.model.FileNode;
import org.exoplatform.documents.service.DocumentFileService;
import org.exoplatform.onlyoffice.OnlyofficeEditorService;
import org.exoplatform.onlyoffice.mcp.OnlyofficeMcpTool.UserSession;
import org.exoplatform.onlyoffice.mcp.model.OfficeDocumentModel;
import org.exoplatform.onlyoffice.mcp.model.SpreadsheetCellsModel;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.attachment.AttachmentService;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.upload.UploadService;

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

  private OnlyofficeEditorService editorService;

  private DocumentFileService     documentFileService;

  private IdentityManager         identityManager;

  private UserACL                 userAcl;

  private RepositoryService       repositoryService;

  private UploadService           uploadService;

  private AttachmentService       attachmentService;

  private FileService             fileService;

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

    tool = spy(new OnlyofficeMcpTool(editorService,
                                     documentFileService,
                                     identityManager,
                                     userAcl,
                                     repositoryService,
                                     uploadService,
                                     attachmentService,
                                     fileService,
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
