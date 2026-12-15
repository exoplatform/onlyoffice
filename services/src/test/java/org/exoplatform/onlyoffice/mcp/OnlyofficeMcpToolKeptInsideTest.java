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
package org.exoplatform.onlyoffice.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.List;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.PathNotFoundException;
import javax.jcr.Property;
import javax.jcr.RepositoryException;
import javax.jcr.Session;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;

import org.exoplatform.commons.file.services.FileService;
import org.exoplatform.documents.exception.DocumentSharingRefusedException;
import org.exoplatform.documents.model.AbstractNode;
import org.exoplatform.documents.model.FileNode;
import org.exoplatform.documents.service.DocumentFileService;
import org.exoplatform.onlyoffice.OnlyofficeEditorService;
import org.exoplatform.onlyoffice.mcp.OnlyofficeMcpTool.UserSession;
import org.exoplatform.onlyoffice.mcp.model.OfficeDocumentModel;
import org.exoplatform.portal.config.UserACL;
import org.exoplatform.services.cms.documents.TrashService;
import org.exoplatform.services.cms.documents.security.DocumentKeptInsideRefusedException;
import org.exoplatform.services.cms.documents.security.DocumentSpaceGuard;
import org.exoplatform.services.jcr.RepositoryService;
import org.exoplatform.services.jcr.ext.common.SessionProvider;
import org.exoplatform.services.security.ConversationState;
import org.exoplatform.services.security.Identity;
import org.exoplatform.social.attachment.AttachmentService;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.upload.UploadService;

import io.meeds.mcp.server.tool.util.UploadToolUtils;
import io.meeds.social.space.security.SpaceSecurityAudit;

/**
 * Pins "Keep documents inside the space" on the OnlyOffice tools (eXIP
 * 7.3.0.51, US5): a document of a space keeping its documents inside, or a
 * document made from it, is never stored in a folder outside that space, nor
 * added as an image to a document outside it. Each refusal is decided before
 * anything is built or written, keeps its message code and is audited once
 * for the MCP channel.
 */
public class OnlyofficeMcpToolKeptInsideTest {

  private static final String           USER       = "john";

  private static final long             USER_ID    = 1L;

  private static final long             SPACE_ID   = 5L;

  private static final String           DOCX       = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

  private OnlyofficeEditorService       editorService;

  private DocumentFileService           documentFileService;

  private DocumentSpaceGuard            guard;

  private OnlyofficeMcpTool             tool;

  private Session                       session;

  private MockedStatic<SpaceSecurityAudit> audit;

  @BeforeEach
  public void setUp() {
    editorService = mock(OnlyofficeEditorService.class);
    documentFileService = mock(DocumentFileService.class);
    IdentityManager identityManager = mock(IdentityManager.class);
    tool = spy(new OnlyofficeMcpTool(editorService,
                                     documentFileService,
                                     identityManager,
                                     mock(UserACL.class),
                                     mock(RepositoryService.class),
                                     mock(UploadService.class),
                                     mock(AttachmentService.class),
                                     mock(FileService.class),
                                     mock(TrashService.class),
                                     mock(ObjectProvider.class)));
    ConversationState.setCurrent(new ConversationState(new Identity(USER)));
    org.exoplatform.social.core.identity.model.Identity socialIdentity =
                                                                       mock(org.exoplatform.social.core.identity.model.Identity.class);
    when(socialIdentity.getIdentityId()).thenReturn(USER_ID);
    when(identityManager.getOrCreateUserIdentity(USER)).thenReturn(socialIdentity);
    session = mock(Session.class);
    doReturn(new UserSession(mock(SessionProvider.class), session)).when(tool).openUserSession();
    doReturn("upload-1").when(tool).materializeUpload(any(byte[].class), anyString());
    guard = mock(DocumentSpaceGuard.class);
    doReturn(guard).when(tool).getDocumentSpaceGuard();
    audit = mockStatic(SpaceSecurityAudit.class);
  }

  @AfterEach
  public void tearDown() {
    audit.close();
    ConversationState.setCurrent(null);
  }

  // ---------------------------------------------------------------------------
  // convert_document, export_document_as_pdf, generate_document
  // ---------------------------------------------------------------------------

  /**
   * Mutants: the check removed; the check after the conversion; the refusal
   * not audited.
   */
  @Test
  public void convertDocument_intoAFolderOutsideTheSpace_isRefusedBeforeAnythingIsConverted() throws Exception {
    stubDocument("doc-1", "report.docx");
    refuseCopy("doc-1", "out-folder", "convert");

    assertRefused(() -> tool.convertDocument("doc-1", "odt", "out-folder"), "doc-1", "convert");
    verify(editorService, never()).convertNodeContent(any(), anyString(), anyString(), anyString());
    verifyNothingStored();
  }

  @Test
  public void convertDocument_intoAFolderTheCopyAllows_isStored() throws Exception {
    Node node = stubDocument("doc-1", "report.docx");
    stubStorage("out-folder", "report.odt", "odt-id");
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    assertEquals("odt-id", tool.convertDocument("doc-1", "odt", "out-folder").getId());
    verify(documentFileService).checkCanCopyInto("doc-1", "out-folder", USER_ID, "convert");
  }

  /** Mutant: the check run on the source's own folder, one more read. */
  @Test
  public void convertDocument_besideItsSource_isNotChecked() throws Exception {
    Node node = stubDocument("doc-1", "report.docx");
    stubParent(node, "src-folder");
    stubStorage("src-folder", "report.odt", "odt-id");
    when(editorService.convertNodeContent(node, "odt", "docx", USER)).thenReturn(new byte[] { 8 });

    assertEquals("odt-id", tool.convertDocument("doc-1", "odt", null).getId());
    verifyNoCopyCheck();
  }

  @Test
  public void exportDocumentAsPdf_intoAFolderOutsideTheSpace_isRefusedBeforeAnythingIsExported() throws Exception {
    stubDocument("doc-1", "Quarter.docx");
    refuseCopy("doc-1", "out-folder", "exportPdf");

    assertRefused(() -> tool.exportDocumentAsPdf("doc-1", "out-folder"), "doc-1", "exportPdf");
    verify(editorService, never()).convertNodeContentToPdf(any(), anyString());
    verifyNothingStored();
  }

  @Test
  public void exportDocumentAsPdf_intoAFolderTheCopyAllows_isStored() throws Exception {
    Node node = stubDocument("doc-1", "Quarter.docx");
    stubStorage("out-folder", "Quarter.pdf", "pdf-id");
    when(editorService.convertNodeContentToPdf(node, USER)).thenReturn(new byte[] { 9 });

    assertEquals("pdf-id", tool.exportDocumentAsPdf("doc-1", "out-folder").getId());
    verify(documentFileService).checkCanCopyInto("doc-1", "out-folder", USER_ID, "exportPdf");
  }

  @Test
  public void exportDocumentAsPdf_besideItsSource_isNotChecked() throws Exception {
    Node node = stubDocument("doc-1", "Quarter.docx");
    stubParent(node, "src-folder");
    stubStorage("src-folder", "Quarter.pdf", "pdf-id");
    when(editorService.convertNodeContentToPdf(node, USER)).thenReturn(new byte[] { 9 });
    when(editorService.canAccessDocumentLocation(any(), anyString())).thenReturn(true);

    assertEquals("pdf-id", tool.exportDocumentAsPdf("doc-1", null).getId());
    verifyNoCopyCheck();
  }

  @Test
  public void generateDocument_fromATemplateIntoAFolderOutsideTheSpace_isRefusedBeforeAnythingIsBuilt() throws Exception {
    stubDocument("tpl-1", "contract.docx");
    refuseCopy("tpl-1", "out-folder", "generate");

    assertRefused(() -> tool.generateDocument("tpl-1", "out-folder", "filled", "{\"{{client}}\":\"ACME\"}"), "tpl-1", "generate");
    verifyNothingBuilt();
    verifyNothingStored();
  }

  @Test
  public void generateDocument_intoAFolderTheCopyAllows_isStored() throws Exception {
    stubDocument("tpl-1", "contract.docx");
    stubStorage("out-folder", "filled.docx", "gen-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER))).thenReturn(new byte[] { 4 });

    assertEquals("gen-id", tool.generateDocument("tpl-1", "out-folder", "filled", "{\"{{client}}\":\"ACME\"}").getId());
    verify(documentFileService).checkCanCopyInto("tpl-1", "out-folder", USER_ID, "generate");
  }

  @Test
  public void generateDocument_besideItsTemplate_isNotChecked() throws Exception {
    Node template = stubDocument("tpl-1", "contract.docx");
    stubParent(template, "tpl-folder");
    stubStorage("tpl-folder", "filled.docx", "gen-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER))).thenReturn(new byte[] { 4 });
    when(editorService.canAccessDocumentLocation(any(), anyString())).thenReturn(true);

    assertEquals("gen-id", tool.generateDocument("tpl-1", null, "filled", "{\"{{client}}\":\"ACME\"}").getId());
    verifyNoCopyCheck();
  }

  // ---------------------------------------------------------------------------
  // add_image into a new file
  // ---------------------------------------------------------------------------

  /**
   * The image named by its document id goes into a new file of a folder
   * outside its space. Mutants: the image check removed; the check run on the
   * tool's own document id rather than the image's.
   */
  @Test
  public void editDocument_create_withAnImageKeptInsideItsSpace_isRefusedBeforeAnythingIsBuilt() throws Exception {
    stubDocument("img-1", "logo.png");
    refuseCopy("img-1", "folder-1", "addImage");

    assertRefused(() -> tool.editDocument(null, "folder-1", "report", "[{\"type\":\"add_image\",\"document_id\":\"img-1\"}]", null, null),
                  "img-1",
                  "addImage");
    verifyNothingBuilt();
    verifyNothingStored();
  }

  /** The image named by image_document_id is read, so it is checked. */
  @Test
  public void editPresentation_create_withAnImageNamedByImageDocumentId_isChecked() throws Exception {
    stubDocument("img-1", "logo.png");
    refuseCopy("img-1", "folder-1", "addImage");

    assertRefused(() -> tool.editPresentation(null,
                                             "folder-1",
                                             "deck",
                                             "[{\"type\":\"add_image\",\"slide\":1,\"image_document_id\":\"img-1\"}]",
                                             null,
                                             null),
                  "img-1",
                  "addImage");
    verifyNothingBuilt();
  }

  @Test
  public void editDocument_create_withAnImageTheCopyAllows_isStored() throws Exception {
    stubDocument("img-1", "logo.png");
    stubStorage("folder-1", "report.docx", "new-id");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER))).thenReturn(new byte[] { 4 });

    OfficeDocumentModel result = tool.editDocument(null,
                                                   "folder-1",
                                                   "report",
                                                   "[{\"type\":\"add_image\",\"document_id\":\"img-1\"}]",
                                                   null,
                                                   null);

    assertEquals("new-id", result.getId());
    verify(documentFileService).checkCanCopyInto("img-1", "folder-1", USER_ID, "addImage");
  }

  /**
   * An operation that gives a url reads the url, never its document id: no
   * document of a space is read. Mutant: the url not tested, the document id
   * checked.
   */
  @Test
  public void editDocument_create_withAnImageGivenByAUrl_isNotChecked() throws Exception {
    stubDocument("img-1", "logo.png");
    try (MockedStatic<UploadToolUtils> uploads = mockStatic(UploadToolUtils.class)) {
      uploads.when(() -> UploadToolUtils.fetchUrl(anyString(), anyLong(), anyString()))
             .thenReturn(new UploadToolUtils.FetchedContent(new byte[] { 7 }, "logo.png", "image/png"));
      stubStorage("folder-1", "report.docx", "new-id");
      when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER))).thenReturn(new byte[] { 4 });

      tool.editDocument(null,
                        "folder-1",
                        "report",
                        "[{\"type\":\"add_image\",\"url\":\"https://example.org/logo.png\",\"document_id\":\"img-1\"}]",
                        null,
                        null);
    }
    verifyNoCopyCheck();
  }

  /**
   * An image document the caller cannot read is replaced by the attached
   * image, as the image's own read does: it is no reason to refuse the edit.
   * Mutant: the unreadable image rethrown whatever the attachment.
   */
  @Test
  public void editDocument_create_withAnUnreadableImageAndAnAttachment_usesTheAttachmentUnchecked() throws Exception {
    when(session.getNodeByUUID("img-x")).thenThrow(new ItemNotFoundException("gone"));
    try (MockedStatic<UploadToolUtils> uploads = mockStatic(UploadToolUtils.class)) {
      uploads.when(() -> UploadToolUtils.resolveImage(any(), any(), nullable(Identity.class), any(), anyLong()))
             .thenReturn(new UploadToolUtils.FetchedContent(new byte[] { 7 }, "logo.png", "image/png"));
      stubStorage("folder-1", "report.docx", "new-id");
      when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER))).thenReturn(new byte[] { 4 });

      OfficeDocumentModel result = tool.editDocument(null,
                                                     "folder-1",
                                                     "report",
                                                     "[{\"type\":\"add_image\",\"document_id\":\"img-x\"}]",
                                                     "chat",
                                                     "message-1");

      assertEquals("new-id", result.getId());
    }
    verifyNoCopyCheck();
  }

  /**
   * A node with no content of its own, a shortcut to a document of a space
   * keeping its documents inside, is never read as the image: the attached
   * image is, and the shortcut's target is not decided. Mutant: the check run
   * on a node the tool does not read, refused on the shortcut's target.
   */
  @Test
  public void editDocument_create_withAShortcutAsImageAndAnAttachment_usesTheAttachmentUnchecked() throws Exception {
    stubNodeWithNoContent("img-s");
    refuseCopy("img-s", "folder-1", "addImage");
    try (MockedStatic<UploadToolUtils> uploads = mockStatic(UploadToolUtils.class)) {
      uploads.when(() -> UploadToolUtils.resolveImage(any(), any(), nullable(Identity.class), any(), anyLong()))
             .thenReturn(new UploadToolUtils.FetchedContent(new byte[] { 7 }, "logo.png", "image/png"));
      stubStorage("folder-1", "report.docx", "new-id");
      when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER))).thenReturn(new byte[] { 4 });

      OfficeDocumentModel result = tool.editDocument(null,
                                                     "folder-1",
                                                     "report",
                                                     "[{\"type\":\"add_image\",\"document_id\":\"img-s\"}]",
                                                     "chat",
                                                     "message-1");

      assertEquals("new-id", result.getId());
    }
    verifyNoCopyCheck();
  }

  /**
   * The same node with no attachment fails as the image's own read fails,
   * with the tool's fixed text, and nothing is decided on its target.
   */
  @Test
  public void editDocument_create_withAShortcutAsImageAndNoAttachment_failsAsItsReadFails() throws Exception {
    stubNodeWithNoContent("img-s");
    refuseCopy("img-s", "folder-1", "addImage");

    IllegalStateException failure = assertThrows(IllegalStateException.class,
                                                 () -> tool.editDocument(null,
                                                                         "folder-1",
                                                                         "report",
                                                                         "[{\"type\":\"add_image\",\"document_id\":\"img-s\"}]",
                                                                         null,
                                                                         null));

    assertEquals("The document img-s could not be read.", failure.getMessage());
    verifyNoCopyCheck();
    verifyNothingBuilt();
  }

  /**
   * Every operation is read, not the first only: an image kept inside its
   * space after another operation is refused. Mutant: the loop left at the
   * first operation it skips.
   */
  @Test
  public void editDocument_create_withAnImageKeptInsideItsSpaceAfterAnotherOperation_isRefused() throws Exception {
    stubDocument("img-1", "logo.png");
    refuseCopy("img-1", "folder-1", "addImage");

    assertRefused(() -> tool.editDocument(null,
                                          "folder-1",
                                          "report",
                                          "[{\"type\":\"add_heading\",\"text\":\"Report\"},"
                                              + "{\"type\":\"add_image\",\"url\":\"https://example.org/logo.png\"},"
                                              + "{\"type\":\"add_image\",\"document_id\":\"img-1\"}]",
                                          null,
                                          null),
                  "img-1",
                  "addImage");
    verifyNothingBuilt();
    verifyNothingStored();
  }

  /**
   * An image left to the attachment, a shortcut or a document that cannot be
   * found, does not end the reading: a document image after it is decided.
   * Mutants: the loop left at an image it leaves to the attachment, in either
   * branch.
   */
  @Test
  public void editDocument_create_withAnImageKeptInsideItsSpaceAfterImagesLeftToTheAttachment_isRefused() throws Exception {
    stubNodeWithNoContent("img-s");
    when(session.getNodeByUUID("img-x")).thenThrow(new ItemNotFoundException("gone"));
    stubDocument("img-1", "logo.png");
    refuseCopy("img-1", "folder-1", "addImage");

    assertRefused(() -> tool.editDocument(null,
                                          "folder-1",
                                          "report",
                                          "[{\"type\":\"add_image\",\"document_id\":\"img-s\"},"
                                              + "{\"type\":\"add_image\",\"document_id\":\"img-x\"},"
                                              + "{\"type\":\"add_image\",\"document_id\":\"img-1\"}]",
                                          "chat",
                                          "message-1"),
                  "img-1",
                  "addImage");
    verifyNothingBuilt();
    verifyNothingStored();
  }

  /**
   * An image the copy allows does not end the reading: the next one is
   * decided. Mutant: the loop left after the first image it decides.
   */
  @Test
  public void editDocument_create_withTwoImages_theSecondKeptInsideItsSpace_isRefused() throws Exception {
    stubDocument("img-0", "chart.png");
    stubDocument("img-1", "logo.png");
    refuseCopy("img-1", "folder-1", "addImage");

    assertRefused(() -> tool.editDocument(null,
                                          "folder-1",
                                          "report",
                                          "[{\"type\":\"add_image\",\"document_id\":\"img-0\"},"
                                              + "{\"type\":\"add_image\",\"document_id\":\"img-1\"}]",
                                          null,
                                          null),
                  "img-1",
                  "addImage");
    verify(documentFileService).checkCanCopyInto("img-0", "folder-1", USER_ID, "addImage");
    verifyNothingBuilt();
  }

  @Test
  public void editDocument_modify_withAnImageKeptInsideAnotherSpaceAfterAnotherImage_isRefused() throws Exception {
    Node target = stubDocument("doc-1", "report.docx");
    Node allowed = stubDocument("img-0", "chart.png");
    Node image = stubDocument("img-1", "logo.png");
    doThrow(new DocumentKeptInsideRefusedException(DocumentSharingRefusedException.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                   SPACE_ID,
                                                   "img-1",
                                                   "addImage")).when(guard)
                                                               .checkCanLeaveSpace(image, target, "addImage");

    assertThrows(DocumentKeptInsideRefusedException.class,
                 () -> tool.editDocument("doc-1",
                                         null,
                                         null,
                                         "[{\"type\":\"add_paragraph\",\"text\":\"Intro\"},"
                                             + "{\"type\":\"add_image\",\"document_id\":\"img-0\"},"
                                             + "{\"type\":\"add_image\",\"document_id\":\"img-1\"}]",
                                         null,
                                         null));

    verify(guard).checkCanLeaveSpace(allowed, target, "addImage");
    audit.verify(() -> SpaceSecurityAudit.actionRefused(SPACE_ID, "img-1", "addImage", USER, "MCP"));
    verify(editorService, never()).saveNewVersion(any(), any(), anyString());
  }

  /**
   * A spreadsheet has no add_image operation: the call keeps its own answer.
   * Mutant: the image checked on a spreadsheet.
   */
  @Test
  public void editSpreadsheet_withAnAddImageOperation_isNotChecked() throws Exception {
    stubDocument("img-1", "logo.png");

    assertThrows(IllegalArgumentException.class,
                 () -> tool.editSpreadsheet(null, "folder-1", "budget", "[{\"type\":\"add_image\",\"document_id\":\"img-1\"}]"));
    verifyNoCopyCheck();
  }

  // ---------------------------------------------------------------------------
  // add_image into a new version of an edited document
  // ---------------------------------------------------------------------------

  /**
   * The image is decided against the edited document itself, through the
   * space guard, never against a folder its editor may not read. Mutants: the
   * guard not called; called after the save; the refusal not audited.
   */
  @Test
  public void editDocument_modify_withAnImageKeptInsideAnotherSpace_isRefusedBeforeAnythingIsSaved() throws Exception {
    Node target = stubDocument("doc-1", "report.docx");
    Node image = stubDocument("img-1", "logo.png");
    doThrow(new DocumentKeptInsideRefusedException(DocumentSharingRefusedException.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                   SPACE_ID,
                                                   "img-1",
                                                   "addImage")).when(guard)
                                                               .checkCanLeaveSpace(image, target, "addImage");

    DocumentKeptInsideRefusedException refusal =
                                               assertThrows(DocumentKeptInsideRefusedException.class,
                                                            () -> tool.editDocument("doc-1",
                                                                                    null,
                                                                                    null,
                                                                                    "[{\"type\":\"add_image\",\"document_id\":\"img-1\"}]",
                                                                                    null,
                                                                                    null));

    assertEquals(DocumentSharingRefusedException.KEPT_INSIDE_COPY_MOVE_SHORTCUT, refusal.getMessageCode());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(SPACE_ID, "img-1", "addImage", USER, "MCP"));
    verifyNothingBuilt();
    verify(editorService, never()).saveNewVersion(any(), any(), anyString());
    verifyNoCopyCheck();
  }

  @Test
  public void editDocument_modify_withAnImageTheGuardAllows_isSaved() throws Exception {
    Node target = stubDocument("doc-1", "report.docx");
    Node image = stubDocument("img-1", "logo.png");
    when(editorService.runDocBuilderScript(anyString(), any(), eq("docx"), eq("result.docx"), eq(USER))).thenReturn(new byte[] { 4 });

    tool.editDocument("doc-1", null, null, "[{\"type\":\"add_image\",\"document_id\":\"img-1\"}]", null, null);

    verify(guard).checkCanLeaveSpace(image, target, "addImage");
    verify(editorService).saveNewVersion(eq(target), any(byte[].class), eq(USER));
  }

  /**
   * The guard cannot read a space: the edit fails closed, with the tool's
   * fixed text. Mutant: the failure swallowed, the image added.
   */
  @Test
  public void editDocument_modify_whenTheGuardCannotDecide_failsClosed() throws Exception {
    Node target = stubDocument("doc-1", "report.docx");
    Node image = stubDocument("img-1", "logo.png");
    doThrow(new RepositoryException("the space settings")).when(guard).checkCanLeaveSpace(image, target, "addImage");

    IllegalStateException failure = assertThrows(IllegalStateException.class,
                                                 () -> tool.editDocument("doc-1",
                                                                         null,
                                                                         null,
                                                                         "[{\"type\":\"add_image\",\"document_id\":\"img-1\"}]",
                                                                         null,
                                                                         null));

    assertEquals("The document img-1 could not be read.", failure.getMessage());
    verify(editorService, never()).saveNewVersion(any(), any(), anyString());
  }

  // ---------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------

  private void refuseCopy(String sourceId, String folderId, String action) throws Exception {
    doThrow(new DocumentSharingRefusedException(DocumentSharingRefusedException.KEPT_INSIDE_COPY_MOVE_SHORTCUT,
                                                SPACE_ID,
                                                sourceId,
                                                action)).when(documentFileService)
                                                        .checkCanCopyInto(sourceId, folderId, USER_ID, action);
  }

  /**
   * Asserts the call is refused with documents' own refusal, its message code
   * kept, and that the refusal is audited once, for the MCP channel.
   */
  private void assertRefused(Executable call, String documentId, String action) {
    DocumentSharingRefusedException refusal = assertThrows(DocumentSharingRefusedException.class, call);
    assertEquals(DocumentSharingRefusedException.KEPT_INSIDE_COPY_MOVE_SHORTCUT, refusal.getMessageCode());
    assertEquals(documentId, refusal.getDocumentId());
    audit.verify(() -> SpaceSecurityAudit.actionRefused(SPACE_ID, documentId, action, USER, "MCP"));
  }

  private void verifyNoCopyCheck() throws Exception {
    verify(documentFileService, never()).checkCanCopyInto(nullable(String.class),
                                                          nullable(String.class),
                                                          anyLong(),
                                                          nullable(String.class));
  }

  private void verifyNothingBuilt() throws Exception {
    verify(editorService, never()).runDocBuilderScript(anyString(), any(), anyString(), anyString(), anyString());
  }

  private void verifyNothingStored() throws Exception {
    verify(documentFileService, never()).importFiles(any(), any(), any(), any(), any(), any(), anyLong());
  }

  private Node stubDocument(String id, String title) throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID(id)).thenReturn(node);
    when(node.hasProperty("exo:title")).thenReturn(true);
    Property titleProperty = mock(Property.class);
    when(titleProperty.getString()).thenReturn(title);
    when(node.getProperty("exo:title")).thenReturn(titleProperty);
    when(node.getPath()).thenReturn("/Groups/spaces/sales/Documents/" + title);
    Node content = mock(Node.class);
    when(node.getNode("jcr:content")).thenReturn(content);
    Property data = mock(Property.class);
    when(content.getProperty("jcr:data")).thenReturn(data);
    when(data.getStream()).thenReturn(new ByteArrayInputStream(new byte[] { 1, 2, 3, 4 }));
    Property mimeType = mock(Property.class);
    when(content.getProperty("jcr:mimeType")).thenReturn(mimeType);
    when(mimeType.getString()).thenReturn(DOCX);
    return node;
  }

  /** A node the caller reads that has no content of its own, as a shortcut. */
  private void stubNodeWithNoContent(String id) throws Exception {
    Node node = mock(Node.class);
    when(session.getNodeByUUID(id)).thenReturn(node);
    when(node.getNode("jcr:content")).thenThrow(new PathNotFoundException("jcr:content"));
  }

  private void stubParent(Node node, String parentUuid) throws Exception {
    Node parent = mock(Node.class);
    when(parent.isNodeType("mix:referenceable")).thenReturn(true);
    when(parent.getUUID()).thenReturn(parentUuid);
    when(node.getParent()).thenReturn(parent);
  }

  private void stubStorage(String folderId, String expectedName, String newDocId) throws Exception {
    when(documentFileService.getDocumentById(folderId, USER)).thenReturn(mock(AbstractNode.class));
    when(documentFileService.getRootFolderOwnerId(folderId)).thenReturn(SPACE_ID);
    FileNode created = mock(FileNode.class);
    when(created.getId()).thenReturn(newDocId);
    when(created.getName()).thenReturn(expectedName);
    when(created.getPath()).thenReturn("/Groups/spaces/sales/Documents/" + expectedName);
    when(created.getMimeType()).thenReturn("application/octet-stream");
    when(created.getParentFolderId()).thenReturn(folderId);
    when(documentFileService.getFolderChildNodes(any(), anyInt(), anyInt(), anyLong())).thenReturn(Collections.emptyList())
                                                                                       .thenReturn(List.of(created));
  }
}
